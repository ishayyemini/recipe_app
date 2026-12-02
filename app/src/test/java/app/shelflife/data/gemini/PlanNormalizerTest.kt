package app.shelflife.data.gemini

import app.shelflife.data.plan.DinnerType
import app.shelflife.data.plan.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PlanNormalizerTest {
    private val d1 = LocalDate.of(2026, 12, 3)
    private val d2 = d1.plusDays(1)
    private val d3 = d1.plusDays(2)

    private fun ing(name: String, q: Double, source: String = "INVENTORY") =
        RawItem(name = name, quantity = q, unit = "g", calories = q, protein = q / 10, source = source)

    private fun day(date: LocalDate, dinner: RawDinner) = RawDay(date = date.toString(), dinner = dinner)

    @Test
    fun portionsFollowHowManyEveningsEatTheDish() {
        // Gemini said 4 portions, but only one evening eats leftovers: scale the pot down to 2.
        val raw = listOf(
            day(d1, RawDinner(title = "Lentil stew", type = "COOK", portions = 4, ingredients = listOf(ing("Lentils", 400.0)))),
            day(d2, RawDinner(title = "Lentil stew", type = "LEFTOVERS", leftoversFrom = d1.toString())),
            day(d3, RawDinner(title = "Tofu", type = "NO_COOK", ingredients = listOf(ing("Tofu", 300.0)))),
        )
        val plan = PlanNormalizer.plan(raw, PlanRequest(listOf(d1, d2, d3), setOf(d1), groceryTrip = null))

        val stew = plan[0].dinner
        assertEquals(2, stew.portions)
        assertEquals(200.0, stew.ingredients.single().quantity, 1e-9)
        assertEquals(DinnerType.LEFTOVERS, plan[1].dinner.type)
        assertTrue(plan[1].dinner.ingredients.isEmpty())
    }

    @Test
    fun leftoversWithoutAnEarlierCookingDayBecomeNoCook() {
        val raw = listOf(
            day(d1, RawDinner(title = "Salad", type = "NO_COOK")),
            day(d2, RawDinner(title = "Mystery", type = "LEFTOVERS", leftoversFrom = d1.toString())),
        )
        val plan = PlanNormalizer.plan(raw, PlanRequest(listOf(d1, d2), emptySet(), null))
        assertEquals(DinnerType.NO_COOK, plan[1].dinner.type)
    }

    @Test
    fun tripItemsBeforeTheTripComeFromAMinimarket() {
        val raw = listOf(
            day(d1, RawDinner(title = "A", ingredients = listOf(ing("Spinach", 100.0, "TRIP")))),
            day(d3, RawDinner(title = "B", ingredients = listOf(ing("Salmon", 200.0, "TRIP")))),
            day(d2, RawDinner(title = "C", ingredients = listOf(ing("Rice", 80.0, "BOGUS")))),
        )
        val plan = PlanNormalizer.plan(raw, PlanRequest(listOf(d1, d2, d3), setOf(d1, d2, d3), groceryTrip = d2))
        assertEquals(Source.MINIMARKET, plan[0].dinner.ingredients.single().source)
        assertEquals(Source.INVENTORY, plan[1].dinner.ingredients.single().source)
        assertEquals(Source.TRIP, plan[2].dinner.ingredients.single().source)
    }

    @Test(expected = GeminiException::class)
    fun missingDaysAreAnError() {
        PlanNormalizer.plan(listOf(day(d1, RawDinner(title = "A"))), PlanRequest(listOf(d1, d2), emptySet(), null))
    }

    @Test
    fun snacksAreCappedToAFewSmallItems() {
        val many = (1..7).map { RawItem(name = "Snack $it", quantity = 100.0, unit = "g") }
        val raw = listOf(RawDay(date = d1.toString(), dinner = RawDinner(title = "A"), snacks = many))
        val plan = PlanNormalizer.plan(raw, PlanRequest(listOf(d1), setOf(d1), null))
        assertEquals(PlanNormalizer.MAX_SNACKS, plan.single().snacks.size)
    }
}
