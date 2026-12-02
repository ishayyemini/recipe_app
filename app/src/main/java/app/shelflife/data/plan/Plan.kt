package app.shelflife.data.plan

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import app.shelflife.data.meals.FiveADayKind
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** Where a planned ingredient comes from. */
@Serializable
enum class Source(val label: String) { INVENTORY("In stock"), TRIP("Grocery trip"), MINIMARKET("Minimarket") }

@Serializable
enum class DinnerType { COOK, LEFTOVERS, NO_COOK }

/** Amount and macros of one ingredient as planned. Macros are Gemini estimates for [quantity]. */
@Serializable
data class PlannedIngredient(
    val name: String,
    val quantity: Double,
    val unit: String,
    val calories: Double,
    val protein: Double,
    val source: Source,
    val fiveADayKind: FiveADayKind = FiveADayKind.NONE,
    /** 5 A Day portions in [quantity] (before the daily caps). */
    val fiveADay: Double = 0.0,
    /** The catalog food the numbers were calculated from (FoodRef); null when they're Gemini's estimate. */
    val foodRef: String? = null,
    val foodName: String? = null,
)

fun PlannedIngredient.scaled(factor: Double) =
    copy(quantity = quantity * factor, calories = calories * factor, protein = protein * factor, fiveADay = fiveADay * factor)

fun PlannedSnack.toIngredient() =
    PlannedIngredient(name, quantity, unit, calories, protein, source, fiveADayKind, fiveADay, foodRef, foodName)

fun PlannedIngredient.toSnack(edited: Boolean = false) =
    PlannedSnack(name, quantity, unit, calories, protein, source, fiveADayKind, fiveADay, edited, foodRef, foodName)

@Serializable
data class PlannedDinner(
    val title: String,
    val type: DinnerType,
    /** COOK: portions made in total, including tonight's. Otherwise 1. */
    val portions: Int = 1,
    /** LEFTOVERS: the date the dish was cooked. */
    val leftoversFrom: String? = null,
    /** COOK / NO_COOK: everything that goes in. LEFTOVERS: empty (it was counted on the cooking day). */
    val ingredients: List<PlannedIngredient> = emptyList(),
    val steps: List<String> = emptyList(),
)

/** A simple snack (no recipe) to fill what dinner leaves of the day's targets. */
@Serializable
data class PlannedSnack(
    val name: String,
    val quantity: Double,
    val unit: String,
    val calories: Double,
    val protein: Double,
    val source: Source,
    val fiveADayKind: FiveADayKind = FiveADayKind.NONE,
    /** 5 A Day portions in [quantity] (before the daily caps). */
    val fiveADay: Double = 0.0,
    /** The user set this amount themselves, so Gemini keeps it as it is. */
    val edited: Boolean = false,
    /** The catalog food the numbers were calculated from (FoodRef); null when they're Gemini's estimate. */
    val foodRef: String? = null,
    val foodName: String? = null,
) {
    /** The same snack in a different amount, with macros and 5 A Day following; marked as the user's. */
    fun withQuantity(q: Double): PlannedSnack {
        val f = q / quantity
        return copy(quantity = q, calories = calories * f, protein = protein * f, fiveADay = fiveADay * f, edited = true)
    }
}

/** [day] with snack [index] set to [quantity], or removed when [quantity] is null. */
fun DayPlan.withSnack(index: Int, quantity: Double?): DayPlan = copy(
    snacks = snacks.mapIndexedNotNull { i, snack ->
        when {
            i != index -> snack
            quantity == null || quantity <= 0 -> null
            else -> snack.withQuantity(quantity)
        }
    },
)

