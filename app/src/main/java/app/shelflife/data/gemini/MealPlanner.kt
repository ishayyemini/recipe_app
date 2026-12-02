package app.shelflife.data.gemini

import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.Units
import app.shelflife.data.meals.FiveADay
import app.shelflife.data.meals.FiveADayKind
import app.shelflife.data.meals.InventoryMatcher
import app.shelflife.data.meals.Packs
import app.shelflife.data.meals.formatPortions
import app.shelflife.data.plan.DayPlan
import app.shelflife.data.plan.DinnerType
import app.shelflife.data.plan.dinnerPortion
import app.shelflife.data.plan.PlannedDinner
import app.shelflife.data.plan.PlannedIngredient
import app.shelflife.data.plan.PlannedSnack
import app.shelflife.data.plan.Source
import app.shelflife.data.plan.scaled
import app.shelflife.data.plan.toSnack
import app.shelflife.data.settings.AppSettings
import app.shelflife.ui.common.formatQuantity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/** What the user asked for: which days, which of them have time to cook, and when the grocery trip is. */
data class PlanRequest(
    val dates: List<LocalDate>,
    val cookingDates: Set<LocalDate>,
    val groceryTrip: LocalDate?,
    val notes: String = "",
)

/** A meal eaten every day that the plan works around (breakfast, the shake). */
data class FixedMeal(
    val label: String,
    val calories: Double,
    val protein: Double,
    val summary: String,
    /** 5 A Day portions, or null when not known yet (e.g. a template not estimated since 5 A Day was added). */
    val fiveADay: Double? = null,
)

/** Everything the planner needs to know besides the request. */
data class PlanContext(
    val today: LocalDate,
    val settings: AppSettings,
    val fixedMeals: List<FixedMeal>,
    val inventory: List<InventoryItem>,
)

@Serializable
private data class RawPlan(val days: List<RawDay> = emptyList())

@Serializable
internal data class RawDay(val date: String = "", val dinner: RawDinner = RawDinner(), val snacks: List<RawItem> = emptyList())

@Serializable
private data class RawFixes(val dishes: List<RawDishFix> = emptyList())

@Serializable
private data class RawDishFix(
    val date: String = "",
    val ingredients: List<RawItem> = emptyList(),
    val steps: List<String> = emptyList(),
    val extraSnack: RawItem? = null,
)

@Serializable
private data class RawSwap(val dinner: RawDinner = RawDinner())

@Serializable
internal data class RawDinner(
    val title: String = "",
    val type: String = "COOK",
    val portions: Int = 1,
    val leftoversFrom: String? = null,
    val ingredients: List<RawItem> = emptyList(),
    val steps: List<String> = emptyList(),
)

@Serializable
internal data class RawItem(
    val name: String = "",
    val quantity: Double = 0.0,
    val unit: String = "pcs",
    val calories: Double = 0.0,
    val protein: Double = 0.0,
    val source: String = "INVENTORY",
    val fiveADayKind: String = "NONE",
    val fiveADayPortions: Double = 0.0,
)

/** Turns Gemini's answer into a consistent plan, fixing what it commonly gets wrong. */
internal object PlanNormalizer {
    /** Snacks are small sides with the lunch shake, never a second meal. */
    const val MAX_SNACKS = 4

    fun item(raw: RawItem, date: LocalDate, trip: LocalDate?): PlannedIngredient? {
        if (raw.name.isBlank() || raw.quantity <= 0) return null
        var source = Source.entries.firstOrNull { it.name == raw.source } ?: Source.INVENTORY
        // Nothing can come from a trip that hasn't happened yet (or isn't planned): buy it at a minimarket instead.
        if (source == Source.TRIP && (trip == null || date.isBefore(trip))) source = Source.MINIMARKET
        val unit = raw.unit.takeIf { it in Units.ALL } ?: "pcs"
        val kind = FiveADayKind.entries.firstOrNull { it.name == raw.fiveADayKind } ?: FiveADayKind.NONE
        return PlannedIngredient(
            name = raw.name.trim(),
            quantity = raw.quantity,
            unit = unit,
            calories = raw.calories.coerceAtLeast(0.0),
            protein = raw.protein.coerceAtLeast(0.0),
            source = source,
            fiveADayKind = kind,
            fiveADay = FiveADay.portions(kind, raw.quantity, unit, raw.fiveADayPortions),
        )
    }

