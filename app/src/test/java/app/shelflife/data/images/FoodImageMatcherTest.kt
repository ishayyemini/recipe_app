package app.shelflife.data.images

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoodImageMatcherTest {
    private val mealDb = listOf(
        "Pepper", "Red Pepper", "Spinach", "Greek Yogurt", "Yogurt", "Cottage Cheese", "Cheese",
        "Tuna", "Water", "Aubergine", "Frozen Mixed Berries", "Rolled Oats",
    )

    @Test
    fun picksTheMostSpecificIngredientContainedInTheName() {
        assertEquals("Greek Yogurt", FoodImageMatcher.bestMealDbName("Greek yogurt 0%", mealDb))
        assertEquals("Spinach", FoodImageMatcher.bestMealDbName("Baby spinach", mealDb))
        assertEquals("Cottage Cheese", FoodImageMatcher.bestMealDbName("Cottage cheese 5% 250g", mealDb))
        assertEquals("Cheese", FoodImageMatcher.bestMealDbName("White cheese 5%", mealDb))
        assertEquals("Frozen Mixed Berries", FoodImageMatcher.bestMealDbName("Mixed berries", mealDb))
        assertEquals("Tuna", FoodImageMatcher.bestMealDbName("Tuna in water", mealDb))
        assertNull(FoodImageMatcher.bestMealDbName("Bamba", mealDb))
    }

    @Test
    fun appliesAmericanToBritishSynonyms() {
        assertEquals("Red Pepper", FoodImageMatcher.bestMealDbName("Bell peppers", mealDb))
        assertEquals("Aubergine", FoodImageMatcher.bestMealDbName("Eggplant", mealDb))
    }

    @Test
    fun wikipediaTitleMustBeAboutTheFood() {
        assertEquals(2, FoodImageMatcher.titleScore("grapes", "Grape"))
        assertEquals(2, FoodImageMatcher.titleScore("bamba", "Bamba (snack)"))
        assertEquals(2, FoodImageMatcher.titleScore("pita", "Pita"))
        assertEquals(2, FoodImageMatcher.titleScore("kiwi", "Kiwifruit"))
        assertEquals(2, FoodImageMatcher.titleScore("persimmon", "Persimmon"))
        assertEquals(2, FoodImageMatcher.titleScore("grapefruit", "Grapefruit"))
        assertEquals(1, FoodImageMatcher.titleScore("date", "Date palm"))
        assertEquals(0, FoodImageMatcher.titleScore("persimmon", "Diospyros virginiana"))
        assertEquals(0, FoodImageMatcher.titleScore("kiwi", "Kiwi (bird)"))
        assertEquals(0, FoodImageMatcher.titleScore("protein powder", "Food powder"))
    }
}
