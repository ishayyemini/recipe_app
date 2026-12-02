package app.shelflife.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import app.shelflife.data.meals.FiveADayKind
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

enum class MealType(val label: String, val hasTemplate: Boolean) {
    BREAKFAST("Breakfast", hasTemplate = true),
    SHAKE("Lunch shake", hasTemplate = true),
    SNACK("Snack", hasTemplate = false),
    DINNER("Dinner", hasTemplate = false),
}

/** One ingredient of a fixed meal (breakfast, or the base of the shake). Macros are for [quantity]. */
@Entity(tableName = "template_ingredients")
data class TemplateIngredient(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val meal: MealType,
    val name: String,
    val quantity: Double,
    /** One of [Units.ALL]. */
    val unit: String,
    val calories: Double,
    val protein: Double,
    /** True when Gemini filled in the macros rather than the user. */
    val macrosEstimated: Boolean = false,
    /** How it counts toward 5 A Day, and its portions for [quantity]. Null until estimated. */
    val fiveADayKind: FiveADayKind? = null,
    val fiveADay: Double? = null,
    /** The catalog food this is (FoodRef); its macros above are calculated from it. Null until matched. */
    val foodRef: String? = null,
)

/** A meal eaten on [date], with its totals. Counts toward that day's targets. */
@Entity(tableName = "meal_log", indices = [Index("date")])
data class MealLogEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    val meal: MealType,
    /** Human-readable ingredient list, e.g. "Oats 50 g, Milk 200 ml". */
    val summary: String,
    val calories: Double,
    val protein: Double,
    /** True when any of the macros came from a Gemini estimate. */
    val estimated: Boolean = false,
    /** 5 A Day portions in this meal (juice and pulses capped at 1). Null for meals logged before it was tracked. */
    val fiveADay: Double? = null,
)

@Dao
interface MealDao {
    @Query("SELECT * FROM template_ingredients WHERE meal = :meal ORDER BY id")
    fun observeTemplate(meal: MealType): Flow<List<TemplateIngredient>>

    @Query("SELECT * FROM template_ingredients WHERE meal = :meal ORDER BY id")
    suspend fun getTemplate(meal: MealType): List<TemplateIngredient>

    @Upsert
    suspend fun upsertIngredient(ingredient: TemplateIngredient)

    @Upsert
    suspend fun upsertIngredients(ingredients: List<TemplateIngredient>)

    @Delete
    suspend fun deleteIngredient(ingredient: TemplateIngredient)

    @Query("SELECT * FROM meal_log WHERE date = :date ORDER BY id")
    fun observeLog(date: LocalDate): Flow<List<MealLogEntry>>

    @Query("SELECT * FROM meal_log WHERE meal = :meal AND date >= :since")
    suspend fun logSince(meal: MealType, since: LocalDate): List<MealLogEntry>

    @Insert
    suspend fun insertLog(entry: MealLogEntry)

    @Delete
    suspend fun deleteLog(entry: MealLogEntry)
}
