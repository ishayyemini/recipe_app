package app.shelflife.data.meals

import androidx.room.withTransaction
import app.shelflife.data.db.AppDatabase
import app.shelflife.data.db.MealLogEntry

/** Take [amount] (in the item's own unit) out of inventory item [itemId], then its other batches if needed. */
data class Deduction(val itemId: Long, val amount: Double)

class MealRepository(private val db: AppDatabase) {
    private val inventory = db.inventoryDao()
    private val meals = db.mealDao()

    /** Logs [entry] and takes what was eaten out of the inventory, all or nothing. */
    suspend fun logMeal(entry: MealLogEntry, deductions: List<Deduction>) = db.withTransaction {
        meals.insertLog(entry)
        deductions.filter { it.amount > 0 }.forEach { d ->
            // Re-read each time: several ingredients can come from the same batches.
            Batches.take(d.itemId, d.amount, inventory.getAll()).forEach { (batch, left) ->
                if (left <= 0) inventory.delete(batch) else inventory.upsert(batch.copy(quantity = left))
            }
        }
    }
}
