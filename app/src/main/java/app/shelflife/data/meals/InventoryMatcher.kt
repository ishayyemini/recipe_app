package app.shelflife.data.meals

import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.Units

/**
 * Finds the inventory item an ingredient most likely comes from, so eating a meal can take it
 * out of the inventory. Matching is by name words; the user reviews every match before it's applied.
 */
object InventoryMatcher {
    /** Words that describe a food's state rather than what it is, so "Frozen mango" matches "Mango chunks". */
    private val descriptors = setOf(
        "frozen", "fresh", "chunk", "piece", "slice", "sliced", "diced", "chopped", "organic",
        "raw", "pack", "natural", "whole", "large", "small", "mixed",
    )

    /** Compiled once: this runs for every one of ~12,000 foods when searching. */
    private val nonWord = Regex("[^\\p{L}\\p{N}]+")

    /** Lowercase words without numbers or descriptors, singularised: "Rolled oats 1kg" -> {rolled, oat}. */
    fun words(name: String): Set<String> =
        name.lowercase()
            .split(nonWord)
            .filter { it.isNotEmpty() && it.none(Char::isDigit) }
            .map(::singular)
            .filter { it !in descriptors }
            .toSet()

    private fun singular(word: String): String = when {
        word.endsWith("ies") && word.length > 4 -> word.dropLast(3) + "y"
        word.endsWith("ie") && word.length > 3 -> word.dropLast(2) + "y" // cookie -> cooky, like cookies
        listOf("oes", "ches", "shes", "xes", "sses").any(word::endsWith) && word.length > 4 -> word.dropLast(2)
        word.endsWith("s") && !word.endsWith("ss") && word.length > 3 -> word.dropLast(1)
        else -> word
    }

    /**
     * Items that plausibly hold [ingredient]: all the words of the shorter name appear in the longer one.
     * Best first: more shared words, then units that convert, then soonest best-by (use the oldest first).
     */
    fun candidates(ingredient: String, unit: String, items: List<InventoryItem>): List<InventoryItem> {
        val want = words(ingredient)
        if (want.isEmpty()) return emptyList()
        return items
            .mapNotNull { item ->
                val have = words(item.name)
                val shared = want.intersect(have).size
                if (shared == 0 || shared < minOf(want.size, have.size)) null else item to shared
            }
            .sortedWith(
                compareByDescending<Pair<InventoryItem, Int>> { it.second }
                    .thenBy { Units.convert(1.0, unit, it.first.unit) == null }
                    .thenBy { it.first.bestBy == null }
                    .thenBy { it.first.bestBy },
            )
            .map { it.first }
    }

    /**
     * How much to take for [quantity] [unit], in [item]'s unit, or null when the units don't compare
     * (e.g. g vs pack). May exceed what [item] holds; the rest comes from its other batches.
     */
    fun amountToTake(quantity: Double, unit: String, item: InventoryItem): Double? =
        Units.convert(quantity, unit, item.unit)
}
