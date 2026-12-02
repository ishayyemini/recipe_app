package app.shelflife.data.food

import android.content.Context
import android.util.Log
import app.shelflife.data.meals.FiveADayKind
import app.shelflife.data.meals.InventoryMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A household measure from USDA, e.g. "1 large" = 50 g. */
data class Portion(val label: String, val grams: Double)

/** One USDA food. Nutrients are per 100 g. */
data class UsdaFood(
    val id: Long,
    /** "SR" (SR Legacy: generic ingredients) or "FNDDS" (foods as eaten, incl. dishes). */
    val dataSet: String,
    val fiveADayKind: FiveADayKind,
    val kcal: Double,
    val protein: Double,
    val fat: Double,
    val carbs: Double,
    val description: String,
    val portions: List<Portion>,
) {
    /** Words of the description, for searching ("Tofu, raw, firm" -> {tofu, raw, firm}). */
    val words: Set<String> by lazy { InventoryMatcher.words(description) }
    /** The first part names the food itself: "Peppers" in "Peppers, sweet, red, raw". */
    val headWords: Set<String> by lazy { InventoryMatcher.words(description.substringBefore(',')) }

    /** Weight of one piece, preferring a "medium" one (USDA lists e.g. small/medium/large). */
    val gramsPerPiece: Double?
        get() {
            val single = portions.filter {
                it.label.startsWith("1 ") && listOf("cup", "tbsp", "tablespoon", "teaspoon", "oz").none { u -> u in it.label }
            }
            return (single.firstOrNull { "medium" in it.label } ?: single.firstOrNull { "large" in it.label } ?: single.firstOrNull())?.grams
        }
}

/**
 * USDA FoodData Central SR Legacy + FNDDS (public domain), trimmed by tools/build_usda_foods.py and
 * shipped as an asset. Loaded into memory on first use (~12,000 foods).
 */
class UsdaFoods(private val context: Context) {
    private val mutex = Mutex()
    private var foods: List<UsdaFood>? = null
    private var byId: Map<Long, UsdaFood> = emptyMap()
    private var index = WordIndex(emptyList())

    /** All foods; empty if the data can't be read, so nutrition falls back to estimates instead of crashing. */
    suspend fun all(): List<UsdaFood> = foods ?: mutex.withLock {
        foods ?: withContext(Dispatchers.IO) {
            try {
                load()
            } catch (e: Exception) {
                Log.e("Nutrition", "Couldn't read the USDA data", e)
                emptyList()
            }
        }.also { list ->
            byId = list.associateBy { it.id }
            index = WordIndex(list)
            foods = list
        }
    }

    suspend fun get(id: Long): UsdaFood? {
        all()
        return byId[id]
    }

    suspend fun search(name: String, limit: Int = 8): List<UsdaFood> {
        all()
        return rank(name, index.candidates(name), limit)
    }

    private fun load(): List<UsdaFood> =
        context.assets.open(ASSET).bufferedReader().useLines(::parse)

    companion object {
        /** Plain text, not .gz: the Android build un-gzips and renames ".gz" assets behind your back. */
        const val ASSET = "usda_foods.tsv"

        private val kinds = mapOf(
            "F" to FiveADayKind.FRUIT_VEG, "D" to FiveADayKind.DRIED, "J" to FiveADayKind.JUICE,
            "P" to FiveADayKind.PULSES, "N" to FiveADayKind.NONE,
        )

        /** Parses the lines of usda_foods.tsv (see tools/build_usda_foods.py for the format). */
        fun parse(lines: Sequence<String>): List<UsdaFood> = lines.mapNotNull { line ->
            val f = line.split('\t')
            if (f.size < 9) return@mapNotNull null
            UsdaFood(
                id = f[0].toLongOrNull() ?: return@mapNotNull null,
                dataSet = f[1],
                fiveADayKind = kinds[f[2]] ?: FiveADayKind.NONE,
                kcal = f[3].toDoubleOrNull() ?: 0.0,
                protein = f[4].toDoubleOrNull() ?: 0.0,
                fat = f[5].toDoubleOrNull() ?: 0.0,
                carbs = f[6].toDoubleOrNull() ?: 0.0,
                description = f[7],
                portions = f[8].split('|').filter { it.isNotEmpty() }.mapNotNull { p ->
                    val label = p.substringBeforeLast('=')
                    p.substringAfterLast('=').toDoubleOrNull()?.let { Portion(label, it) }
                },
            )
        }.toList()

        /**
         * Foods whose names share words with [name], best first: more shared words, the food's own
         * name (before the first comma) matching, then raw/plain forms and shorter descriptions.
         */
        fun rank(name: String, foods: List<UsdaFood>, limit: Int): List<UsdaFood> {
            val want = InventoryMatcher.words(name)
            if (want.isEmpty()) return emptyList()
            return foods.mapNotNull { food ->
                val shared = want.count { it in food.words }
                if (shared == 0) return@mapNotNull null
                val head = want.count { it in food.headWords }
                val raw = if ("raw" in food.words) 1 else 0
                food to (shared * 100 + head * 40 + raw * 5 - food.words.size)
            }
                .sortedByDescending { it.second }
                .take(limit)
                .map { it.first }
        }
    }
}

/** Which foods contain each word, so a search only scores foods sharing a word with the query. */
class WordIndex(foods: List<UsdaFood>) {
    private val byWord: Map<String, List<UsdaFood>> = buildMap<String, MutableList<UsdaFood>> {
        foods.forEach { food -> food.words.forEach { getOrPut(it) { mutableListOf() }.add(food) } }
    }

    fun candidates(query: String): List<UsdaFood> =
        InventoryMatcher.words(query).flatMap { byWord[it].orEmpty() }.distinct()
}
