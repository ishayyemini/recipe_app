package app.shelflife.data.gemini

import android.util.Base64
import android.util.Log
import app.shelflife.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

class GeminiException(message: String) : Exception(message)

private const val TAG = "Gemini"
private val RETRY_DELAYS_MS = listOf(2_000L, 6_000L)

/**
 * Minimal client for the Gemini REST API (generativelanguage.googleapis.com).
 * Every call asks for JSON matching a schema, so answers can be parsed reliably.
 */
class GeminiClient(private val settings: SettingsRepository) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        // readTimeout resets on every byte; this caps the whole call so the UI can't wait forever.
        .callTimeout(120, TimeUnit.SECONDS)
        .build()

    /** Sends [prompt] (plus optional JPEG [images]) and returns the raw JSON text of the answer. */
    suspend fun generateJson(
        prompt: String,
        schema: JsonObject,
        images: List<ByteArray> = emptyList(),
        /** Low for reading receipts; higher where variety helps (meal plans). */
        temperature: Double = 0.2,
    ): String = withContext(Dispatchers.IO) {
        val s = settings.settings.first()
        if (s.geminiApiKey.isBlank()) {
            throw GeminiException("Add your Gemini API key in Settings first.")
        }

        val body = buildJsonObject {
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        images.forEach { img ->
                            addJsonObject {
                                putJsonObject("inlineData") {
                                    put("mimeType", "image/jpeg")
                                    put("data", Base64.encodeToString(img, Base64.NO_WRAP))
                                }
                            }
                        }
                        addJsonObject { put("text", prompt) }
                    }
                }
            }
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
                put("responseSchema", schema)
                put("temperature", temperature)
            }
        }

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/${s.geminiModel}:generateContent")
            .header("x-goog-api-key", s.geminiApiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val started = System.currentTimeMillis()
        fun elapsed() = "${(System.currentTimeMillis() - started) / 1000.0}s"
        Log.d(TAG, "-> ${s.geminiModel}, ${images.size} image(s), prompt ${prompt.length} chars")
        suspend fun send(): String {
            var attempt = 0
            while (true) {
                val (code, text) = http.newCall(request).execute().use { resp -> resp.code to resp.body?.string().orEmpty() }
                Log.d(TAG, "<- HTTP $code after ${elapsed()}, ${text.length} chars")
                if (code in 200..299) return text
                Log.w(TAG, text.take(1000))
                // 5xx is usually a short overload spike ("high demand"), so try again before giving up.
                if (code !in 500..599 || attempt >= RETRY_DELAYS_MS.size) throw GeminiException(describeError(code, text))
                delay(RETRY_DELAYS_MS[attempt++])
            }
        }

        val responseText = try {
            send()
        } catch (e: InterruptedIOException) {
            Log.w(TAG, "Timed out after ${elapsed()}", e)
            throw GeminiException("Gemini took too long to answer. Try again, or pick a faster model in Settings.")
        } catch (e: IOException) {
            Log.w(TAG, "Network error after ${elapsed()}", e)
            throw GeminiException("Couldn't reach Gemini: ${e.message ?: "network error"}")
        }

        val root = runCatching { Json.parseToJsonElement(responseText).jsonObject }.getOrNull()
            ?: throw GeminiException("Gemini sent an unreadable response.")
        val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
        Log.d(
            TAG,
            "finishReason=${candidate?.get("finishReason")?.jsonPrimitive?.contentOrNull} usage=${root["usageMetadata"]}",
        )
        candidate?.get("content")?.jsonObject?.get("parts")?.jsonArray
            ?.mapNotNull { part ->
                val obj = part.jsonObject
                // Skip "thought" parts some models return; we only want the answer.
                if (obj["thought"]?.jsonPrimitive?.contentOrNull == "true") null
                else obj["text"]?.jsonPrimitive?.contentOrNull
            }
            ?.joinToString("")
            ?.takeIf { it.isNotBlank() }
            ?: throw GeminiException(
                "Gemini returned no answer" +
                    (candidate?.get("finishReason")?.jsonPrimitive?.contentOrNull?.let { " ($it)" } ?: "") +
                    ". Try again.",
            )
    }

    private fun describeError(code: Int, body: String): String {
        val apiMessage = runCatching {
            Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject
                ?.get("message")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        val hint = when (code) {
            400, 403 -> "Check your API key and model name in Settings."
            404 -> "Model not found. Check the model name in Settings."
            429 -> "Free-tier rate limit hit. Wait a minute and retry."
            in 500..599 -> "Gemini is overloaded right now. Try again shortly, or pick another model in Settings."
            else -> ""
        }
        return listOfNotNull("Gemini error $code.", hint.ifBlank { null }, apiMessage).joinToString(" ")
    }
}

/** Tiny helpers for writing Gemini response schemas. */
object Schema {
    fun obj(vararg props: Pair<String, JsonObject>, optional: Set<String> = emptySet()) = buildJsonObject {
        put("type", "OBJECT")
        putJsonObject("properties") { props.forEach { (k, v) -> put(k, v) } }
        putJsonArray("required") { props.map { it.first }.filter { it !in optional }.forEach { add(it) } }
    }

    fun arr(items: JsonObject) = buildJsonObject {
        put("type", "ARRAY")
        put("items", items)
    }

    fun str(description: String? = null, enum: List<String>? = null) = buildJsonObject {
        put("type", "STRING")
        description?.let { put("description", it) }
        enum?.let { values -> putJsonArray("enum") { values.forEach { add(it) } } }
    }

    fun num(description: String? = null) = buildJsonObject {
        put("type", "NUMBER")
        description?.let { put("description", it) }
    }

    fun int(description: String? = null) = buildJsonObject {
        put("type", "INTEGER")
        description?.let { put("description", it) }
    }
}
