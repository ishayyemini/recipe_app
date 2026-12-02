package app.shelflife.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.shelflife.data.settings.AppSettings
import app.shelflife.data.settings.SettingsRepository
import app.shelflife.ui.container
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.time.DayOfWeek

/** Editable copy of the settings, saved automatically shortly after each change and when leaving. */
@OptIn(FlowPreview::class)
class SettingsViewModel(private val repo: SettingsRepository, private val appScope: CoroutineScope) : ViewModel() {
    /** True while a change hasn't been written yet. */
    private var pending = false

    var loaded by mutableStateOf(false)
        private set
    var calories by mutableStateOf("")
    var protein by mutableStateOf("")
    var soonDays by mutableStateOf("3")
    val rules = mutableStateListOf<String>()
    var planDays by mutableStateOf("4")
    var cookingDays by mutableStateOf(DayOfWeek.entries.toSet())
    var noCookDinner by mutableStateOf("")
    var groceryDay by mutableStateOf<DayOfWeek?>(null)
    var snackStyle by mutableStateOf("")
    var fruitReminder by mutableStateOf(false)
    var reminderHour by mutableStateOf("20")
    var fruitLowGrams by mutableStateOf("500")
    var apiKey by mutableStateOf("")
    var model by mutableStateOf(AppSettings.DEFAULT_MODEL)

    init {
        viewModelScope.launch {
            val s = repo.settings.first()
            calories = s.calorieTarget?.toString() ?: ""
            protein = s.proteinTarget?.toString() ?: ""
            soonDays = s.expiringSoonDays.toString()
            rules.addAll(s.dietRules)
            planDays = s.planDays.toString()
            cookingDays = s.cookingDays
            noCookDinner = s.noCookDinner
            groceryDay = s.groceryDay
            snackStyle = s.snackStyle
            fruitReminder = s.fruitReminderEnabled
            reminderHour = s.fruitReminderHour.toString()
            fruitLowGrams = s.frozenFruitLowGrams.toString()
            apiKey = s.geminiApiKey
            model = s.geminiModel
            loaded = true

            // Every field is read here, so any edit emits; wait for a pause in typing before saving.
            snapshotFlow { listOf(calories, protein, soonDays, rules.toList(), planDays, cookingDays, noCookDinner,
                groceryDay, snackStyle, fruitReminder, reminderHour, fruitLowGrams, apiKey, model) }
                .drop(1)
                .onEach { pending = true }
                .debounce(500)
                .collect { save() }
        }
    }

    override fun onCleared() {
        if (pending) save()
    }

    fun addRule(text: String) {
        val t = text.trim()
        if (t.isNotEmpty() && t !in rules) rules.add(t)
    }

    fun removeRule(index: Int) {
        rules.removeAt(index)
    }

    /**
     * Only what this screen shows changes; other settings (e.g. the shake's fruit) are kept.
     * Runs in the app scope so it completes even if the screen is closing.
     */
    private fun save() {
        pending = false
        val edited = snapshot()
        appScope.launch { repo.update(edited) }
    }

    /** The screen's values applied to [current], read now (not later, on another thread). */
    private fun snapshot(): (AppSettings) -> AppSettings {
        val calories = calories; val protein = protein; val soonDays = soonDays; val rules = rules.toList()
        val planDays = planDays; val cookingDays = cookingDays; val noCookDinner = noCookDinner
        val groceryDay = groceryDay; val snackStyle = snackStyle; val fruitReminder = fruitReminder; val reminderHour = reminderHour
        val fruitLowGrams = fruitLowGrams; val apiKey = apiKey; val model = model
        return { current ->
            current.copy(
                calorieTarget = calories.toIntOrNull()?.takeIf { it > 0 },
                proteinTarget = protein.toIntOrNull()?.takeIf { it > 0 },
                expiringSoonDays = soonDays.toIntOrNull()?.coerceIn(0, 30) ?: 3,
                dietRules = rules,
                planDays = planDays.toIntOrNull()?.coerceIn(1, 7) ?: 4,
                cookingDays = cookingDays,
                noCookDinner = noCookDinner,
                groceryDay = groceryDay,
                snackStyle = snackStyle,
                fruitReminderEnabled = fruitReminder,
                fruitReminderHour = reminderHour.toIntOrNull()?.coerceIn(0, 23) ?: 20,
                frozenFruitLowGrams = fruitLowGrams.toIntOrNull() ?: 500,
                geminiApiKey = apiKey,
                geminiModel = model,
            )
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { SettingsViewModel(container.settings, container.appScope) }
        }
    }
}
