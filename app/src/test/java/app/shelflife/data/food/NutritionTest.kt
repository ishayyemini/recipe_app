package app.shelflife.data.food

import app.shelflife.data.meals.FiveADayKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NutritionTest {
    private fun food(
        kcal: Double, protein: Double, kind: FiveADayKind = FiveADayKind.NONE,
        perPiece: Boolean = false, piece: Double? = null, pack: Double? = null,
    ) = CatalogFood("usda:1", "Food", FoodSource.USDA, kcal, protein, perPiece, piece, pack, kind, estimated = false)

    @Test
    fun weightsUseTheNumbersPer100g() {
        val tofu = food(144.0, 17.3)
        val n = calculateNutrition(tofu, 300.0, "g")!!
        assertEquals(432.0, n.calories, 1e-9)
        assertEquals(51.9, n.protein, 1e-9)
        assertEquals(432.0, calculateNutrition(tofu, 0.3, "kg")!!.calories, 1e-9)
    }

    @Test
    fun piecesAndPacksNeedAWeight() {
        val egg = food(143.0, 12.6, piece = 50.0)
        assertEquals(143.0, calculateNutrition(egg, 2.0, "pcs")!!.calories, 1e-9)
        assertEquals(171.6, calculateNutrition(egg, 2.0, "pcs", gramsPerUnit = 60.0)!!.calories, 1e-9)
        assertNull(calculateNutrition(egg, 1.0, "pack")) // no pack size known
        assertEquals(357.5, calculateNutrition(egg, 1.0, "pack", gramsPerUnit = 250.0)!!.calories, 1e-9)
    }

    @Test
    fun perPieceFoodsCountPieces() {
        val bread = food(78.0, 2.7, perPiece = true, piece = 32.0)
        assertEquals(156.0, calculateNutrition(bread, 2.0, "pcs")!!.calories, 1e-9)
        assertEquals(156.0, calculateNutrition(bread, 64.0, "g")!!.calories, 1e-9)
        assertNull(calculateNutrition(bread.copy(gramsPerPiece = null), 64.0, "g"))
    }

    @Test
    fun fiveADayComesFromTheFood() {
        val spinach = food(23.0, 2.9, FiveADayKind.FRUIT_VEG)
        assertEquals(2.5, calculateNutrition(spinach, 200.0, "g")!!.fiveADay, 1e-9)
        val juice = food(45.0, 0.7, FiveADayKind.JUICE)
        assertEquals(1.0, calculateNutrition(juice, 150.0, "ml")!!.fiveADay, 1e-9)
        assertEquals(0.0, calculateNutrition(food(144.0, 17.3), 300.0, "g")!!.fiveADay, 1e-9)
    }
}
