package app.shelflife.data.images

import app.shelflife.data.meals.InventoryMatcher

/** Matches food names to TheMealDB ingredients and sanity-checks Wikipedia results. */
object FoodImageMatcher {
    /** TheMealDB uses British names; receipts get translated to whichever comes out. */
    private val synonyms = listOf(
        "bell pepper" to "red pepper",
        "capsicum" to "red pepper",
        "eggplant" to "aubergine",
        "cilantro" to "coriander",
        "garbanzo" to "chickpea",
        "pita" to "pitta",
    )

    private val synonymPatterns = synonyms.map { (from, to) -> Regex("\\b$from(e?s)?\\b") to to }

    private val fillers = setOf("in", "with", "and", "of", "the", "a")

    /** Name words without numbers, descriptors ("frozen") or filler words, after applying [synonyms]. */
    fun words(name: String): Set<String> {
        var n = " ${name.lowercase()} "
        // Plurals too: "bell peppers".
        synonymPatterns.forEach { (pattern, to) -> n = n.replace(pattern, to) }
        return InventoryMatcher.words(n) - fillers
    }

    /**
     * The TheMealDB ingredient for [itemName]: an exact match, or else the most specific ingredient
     * whose words all appear in the name ("Baby spinach" -> "Spinach"). Null if none fits.
     */
    fun bestMealDbName(itemName: String, mealDbNames: List<String>): String? {
        val item = words(itemName)
        if (item.isEmpty()) return null
        return mealDbNames
            .mapNotNull { n -> words(n).takeIf { it.isNotEmpty() && item.containsAll(it) }?.let { n to it.size } }
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.length })
            .firstOrNull()?.first
    }

    /** Bracketed qualifiers that still mean "the food": "Bamba (snack)" yes, "Kiwi (bird)" no. */
    private val foodQualifiers = setOf(
        "food", "fruit", "snack", "vegetable", "plant", "dish", "cheese", "bread", "drink", "spice",
        "herb", "condiment", "dessert", "nut", "legume", "sauce", "cereal",
    )

    /** "kiwifruit" -> "kiwi", so the one-word fruit names match. */
    private fun titleWords(text: String) = words(text).map { if (it.length > 6) it.removeSuffix("fruit") else it }.toSet()

    /**
     * How well a Wikipedia article title fits [query]: 2 = same food, 1 = one name contains the
     * other ("Date palm" for "date"), 0 = not about this food ("Food powder", "Kiwi (bird)").
     */
    fun titleScore(query: String, title: String): Int {
        val qualifier = Regex("\\((.*?)\\)").find(title)?.groupValues?.get(1)?.lowercase()
        if (qualifier != null && InventoryMatcher.words(qualifier).none { it in foodQualifiers }) return 0
        val t = titleWords(title.replace(Regex("\\(.*?\\)"), " "))
        val q = titleWords(query)
        return when {
            t.isEmpty() || q.isEmpty() -> 0
            t == q -> 2
            q.containsAll(t) || t.containsAll(q) -> 1
            else -> 0
        }
    }
}
