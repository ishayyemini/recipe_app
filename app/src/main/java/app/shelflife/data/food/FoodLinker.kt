package app.shelflife.data.food

import android.util.Log
import app.shelflife.data.db.InventoryDao
import app.shelflife.data.db.MealDao
import app.shelflife.data.db.MealType
import app.shelflife.data.db.TemplateIngredient
import app.shelflife.data.db.Units
import app.shelflife.data.meals.FiveADayKind

/**
 * Links existing inventory items and template ingredients to catalog foods, so every ingredient in the
 * app is a real food. Runs once in the background after an update, and from the "Match foods" button.
 */
class FoodLinker(
    private val catalog: FoodCatalog,
    private val matcher: FoodMatcher,
    private val inventory: InventoryDao,
    private val meals: MealDao,
) {
    suspend fun linkAll() {
        try {
            linkInventory()
            MealType.entries.filter { it.hasTemplate }.forEach { meal ->
                val unlinked = meals.getTemplate(meal).filter { it.foodRef == null }
                if (unlinked.isNotEmpty()) meals.upsertIngredients(linkTemplate(unlinked))
            }
        } catch (e: Exception) {
            Log.w("Nutrition", "Linking foods failed; will try again next time", e)
        }
    }

    suspend fun linkInventory() {
        val unlinked = inventory.getAll().filter { it.foodRef == null }
        if (unlinked.isEmpty()) return
        val found = matcher.match(unlinked.map { FoodAmount(it.name, it.quantity, it.unit) })
        unlinked.zip(found).forEach { (item, match) ->
            if (match != null) inventory.upsert(item.copy(foodRef = match.food.ref))
        }
    }

    /**
     * Links [items] to foods. Numbers the user typed in themselves become a food of their own (so
     * nothing they entered changes); the rest are matched, and their numbers recalculated from the food.
     * Items that match nothing are returned unchanged.
     */
    suspend fun linkTemplate(items: List<TemplateIngredient>): List<TemplateIngredient> {
        val (typed, rest) = items.partition { !it.macrosEstimated && !(it.calories == 0.0 && it.protein == 0.0) }
        val fromTyped = typed.map { ing ->
            val grams = Units.convert(ing.quantity, ing.unit, "g") ?: Units.convert(ing.quantity, ing.unit, "ml")
            val ref = catalog.saveCustom(
                MyFood(
                    name = ing.name,
                    source = FoodSource.CUSTOM,
                    kcal = if (grams != null) ing.calories / grams * 100 else ing.calories / ing.quantity,
                    protein = if (grams != null) ing.protein / grams * 100 else ing.protein / ing.quantity,
                    perPiece = grams == null,
                    fiveADayKind = ing.fiveADayKind ?: FiveADayKind.NONE,
                ),
            )
            matcher.remember(ing.name, ing.unit, ref)
            ing.copy(foodRef = ref, fiveADayKind = ing.fiveADayKind ?: FiveADayKind.NONE, fiveADay = ing.fiveADay ?: 0.0)
        }
        val matches = matcher.match(rest.map { FoodAmount(it.name, it.quantity, it.unit) })
        val fromMatches = rest.zip(matches).map { (ing, match) ->
            val n = match?.let { catalog.nutrition(it.food, ing.quantity, ing.unit, it.gramsPerUnit) } ?: return@map ing
            ing.copy(
                foodRef = match.food.ref,
                calories = n.calories,
                protein = n.protein,
                macrosEstimated = n.food.estimated,
                fiveADayKind = n.fiveADayKind,
                fiveADay = n.fiveADay,
            )
        }
        return fromTyped + fromMatches
    }
}
