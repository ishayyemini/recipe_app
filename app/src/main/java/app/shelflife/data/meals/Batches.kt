package app.shelflife.data.meals

import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.Units

/**
 * Several inventory rows with the same name are batches of one food bought at different times
 * (1 bell pepper from last week, 2 from today), each with its own best-by date.
 */
object Batches {
    fun sameFood(a: InventoryItem, b: InventoryItem) = a.name.trim().equals(b.name.trim(), ignoreCase = true)

    /** Oldest first: soonest best-by, undated last, then the one bought first. */
    val oldestFirst: Comparator<InventoryItem> =
        compareBy<InventoryItem> { it.bestBy == null }.thenBy { it.bestBy }.thenBy { it.addedOn }

    /**
     * Takes [amount] (in the unit of item [itemId]) from that item and, if it isn't enough, from the
     * other batches of the same food, oldest first. Returns each touched batch with its new quantity;
     * zero means it's used up.
     */
    fun take(itemId: Long, amount: Double, items: List<InventoryItem>): List<Pair<InventoryItem, Double>> {
        val start = items.firstOrNull { it.id == itemId } ?: return emptyList()
        val others = items
            .filter { it.id != start.id && sameFood(it, start) && Units.convert(1.0, start.unit, it.unit) != null }
            .sortedWith(oldestFirst)
        var remaining = amount
        val result = mutableListOf<Pair<InventoryItem, Double>>()
        for (batch in listOf(start) + others) {
            if (remaining <= 1e-9) break
            val available = Units.convert(batch.quantity, batch.unit, start.unit) ?: continue
            val taken = minOf(remaining, available)
            val left = batch.quantity - (Units.convert(taken, start.unit, batch.unit) ?: continue)
            // Ignore rounding crumbs so "0.0000001 kg left" counts as used up.
            result += batch to if (left <= batch.quantity * 0.001) 0.0 else left
            remaining -= taken
        }
        return result
    }
}
