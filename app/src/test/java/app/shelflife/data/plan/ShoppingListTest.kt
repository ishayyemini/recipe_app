package app.shelflife.data.plan

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ShoppingListTest {
    private val d1 = LocalDate.of(2026, 12, 3)

    private fun ing(name: String, q: Double, unit: String, source: Source) = PlannedIngredient(name, q, unit, 0.0, 0.0, source)

    @Test
    fun mergesTheSameFoodAcrossMealsAndSkipsWhatYouHave() {
        val days = listOf(
            DayPlan(
                d1,
                PlannedDinner("Stir fry", DinnerType.COOK, ingredients = listOf(
                    ing("Bell peppers", 2.0, "pcs", Source.TRIP),
                    ing("Rice", 150.0, "g", Source.INVENTORY),
                    ing("Tofu", 0.3, "kg", Source.TRIP),
                )),
                listOf(PlannedSnack("Yogurt", 1.0, "pcs", 0.0, 0.0, Source.MINIMARKET)),
            ),
            DayPlan(
                d1.plusDays(1),
                PlannedDinner("Salad", DinnerType.NO_COOK, ingredients = listOf(
                    ing("Bell pepper", 1.0, "pcs", Source.TRIP),
                    ing("Tofu", 200.0, "g", Source.TRIP),
                )),
                emptyList(),
            ),
        )
        val list = ShoppingList.build(days)

        assertEquals(listOf("Bell peppers", "Tofu", "Yogurt"), list.map { it.name })
        assertEquals(3.0, list[0].quantity, 1e-9)
        assertEquals(listOf("Stir fry", "Salad"), list[0].meals)
        assertEquals(0.5, list[1].quantity, 1e-9) // 0.3 kg + 200 g, in the first unit seen
        assertEquals(Source.MINIMARKET, list[2].source)
        assertEquals(d1, list[1].neededBy)
    }
}
