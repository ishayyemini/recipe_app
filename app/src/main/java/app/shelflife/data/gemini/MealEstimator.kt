package app.shelflife.data.gemini

import app.shelflife.ui.common.formatQuantity
import app.shelflife.data.food.FoodAmount
import app.shelflife.data.food.FoodMatcher
import app.shelflife.data.meals.FiveADay
import app.shelflife.data.meals.FiveADayKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** An ingredient amount to estimate macros for. */
data class IngredientAmount(val name: String, val quantity: Double, val unit: String)

data class Macros(val calories: Double, val protein: Double)

/** Macros and 5 A Day for one ingredient amount: calculated from catalog food [foodRef] when matched, else Gemini's estimate. */
data class FoodEstimate(
    val calories: Double,
    val protein: Double,
    val fiveADayKind: FiveADayKind,
    val fiveADay: Double,
    val foodRef: String? = null,
) {
    val estimated get() = foodRef == null
}

/** A fruit Gemini saw in a blender photo. All numbers are estimates. */
data class EstimatedFruit(val name: String, val grams: Double, val calories: Double, val protein: Double)

@Serializable
private data class MacrosAnswer(val items: List<MacrosItem> = emptyList())

@Serializable
private data class MacrosItem(
    val index: Int,
    val calories: Double = 0.0,
    val protein: Double = 0.0,
    val fiveADayKind: String = "NONE",
    val fiveADayPortions: Double = 0.0,
)

@Serializable
private data class FruitAnswer(val fruits: List<FruitItem> = emptyList())

@Serializable
private data class FruitItem(val name: String, val grams: Double = 0.0, val calories: Double = 0.0, val protein: Double = 0.0)

class MealEstimator(private val gemini: GeminiClient, private val foods: FoodMatcher) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private val macrosSchema = Schema.obj(
        "items" to Schema.arr(
            Schema.obj(
                "index" to Schema.int("The number of the ingredient in the list"),
                "calories" to Schema.num("kcal for the given amount"),
                "protein" to Schema.num("Grams of protein for the given amount"),
                "fiveADayKind" to Schema.str("How it counts toward 5 A Day", enum = FiveADayKind.entries.map { it.name }),
                "fiveADayPortions" to Schema.num("5 A Day portions in the given amount, by the NHS rules"),
            ),
        ),
    )

    private val fruitSchema = Schema.obj(
        "fruits" to Schema.arr(
            Schema.obj(
                "name" to Schema.str("Short English name, e.g. 'Frozen strawberries'"),
                "grams" to Schema.num("Estimated weight in grams"),
                "calories" to Schema.num("kcal for that weight"),
                "protein" to Schema.num("Grams of protein for that weight"),
            ),
        ),
    )

    /**
     * Calories, protein and 5 A Day portions for each of [items], in the same order: calculated from
     * the matched catalog food, estimated by Gemini for anything that doesn't match one.
     */
    suspend fun estimateMacros(items: List<IngredientAmount>): List<FoodEstimate> {
        if (items.isEmpty()) return emptyList()
        val known = foods.resolve(items.map { FoodAmount(it.name, it.quantity, it.unit) })
        val rest = items.indices.filter { known[it] == null }
        val guessed = guessMacros(rest.map { items[it] }).iterator()
        return items.indices.map { i ->
            known[i]?.let { FoodEstimate(it.calories, it.protein, it.fiveADayKind, it.fiveADay, foodRef = it.food.ref) }
                ?: guessed.next()
        }
    }

    /** Gemini's estimate per 100 g of [name], to start a custom food from (marked as an estimate). */
    suspend fun guessPer100g(name: String): FoodEstimate = guessMacros(listOf(IngredientAmount(name, 100.0, "g"))).single()

    /** Gemini's own estimate, for foods that don't match anything in the catalog. */
    private suspend fun guessMacros(items: List<IngredientAmount>): List<FoodEstimate> {
        if (items.isEmpty()) return emptyList()
        val list = items.mapIndexed { i, it -> "${i + 1}. ${it.name}: ${formatQuantity(it.quantity)} ${it.unit}" }
        val prompt = """
            |Estimate calories and protein for each ingredient amount below. The food is bought in Israeli
            |supermarkets, so assume typical Israeli products (e.g. cottage cheese 5%, white cheese 5%).
            |"pcs" means pieces, "pack" means one typical retail pack. Use standard nutrition data for the raw or
            |as-sold product unless the name says it's cooked.

            |${FiveADay.RULES}

            |${list.joinToString("\n")}
        """.trimMargin()

        val raw = gemini.generateJson(prompt, macrosSchema)
        val answer = runCatching { json.decodeFromString(MacrosAnswer.serializer(), raw) }
            .getOrElse { throw GeminiException("Couldn't understand Gemini's answer. Try again.") }
        val byIndex = answer.items.associateBy { it.index }
        return items.indices.map { i ->
            val m = byIndex[i + 1] ?: throw GeminiException("Gemini skipped some ingredients. Try again.")
            val item = items[i]
            val kind = FiveADayKind.entries.firstOrNull { it.name == m.fiveADayKind } ?: FiveADayKind.NONE
            FoodEstimate(
                calories = m.calories.coerceAtLeast(0.0),
                protein = m.protein.coerceAtLeast(0.0),
                fiveADayKind = kind,
                fiveADay = FiveADay.portions(kind, item.quantity, item.unit, m.fiveADayPortions),
            )
        }
    }

    /**
     * Estimates the fruit in a photo of the blender. [freezerNames] are the fruit items in the
     * inventory, so Gemini can reuse their names and the shake can be deducted from them.
     */
    suspend fun estimateBlenderFruit(photo: ByteArray, freezerNames: List<String>): List<EstimatedFruit> {
        val known = if (freezerNames.isEmpty()) "" else
            "\nIf a fruit is one of these items from my freezer, use exactly that name: ${freezerNames.joinToString("; ")}."
        val prompt = """
            |This photo shows the fruit going into my protein shake, usually in a blender jar and often frozen.
            |Identify each kind of fruit and estimate its weight in grams. Use what's visible for scale: the jar's
            |size and markings, and typical piece sizes (a frozen strawberry is about 12-18 g, a mango chunk
            |about 10-15 g, a blueberry about 1-2 g, a banana slice about 5-10 g).
            |Ignore everything that isn't fruit (milk, water, protein powder, ice, yogurt).$known
            |Also give calories and protein for each estimated weight. If you can't see any fruit, return an empty list.
        """.trimMargin()

        val raw = gemini.generateJson(prompt, fruitSchema, listOf(photo))
        val answer = runCatching { json.decodeFromString(FruitAnswer.serializer(), raw) }
            .getOrElse { throw GeminiException("Couldn't understand Gemini's answer. Try again.") }
        return answer.fruits
            .filter { it.name.isNotBlank() && it.grams > 0 }
            .map {
                EstimatedFruit(
                    name = it.name.trim(),
                    grams = it.grams,
                    calories = it.calories.coerceAtLeast(0.0),
                    protein = it.protein.coerceAtLeast(0.0),
                )
            }
    }
}
