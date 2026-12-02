package app.shelflife.data.plan

import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.StorageLocation
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class SnapToPacksTest {
    private val yogurt = InventoryItem(
        id = 1, name = "Greek yogurt", quantity = 1.8, unit = "kg",
        location = StorageLocation.FRIDGE, bestBy = null, packSize = 0.15,
    )

    private fun dayWithSnack(quantity: Double, unit: String) = DayPlan(
        LocalDate.of(2026, 12, 3),
        PlannedDinner("Soup", DinnerType.NO_COOK),
        listOf(PlannedSnack("Greek yogurt", quantity, unit, calories = 30.0 * quantity, protein = 3.0 * quantity, source = Source.INVENTORY)),
    )

    @Test
    fun packsBecomeWholeContainersWithMacrosScaled() {
        val snack = snapToPacks(listOf(dayWithSnack(0.3, "pack")), listOf(yogurt)).single().snacks.single()
        assertEquals(150.0, snack.quantity, 1e-9)
        assertEquals("g", snack.unit)
        // 0.3 pack had 9 kcal; a whole pack has 30.
        assertEquals(30.0, snack.calories, 1e-9)
    }

    @Test
    fun gramsRoundToContainers() {
        val snack = snapToPacks(listOf(dayWithSnack(400.0, "g")), listOf(yogurt)).single().snacks.single()
        assertEquals(450.0, snack.quantity, 1e-9)
        assertEquals(30.0 * 450, snack.calories, 1e-6)
    }

    @Test
    fun leavesSnacksTheUserSetAlone() {
        val mine = dayWithSnack(400.0, "g").let { it.withSnack(0, 200.0) }
        val snack = snapToPacks(listOf(mine), listOf(yogurt)).single().snacks.single()
        assertEquals(200.0, snack.quantity, 1e-9)
    }

    @Test
    fun editingASnackScalesItAndMarksItAsTheUsers() {
        val day = dayWithSnack(300.0, "g").withSnack(0, 150.0)
        val snack = day.snacks.single()
        assertEquals(150.0, snack.quantity, 1e-9)
        assertEquals(30.0 * 150, snack.calories, 1e-6)
        assertEquals(true, snack.edited)
        assertEquals(0, dayWithSnack(300.0, "g").withSnack(0, null).snacks.size)
    }
}
