package app.shelflife.data.gemini

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetCheckTest {
    @Test
    fun flagsDaysShortOnProteinFarOffOnCaloriesOrUnderFiveADay() {
        assertFalse(TargetCheck.isOff(DayTotal(1950.0, 145.0, 5.0), calorieTarget = 2000, proteinTarget = 150))
        assertTrue(TargetCheck.isOff(DayTotal(1950.0, 95.0, 5.0), calorieTarget = 2000, proteinTarget = 150))
        assertTrue(TargetCheck.isOff(DayTotal(1500.0, 160.0, 5.0), calorieTarget = 2000, proteinTarget = 150))
        // Over on protein is fine.
        assertFalse(TargetCheck.isOff(DayTotal(2000.0, 190.0, 6.0), calorieTarget = 2000, proteinTarget = 150))
        // 5 A Day always applies, with or without calorie/protein targets.
        assertTrue(TargetCheck.isOff(DayTotal(2000.0, 150.0, 3.0), calorieTarget = 2000, proteinTarget = 150))
        assertFalse(TargetCheck.isOff(DayTotal(500.0, 10.0, 5.0), calorieTarget = null, proteinTarget = null))
        assertTrue(TargetCheck.isOff(DayTotal(500.0, 10.0, 2.0), calorieTarget = null, proteinTarget = null))
    }

    @Test
    fun describesTheGap() {
        val gap = TargetGap(DayTotal(1800.0, 110.0, 3.5), calorieTarget = 2000, proteinTarget = 150)
        assertEquals(
            "Day total 1800 kcal, 110 g protein, 3.5 portions of fruit/veg " +
                "(needs +40 g protein, +200 kcal, +1.5 portions of fruit/veg)",
            gap.describe(),
        )
    }
}
