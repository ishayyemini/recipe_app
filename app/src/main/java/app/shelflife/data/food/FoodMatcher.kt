package app.shelflife.data.food

import android.util.Log
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import app.shelflife.data.gemini.GeminiClient
import app.shelflife.data.gemini.GeminiException
import app.shelflife.data.gemini.Schema
import app.shelflife.data.meals.InventoryMatcher
import app.shelflife.ui.common.formatQuantity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** An amount of some food, as written in a recipe, template, plan or inventory. */
data class FoodAmount(val name: String, val quantity: Double, val unit: String)

/**
 * Which catalog food an ingredient name means. Decided once (by Gemini from search results, or by the
 * user), then reused for free. For pieces/packs it also remembers what one weighs.
 */
@Entity(tableName = "food_matches")
data class FoodMatch(
    /** Name words, plus "|pcs" or "|pack" for counted amounts (see [FoodMatcher.keyFor]). */
    @PrimaryKey val key: String,
    /** A FoodRef, or null when nothing fits (the user can then pick one or create a custom food). */
    val foodRef: String?,
    val gramsPerUnit: Double?,
    /** The user chose this themselves: never second-guess it. */
    val chosenByUser: Boolean = false,
    val checkedOn: LocalDate,
)

@Dao
interface FoodMatchDao {
    @Query("SELECT * FROM food_matches WHERE `key` IN (:keys)")
    suspend fun get(keys: List<String>): List<FoodMatch>

    @Upsert
    suspend fun upsert(matches: List<FoodMatch>)
}

/** A catalog food an ingredient was matched to. */
data class Match(val food: CatalogFood, val gramsPerUnit: Double?)

@Serializable
private data class Picks(val items: List<Pick> = emptyList())

@Serializable
private data class Pick(val index: Int, val choice: Int = 0, val gramsPerUnit: Double = 0.0)

/**
 * Matches ingredient names to catalog foods. Gemini only chooses among search results and says what
 * one piece weighs; all nutrition is then calculated from the food ([FoodCatalog.nutrition]).
 */
class FoodMatcher(
    private val catalog: FoodCatalog,
    private val matches: FoodMatchDao,
    private val gemini: GeminiClient,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private val schema = Schema.obj(
        "items" to Schema.arr(
            Schema.obj(
                "index" to Schema.int("The ingredient's number"),
                "choice" to Schema.int("The number of the matching option under it, or 0 if none is really the same food"),
                "gramsPerUnit" to Schema.num("For pcs/pack amounts: grams in ONE piece or pack as usually sold in Israel; else 0"),
            ),
        ),
    )

    /** Cache key: the name's words, plus the unit when it's counted (one egg vs one pack of eggs). */
    fun keyFor(name: String, unit: String): String {
        val words = InventoryMatcher.words(name).sorted().joinToString(" ")
        return if (unit in COUNTED) "$words|$unit" else words
    }

    /** Nutrition for each of [items], in order; null where no food matches (or the amount can't be weighed). */
    suspend fun resolve(items: List<FoodAmount>): List<Nutrition?> {
        val found = match(items)
        val result = items.mapIndexed { i, item -> found[i]?.let { catalog.nutrition(it.food, item.quantity, item.unit, it.gramsPerUnit) } }
        Log.d(TAG, "${items.size} items, ${result.count { it != null }} calculated from the food catalog")
        return result
    }

    /** The food each of [items] means, in order; matches new names with one Gemini call. Null = no match. */
    suspend fun match(items: List<FoodAmount>): List<Match?> {
        if (items.isEmpty()) return emptyList()
        val keys = items.map { keyFor(it.name, it.unit) }
        val known = matches.get(keys.distinct()).associateBy { it.key }.toMutableMap()
        val today = LocalDate.now()
        // A "no match" is retried after a month: the user may have added a custom food since.
        val missing = items.indices
            .filter { i -> known[keys[i]].let { it == null || (it.foodRef == null && !it.chosenByUser && it.checkedOn.isBefore(today.minusDays(30))) } }
            .distinctBy { keys[it] }
        if (missing.isNotEmpty()) {
            try {
                val picked = pick(missing.map { items[it] }, missing.map { keys[it] })
                matches.upsert(picked)
                picked.forEach { known[it.key] = it }
            } catch (e: GeminiException) {
                // Not fatal: those items stay unmatched this time and are tried again next time.
                Log.w(TAG, "Couldn't match foods: ${e.message}")
            }
        }
        return keys.map { key -> known[key]?.let { m -> catalog.get(m.foodRef)?.let { Match(it, m.gramsPerUnit) } } }
    }

    suspend fun matchOne(name: String, unit: String): Match? = match(listOf(FoodAmount(name, 1.0, unit))).single()

    /** The user picked [foodRef] for [name]: use it from now on, everywhere that name appears. */
    suspend fun remember(name: String, unit: String, foodRef: String, gramsPerUnit: Double? = null) {
        matches.upsert(listOf(FoodMatch(keyFor(name, unit), foodRef, gramsPerUnit, chosenByUser = true, checkedOn = LocalDate.now())))
    }

    /** Asks Gemini which search result each ingredient is. Ingredients with no results match nothing. */
    private suspend fun pick(items: List<FoodAmount>, keys: List<String>): List<FoodMatch> {
        val today = LocalDate.now()
        val options = items.map { catalog.searchOffline(it.name, limit = 8) }
        val result = items.indices.filter { options[it].isEmpty() }
            .map { FoodMatch(keys[it], foodRef = null, gramsPerUnit = null, checkedOn = today) }
            .toMutableList()
        val askable = items.indices.filter { options[it].isNotEmpty() }
        if (askable.isEmpty()) return result

        val list = askable.joinToString("\n") { i ->
            val item = items[i]
            val lines = options[i].mapIndexed { n, food ->
                val portions = food.portions.take(3).joinToString("; ") { "${it.label} = ${formatQuantity(it.grams)} g" }
                "   ${n + 1}) ${food.name} [${food.source.label}]" + if (portions.isNotEmpty()) " ($portions)" else ""
            }
            "${i + 1}. ${item.name}: ${formatQuantity(item.quantity)} ${item.unit}\n${lines.joinToString("\n")}"
        }
        val prompt = """
            |Match each ingredient to the option under it that is the same food. "My food" options are the user's own
            |foods: prefer them when they fit. Amounts are as bought or raw unless the name says cooked, so prefer
            |raw/plain forms. Answer 0 when no option is really the same food with similar nutrition.
            |For amounts in pcs or pack, also give the grams in ONE piece or pack as usually sold in Israel.

            |$list
        """.trimMargin()
        val raw = gemini.generateJson(prompt, schema)
        val answer = runCatching { json.decodeFromString(Picks.serializer(), raw) }
            .getOrElse { throw GeminiException("Couldn't understand Gemini's answer.") }
        val byIndex = answer.items.associateBy { it.index }
        askable.forEach { i ->
            val pick = byIndex[i + 1] ?: return@forEach // skipped: try again next time
            result += FoodMatch(
                key = keys[i],
                foodRef = options[i].getOrNull(pick.choice - 1)?.ref,
                gramsPerUnit = pick.gramsPerUnit.takeIf { it > 0 && items[i].unit in COUNTED },
                checkedOn = today,
            )
        }
        return result
    }

    private companion object {
        const val TAG = "Nutrition"
        val COUNTED = setOf("pcs", "pack")
    }
}
