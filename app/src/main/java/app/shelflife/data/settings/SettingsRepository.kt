package app.shelflife.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

data class AppSettings(
    /** Calories the meal plan should add up to per day (null = not set yet). */
    val calorieTarget: Int? = null,
    /** Daily protein target in grams (null = not set yet). */
    val proteinTarget: Int? = null,
    /** Items whose best-by is within this many days show up under "Use soon". */
    val expiringSoonDays: Int = 3,
    /** Free-text rules passed to Gemini when planning, e.g. "No egg whites". */
    val dietRules: List<String> = emptyList(),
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
        geminiApiKey = this[Keys.apiKey] ?: "",
        geminiModel = this[Keys.model]?.takeIf { it.isNotBlank() } ?: AppSettings.DEFAULT_MODEL,
    )

    suspend fun save(s: AppSettings) {
        context.dataStore.edit { p ->
            if (s.calorieTarget != null) p[Keys.calories] = s.calorieTarget else p.remove(Keys.calories)
            if (s.proteinTarget != null) p[Keys.protein] = s.proteinTarget else p.remove(Keys.protein)
            p[Keys.soonDays] = s.expiringSoonDays
            p[Keys.rules] = Json.encodeToString(rulesSerializer, s.dietRules)
            p[Keys.apiKey] = s.geminiApiKey.trim()
            p[Keys.model] = s.geminiModel.trim()
        }
    }
}
