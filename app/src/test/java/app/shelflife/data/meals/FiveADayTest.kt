package app.shelflife.data.meals

import org.junit.Assert.assertEquals
import org.junit.Test

class FiveADayTest {
    @Test
    fun countsWeightsByTheNhsPortionSizes() {
        assertEquals(1.0, FiveADay.portions(FiveADayKind.FRUIT_VEG, 80.0, "g", estimate = 9.0), 1e-9)
        assertEquals(2.5, FiveADay.portions(FiveADayKind.FRUIT_VEG, 0.2, "kg", estimate = 0.0), 1e-9)
        assertEquals(1.0, FiveADay.portions(FiveADayKind.DRIED, 30.0, "g", estimate = 0.0), 1e-9)
        assertEquals(1.0, FiveADay.portions(FiveADayKind.JUICE, 150.0, "ml", estimate = 0.0), 1e-9)
        // Pieces and mixed dishes use the estimate; potatoes and non-veg never count.
        assertEquals(1.0, FiveADay.portions(FiveADayKind.FRUIT_VEG, 1.0, "pcs", estimate = 1.0), 1e-9)
        assertEquals(0.5, FiveADay.portions(FiveADayKind.MIXED, 400.0, "g", estimate = 0.5), 1e-9)
        assertEquals(0.0, FiveADay.portions(FiveADayKind.NONE, 300.0, "g", estimate = 3.0), 1e-9)
    }

    @Test
    fun juiceAndPulsesCountOnceADay() {
        val day = listOf(
            FiveADayPart(FiveADayKind.FRUIT_VEG, 2.0),
            FiveADayPart(FiveADayKind.JUICE, 2.0),
            FiveADayPart(FiveADayKind.PULSES, 1.0),
            FiveADayPart(FiveADayKind.PULSES, 2.0),
            FiveADayPart(FiveADayKind.DRIED, 1.0),
        )
        assertEquals(5.0, FiveADay.dayTotal(day), 1e-9)
    }

    @Test
    fun formatsToHalves() {
        assertEquals("4.5", formatPortions(4.4))
        assertEquals("5", formatPortions(4.9))
    }
}