    fun dinner(raw: RawDinner, date: LocalDate, trip: LocalDate?, cookDates: Set<LocalDate>): PlannedDinner {
        val type = DinnerType.entries.firstOrNull { it.name == raw.type } ?: DinnerType.COOK
        val from = raw.leftoversFrom?.let { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }
        // Leftovers must come from an earlier cooking day of this plan; otherwise treat it as a no-cook dinner.
        if (type == DinnerType.LEFTOVERS && from != null && from.isBefore(date) && from in cookDates) {
            return PlannedDinner(title = raw.title.trim(), type = type, leftoversFrom = from.toString())
        }
        return PlannedDinner(
            title = raw.title.trim().ifBlank { "Dinner" },
            type = if (type == DinnerType.LEFTOVERS) DinnerType.NO_COOK else type,
            portions = if (type == DinnerType.COOK) raw.portions.coerceIn(1, 4) else 1,
            ingredients = raw.ingredients.mapNotNull { item(it, date, trip) },
            steps = raw.steps.map { it.trim() }.filter { it.isNotEmpty() },
        )
    }

    fun plan(raw: List<RawDay>, request: PlanRequest): List<DayPlan> {
        val byDate = raw.associateBy { runCatching { LocalDate.parse(it.date.trim()) }.getOrNull() }
        if (request.dates.any { it !in byDate }) throw GeminiException("Gemini skipped some days. Try again.")
        // Days whose dinner is actually cooked (by Gemini's answer), so leftovers can point at them.
        val cooked = request.dates.filter { byDate[it]?.dinner?.type == DinnerType.COOK.name }.toSet()
        val days = request.dates.map { date ->
            val day = byDate.getValue(date)
            DayPlan(
                date = date,
                dinner = dinner(day.dinner, date, request.groceryTrip, cooked),
                snacks = day.snacks.mapNotNull { item(it, date, request.groceryTrip)?.toSnack() }.take(MAX_SNACKS),
            )
        }
        return fixPortions(days)
    }

    /** A cooked dish must have at least one portion per evening it's eaten; extra portions are scaled away. */
    fun fixPortions(days: List<DayPlan>): List<DayPlan> = days.map { day ->
        val d = day.dinner
        if (d.type != DinnerType.COOK) return@map day
        val eaten = 1 + days.count { it.dinner.type == DinnerType.LEFTOVERS && it.dinner.leftoversFrom == day.date.toString() }
        if (eaten == d.portions) return@map day
        val scale = eaten.toDouble() / d.portions
        day.copy(
            dinner = d.copy(
                portions = eaten,
                ingredients = d.ingredients.map { it.scaled(scale) },
            ),
        )
    }
}

