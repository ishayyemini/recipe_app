package app.shelflife.ui.meals

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.shelflife.data.db.MealDao
import app.shelflife.data.db.MealType
import app.shelflife.data.db.TemplateIngredient
import app.shelflife.data.food.FoodCatalog
import app.shelflife.data.food.FoodLinker
import app.shelflife.data.gemini.GeminiException
import app.shelflife.data.gemini.IngredientAmount
import app.shelflife.data.gemini.MealEstimator
import app.shelflife.data.settings.SettingsRepository
import app.shelflife.ui.container
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** True when the user hasn't entered macros and Gemini hasn't estimated them yet. */
val TemplateIngredient.macrosMissing get() = calories == 0.0 && protein == 0.0 && !macrosEstimated

/** Not matched to a catalog food yet (or still missing numbers). */
val TemplateIngredient.needsEstimate get() = foodRef == null || macrosMissing || fiveADayKind == null

/** Edits a fixed meal's ingredients. Changes are saved straight away. */
class TemplateViewModel(
    savedState: SavedStateHandle,
    private val dao: MealDao,
    private val estimator: MealEstimator,
    private val settings: SettingsRepository,
    private val foods: FoodCatalog,
    private val linker: FoodLinker,
) : ViewModel() {
    val meal = MealType.valueOf(savedState.get<String>("meal") ?: MealType.BREAKFAST.name)

    val ingredients: StateFlow<List<TemplateIngredient>?> =
        dao.observeTemplate(meal).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Shake only: grams of fruit in a usual shake (saved as you type). */
    var fruitGrams by mutableStateOf("")
        private set

    init {
        if (meal == MealType.SHAKE) viewModelScope.launch {
            fruitGrams = settings.settings.first().shakeFruitGrams?.toString() ?: ""
        }
    }

    fun changeFruitGrams(text: String) {
        fruitGrams = text.filter(Char::isDigit).take(4)
        val grams = fruitGrams.toIntOrNull()?.takeIf { it > 0 }
        viewModelScope.launch { settings.update { it.copy(shakeFruitGrams = grams) } }
    }

    var estimating by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Saves an ingredient with its numbers calculated from the food it's matched to. */
    fun save(existing: TemplateIngredient?, input: IngredientInput) = viewModelScope.launch {
        val food = foods.get(input.foodRef)
        val n = food?.let { foods.nutrition(it, input.quantity, input.unit, input.gramsPerUnit) }
        val base = existing ?: TemplateIngredient(meal = meal, name = "", quantity = 1.0, unit = "g", calories = 0.0, protein = 0.0)
        dao.upsertIngredient(
            base.copy(
                name = input.name,
                quantity = input.quantity,
                unit = input.unit,
                foodRef = input.foodRef,
                calories = n?.calories ?: 0.0,
                protein = n?.protein ?: 0.0,
                macrosEstimated = food?.estimated ?: false,
                fiveADayKind = n?.fiveADayKind,
                fiveADay = n?.fiveADay,
            ),
        )
    }

    fun delete(ingredient: TemplateIngredient) = viewModelScope.launch { dao.deleteIngredient(ingredient) }

    /**
     * Links ingredients that aren't matched to a food yet (older ones). Ones that match nothing keep
     * their numbers, or get Gemini's estimate if they have none; the screen marks them as unmatched.
     */
    fun estimateMissing() {
        val unlinked = ingredients.value.orEmpty().filter { it.needsEstimate }
        if (unlinked.isEmpty() || estimating) return
        estimating = true
        viewModelScope.launch {
            try {
                val linked = linker.linkTemplate(unlinked)
                val stillMissing = linked.filter { it.foodRef == null && (it.macrosMissing || it.fiveADayKind == null) }
                val guesses = estimator.estimateMacros(stillMissing.map { IngredientAmount(it.name, it.quantity, it.unit) })
                val guessed = stillMissing.zip(guesses).associate { (ing, m) ->
                    ing.id to ing.copy(
                        calories = if (ing.macrosMissing) m.calories else ing.calories,
                        protein = if (ing.macrosMissing) m.protein else ing.protein,
                        macrosEstimated = ing.macrosEstimated || ing.macrosMissing,
                        fiveADayKind = m.fiveADayKind,
                        fiveADay = m.fiveADay,
                    )
                }
                dao.upsertIngredients(linked.map { guessed[it.id] ?: it })
            } catch (e: GeminiException) {
                error = e.message
            } finally {
                estimating = false
            }
        }
    }

    fun dismissError() {
        error = null
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { TemplateViewModel(
                    createSavedStateHandle(), container.mealDao, container.mealEstimator, container.settings,
                    container.foods, container.foodLinker,
                ) }
        }
    }
}
