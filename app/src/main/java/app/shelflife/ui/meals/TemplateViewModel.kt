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

/** Macros or the 5 A Day count still need a Gemini estimate. */
val TemplateIngredient.needsEstimate get() = macrosMissing || fiveADayKind == null

/** Edits a fixed meal's ingredients. Changes are saved straight away. */
class TemplateViewModel(
    savedState: SavedStateHandle,
    private val dao: MealDao,
    private val estimator: MealEstimator,
    private val settings: SettingsRepository,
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

    fun save(existing: TemplateIngredient?, input: IngredientInput) = viewModelScope.launch {
        val base = existing ?: TemplateIngredient(meal = meal, name = "", quantity = 1.0, unit = "g", calories = 0.0, protein = 0.0)
        val updated = if (input.macrosEdited || existing == null) {
            base.copy(calories = input.calories ?: 0.0, protein = input.protein ?: 0.0, macrosEstimated = false)
        } else {
            // Same food, new amount: scale the macros instead of throwing them away.
            val scale = input.quantity / existing.quantity
            base.copy(calories = base.calories * scale, protein = base.protein * scale)
        }
        // A different food needs a new 5 A Day estimate; the same food just scales with the amount.
        val sameFood = existing != null && existing.name == input.name && existing.unit == input.unit
        val fiveADay = if (sameFood) updated.fiveADay?.times(input.quantity / existing!!.quantity) else null
        dao.upsertIngredient(
            updated.copy(
                name = input.name,
                quantity = input.quantity,
                unit = input.unit,
                fiveADayKind = if (sameFood) updated.fiveADayKind else null,
                fiveADay = fiveADay,
            ),
        )
    }

    fun delete(ingredient: TemplateIngredient) = viewModelScope.launch { dao.deleteIngredient(ingredient) }

    /** Asks Gemini for the macros the user left blank. */
    fun estimateMissing() {
        val missing = ingredients.value.orEmpty().filter { it.needsEstimate }
        if (missing.isEmpty() || estimating) return
        estimating = true
        viewModelScope.launch {
            try {
                val macros = estimator.estimateMacros(missing.map { IngredientAmount(it.name, it.quantity, it.unit) })
                dao.upsertIngredients(
                    missing.zip(macros) { ing, m ->
                        // Keep macros the user typed in; only fill what's missing.
                        val withMacros = if (ing.macrosMissing) ing.copy(calories = m.calories, protein = m.protein, macrosEstimated = true) else ing
                        withMacros.copy(fiveADayKind = m.fiveADayKind, fiveADay = m.fiveADay)
                    },
                )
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
            initializer { TemplateViewModel(createSavedStateHandle(), container.mealDao, container.mealEstimator, container.settings) }
        }
    }
}
