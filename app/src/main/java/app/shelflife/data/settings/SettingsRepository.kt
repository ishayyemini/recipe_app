package app.shelflife.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.DayOfWeek

data class AppSettings(
    /** Calories the meal plan should add up to per day (null = not set yet). */
    val calorieTarget: Int? = null,
    /** Daily protein target in grams (null = not set yet). */
    val proteinTarget: Int? = null,
    /** Items whose best-by is within this many days show up under "Use soon". */
    val expiringSoonDays: Int = 3,
    /** Free-text rules passed to Gemini when planning, e.g. "No egg whites". */
    val dietRules: List<String> = emptyList(),
    /** How many days a new meal plan covers by default. */
    val planDays: Int = 4,
    /** Weekdays you usually have time to cook dinner; prefilled when making a plan. */
    val cookingDays: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    /** What you eat on a no-time day without leftovers, e.g. "Raw tofu with seaweed". Blank = let Gemini suggest. */
    val noCookDinner: String = "",
    /** What snacks look like, in the user's words (they're eaten with the lunch shake). Blank = a sensible default. */
    val snackStyle: String = "",
    /** Weekday of the usual big grocery trip, prefilled when making a plan (null = none). */
    val groceryDay: DayOfWeek? = null,
    /** Grams of fruit in a usual lunch shake, so plans can count it before shakes are logged. */
    val shakeFruitGrams: Int? = null,
    /** Evening notification when the freezer is running out of shake fruit. */
    val fruitReminderEnabled: Boolean = false,
    /** Hour of the day (0-23) the reminder check runs. */
    val fruitReminderHour: Int = 20,
    /** Remind when the frozen fruit left weighs less than this. */
    val frozenFruitLowGrams: Int = 500,
    val geminiApiKey: String = "",
    val geminiModel: String = DEFAULT_MODEL,
) {
    companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash"
    }
}

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val calories = intPreferencesKey("calorie_target")
        val protein = intPreferencesKey("protein_target")
        val soonDays = intPreferencesKey("expiring_soon_days")
        val rules = stringPreferencesKey("diet_rules_json")
        val planDays = intPreferencesKey("plan_days")
        val cookingDays = stringPreferencesKey("cooking_days")
        val noCookDinner = stringPreferencesKey("no_cook_dinner")
        val groceryDay = stringPreferencesKey("grocery_day")
        val snackStyle = stringPreferencesKey("snack_style")
        val shakeFruit = intPreferencesKey("shake_fruit_grams")
        val fruitReminder = booleanPreferencesKey("fruit_reminder_enabled")
        val fruitReminderHour = intPreferencesKey("fruit_reminder_hour")
        val fruitLowGrams = intPreferencesKey("frozen_fruit_low_grams")
        val apiKey = stringPreferencesKey("gemini_api_key")
        val model = stringPreferencesKey("gemini_model")
    }

    private val rulesSerializer = ListSerializer(String.serializer())

    val settings: Flow<AppSettings> = context.dataStore.data.map { p -> p.toSettings() }

    private fun Preferences.toSettings() = AppSettings(
        calorieTarget = this[Keys.calories],
        proteinTarget = this[Keys.protein],
        expiringSoonDays = this[Keys.soonDays] ?: 3,
        dietRules = this[Keys.rules]
            ?.let { runCatching { Json.decodeFromString(rulesSerializer, it) }.getOrNull() }
            ?: emptyList(),
        planDays = this[Keys.planDays] ?: 4,
        // Stored as "MONDAY,TUESDAY"; an empty string means "no cooking days", a missing key means all.
        cookingDays = this[Keys.cookingDays]
            ?.split(',')?.mapNotNull { n -> DayOfWeek.entries.firstOrNull { it.name == n } }?.toSet()
            ?: DayOfWeek.entries.toSet(),
        noCookDinner = this[Keys.noCookDinner] ?: "",
        snackStyle = this[Keys.snackStyle] ?: "",
        groceryDay = this[Keys.groceryDay]?.let { n -> DayOfWeek.entries.firstOrNull { it.name == n } },
        shakeFruitGrams = this[Keys.shakeFruit],
        fruitReminderEnabled = this[Keys.fruitReminder] ?: false,
        fruitReminderHour = this[Keys.fruitReminderHour] ?: 20,
        frozenFruitLowGrams = this[Keys.fruitLowGrams] ?: 500,
        geminiApiKey = this[Keys.apiKey] ?: "",
        geminiModel = this[Keys.model]?.takeIf { it.isNotBlank() } ?: AppSettings.DEFAULT_MODEL,
    )

    private val updates = Mutex()

    /** Changes some settings, keeping the rest as they are. One at a time, so quick edits can't overwrite each other. */
    suspend fun update(change: (AppSettings) -> AppSettings) = updates.withLock { save(change(settings.first())) }

    suspend fun save(s: AppSettings) {
        context.dataStore.edit { p ->
            if (s.calorieTarget != null) p[Keys.calories] = s.calorieTarget else p.remove(Keys.calories)
            if (s.proteinTarget != null) p[Keys.protein] = s.proteinTarget else p.remove(Keys.protein)
            p[Keys.soonDays] = s.expiringSoonDays
            p[Keys.rules] = Json.encodeToString(rulesSerializer, s.dietRules)
            p[Keys.planDays] = s.planDays
            p[Keys.cookingDays] = s.cookingDays.joinToString(",") { it.name }
            p[Keys.noCookDinner] = s.noCookDinner.trim()
            p[Keys.snackStyle] = s.snackStyle.trim()
            if (s.groceryDay != null) p[Keys.groceryDay] = s.groceryDay.name else p.remove(Keys.groceryDay)
            if (s.shakeFruitGrams != null) p[Keys.shakeFruit] = s.shakeFruitGrams else p.remove(Keys.shakeFruit)
            p[Keys.fruitReminder] = s.fruitReminderEnabled
            p[Keys.fruitReminderHour] = s.fruitReminderHour
            p[Keys.fruitLowGrams] = s.frozenFruitLowGrams
            p[Keys.apiKey] = s.geminiApiKey.trim()
            p[Keys.model] = s.geminiModel.trim()
        }
    }
}
