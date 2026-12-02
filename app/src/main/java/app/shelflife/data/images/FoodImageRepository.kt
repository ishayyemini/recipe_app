package app.shelflife.data.images

import android.content.Context
import android.util.Log
import app.shelflife.data.db.FoodImage
import app.shelflife.data.db.FoodImageDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** A photo the user can pick for a food. */
data class PhotoOption(val url: String, val source: String)

/** One Wikipedia search hit that has a photo, with how well its title fits the food. */
private data class WikiHit(val title: String, val photo: String, val score: Int)

/**
 * Finds a real photo for a food name: TheMealDB's ingredient pictures first (one consistent
 * style), then the main photo of a matching Wikipedia article. The user can also pick one from
 * [options]. Results are cached in the database.
 */
class FoodImageRepository(context: Context, private val dao: FoodImageDao) {
    /** Shared with Coil, so image downloads also send a User-Agent (Wikimedia requires one). */
    val http: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", "ShelfLife/0.1 (personal Android app)").build())
        }
        .build()

    private val listFile = File(context.filesDir, "mealdb_ingredients.json")
    private val memory = ConcurrentHashMap<String, FoodImage>()
    private val mutex = Mutex()
    private var mealDbNames: List<String>? = null

    private val _revision = MutableStateFlow(0)
    /** Bumped when the user picks a photo, so thumbnails already on screen reload. */
    val revision: StateFlow<Int> = _revision

    /** Cache key: the name's words, so "Bell peppers" and "bell pepper" share a photo. */
    fun keyFor(name: String) = FoodImageMatcher.words(name).sorted().joinToString(" ")

    /** Photo URL for [name], or null if there isn't a good one (or we're offline). */
    suspend fun urlFor(name: String): String? {
        val key = keyFor(name)
        if (key.isEmpty()) return null
        memory[key]?.let { return it.url }
        // One lookup at a time, so a long inventory doesn't fire dozens of requests at once.
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                memory[key]?.let { return@withContext it.url }
                val today = LocalDate.now()
                val cached = dao.get(key)
                // Misses are retried after a month (the sources grow), or when the matching code has improved.
                // The user's own choice, even "no photo", always stands.
                val missStillValid = cached?.source == MISS && cached.checkedOn.isAfter(today.minusDays(30))
                if (cached != null && (cached.url != null || missStillValid || cached.source == CHOSEN)) {
                    memory[key] = cached
                    return@withContext cached.url
                }
                val found = try {
                    lookUp(name)
                } catch (e: IOException) {
                    Log.w(TAG, "Lookup failed for $name", e)
                    return@withContext null // offline: try again next time
                }
                val image = FoodImage(key, found?.url, found?.source ?: MISS, today)
                dao.upsert(image)
                memory[key] = image
                image.url
            }
        }
    }

    /**
     * Photos to choose from for [name]: TheMealDB's closest ingredients, the Wikipedia search
     * results, and more photos from Wikimedia Commons. Throws IOException when all sources fail.
     */
    suspend fun options(name: String): List<PhotoOption> = withContext(Dispatchers.IO) {
        val query = searchQuery(name)
        var failure: IOException? = null
        fun <T> attempt(block: () -> List<T>): List<T> =
            try { block() } catch (e: IOException) { failure = e; emptyList() }

        val words = FoodImageMatcher.words(name)
        val mealDb = attempt {
            mealDbNames()
                .map { it to FoodImageMatcher.words(it).intersect(words).size }
                .filter { it.second > 0 }
                .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.length })
                .take(6)
                .map { PhotoOption(mealDbUrl(it.first), "TheMealDB") }
        }
        val wiki = attempt { if (query.isEmpty()) emptyList() else wikipediaHits(query) }
        // Commons searches file names, so search for the matching article's title ("Kiwifruit", not "kiwi").
        val commonsQuery = wiki.filter { it.score > 0 }.maxByOrNull { it.score }?.title ?: query
        val commons = attempt { if (commonsQuery.isEmpty()) emptyList() else commons(commonsQuery) }

        val all = (mealDb + wiki.map { PhotoOption(it.photo, "Wikipedia") } + commons).distinctBy { it.url }
        if (all.isEmpty()) failure?.let { throw it }
        all
    }

    /** Saves the user's pick for [name]; null [url] means "no photo, just the letter". */
    suspend fun choose(name: String, url: String?) = withContext(Dispatchers.IO) {
        val image = FoodImage(keyFor(name), url, CHOSEN, LocalDate.now())
        dao.upsert(image)
        memory[image.key] = image
        _revision.value++
    }

    /** Forgets the user's pick (or the cached result) so the photo is looked up automatically again. */
    suspend fun reset(name: String) = withContext(Dispatchers.IO) {
        val key = keyFor(name)
        dao.delete(key)
        memory.remove(key)
        _revision.value++
    }

    private fun lookUp(name: String): PhotoOption? {
        FoodImageMatcher.bestMealDbName(name, mealDbNames())?.let { return PhotoOption(mealDbUrl(it), "TheMealDB") }
        val query = searchQuery(name)
        if (query.isEmpty()) return null
        // The top hit isn't always the food ("Diospyros virginiana" for persimmon, a photo-less "Kiwi"),
        // so take the best-fitting title among the top results; maxBy keeps the higher-ranked of equals.
        return wikipediaHits(query).filter { it.score > 0 }.maxByOrNull { it.score }?.let { PhotoOption(it.photo, "Wikipedia") }
    }

    private fun mealDbUrl(ingredient: String): String {
        val file = URLEncoder.encode(ingredient.replace(' ', '_'), "UTF-8")
        return "https://www.themealdb.com/images/ingredients/$file-small.png"
    }

    private fun mealDbNames(): List<String> {
        mealDbNames?.let { return it }
        val fresh = listFile.exists() && System.currentTimeMillis() - listFile.lastModified() < TimeUnit.DAYS.toMillis(30)
        val text = if (fresh) {
            listFile.readText()
        } else {
            try {
                get("https://www.themealdb.com/api/json/v1/1/list.php?i=list")
                    .also { listFile.writeText(it) }
            } catch (e: IOException) {
                if (listFile.exists()) listFile.readText() else throw e // a stale list beats none
            }
        }
        val names = runCatching {
            Json.parseToJsonElement(text).jsonObject["meals"]!!.jsonArray
                .mapNotNull { it.jsonObject["strIngredient"]?.jsonPrimitive?.contentOrNull?.trim() }
                .filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())
        mealDbNames = names
        return names
    }

    /** "Cottage cheese 5% 250g" -> "cottage cheese g": letters only, for searching. */
    private fun searchQuery(name: String) =
        name.lowercase().replace(Regex("[^\\p{L} ]+"), " ").replace(Regex("\\s+"), " ").trim()

    /** Top Wikipedia articles for [query] that have a photo, in search order. Network errors propagate. */
    private fun wikipediaHits(query: String): List<WikiHit> {
        val url = "https://en.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("generator", "search")
            .addQueryParameter("gsrsearch", "$query food")
            .addQueryParameter("gsrlimit", "5")
            .addQueryParameter("prop", "pageimages")
            .addQueryParameter("piprop", "thumbnail")
            .addQueryParameter("pithumbsize", "200")
            .addQueryParameter("format", "json")
            .addQueryParameter("formatversion", "2")
            .build()
        return searchPages(get(url.toString())).mapNotNull { page ->
            val title = page["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val photo = page["thumbnail"]?.jsonObject?.get("source")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            WikiHit(title, photo, FoodImageMatcher.titleScore(query, title))
        }
    }

    /** Photos (not drawings or documents) on Wikimedia Commons whose file name matches [query]. */
    private fun commons(query: String): List<PhotoOption> {
        val url = "https://commons.wikimedia.org/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("generator", "search")
            .addQueryParameter("gsrsearch", query)
            .addQueryParameter("gsrnamespace", "6") // File: pages
            .addQueryParameter("gsrlimit", "15")
            .addQueryParameter("prop", "imageinfo")
            .addQueryParameter("iiprop", "url|mime")
            .addQueryParameter("iiurlwidth", "200")
            .addQueryParameter("format", "json")
            .addQueryParameter("formatversion", "2")
            .build()
        return searchPages(get(url.toString())).mapNotNull { page ->
            val info = page["imageinfo"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@mapNotNull null
            val mime = info["mime"]?.jsonPrimitive?.contentOrNull
            if (mime != "image/jpeg" && mime != "image/png") return@mapNotNull null
            info["thumburl"]?.jsonPrimitive?.contentOrNull?.let { PhotoOption(it, "Commons") }
        }
    }

    /** The pages of a MediaWiki search answer, in search order (the API returns them unordered). */
    private fun searchPages(json: String): List<JsonObject> =
        runCatching {
            Json.parseToJsonElement(json).jsonObject["query"]?.jsonObject?.get("pages")?.jsonArray?.map { it.jsonObject }
        }.getOrNull().orEmpty()
            .sortedBy { it["index"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: Int.MAX_VALUE }

    private fun get(url: String): String =
        http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} for $url")
            resp.body?.string().orEmpty()
        }

    private companion object {
        const val TAG = "FoodImages"

        /** Recorded as the source of a miss. Bump the version when matching improves so old misses get another try. */
        const val MISS = "none-v2"

        /** Recorded as the source of a photo (or "no photo") the user picked. */
        const val CHOSEN = "Chosen"
    }
}
