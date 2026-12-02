package app.shelflife.data.meals

import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.Units
import app.shelflife.ui.common.formatQuantity
import kotlin.math.abs
import kotlin.math.roundToInt

/** Foods that come in containers (12 yogurts of 150 g): describing them, and keeping plans to whole containers. */
object Packs {
    /** "12 × 150 g", or null when [item] isn't packaged that way. */
    fun describe(item: InventoryItem): String? {
        val size = item.packSize?.takeIf { it > 0 } ?: return null
        val small = Units.smallUnit(item.unit)
        val sizeText = formatQuantity(Math.round((Units.convert(size, item.unit, small) ?: size) * 10) / 10.0)
        val count = item.quantity / size
        val countText = if (abs(count - count.roundToInt()) < 0.05) "${count.roundToInt()}" else "~${formatQuantity(Math.round(count * 10) / 10.0)}"
        return "$countText × $sizeText $small"
    }

    /**
     * [quantity] [unit] of [item] rounded to whole containers (at least one), as (amount, unit).
     * Weights and volumes keep their unit; pieces or packs ("0.3 pack") become one container each,
     * expressed in grams/ml so they read like the rest. Null when [item] has no pack size or the units don't compare.
     */
    fun roundToPacks(quantity: Double, unit: String, item: InventoryItem): Pair<Double, String>? {
        val size = item.packSize?.takeIf { it > 0 } ?: return null
        if (unit == "pcs" || unit == "pack") {
            val packs = quantity.roundToInt().coerceAtLeast(1)
            val small = Units.smallUnit(item.unit)
            return clean(Units.convert(packs * size, item.unit, small) ?: return null) to small
        }
        val inItemUnit = Units.convert(quantity, unit, item.unit) ?: return null
        val packs = (inItemUnit / size).roundToInt().coerceAtLeast(1)
        return clean(Units.convert(packs * size, item.unit, unit) ?: return null) to unit
    }

    /** 3 × 0.15 kg is 449.99999… g in floating point; amounts never need more than 3 decimals. */
    private fun clean(q: Double) = Math.round(q * 1000) / 1000.0

    /** The packaged inventory item a planned food most likely is: same name first, then the best name match. */
    fun packagedMatch(name: String, unit: String, items: List<InventoryItem>): InventoryItem? {
        val countable = unit == "pcs" || unit == "pack"
        val packaged = items.filter { it.packSize != null && (countable || Units.convert(1.0, unit, it.unit) != null) }
        return packaged.firstOrNull { it.name.trim().equals(name.trim(), ignoreCase = true) }
            ?: InventoryMatcher.candidates(name, unit, packaged).firstOrNull()
    }
}
