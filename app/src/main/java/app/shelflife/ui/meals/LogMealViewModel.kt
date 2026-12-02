package app.shelflife.ui.meals

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.shelflife.data.db.InventoryDao
import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.MealDao
import app.shelflife.data.db.MealLogEntry
import app.shelflife.data.db.MealType
import app.shelflife.data.food.FoodCatalog
import app.shelflife.data.gemini.GeminiException
import app.shelflife.data.gemini.IngredientAmount
import app.shelflife.data.gemini.MealEstimator
import app.shelflife.data.meals.Deduction
import app.shelflife.data.meals.FiveADay
import app.shelflife.data.meals.FiveADayKind
import app.shelflife.data.meals.FiveADayPart
import app.shelflife.data.meals.FrozenFruit
import app.shelflife.data.meals.InventoryMatcher
import app.shelflife.data.meals.MealRepository
import app.shelflife.data.plan.DinnerType
import app.shelflife.data.plan.PlanDao
import app.shelflife.data.plan.PlannedIngredient
import app.shelflife.data.plan.toIngredient
import app.shelflife.data.plan.toDayPlan
import app.shelflife.ui.common.formatQuantity
import app.shelflife.ui.container
import app.shelflife.util.ImageUtils
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

/** One ingredient of the meal being logged. */
data class LogLine(
    val key: Int,
    val name: String,
    val quantity: String,
    val unit: String,
    /** Macros per 1 [unit], so they follow edits to [quantity]. Null until known. */
    val caloriesPerUnit: Double?,
    val proteinPerUnit: Double?,
    val estimated: Boolean,
    /** The inventory item this comes out of, or null to leave the inventory alone. */
    val itemId: Long? = null,
    /** How much of the item to take, in the item's unit. Only used when the units don't convert. */
    val manualAmount: String = "",
    /** How it counts toward 5 A Day, and portions per 1 [unit]. Null until estimated. */
    val fiveADayKind: FiveADayKind? = null,
    val fiveADayPerUnit: Double? = null,
    /** The catalog food it is (FoodRef); null = not matched yet, so its numbers are only an estimate. */
    val foodRef: String? = null,
) {
    val qty get() = quantity.toDoubleOrNull()?.takeIf { it > 0 } ?: 0.0
    val macrosKnown get() = caloriesPerUnit != null && proteinPerUnit != null
    val calories get() = (caloriesPerUnit ?: 0.0) * qty
    val protein get() = (proteinPerUnit ?: 0.0) * qty
    val fiveADayPart get() = fiveADayKind?.let { FiveADayPart(it, (fiveADayPerUnit ?: 0.0) * qty) }
    /** Not matched to a food yet, or still missing numbers. */
    val needsEstimate get() = foodRef == null || !macrosKnown || fiveADayKind == null
}

