package app.shelflife.data.plan

import app.shelflife.data.db.InventoryDao
import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.Units
import app.shelflife.data.db.MealDao
import app.shelflife.data.db.MealType
import app.shelflife.data.db.TemplateIngredient
import app.shelflife.data.food.FoodAmount
import app.shelflife.data.food.FoodCatalog
import app.shelflife.data.food.FoodMatcher
import app.shelflife.data.gemini.DayTotal
import app.shelflife.data.meals.FiveADay
import app.shelflife.data.meals.FiveADayKind
import app.shelflife.data.meals.FiveADayPart
import app.shelflife.data.meals.Packs
import app.shelflife.data.gemini.FixedMeal
import app.shelflife.data.gemini.Macros
import app.shelflife.data.gemini.MealPlanner
import app.shelflife.data.gemini.PlanContext
import app.shelflife.data.gemini.PlanRequest
import app.shelflife.data.settings.SettingsRepository
import app.shelflife.ui.common.formatQuantity
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/** Calories and protein of one evening's dinner portion; leftovers count the dish they came from. */
fun dinnerPortion(day: DayPlan, all: List<DayPlan>): Macros {
    val source = if (day.dinner.type == DinnerType.LEFTOVERS) {
        all.firstOrNull { it.date.toString() == day.dinner.leftoversFrom }?.dinner ?: return Macros(0.0, 0.0)
    } else {
        day.dinner
    }
    val portions = source.portions.coerceAtLeast(1)
    return Macros(source.ingredients.sumOf { it.calories } / portions, source.ingredients.sumOf { it.protein } / portions)
}

/** 5 A Day portions from [day]'s dinner portion and snacks, with juice and pulses capped at 1 each. */
fun plannedFiveADay(day: DayPlan, all: List<DayPlan>): Double {
    val source = if (day.dinner.type == DinnerType.LEFTOVERS) {
        all.firstOrNull { it.date.toString() == day.dinner.leftoversFrom }?.dinner
    } else {
        day.dinner
    }
    val portions = (source?.portions ?: 1).coerceAtLeast(1)
    val parts = source?.ingredients.orEmpty().map { FiveADayPart(it.fiveADayKind, it.fiveADay / portions) } +
        day.snacks.map { FiveADayPart(it.fiveADayKind, it.fiveADay) }
    return FiveADay.dayTotal(parts)
}

/** Dinner portion plus snacks for [day]. */
fun plannedMacros(day: DayPlan, all: List<DayPlan>): Macros {
    val dinner = dinnerPortion(day, all)
    return Macros(dinner.calories + day.snacks.sumOf { it.calories }, dinner.protein + day.snacks.sumOf { it.protein })
}

/** What a planned day is measured against: the fixed meals it adds to, and the user's targets. */
data class DayTargets(val fixed: Macros, val fixedFiveADay: Double, val calorieTarget: Int?, val proteinTarget: Int?) {
    val hasTargets get() = calorieTarget != null || proteinTarget != null

    /** Fixed meals + dinner portion + snacks. */
    fun total(day: DayPlan, all: List<DayPlan>): DayTotal {
        val planned = plannedMacros(day, all)
        return DayTotal(fixed.calories + planned.calories, fixed.protein + planned.protein, fixedFiveADay + plannedFiveADay(day, all))
    }
}

fun MealPlan.toRequest() = PlanRequest(
    dates = (0 until days).map { startDate.plusDays(it.toLong()) },
    cookingDates = cookingDates.split(',').mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet(),
    groceryTrip = groceryTrip,
    notes = notes,
)

/**
 * Rounds planned amounts of foods that come in containers to whole containers (no 400 g of a
 * 150 g yogurt), scaling their macros and 5 A Day portions along.
 */
fun snapToPacks(days: List<DayPlan>, inventory: List<InventoryItem>): List<DayPlan> {
    fun snap(i: PlannedIngredient): PlannedIngredient {
        val item = Packs.packagedMatch(i.name, i.unit, inventory) ?: return i
        val (amount, unit) = Packs.roundToPacks(i.quantity, i.unit, item) ?: return i
        if (unit == i.unit && amount == i.quantity) return i
        val factor = if (unit == i.unit) {
            amount / i.quantity
        } else {
            // Was counted in packs: macros scale with the number of containers (0.3 pack -> 1 is x3.33).
            val packs = amount / (Units.convert(item.packSize!!, item.unit, unit) ?: return i)
            packs / i.quantity
        }
        return i.scaled(factor).copy(quantity = amount, unit = unit)
    }
    return days.map { day ->
        day.copy(
            dinner = day.dinner.copy(ingredients = day.dinner.ingredients.map(::snap)),
            // Amounts the user set themselves stay exactly as they are.
            snacks = day.snacks.map { if (it.edited) it else snap(it.toIngredient()).toSnack() },
        )
    }
}

