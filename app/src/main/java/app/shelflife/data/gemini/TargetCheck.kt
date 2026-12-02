package app.shelflife.data.gemini

import app.shelflife.data.meals.FiveADay
import app.shelflife.data.meals.formatPortions
import app.shelflife.data.plan.DayPlan
import app.shelflife.data.plan.plannedFiveADay
import app.shelflife.data.plan.plannedMacros
import kotlin.math.abs
import kotlin.math.roundToInt

/** A whole day: fixed meals + dinner portion + snacks. */
data class DayTotal(val calories: Double, val protein: Double, val fiveADay: Double)

/** How far a day is from the targets, in the direction it needs to move. */
data class TargetGap(val total: DayTotal, val calorieTarget: Int?, val proteinTarget: Int?) {
    val proteinShort get() = proteinTarget?.let { it - total.protein }?.takeIf { it > 0 } ?: 0.0
    val calorieDiff get() = calorieTarget?.let { it - total.calories } ?: 0.0
    val fiveADayShort get() = (FiveADay.TARGET - total.fiveADay).coerceAtLeast(0.0)

    fun describe(): String = buildString {
        append(
            "Day total ${total.calories.roundToInt()} kcal, ${total.protein.roundToInt()} g protein, " +
                "${formatPortions(total.fiveADay)} portions of fruit/veg",
        )
        val needs = listOfNotNull(
            proteinShort.takeIf { it > 0 }?.let { "+${it.roundToInt()} g protein" },
            calorieDiff.takeIf { abs(it) >= 1 }?.let { "${if (it > 0) "+" else ""}${it.roundToInt()} kcal" },
            fiveADayShort.takeIf { it > 0 }?.let { "+${formatPortions(it)} portions of fruit/veg" },
        )
        if (needs.isNotEmpty()) append(" (needs ${needs.joinToString(", ")})")
    }
}

/** What one dinner portion should come to so its day fits (null = no target set). */
data class DinnerNeed(val calories: Double?, val protein: Double?, val fiveADay: Double) {
    fun describe(): String = listOfNotNull(
        calories?.let { "about ${it.roundToInt()} kcal" },
        protein?.let { "at least ${it.roundToInt()} g protein" },
        fiveADay.takeIf { it > 0 }?.let { "${formatPortions(it)} portions of fruit/veg" },
    ).joinToString(", ").ifEmpty { "whatever is reasonable" }
}

/** Checks a planned day (with the fixed meals) against the user's targets and 5 A Day. */
object TargetCheck {
    fun total(day: DayPlan, all: List<DayPlan>, context: PlanContext): DayTotal {
        val planned = plannedMacros(day, all)
        return DayTotal(
            planned.calories + context.fixedMeals.sumOf { it.calories },
            planned.protein + context.fixedMeals.sumOf { it.protein },
            plannedFiveADay(day, all) + context.fixedMeals.sumOf { it.fiveADay ?: 0.0 },
        )
    }

    /** Protein more than ~8% short, calories more than ~10% off, or under 5 A Day (by more than a quarter portion). */
    fun isOff(total: DayTotal, calorieTarget: Int?, proteinTarget: Int?): Boolean {
        val proteinOff = proteinTarget != null && proteinTarget - total.protein > maxOf(8.0, proteinTarget * 0.08)
        val caloriesOff = calorieTarget != null && abs(calorieTarget - total.calories) > maxOf(120.0, calorieTarget * 0.10)
        val fiveADayOff = total.fiveADay < FiveADay.TARGET - 0.25
        return proteinOff || caloriesOff || fiveADayOff
    }

    /** The day's gap, or null when it's close enough. */
    fun gap(day: DayPlan, all: List<DayPlan>, context: PlanContext): TargetGap? {
        val s = context.settings
        val total = total(day, all, context)
        return if (isOff(total, s.calorieTarget, s.proteinTarget)) TargetGap(total, s.calorieTarget, s.proteinTarget) else null
    }
}
