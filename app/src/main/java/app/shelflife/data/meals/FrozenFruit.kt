package app.shelflife.data.meals

import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.StorageLocation
import app.shelflife.data.db.Units

/** How much shake fruit is left in the freezer. */
data class FrozenFruitStock(
    /** Total weight of the items whose weight is known. */
    val grams: Double,
    /** Fruit items counted in packs/pieces with no weight in the name, so their weight is unknown. */
    val unknownWeightItems: Int,
) {
    /** Only "low" when we're sure: an unweighed bag might still be full. */
    fun isLow(thresholdGrams: Int) = unknownWeightItems == 0 && grams < thresholdGrams
}

object FrozenFruit {
    /** Fragments of fruit names; "berr" covers strawberries, blueberries, mixed berries and so on. */
    private val fruitWords = listOf(
        "fruit", "berr", "cherr", "mango", "pineapple", "banana", "peach", "apricot", "acai", "açaí",
        "grape", "kiwi", "melon", "papaya", "passion", "plum", "pomegranate", "pitaya", "lychee", "guava",
    )

    private val weightInName = Regex("""(\d+(?:[.,]\d+)?)\s*(kg|g|gr|gram)\b""", RegexOption.IGNORE_CASE)

    fun isFrozenFruit(item: InventoryItem): Boolean =
        item.location == StorageLocation.FREEZER && item.name.lowercase().let { n -> fruitWords.any { it in n } }

    /** Weight of [item] in grams: from its unit, or for packs/pieces from a weight in its name ("Mango 800g"). */
    fun grams(item: InventoryItem): Double? {
        Units.convert(item.quantity, item.unit, "g")?.let { return it }
        if (item.unit != "pcs" && item.unit != "pack") return null
        val match = weightInName.find(item.name) ?: return null
        val perUnit = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        return Units.convert(perUnit * item.quantity, if (match.groupValues[2].lowercase() == "kg") "kg" else "g", "g")
    }

    fun stock(items: List<InventoryItem>): FrozenFruitStock {
        val fruit = items.filter(::isFrozenFruit)
        val weights = fruit.map(::grams)
        return FrozenFruitStock(grams = weights.sumOf { it ?: 0.0 }, unknownWeightItems = weights.count { it == null })
    }
}