/** Typical shake fruit (berries, mango, banana) per gram, for the usual fruit before any shake is logged. */
private const val FRUIT_KCAL_PER_G = 0.55
private const val FRUIT_PROTEIN_PER_G = 0.008

/** A template's 5 A Day portions, or null if any ingredient hasn't been estimated yet. */
private fun templateFiveADay(ingredients: List<TemplateIngredient>): Double? {
    if (ingredients.any { it.fiveADayKind == null }) return null
    return FiveADay.dayTotal(ingredients.map { FiveADayPart(it.fiveADayKind!!, it.fiveADay ?: 0.0) })
}

class PlanRepository(
    private val dao: PlanDao,
    private val planner: MealPlanner,
    private val settings: SettingsRepository,
    private val mealDao: MealDao,
    private val inventoryDao: InventoryDao,
    private val foods: FoodMatcher,
    private val catalog: FoodCatalog,
) {
    /**
     * Replaces Gemini's numbers with ones calculated from the matched catalog food wherever there is one,
     * so the day totals (and everything checked against them) are right.
     */
    private suspend fun withRealNutrition(days: List<DayPlan>): List<DayPlan> {
        val items = days.flatMap { day -> day.dinner.ingredients + day.snacks.map { it.toIngredient() } }
        val resolved = foods.resolve(items.map { FoodAmount(it.name, it.quantity, it.unit) }).iterator()
        fun fix(i: PlannedIngredient): PlannedIngredient {
            val n = resolved.next() ?: return i
            return i.copy(
                calories = n.calories, protein = n.protein, fiveADayKind = n.fiveADayKind, fiveADay = n.fiveADay,
                foodRef = n.food.ref, foodName = n.food.name,
            )
        }
        return days.map { day ->
            day.copy(
                dinner = day.dinner.copy(ingredients = day.dinner.ingredients.map(::fix)),
                snacks = day.snacks.map { fix(it.toIngredient()).toSnack(edited = it.edited) },
            )
        }
    }

    /** Breakfast and the shake as the planner should count them, plus the user's settings and inventory. */
    suspend fun context(today: LocalDate = LocalDate.now()): PlanContext {
        val s = settings.settings.first()
        val fixed = buildList {
            val breakfast = mealDao.getTemplate(MealType.BREAKFAST)
            if (breakfast.isNotEmpty()) {
                add(
                    FixedMeal(
                        "Breakfast",
                        breakfast.sumOf { it.calories },
                        breakfast.sumOf { it.protein },
                        breakfast.joinToString(", ") { "${it.name} ${formatQuantity(it.quantity)} ${it.unit}" },
                        templateFiveADay(breakfast),
                    ),
                )
            }
            // The shake's fruit varies, so use what recent shakes actually came to when there are some;
            // otherwise the template plus the usual amount of fruit from its screen.
            val shakes = mealDao.logSince(MealType.SHAKE, today.minusDays(14))
            val shakeTemplate = mealDao.getTemplate(MealType.SHAKE)
            val fruit = s.shakeFruitGrams?.takeIf { it > 0 }?.toDouble()
            val fruitPortions = fruit?.let { FiveADay.portions(FiveADayKind.FRUIT_VEG, it, "g", 0.0) } ?: 0.0
            when {
                shakes.isNotEmpty() -> add(
                    FixedMeal(
                        "Lunch protein shake",
                        shakes.map { it.calories }.average(),
                        shakes.map { it.protein }.average(),
                        "average of the last ${shakes.size} shakes",
                        // Shakes logged before 5 A Day was tracked don't know their fruit.
                        shakes.mapNotNull { it.fiveADay }.takeIf { it.isNotEmpty() }?.average()
                            ?: ((templateFiveADay(shakeTemplate) ?: 0.0) + fruitPortions),
                    ),
                )
                shakeTemplate.isNotEmpty() -> add(
                    FixedMeal(
                        "Lunch protein shake",
                        shakeTemplate.sumOf { it.calories } + (fruit ?: 0.0) * FRUIT_KCAL_PER_G,
                        shakeTemplate.sumOf { it.protein } + (fruit ?: 0.0) * FRUIT_PROTEIN_PER_G,
                        shakeTemplate.joinToString(", ") { "${it.name} ${formatQuantity(it.quantity)} ${it.unit}" } +
                            (fruit?.let { ", plus about ${it.toInt()} g of fruit" } ?: ", plus some fruit"),
                        templateFiveADay(shakeTemplate)?.plus(fruitPortions) ?: fruitPortions.takeIf { fruit != null },
                    ),
                )
            }
        }
        return PlanContext(today, s, fixed, inventoryDao.getAll())
    }

    suspend fun dayTargets(): DayTargets {
        val c = context()
        return DayTargets(
            Macros(c.fixedMeals.sumOf { it.calories }, c.fixedMeals.sumOf { it.protein }),
            c.fixedMeals.sumOf { it.fiveADay ?: 0.0 },
            c.settings.calorieTarget,
            c.settings.proteinTarget,
        )
    }

    suspend fun generate(request: PlanRequest): List<DayPlan> {
        val context = context()
        val planned = withRealNutrition(planner.plan(request, context))
        val fixed = withRealNutrition(planner.topUp(request, context, planned))
        return snapToPacks(fixed, context.inventory)
    }

    suspend fun swap(request: PlanRequest, days: List<DayPlan>, date: LocalDate, hint: String): List<DayPlan> {
        val context = context()
        val swapped = withRealNutrition(planner.swap(request, context, days, date, hint))
        val fixed = withRealNutrition(planner.topUp(request, context, swapped))
        return snapToPacks(fixed, context.inventory)
    }

    /**
     * [day] with dinner ingredient (or snack, if [snack]) [index] set to catalog food [ref], its numbers
     * recalculated. The choice is remembered for that name, so future plans use it too.
     */
    suspend fun withFood(day: DayPlan, snack: Boolean, index: Int, ref: String): DayPlan {
        val item = (if (snack) day.snacks.getOrNull(index)?.toIngredient() else day.dinner.ingredients.getOrNull(index)) ?: return day
        foods.remember(item.name, item.unit, ref)
        val food = catalog.get(ref) ?: return day
        val n = catalog.nutrition(food, item.quantity, item.unit)
        val updated = if (n == null) {
            item.copy(foodRef = food.ref, foodName = food.name)
        } else {
            item.copy(
                calories = n.calories, protein = n.protein, fiveADayKind = n.fiveADayKind, fiveADay = n.fiveADay,
                foodRef = food.ref, foodName = food.name,
            )
        }
        return if (snack) {
            day.copy(snacks = day.snacks.mapIndexed { i, s -> if (i == index) updated.toSnack(edited = s.edited) else s })
        } else {
            day.copy(dinner = day.dinner.copy(ingredients = day.dinner.ingredients.mapIndexed { i, ing -> if (i == index) updated else ing }))
        }
    }

    /** [withFood] for the saved plan. */
    suspend fun changeSavedFood(dayId: Long, snack: Boolean, index: Int, ref: String) {
        val row = dao.getDay(dayId) ?: return
        val day = withFood(row.toDayPlan(), snack, index, ref)
        dao.updateDays(listOf(PlanDay.of(row.planId, day.date, day.dinner, day.snacks).copy(id = row.id)))
    }

    /** Asks Gemini to fix the snacks Gemini chose on [date] (the user's own stay), if the day misses a target. */
    suspend fun rebalance(request: PlanRequest, days: List<DayPlan>, date: LocalDate): List<DayPlan> {
        val context = context()
        val fixed = withRealNutrition(planner.topUp(request, context, days, onlyDates = setOf(date)))
        return snapToPacks(fixed, context.inventory)
    }

    /** Size of one container of [name] in [unit], if it's a packaged food in the inventory (for stepping amounts). */
    suspend fun containerSize(name: String, unit: String): Double? {
        val item = Packs.packagedMatch(name, unit, inventoryDao.getAll()) ?: return null
        return Units.convert(item.packSize ?: return null, item.unit, unit)
    }

    /** Sets (or removes, when [quantity] is null) a snack of the saved plan; it's the user's from then on. */
    suspend fun editSavedSnack(dayId: Long, index: Int, quantity: Double?) {
        val row = dao.getDay(dayId) ?: return
        val day = row.toDayPlan().withSnack(index, quantity)
        dao.updateDays(listOf(PlanDay.of(row.planId, day.date, day.dinner, day.snacks).copy(id = row.id)))
    }

    /** [rebalance] for the saved plan. */
    suspend fun rebalanceSaved(planId: Long, date: LocalDate) = updateSaved(planId) { request, days -> rebalance(request, days, date) }

    /** Saves [days] as the plan, replacing the previous one. */
    suspend fun save(request: PlanRequest, days: List<DayPlan>): Long =
        dao.replaceWith(
            MealPlan(
                startDate = request.dates.first(),
                days = request.dates.size,
                groceryTrip = request.groceryTrip,
                cookingDates = request.cookingDates.sorted().joinToString(","),
                notes = request.notes.trim(),
            ),
        ) { id -> days.map { PlanDay.of(id, it.date, it.dinner, it.snacks) } }

    /** Swaps one dinner of the saved plan. */
    suspend fun swapSaved(planId: Long, date: LocalDate, hint: String) = updateSaved(planId) { request, days -> swap(request, days, date, hint) }

    private suspend fun updateSaved(planId: Long, change: suspend (PlanRequest, List<DayPlan>) -> List<DayPlan>) {
        val plan = dao.getPlan(planId) ?: return
        val rows = dao.getDays(planId)
        val updated = change(plan.toRequest(), rows.map { it.toDayPlan() }).associateBy { it.date }
        dao.updateDays(rows.map { row -> updated[row.date]?.let { PlanDay.of(planId, it.date, it.dinner, it.snacks).copy(id = row.id) } ?: row })
    }
}
