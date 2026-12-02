package app.shelflife.data.food

import app.shelflife.data.meals.FiveADayKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Searches Open Food Facts (open database of packaged products, incl. many Israeli ones; ODbL) for
 * products by name, in English or Hebrew. Only products that list calories and protein are returned.
 */
class OpenFoodFacts(private val http: OkHttpClient) {
    /** Products for [query]; throws IOException when offline. */
    suspend fun search(query: String): List<CatalogFood> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val url = "https://search.openfoodfacts.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query.trim())
            .addQueryParameter("page_size", "25")
            .addQueryParameter("fields", "code,product_name,product_name_en,product_name_he,brands,nutriments,product_quantity,product_quantity_unit")
            .build()
        val text = http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Open Food Facts: HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val hits = runCatching { Json.parseToJsonElement(text).jsonObject["hits"]?.jsonArray }.getOrNull() ?: JsonArray(emptyList())
        hits.mapNotNull { (it as? JsonObject)?.let(::toFood) }
    }

    private fun toFood(hit: JsonObject): CatalogFood? {
        fun str(key: String) = hit[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val code = str("code") ?: return null
        val n = hit["nutriments"] as? JsonObject ?: return null
        val kcal = n["energy-kcal_100g"]?.jsonPrimitive?.doubleOrNull ?: return null
        val protein = n["proteins_100g"]?.jsonPrimitive?.doubleOrNull ?: return null
        val name = str("product_name") ?: str("product_name_en") ?: str("product_name_he") ?: return null
        val brand = (hit["brands"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull
            ?.substringAfter("xx:")?.takeIf { it.isNotBlank() && !name.contains(it, ignoreCase = true) }
        val unit = str("product_quantity_unit")?.lowercase()
        val packGrams = hit["product_quantity"]?.jsonPrimitive?.doubleOrNull?.takeIf { unit == null || unit == "g" || unit == "ml" }
        return CatalogFood(
            ref = "off:$code",
            name = listOfNotNull(name, brand).joinToString(" · "),
            source = FoodSource.OPEN_FOOD_FACTS,
            kcal = kcal,
            protein = protein,
            perPiece = false,
            gramsPerPiece = null,
            gramsPerPack = packGrams,
            fiveADayKind = FiveADayKind.NONE,
            estimated = false,
            brand = brand,
        )
    }
}