/** A saved plan: [days] consecutive days from [startDate], with an optional grocery trip. */
@Entity(tableName = "meal_plans")
data class MealPlan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startDate: LocalDate,
    val days: Int,
    val groceryTrip: LocalDate?,
    /** The days you said you'd have time to cook, as "2026-12-03,2026-12-05". */
    val cookingDates: String,
    /** Your notes for this plan, passed to Gemini again when swapping a dinner. */
    val notes: String,
    val createdOn: LocalDate = LocalDate.now(),
) {
    val endDate: LocalDate get() = startDate.plusDays(days - 1L)
}

/** One day of a plan. Dinner and snacks are stored as JSON since they're always read together. */
@Entity(tableName = "plan_days", indices = [Index("planId"), Index("date")])
data class PlanDay(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val planId: Long,
    val date: LocalDate,
    val dinnerJson: String,
    val snacksJson: String,
) {
    val dinner: PlannedDinner get() = planJson.decodeFromString(PlannedDinner.serializer(), dinnerJson)
    val snacks: List<PlannedSnack> get() = planJson.decodeFromString(snackList, snacksJson)

    companion object {
        fun of(planId: Long, date: LocalDate, dinner: PlannedDinner, snacks: List<PlannedSnack>) = PlanDay(
            planId = planId,
            date = date,
            dinnerJson = planJson.encodeToString(PlannedDinner.serializer(), dinner),
            snacksJson = planJson.encodeToString(snackList, snacks),
        )
    }
}

/** A ticked-off line of a plan's shopping list, by its key (see [ShoppingList]). */
@Entity(tableName = "shopping_checks", primaryKeys = ["planId", "itemKey"])
data class ShoppingCheck(val planId: Long, val itemKey: String)

val planJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }
private val snackList = kotlinx.serialization.builtins.ListSerializer(PlannedSnack.serializer())

@Dao
interface PlanDao {
    /** The newest plan (there's only ever one; a new plan replaces it). */
    @Query("SELECT * FROM meal_plans ORDER BY id DESC LIMIT 1")
    fun observeCurrent(): Flow<MealPlan?>

    @Query("SELECT * FROM plan_days WHERE planId = :planId ORDER BY date")
    fun observeDays(planId: Long): Flow<List<PlanDay>>

    @Query("SELECT * FROM plan_days WHERE planId = :planId ORDER BY date")
    suspend fun getDays(planId: Long): List<PlanDay>

    @Query("SELECT * FROM plan_days WHERE id = :id")
    suspend fun getDay(id: Long): PlanDay?

    @Query("SELECT plan_days.* FROM plan_days JOIN meal_plans ON plan_days.planId = meal_plans.id WHERE date = :date ORDER BY meal_plans.id DESC LIMIT 1")
    fun observeDayOn(date: LocalDate): Flow<PlanDay?>

    @Query("SELECT * FROM meal_plans WHERE id = :id")
    suspend fun getPlan(id: Long): MealPlan?

    @Query("SELECT itemKey FROM shopping_checks WHERE planId = :planId")
    fun observeChecks(planId: Long): Flow<List<String>>

    @Insert
    suspend fun insertPlan(plan: MealPlan): Long

    @Insert
    suspend fun insertDays(days: List<PlanDay>)

    @Update
    suspend fun updateDays(days: List<PlanDay>)

    @Upsert
    suspend fun check(check: ShoppingCheck)

    @Query("DELETE FROM shopping_checks WHERE planId = :planId AND itemKey = :itemKey")
    suspend fun uncheck(planId: Long, itemKey: String)

    @Query("DELETE FROM shopping_checks")
    suspend fun deleteAllChecks()

    @Query("DELETE FROM plan_days")
    suspend fun deleteAllDays()

    @Query("DELETE FROM meal_plans")
    suspend fun deleteAllPlans()

    /** Replaces whatever plan there was with [plan] and its [days] (which get its id). */
    @Transaction
    suspend fun replaceWith(plan: MealPlan, days: (Long) -> List<PlanDay>): Long {
        deleteAllChecks()
        deleteAllDays()
        deleteAllPlans()
        val id = insertPlan(plan)
        insertDays(days(id))
        return id
    }
}
