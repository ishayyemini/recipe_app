package app.shelflife.data.food

import app.shelflife.data.meals.FiveADayKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/** Runs against the real asset the app ships, so a bad rebuild of the data shows up here. */
class UsdaFoodsTest {
    companion object {
        private lateinit var foods: List<UsdaFood>

        @BeforeClass
        @JvmStatic
        fun load() {
            foods = File("src/main/assets/${UsdaFoods.ASSET}").bufferedReader().useLines(UsdaFoods::parse)
        }
    }

    private fun food(description: String, dataSet: String = "SR") =
        foods.first { it.description.startsWith(description) && it.dataSet == dataSet }
    private fun top(name: String) = UsdaFoods.rank(name, foods, 8).map { it.description }

    @Test
    fun loadsBothDataSets() {
        assertTrue(foods.count { it.dataSet == "SR" } > 6000)
        assertTrue(foods.count { it.dataSet == "FNDDS" } > 5000)
        val tofu = food("Tofu, raw, firm")
        assertEquals(144.0, tofu.kcal, 0.5)
        assertEquals(17.3, tofu.protein, 0.1)
        // A medium one by default (Gemini usually supplies the actual piece weight when matching).
        assertEquals(44.0, food("Egg, whole, raw, fresh").gramsPerPiece!!, 0.1)
    }

    @Test
    fun searchFindsTheObviousFood() {
        assertTrue(top("Tofu firm").any { it.startsWith("Tofu, raw, firm") })
        assertTrue(top("Greek yogurt").any { it.startsWith("Yogurt, Greek") })
        assertTrue(top("Spinach").any { it.startsWith("Spinach, raw") })
        assertTrue(top("Red lentils").any { it.startsWith("Lentils") })
        assertTrue(top("Hummus").any { it.startsWith("Hummus") })
    }

    @Test
    fun fiveADayFollowsTheFoodGroupAndNhsExceptions() {
        assertEquals(FiveADayKind.FRUIT_VEG, food("Spinach, raw").fiveADayKind)
        assertEquals(FiveADayKind.FRUIT_VEG, food("Sweet potato, raw").fiveADayKind)
        assertEquals(FiveADayKind.NONE, food("Potatoes, flesh and skin, raw").fiveADayKind)
        assertEquals(FiveADayKind.PULSES, food("Lentils, raw").fiveADayKind)
        assertEquals(FiveADayKind.NONE, food("Tofu, raw, firm").fiveADayKind)
        assertEquals(FiveADayKind.DRIED, food("Raisins").fiveADayKind)
        assertEquals(FiveADayKind.JUICE, food("Orange juice, raw").fiveADayKind)
        assertEquals(FiveADayKind.NONE, food("Egg, whole, raw").fiveADayKind)
        assertEquals(FiveADayKind.PULSES, food("Hummus, plain", "FNDDS").fiveADayKind)
        assertEquals(FiveADayKind.FRUIT_VEG, food("Strawberries, raw", "FNDDS").fiveADayKind)
        assertEquals(FiveADayKind.NONE, food("Potato, baked", "FNDDS").fiveADayKind)
    }

    @Test
    fun indexedSearchMatchesAFullScanAndIsFast() {
        val index = WordIndex(foods)
        listOf("Tofu firm", "Greek yogurt", "bell pepper", "chickpeas").forEach { q ->
            assertEquals(UsdaFoods.rank(q, foods, 8), UsdaFoods.rank(q, index.candidates(q), 8))
        }
        val start = System.nanoTime()
        repeat(100) { UsdaFoods.rank("Cottage cheese 5%", index.candidates("Cottage cheese 5%"), 8) }
        val perSearchMs = (System.nanoTime() - start) / 1e6 / 100
        assertTrue("search took $perSearchMs ms", perSearchMs < 20)
    }
}
