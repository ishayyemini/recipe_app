package app.shelflife.data.meals

import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.StorageLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrozenFruitTest {
    private fun item(name: String, quantity: Double, unit: String, location: StorageLocation = StorageLocation.FREEZER) =
        InventoryItem(name = name, quantity = quantity, unit = unit, location = location, bestBy = null)

    @Test
    fun onlyFruitInTheFreezerCounts() {
        assertTrue(FrozenFruit.isFrozenFruit(item("Mixed berries", 1.0, "kg")))
        assertTrue(FrozenFruit.isFrozenFruit(item("Mango chunks", 1.0, "kg")))
        assertFalse(FrozenFruit.isFrozenFruit(item("Mixed berries", 1.0, "kg", StorageLocation.FRIDGE)))
        assertFalse(FrozenFruit.isFrozenFruit(item("Frozen peas", 1.0, "kg")))
    }

    @Test
    fun gramsFromUnitOrFromWeightInName() {
        assertEquals(1200.0, FrozenFruit.grams(item("Strawberries", 1.2, "kg"))!!, 1e-9)
        assertEquals(1600.0, FrozenFruit.grams(item("Mango 800g", 2.0, "pack"))!!, 1e-9)
        assertEquals(500.0, FrozenFruit.grams(item("Blueberries 0,5 kg", 1.0, "pack"))!!, 1e-9)
        assertNull(FrozenFruit.grams(item("Cherries", 1.0, "pack")))
    }

    @Test
    fun lowOnlyWhenEveryBagIsWeighed() {
        val weighed = FrozenFruit.stock(listOf(item("Strawberries", 300.0, "g"), item("Frozen peas", 2.0, "kg")))
        assertEquals(300.0, weighed.grams, 1e-9)
        assertTrue(weighed.isLow(500))
        assertFalse(weighed.isLow(300))

        val withUnknown = FrozenFruit.stock(listOf(item("Strawberries", 300.0, "g"), item("Cherries", 1.0, "pack")))
        assertEquals(1, withUnknown.unknownWeightItems)
        assertFalse(withUnknown.isLow(500))
    }
}
