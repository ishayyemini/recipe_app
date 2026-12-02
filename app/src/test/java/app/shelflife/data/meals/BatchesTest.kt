package app.shelflife.data.meals

import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.StorageLocation
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class BatchesTest {
    private val today = LocalDate.of(2026, 12, 2)

    private fun batch(id: Long, name: String, quantity: Double, unit: String, bestBy: LocalDate?) =
        InventoryItem(id = id, name = name, quantity = quantity, unit = unit, location = StorageLocation.FRIDGE, bestBy = bestBy)

    @Test
    fun takesFromTheChosenBatchThenTheOldestOthers() {
        val lastWeek = batch(1, "Bell pepper", 1.0, "pcs", today.plusDays(1))
        val fresh = batch(2, "bell pepper ", 2.0, "pcs", today.plusDays(8))
        val other = batch(3, "Cucumber", 4.0, "pcs", today)

        val result = Batches.take(1, 2.0, listOf(fresh, other, lastWeek))
        assertEquals(listOf(lastWeek to 0.0, fresh to 1.0), result)
    }

    @Test
    fun convertsUnitsBetweenBatchesAndSkipsIncompatibleOnes() {
        val kg = batch(1, "Oats", 0.03, "kg", today)
        val pack = batch(2, "Oats", 1.0, "pack", today)
        val grams = batch(3, "Oats", 500.0, "g", today.plusDays(30))

        val result = Batches.take(1, 0.05, listOf(kg, pack, grams))
        assertEquals(2, result.size)
        assertEquals(kg to 0.0, result[0])
        assertEquals(grams, result[1].first)
        assertEquals(480.0, result[1].second, 1e-9)
    }

    @Test
    fun stopsWhenTheFirstBatchIsEnough() {
        val a = batch(1, "Milk", 1.0, "l", today)
        val b = batch(2, "Milk", 1.0, "l", today.plusDays(3))
        assertEquals(listOf(a to 0.8), Batches.take(1, 0.2, listOf(a, b)).map { it.first to Math.round(it.second * 1000) / 1000.0 })
    }
}