/** Plans dinners and snacks around the fixed meals, the inventory and the user's rules. */
class MealPlanner(private val gemini: GeminiClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private val itemSchema = Schema.obj(
        "name" to Schema.str("Short English name; for items I have, exactly the name from my list"),
        "quantity" to Schema.num(),
        "unit" to Schema.str(enum = Units.ALL),
        "calories" to Schema.num("kcal for this amount"),
        "protein" to Schema.num("Grams of protein for this amount"),
        "source" to Schema.str("Where it comes from", enum = Source.entries.map { it.name }),
        "fiveADayKind" to Schema.str("How it counts toward 5 A Day", enum = FiveADayKind.entries.map { it.name }),
        "fiveADayPortions" to Schema.num("5 A Day portions in this amount, by the NHS rules"),
    )

    private val dinnerSchema = Schema.obj(
        "title" to Schema.str("Name of the dish"),
        "type" to Schema.str(enum = DinnerType.entries.map { it.name }),
        "portions" to Schema.int("COOK: portions cooked in total, including tonight's. Otherwise 1."),
        "leftoversFrom" to Schema.str("LEFTOVERS only: yyyy-MM-dd of the day it was cooked"),
        "ingredients" to Schema.arr(itemSchema),
        "steps" to Schema.arr(Schema.str()),
        optional = setOf("leftoversFrom"),
    )

    private val planSchema = Schema.obj(
        "days" to Schema.arr(
            Schema.obj(
                "date" to Schema.str("yyyy-MM-dd"),
                "dinner" to dinnerSchema,
                "snacks" to Schema.arr(itemSchema),
            ),
        ),
    )

    private val swapSchema = Schema.obj("dinner" to dinnerSchema)

    private val fixSchema = Schema.obj(
        "dishes" to Schema.arr(
            Schema.obj(
                "date" to Schema.str("yyyy-MM-dd of the day the dish is made"),
                "ingredients" to Schema.arr(itemSchema),
                "steps" to Schema.arr(Schema.str()),
                "extraSnack" to itemSchema,
                optional = setOf("extraSnack"),
            ),
        ),
    )

    suspend fun plan(request: PlanRequest, context: PlanContext): List<DayPlan> {
        val prompt = """
            |${background(request, context)}

            |Plan dinner and snacks for every one of these days:
            |${request.dates.joinToString("\n") { "- ${describe(it)}: " + if (it in request.cookingDates) "has time to cook" else "NO time to cook" }}

            |Return every day above, in order.
        """.trimMargin()
        val raw = gemini.generateJson(prompt, planSchema, temperature = 0.8)
        val answer = runCatching { json.decodeFromString(RawPlan.serializer(), raw) }
            .getOrElse { throw GeminiException("Couldn't understand Gemini's answer. Try again.") }
        return PlanNormalizer.plan(answer.days, request)
    }

    /** A new dinner for [date] that fits around the rest of [days]. Leftover days of a swapped dish follow it. */
    suspend fun swap(request: PlanRequest, context: PlanContext, days: List<DayPlan>, date: LocalDate, hint: String): List<DayPlan> {
        val current = days.first { it.date == date }.dinner
        val canCook = date in request.cookingDates || current.type == DinnerType.COOK
        val portions = if (current.type == DinnerType.COOK) current.portions else 1
        val rules = when {
            current.type == DinnerType.COOK ->
                "It must be cooked (type COOK) and make exactly $portions portion(s), because the plan eats leftovers of it."
            canCook -> "There's time to cook; make it type COOK with 1 portion."
            else -> "There's NO time to cook: make it type NO_COOK, ready in a few minutes."
        }
        val prompt = """
            |${background(request, context)}

            |The current plan:
            |${days.joinToString("\n") { "- ${describe(it.date)}: ${it.dinner.title} (${it.dinner.type})" }}

            |I want a different dinner on ${describe(date)} instead of "${current.title}". Suggest something clearly
            |different from the other dinners. $rules
            |${dinnerTarget(days.first { it.date == date }, days, context)}
            |${if (hint.isNotBlank()) "What I'd like: ${hint.trim()}" else ""}
        """.trimMargin()
        val raw = gemini.generateJson(prompt, swapSchema, temperature = 0.9)
        val answer = runCatching { json.decodeFromString(RawSwap.serializer(), raw) }
            .getOrElse { throw GeminiException("Couldn't understand Gemini's answer. Try again.") }
        var dinner = PlanNormalizer.dinner(answer.dinner.copy(portions = portions), date, request.groceryTrip, emptySet())
        if (current.type == DinnerType.COOK && dinner.type != DinnerType.COOK) dinner = dinner.copy(type = DinnerType.COOK)

        val updated = days.map { day ->
            when {
                day.date == date -> day.copy(dinner = dinner)
                // Swapping a leftovers evening frees up a portion of the dish it came from.
                current.type == DinnerType.LEFTOVERS -> day
                day.dinner.type == DinnerType.LEFTOVERS && day.dinner.leftoversFrom == date.toString() ->
                    day.copy(dinner = day.dinner.copy(title = dinner.title))
                else -> day
            }
        }
        return PlanNormalizer.fixPortions(updated)
    }

    /**
     * Gemini's arithmetic isn't reliable, so check each day ourselves and ask it once to fix the dinners
     * of the days that miss, telling it what one portion has to come to. The protein goes into dinner;
     * snacks stay small (at most one fruit or vegetable may be added when 5 A Day is still short).
     */
    suspend fun topUp(
        request: PlanRequest,
        context: PlanContext,
        days: List<DayPlan>,
        onlyDates: Set<LocalDate>? = null,
    ): List<DayPlan> {
        val offDays = days
            .filter { onlyDates == null || it.date in onlyDates }
            .filter { TargetCheck.gap(it, days, context) != null }
        if (offDays.isEmpty()) return days
        // Leftovers are fixed by changing the dish on the day it's cooked.
        val dishes = offDays.mapNotNull { day ->
            if (day.dinner.type == DinnerType.LEFTOVERS) days.firstOrNull { it.date.toString() == day.dinner.leftoversFrom } else day
        }.distinctBy { it.date }
        if (dishes.isEmpty()) return days

        val dishLines = dishes.joinToString("\n") { dish ->
            val eaters = days.filter { it.date == dish.date || it.dinner.leftoversFrom == dish.date.toString() }
            val need = eaters.map { dinnerNeed(it, days, context) }.maxBy { it.protein ?: 0.0 }
            val now = dinnerPortion(dish, days)
            val ingredients = dish.dinner.ingredients.joinToString("; ") {
                "${it.name} ${formatQuantity(it.quantity)} ${it.unit} (${it.calories.roundToInt()} kcal, ${it.protein.roundToInt()} g protein)"
            }
            "- ${describe(dish.date)}: \"${dish.dinner.title}\", ${dish.dinner.portions} portion(s). Ingredients for all portions: " +
                "$ingredients. One portion now: ${now.calories.roundToInt()} kcal, ${now.protein.roundToInt()} g protein. " +
                "ONE portion should be: ${need.describe()}."
        }
        val prompt = """
            |${background(request, context)}

            |I checked these dinners against my targets myself (after the fixed meals and that day's snacks). Trust these numbers:
            |$dishLines

            |Fix each dish so ONE portion meets its target. Keep it the same dish and the same number of portions.
            |For protein, use more of its protein ingredient or add one that suits the dish and my rules (tofu, tempeh,
            |lentils, beans, chicken, fish, eggs, cheese...). Adjust starch or fat for calories, and add vegetables if
            |fruit/veg is short. List the ingredients for ALL portions and update the steps. Don't add snacks for protein;
            |only if fruit/veg is still short after dinner may you add one small fruit or vegetable as extraSnack.
        """.trimMargin()
        val raw = gemini.generateJson(prompt, fixSchema, temperature = 0.4)
        val answer = runCatching { json.decodeFromString(RawFixes.serializer(), raw) }
            .getOrElse { throw GeminiException("Couldn't understand Gemini's answer. Try again.") }
        val fixes = answer.dishes.associateBy { runCatching { LocalDate.parse(it.date.trim()) }.getOrNull() }
        val dishDates = dishes.map { it.date }.toSet()

        return days.map { day ->
            val fix = fixes[day.date]?.takeIf { day.date in dishDates } ?: return@map day
            val ingredients = fix.ingredients.mapNotNull { PlanNormalizer.item(it, day.date, request.groceryTrip) }
            val dinner = if (ingredients.isEmpty()) day.dinner
            else day.dinner.copy(ingredients = ingredients, steps = fix.steps.filter { it.isNotBlank() }.ifEmpty { day.dinner.steps })
            val extra = fix.extraSnack
                ?.let { PlanNormalizer.item(it, day.date, request.groceryTrip)?.toSnack() }
                ?.takeIf { it.fiveADayKind == FiveADayKind.FRUIT_VEG && day.snacks.size < PlanNormalizer.MAX_SNACKS }
                ?.takeIf { new -> day.snacks.none { InventoryMatcher.words(it.name) == InventoryMatcher.words(new.name) } }
            day.copy(dinner = dinner, snacks = day.snacks + listOfNotNull(extra))
        }
    }

    /** What one dinner portion should come to so [day] fits, given the fixed meals and that day's snacks. */
    private fun dinnerNeed(day: DayPlan, all: List<DayPlan>, c: PlanContext): DinnerNeed {
        val withoutDinner = TargetCheck.total(day.copy(dinner = PlannedDinner("", DinnerType.NO_COOK)), all, c)
        return DinnerNeed(
            calories = c.settings.calorieTarget?.let { (it - withoutDinner.calories).coerceAtLeast(0.0) },
            protein = c.settings.proteinTarget?.let { (it - withoutDinner.protein).coerceAtLeast(0.0) },
            fiveADay = (FiveADay.TARGET - withoutDinner.fiveADay).coerceAtLeast(0.0),
        )
    }

    /** The swap request's note on that day's snacks and what one dinner portion must come to. */
    private fun dinnerTarget(day: DayPlan, all: List<DayPlan>, c: PlanContext): String {
        val snacks = day.snacks.joinToString(", ") { "${it.name} ${formatQuantity(it.quantity)} ${it.unit}" }
        val snackLine = if (snacks.isEmpty()) "That day has no snacks." else "That day's snacks stay as they are: $snacks."
        return "$snackLine So that the day fits, ONE portion of this dinner should be: ${dinnerNeed(day, all, c).describe()}."
    }

    private fun describe(date: LocalDate) = "$date (${date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)})"

    /** Everything that's the same for every request: targets, fixed meals, rules, cooking, shopping, inventory. */
    private fun background(request: PlanRequest, c: PlanContext): String {
        val s = c.settings
        val fixedCalories = c.fixedMeals.sumOf { it.calories }
        val fixedProtein = c.fixedMeals.sumOf { it.protein }
        val targets = if (s.calorieTarget != null || s.proteinTarget != null) {
            val parts = listOfNotNull(
                s.calorieTarget?.let { "$it kcal" },
                s.proteinTarget?.let { "$it g protein" },
            ).joinToString(" and ")
            val left = listOfNotNull(
                s.calorieTarget?.let { "${(it - fixedCalories).roundToInt()} kcal" },
                s.proteinTarget?.let { "${(it - fixedProtein).roundToInt()} g protein" },
            ).joinToString(" and ")
            "My daily targets for the whole day: $parts. After the fixed meals, dinner + snacks must add up to " +
                "$left EVERY day: hit the protein target (not less) and stay within about 100 kcal of the calories. " +
                "Add up each day before answering and adjust the snacks until it fits."
        } else {
            "I haven't set calorie or protein targets; keep each day balanced and moderate."
        }
        val fixed = if (c.fixedMeals.isEmpty()) "None." else c.fixedMeals.joinToString("\n") {
            val fruitVeg = it.fiveADay?.let { p -> ", ${formatQuantity(Math.round(p * 10) / 10.0)} portions of fruit/veg" } ?: ""
            "- ${it.label}: about ${it.calories.roundToInt()} kcal, ${it.protein.roundToInt()} g protein$fruitVeg (${it.summary})"
        }
        val dinnerProtein = s.proteinTarget?.let { target ->
            val left = target - fixedProtein
            " One dinner portion must give at least ${(left * 0.8).roundToInt()} g protein (most of the ${left.roundToInt()} g " +
                "still needed after the fixed meals), so size its protein source generously."
        } ?: ""
        val snackStyle = s.snackStyle.trim().ifBlank { "a few small things, like a yogurt, a piece of fruit and a vegetable or two" }
        val rules = if (s.dietRules.isEmpty()) "- (none)" else s.dietRules.joinToString("\n") { "- $it" }
        val noCook = if (s.noCookDinner.isNotBlank()) {
            "My usual no-cook dinner is: ${s.noCookDinner.trim()}. Use it (with sensible amounts) unless that would break a rule."
        } else {
            "Suggest something ready in a few minutes without cooking."
        }
        val shopping = if (request.groceryTrip != null) {
            "I do my big grocery shop on ${describe(request.groceryTrip)}. From that day on, anything can be bought there " +
                "(source TRIP). Before it, use what I have (INVENTORY); a missing fresh item can come from a minimarket " +
                "(MINIMARKET), but keep that to a few small things."
        } else {
            "No big grocery trip in these days: use what I have (INVENTORY). A few small top-ups from a minimarket " +
                "(MINIMARKET) are fine if really needed."
        }
        val inventory = if (c.inventory.isEmpty()) "- (nothing)" else c.inventory.joinToString("\n") { item ->
            val date = item.bestBy?.let {
                val left = ChronoUnit.DAYS.between(c.today, it)
                ", best by ${if (item.bestByEstimated) "~" else ""}$it ($left days left)"
            } ?: ""
            val packs = Packs.describe(item)?.let { " ($it containers: use whole containers)" } ?: ""
            "- ${item.name}: ${formatQuantity(item.quantity)} ${item.unit}$packs, ${item.location.label}$date"
        }
        return """
            |You plan dinners and snacks for one person who lives in Israel and shops in Israeli supermarkets.
            |Today is ${describe(c.today)}.

            |$targets
            |Breakfast and lunch are fixed and already eaten every day; don't plan them:
            |$fixed

            |My diet rules, which every day must follow:
            |$rules

            |${FiveADay.RULES}
            |Count each day's portions, including the fixed meals, and reach at least ${FiveADay.TARGET}.

            |Dinner is the main meal and where the protein comes from.$dinnerProtein
            |Snacks are eaten alongside the lunch shake: $snackStyle. At most ${PlanNormalizer.MAX_SNACKS} small items, no
            |recipes. They're mainly for fruit and vegetables, never a way to make up protein or calories; that's dinner's job.

            |Cooking:
            |- On a day with time to cook, dinner is type COOK. It may make 2-3 portions so that the next days without time
              |eat the leftovers (type LEFTOVERS with leftoversFrom = the cooking date, no ingredients or steps). Leftovers
              |keep at most 3 days. On the cooking day, list the ingredients for ALL portions and set portions accordingly.
            |- On a day with no time to cook and no leftovers, dinner is type NO_COOK. $noCook
            |- Vary the dishes; steps are short and practical (3-8 steps), for a home cook.

            |Shopping: $shopping
            |Only use INVENTORY for items in my list below, no more than the amounts I have, with exactly their names.
            |Prefer what expires soonest so nothing goes to waste.

            |What I have:
            |$inventory

            |For every ingredient and snack give the amount, its calories and protein, and how it counts toward 5 A Day.
            |Items that come in containers (yogurts, cans, packs) should be planned in whole containers.
            |${if (request.notes.isNotBlank()) "My notes for this plan: ${request.notes.trim()}" else ""}
        """.trimMargin()
    }
}
