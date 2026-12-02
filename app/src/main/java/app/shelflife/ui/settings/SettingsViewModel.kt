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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.DayOfWeek

/** Editable copy of the settings; written back when the user taps Save. */
class SettingsViewModel(private val repo: SettingsRepository) : ViewModel() {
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
            fruitReminder = s.fruitReminderEnabled
            reminderHour = s.fruitReminderHour.toString()
            fruitLowGrams = s.frozenFruitLowGrams.toString()
            apiKey = s.geminiApiKey
            model = s.geminiModel
            loaded = true
        }
    }

    fun addRule(text: String) {
        val t = text.trim()
        if (t.isNotEmpty() && t !in rules) rules.add(t)
    }

    fun removeRule(index: Int) {
        rules.removeAt(index)
    }

    /** Only what this screen shows changes; other settings (e.g. the shake's fruit) are kept. */
    fun save() = viewModelScope.launch {
        repo.update { current ->
            current.copy(
                calorieTarget = calories.toIntOrNull()?.takeIf { it > 0 },
                proteinTarget = protein.toIntOrNull()?.takeIf { it > 0 },
                expiringSoonDays = soonDays.toIntOrNull()?.coerceIn(0, 30) ?: 3,
                dietRules = rules.toList(),
                planDays = planDays.toIntOrNull()?.coerceIn(1, 7) ?: 4,
                cookingDays = cookingDays,
                noCookDinner = noCookDinner,
                groceryDay = groceryDay,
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
            initializer { SettingsViewModel(container.settings) }
        }
    }
}
