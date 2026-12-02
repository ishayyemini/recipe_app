package app.shelflife.data.plan

import app.shelflife.data.db.Units
import app.shelflife.data.meals.InventoryMatcher
import java.time.LocalDate

/** One day of a plan, decoded (or a draft that isn't saved yet). */
data class DayPlan(val date: LocalDate, val dinner: PlannedDinner, val snacks: List<PlannedSnack>)

fun PlanDay.toDayPlan() = DayPlan(date, dinner, snacks)

/** Something to buy, summed over every meal of the plan that needs it. */
data class ShoppingLine(
    /** Stable across regenerations of the same list, used to remember ticks. */
    val key: String,
    val name: String,
    val quantity: Double,
    val unit: String,
    val source: Source,
    /** The first day a meal needs it. */
    val neededBy: LocalDate,
    val meals: List<String>,
)

object ShoppingList {
    /** Everything in [days] not marked as in stock, merged by name (and unit family), soonest needed first. */
    fun build(days: List<DayPlan>): List<ShoppingLine> {
        data class Need(val date: LocalDate, val name: String, val quantity: Double, val unit: String, val source: Source, val meal: String)

        val needs = days.flatMap { day ->
            day.dinner.ingredients.map { Need(day.date, it.name, it.quantity, it.unit, it.source, day.dinner.title) } +
                day.snacks.map { Need(day.date, it.name, it.quantity, it.unit, it.source, "Snack") }
        }.filter { it.source != Source.INVENTORY && it.quantity > 0 }

        // g/kg and ml/l merge; pieces and packs stay separate lines.
        fun family(unit: String) = when (unit) { "kg" -> "g"; "l" -> "ml"; else -> unit }
        return needs
            .groupBy { "${it.source}:${InventoryMatcher.words(it.name).sorted().joinToString(" ")}:${family(it.unit)}" }
            .map { (key, group) ->
                val first = group.minBy { it.date }
                ShoppingLine(
                    key = key,
                    name = first.name,
                    quantity = group.sumOf { Units.convert(it.quantity, it.unit, first.unit) ?: 0.0 },
                    unit = first.unit,
                    source = first.source,
                    neededBy = first.date,
                    meals = group.map { it.meal }.distinct(),
                )
            }
            .sortedWith(compareBy<ShoppingLine> { it.neededBy }.thenBy { it.name.lowercase() })
    }
}
