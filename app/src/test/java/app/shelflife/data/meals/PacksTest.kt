package app.shelflife.data.meals

import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.StorageLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PacksTest {
    private val yogurt = InventoryItem(
        id = 1, name = "Greek yogurt", quantity = 1.8, unit = "kg",
        location = StorageLocation.FRIDGE, bestBy = null, packSize = 0.15,
    )

    @Test
    fun describesContainers() {
        assertEquals("12 × 150 g", Packs.describe(yogurt))
        assertEquals("~11.5 × 150 g", Packs.describe(yogurt.copy(quantity = 1.725)))
        assertNull(Packs.describe(yogurt.copy(packSize = null)))
    }

    @Test
    fun roundsToWholeContainers() {
        assertEquals(450.0 to "g", Packs.roundToPacks(400.0, "g", yogurt))
        assertEquals(300.0 to "g", Packs.roundToPacks(250.0, "g", yogurt))
        assertEquals(150.0 to "g", Packs.roundToPacks(30.0, "g", yogurt)) // at least one
    }

    @Test
    fun turnsPacksIntoWholeContainersByWeight() {
        assertEquals(150.0 to "g", Packs.roundToPacks(0.3, "pack", yogurt))
        assertEquals(300.0 to "g", Packs.roundToPacks(2.0, "pack", yogurt))
        assertEquals(300.0 to "g", Packs.roundToPacks(2.0, "pcs", yogurt))
        assertNull(Packs.roundToPacks(2.0, "pack", yogurt.copy(packSize = null)))
    }

    @Test
    fun findsThePackagedItemByName() {
        val loose = yogurt.copy(id = 2, name = "Yogurt", packSize = null)
        assertEquals(yogurt, Packs.packagedMatch("greek yogurt", "g", listOf(loose, yogurt)))
        assertEquals(yogurt, Packs.packagedMatch("Yogurt", "g", listOf(loose, yogurt)))
        assertEquals(yogurt, Packs.packagedMatch("Greek yogurt", "pack", listOf(loose, yogurt)))
    }
}
