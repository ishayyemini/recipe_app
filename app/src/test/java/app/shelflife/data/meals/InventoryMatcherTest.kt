package app.shelflife.data.meals

import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.StorageLocation
import app.shelflife.data.db.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InventoryMatcherTest {
    private var nextId = 1L
    private fun item(name: String, quantity: Double = 1.0, unit: String = "pcs", bestBy: LocalDate? = null) =
        InventoryItem(id = nextId++, name = name, quantity = quantity, unit = unit, location = StorageLocation.FRIDGE, bestBy = bestBy)

    @Test
    fun convertsWithinWeightAndVolumeOnly() {
        assertEquals(0.05, Units.convert(50.0, "g", "kg")!!, 1e-9)
        assertEquals(1500.0, Units.convert(1.5, "l", "ml")!!, 1e-9)
        assertEquals(2.0, Units.convert(2.0, "pack", "pack")!!, 1e-9)
        assertNull(Units.convert(50.0, "g", "ml"))
        assertNull(Units.convert(50.0, "g", "pack"))
    }

    @Test
    fun wordsDropNumbersDescriptorsAndPlurals() {
        assertEquals(setOf("rolled", "oat"), InventoryMatcher.words("Rolled oats 1kg"))
        assertEquals(setOf("mango"), InventoryMatcher.words("Frozen mango chunks"))
        assertEquals(setOf("strawberry"), InventoryMatcher.words("Strawberries"))
        assertEquals(InventoryMatcher.words("peach"), InventoryMatcher.words("Peaches"))
        assertEquals(InventoryMatcher.words("cookie"), InventoryMatcher.words("cookies"))
    }

    @Test
    fun matchesWhenTheShorterNameIsContained() {
        val oats = item("Rolled oats 1kg", 1.0, "kg")
        val yogurt = item("Greek yogurt 0%")
        val salad = item("Greek salad")
        val items = listOf(oats, yogurt, salad)

        assertEquals(listOf(oats), InventoryMatcher.candidates("Oats", "g", items))
        assertEquals(listOf(yogurt), InventoryMatcher.candidates("Greek yogurt", "pcs", items))
        assertTrue(InventoryMatcher.candidates("Banana", "pcs", items).isEmpty())
    }

    @Test
    fun prefersConvertibleUnitsThenOldest() {
        val today = LocalDate.of(2026, 12, 2)
        val pack = item("Milk", 1.0, "pack", today)
        val newer = item("Milk 3%", 1.0, "l", today.plusDays(5))
        val older = item("Milk 1%", 1.0, "l", today.plusDays(1))

        assertEquals(listOf(older, newer, pack), InventoryMatcher.candidates("Milk", "ml", listOf(pack, newer, older)))
    }

    @Test
    fun amountToTakeConvertsWithoutCapping() {
        val oats = item("Oats", 0.03, "kg")
        // More than this batch holds: the rest comes from other batches when the meal is logged.
        assertEquals(0.05, InventoryMatcher.amountToTake(50.0, "g", oats)!!, 1e-9)
        assertNull(InventoryMatcher.amountToTake(1.0, "pcs", oats))
    }
}