class LogMealViewModel(
    savedState: SavedStateHandle,
    private val mealDao: MealDao,
    private val inventoryDao: InventoryDao,
    private val repository: MealRepository,
    private val estimator: MealEstimator,
    private val planDao: PlanDao,
    private val foods: FoodCatalog,
) : ViewModel() {
    val meal = MealType.valueOf(savedState.get<String>("meal") ?: MealType.SNACK.name)
    /** Logging a meal from the plan: its day's row id, and which snack (or -1 for dinner). */
    private val planDayId: Long = savedState["planDay"] ?: 0L
    private val snackIndex: Int = savedState["snack"] ?: -1

    /** A cooked dish makes several portions: all ingredients leave the inventory, but you eat one. */
    var portions by mutableStateOf(1)
        private set
    /** The planned dish's name, used as the log entry's title. */
    private var title: String? = null
    /** Explains what logging a planned meal does, e.g. for leftovers. */
    var note by mutableStateOf<String?>(null)
        private set

    val lines = mutableStateListOf<LogLine>()
    var inventory by mutableStateOf<List<InventoryItem>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set
    var templateEmpty by mutableStateOf(false)
        private set
    /** What Gemini is busy with, shown next to a spinner; null when idle. */
    var working by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var nextKey = 0

    init {
        viewModelScope.launch {
            inventory = inventoryDao.getAll()
            if (planDayId != 0L) loadPlanned()
            if (meal.hasTemplate) {
                val template = mealDao.getTemplate(meal)
                templateEmpty = template.isEmpty()
                template.forEach { ing ->
                    val missing = ing.calories == 0.0 && ing.protein == 0.0 && !ing.macrosEstimated
                    addLine(
                        name = ing.name,
                        quantity = ing.quantity,
                        unit = ing.unit,
                        caloriesPerUnit = if (missing) null else ing.calories / ing.quantity,
                        proteinPerUnit = if (missing) null else ing.protein / ing.quantity,
                        estimated = ing.macrosEstimated,
                        fiveADayKind = ing.fiveADayKind,
                        fiveADayPerUnit = ing.fiveADay?.div(ing.quantity),
                        foodRef = ing.foodRef,
                    )
                }
            }
            loaded = true
        }
    }

    /** Fills the lines from the plan: tonight's dinner (or leftovers) or one of the day's snacks. */
    private suspend fun loadPlanned() {
        val row = planDao.getDay(planDayId) ?: return
        val day = row.toDayPlan()
        if (snackIndex >= 0) {
            val snack = day.snacks.getOrNull(snackIndex) ?: return
            addPlanned(snack.toIngredient())
            return
        }
        val dinner = day.dinner
        title = dinner.title
        when (dinner.type) {
            DinnerType.LEFTOVERS -> {
                val cooked = planDao.getDays(row.planId).map { it.toDayPlan() }
                    .firstOrNull { it.date.toString() == dinner.leftoversFrom }?.dinner
                note = "Leftovers: these were taken out of the inventory when you logged the cooking day."
                // One portion's worth, with nothing taken from the inventory again.
                cooked?.ingredients?.forEach { ing -> addPlanned(ing, ing.quantity / cooked.portions, match = false) }
            }
            else -> {
                portions = dinner.portions.coerceAtLeast(1)
                if (portions > 1) {
                    note = "You're cooking $portions portions: everything below leaves the inventory now, " +
                        "and one portion counts toward today. The rest are planned as leftovers."
                }
                dinner.ingredients.forEach { addPlanned(it) }
            }
        }
    }

    /** Adds [quantity] of a planned item; its macros and 5 A Day portions scale per unit. */
    private fun addPlanned(i: PlannedIngredient, quantity: Double = i.quantity, match: Boolean = true) = addLine(
        name = i.name,
        quantity = quantity,
        unit = i.unit,
        caloriesPerUnit = i.calories / i.quantity,
        proteinPerUnit = i.protein / i.quantity,
        estimated = i.foodRef == null,
        match = match,
        fiveADayKind = i.fiveADayKind,
        fiveADayPerUnit = i.fiveADay / i.quantity,
        foodRef = i.foodRef,
    )

    private fun addLine(
        name: String,
        quantity: Double,
        unit: String,
        caloriesPerUnit: Double?,
        proteinPerUnit: Double?,
        estimated: Boolean,
        match: Boolean = true,
        fiveADayKind: FiveADayKind? = null,
        fiveADayPerUnit: Double? = null,
        foodRef: String? = null,
    ) {
        lines.add(
            LogLine(
                key = nextKey++,
                name = name,
                quantity = formatQuantity(quantity),
                unit = unit,
                caloriesPerUnit = caloriesPerUnit,
                proteinPerUnit = proteinPerUnit,
                estimated = estimated,
                fiveADayKind = fiveADayKind,
                fiveADayPerUnit = fiveADayPerUnit,
                foodRef = foodRef,
                itemId = if (match) InventoryMatcher.candidates(name, unit, inventory).firstOrNull()?.id else null,
            ),
        )
    }

    /** Per-unit numbers for [input], calculated from its food. */
    private suspend fun perUnit(input: IngredientInput): LogLine {
        val food = foods.get(input.foodRef)
        val n = food?.let { foods.nutrition(it, input.quantity, input.unit, input.gramsPerUnit) }
        return LogLine(
            key = -1,
            name = input.name,
            quantity = formatQuantity(input.quantity),
            unit = input.unit,
            caloriesPerUnit = n?.calories?.div(input.quantity),
            proteinPerUnit = n?.protein?.div(input.quantity),
            estimated = food?.estimated ?: true,
            fiveADayKind = n?.fiveADayKind,
            fiveADayPerUnit = n?.fiveADay?.div(input.quantity),
            foodRef = input.foodRef,
        )
    }

    fun add(input: IngredientInput) = viewModelScope.launch {
        val line = perUnit(input)
        lines.add(
            line.copy(
                key = nextKey++,
                itemId = InventoryMatcher.candidates(input.name, input.unit, inventory).firstOrNull()?.id,
            ),
        )
    }

    /** Applies the dialog's edits to an existing line; its numbers come from the (possibly new) food. */
    fun edit(key: Int, input: IngredientInput) = viewModelScope.launch {
        val fresh = perUnit(input)
        update(key) { line ->
            val renamed = line.name != input.name || line.unit != input.unit
            fresh.copy(
                key = line.key,
                itemId = if (renamed) InventoryMatcher.candidates(input.name, input.unit, inventory).firstOrNull()?.id else line.itemId,
                manualAmount = line.manualAmount,
            )
        }
    }

    fun update(key: Int, change: (LogLine) -> LogLine) {
        val i = lines.indexOfFirst { it.key == key }
        if (i >= 0) lines[i] = change(lines[i])
    }

    fun remove(key: Int) {
        lines.removeAll { it.key == key }
    }

    fun item(id: Long?) = id?.let { i -> inventory.firstOrNull { it.id == i } }

    /** Inventory items to offer for [line]: likely matches first, then everything else. */
    fun choicesFor(line: LogLine): Pair<List<InventoryItem>, List<InventoryItem>> {
        val matches = InventoryMatcher.candidates(line.name, line.unit, inventory)
        return matches to inventory.filter { it !in matches }.sortedBy { it.name.lowercase() }
    }

    /** How much of the chosen item this line uses up, in that item's unit; null when the units don't compare. */
    fun autoAmount(line: LogLine): Double? = item(line.itemId)?.let { InventoryMatcher.amountToTake(line.qty, line.unit, it) }

    /** What counts toward today: one portion of everything listed. */
    val calories get() = lines.sumOf { it.calories } / portions
    val protein get() = lines.sumOf { it.protein } / portions
    val anyEstimated get() = lines.any { it.estimated }
    val anyMissing get() = lines.any { !it.macrosKnown }
    val anyNeedsEstimate get() = lines.any { it.needsEstimate }
    /** 5 A Day portions in what you eat (one portion of a multi-portion dish), juice and pulses capped. */
    val fiveADay get() = FiveADay.dayTotal(lines.mapNotNull { it.fiveADayPart }) / portions
    val canSave get() = loaded && working == null && lines.isNotEmpty() && lines.all { it.qty > 0 }

    fun estimateMissing() {
        val missing = lines.filter { it.needsEstimate && it.qty > 0 }
        if (missing.isEmpty() || working != null) return
        runGemini("Estimating…") {
            val estimates = estimator.estimateMacros(missing.map { IngredientAmount(it.name, it.qty, it.unit) })
            missing.zip(estimates).forEach { (line, m) ->
                update(line.key) {
                    // A matched food's numbers replace any estimate; an unmatched line only fills what's missing.
                    val withMacros = if (it.macrosKnown && m.foodRef == null) it
                    else it.copy(caloriesPerUnit = m.calories / line.qty, proteinPerUnit = m.protein / line.qty, estimated = m.estimated)
                    withMacros.copy(fiveADayKind = m.fiveADayKind, fiveADayPerUnit = m.fiveADay / line.qty, foodRef = m.foodRef ?: it.foodRef)
                }
            }
        }
    }

    /** Reads the fruit off a blender photo and adds it as estimated lines. */
    fun addFruitFromPhoto(context: Context, uri: Uri) {
        if (working != null) return
        val appContext = context.applicationContext
        runGemini("Looking at your blender…") {
            val photo = try {
                ImageUtils.loadForUpload(appContext, uri, maxSide = 1536)
            } catch (e: Exception) {
                throw GeminiException("Couldn't load that photo.")
            }
            val freezerFruit = inventory.filter(FrozenFruit::isFrozenFruit).map { it.name }.distinct()
            val fruits = estimator.estimateBlenderFruit(photo, freezerFruit)
            if (fruits.isEmpty()) throw GeminiException("Gemini didn't see any fruit in that photo.")
            // Gemini only judges how much fruit; its nutrition comes from the matched food where there is one.
            val grams = fruits.map { it.grams.roundToInt().toDouble().coerceAtLeast(1.0) }
            val known = estimator.estimateMacros(fruits.zip(grams) { f, g -> IngredientAmount(f.name, g, "g") })
            fruits.forEachIndexed { i, f ->
                val m = known[i].takeIf { it.foodRef != null }
                addLine(
                    name = f.name,
                    quantity = grams[i],
                    unit = "g",
                    caloriesPerUnit = (m?.calories?.div(grams[i])) ?: (f.calories / f.grams),
                    proteinPerUnit = (m?.protein?.div(grams[i])) ?: (f.protein / f.grams),
                    estimated = m == null,
                    // Fruit by definition: 80 g is a portion.
                    fiveADayKind = FiveADayKind.FRUIT_VEG,
                    fiveADayPerUnit = 1 / 80.0,
                    foodRef = m?.foodRef,
                )
            }
        }
    }

    private fun runGemini(label: String, block: suspend () -> Unit) {
        working = label
        error = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: GeminiException) {
                error = e.message
            } finally {
                working = null
            }
        }
    }

    fun dismissError() {
        error = null
    }

    fun save(onDone: () -> Unit) {
        if (!canSave) return
        val entry = MealLogEntry(
            date = LocalDate.now(),
            meal = meal,
            summary = listOfNotNull(
                title?.let { if (portions > 1) "$it (1 of $portions portions)" else it },
                lines.joinToString(", ") { "${it.name} ${it.quantity} ${it.unit}" },
            ).joinToString(": "),
            calories = calories,
            protein = protein,
            estimated = anyEstimated,
            fiveADay = fiveADay,
        )
        val deductions = lines.mapNotNull { line ->
            val id = line.itemId ?: return@mapNotNull null
            val amount = autoAmount(line) ?: line.manualAmount.toDoubleOrNull() ?: return@mapNotNull null
            Deduction(id, amount)
        }
        working = "Saving…"
        viewModelScope.launch {
            repository.logMeal(entry, deductions)
            onDone()
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val c = container
                LogMealViewModel(createSavedStateHandle(), c.mealDao, c.inventoryDao, c.mealRepository, c.mealEstimator, c.planDao, c.foods)
            }
        }
    }
}
