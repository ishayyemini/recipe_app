package app.shelflife.data.food

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import app.shelflife.data.db.Units
import app.shelflife.data.meals.FiveADay
import app.shelflife.data.meals.FiveADayKind
import app.shelflife.data.meals.InventoryMatcher
import kotlinx.coroutines.flow.Flow

/** Where a food in the catalog comes from. */
enum class FoodSource(val label: String) {
    USDA("USDA"),
    USDA_AS_EATEN("USDA (as eaten)"),
    OPEN_FOOD_FACTS("Open Food Facts"),
    CUSTOM("My food"),
}

/**
 * A food saved in the app's own database: one you created (or tweaked from another), or a product
 * picked from Open Food Facts (kept so it works offline). Nutrition is per 100 g, or per piece when [perPiece].
 */
@Entity(tableName = "my_foods")
data class MyFood(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val source: FoodSource,
    /** Open Food Facts barcode. */
    val barcode: String? = null,
    val kcal: Double,
    val protein: Double,
    val perPiece: Boolean = false,
    /** What one piece / one pack weighs, if known. */
    val gramsPerPiece: Double? = null,
    val gramsPerPack: Double? = null,
    val fiveADayKind: FiveADayKind = FiveADayKind.NONE,
    /** Numbers filled in by Gemini rather than read off a label or database. */
    val estimated: Boolean = false,
    /** The catalog food this was copied from when tweaked (a FoodRef). */
    val basedOn: String? = null,
)

@Dao
interface MyFoodDao {
    @Query("SELECT * FROM my_foods WHERE id = :id")
    suspend fun get(id: Long): MyFood?

    @Query("SELECT * FROM my_foods")
    suspend fun all(): List<MyFood>

    @Query("SELECT * FROM my_foods ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<MyFood>>

    @Query("SELECT * FROM my_foods WHERE barcode = :barcode LIMIT 1")
    suspend fun byBarcode(barcode: String): MyFood?

    @Insert
    suspend fun insert(food: MyFood): Long

    @Update
    suspend fun update(food: MyFood)
}

/**
 * A reference to a catalog food, stored on ingredients everywhere: "usda:172475" or "my:12".
 * Plain strings so they fit in any table and in plan JSON.
 */
object FoodRef {
    fun usda(id: Long) = "usda:$id"
    fun my(id: Long) = "my:$id"
}

/** One food, from whichever source, as the rest of the app sees it. */
data class CatalogFood(
    val ref: String,
    val name: String,
    val source: FoodSource,
    /** Per 100 g, or per piece when [perPiece]. */
    val kcal: Double,
    val protein: Double,
    val perPiece: Boolean,
    val gramsPerPiece: Double?,
    val gramsPerPack: Double?,
    val fiveADayKind: FiveADayKind,
    val estimated: Boolean,
    val portions: List<Portion> = emptyList(),
    val brand: String? = null,
) {
    /** "144 kcal · 17 g protein per 100 g". */
    val per: String get() = if (perPiece) "per piece" else "per 100 g"
}

/** Nutrition of an amount of a catalog food. */
data class Nutrition(
    val calories: Double,
    val protein: Double,
    val fiveADayKind: FiveADayKind,
    val fiveADay: Double,
    val food: CatalogFood,
)

/** Every food the app knows: USDA (bundled), the user's own foods, and Open Food Facts (online). */
class FoodCatalog(
    private val usda: UsdaFoods,
    private val myFoods: MyFoodDao,
    private val openFoodFacts: OpenFoodFacts,
) {
    suspend fun get(ref: String?): CatalogFood? {
        if (ref == null) return null
        val id = ref.substringAfter(':').toLongOrNull() ?: return null
        return when (ref.substringBefore(':')) {
            "usda" -> usda.get(id)?.let(::fromUsda)
            "my" -> myFoods.get(id)?.let(::fromMy)
            else -> null
        }
    }

    /** Offline search: the user's own foods first (they're what they meant), then USDA. */
    suspend fun searchOffline(query: String, limit: Int = 10): List<CatalogFood> {
        val want = InventoryMatcher.words(query)
        val mine = myFoods.all()
            .map { it to InventoryMatcher.words(it.name).count { w -> w in want } }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(4)
            .map { fromMy(it.first) }
        return mine + usda.search(query, limit).map(::fromUsda)
    }

    /** Open Food Facts products with nutrition data (needs internet). Picking one saves it, see [save]. */
    suspend fun searchOnline(query: String): List<CatalogFood> = openFoodFacts.search(query)

    /** Stores [food] (e.g. an Open Food Facts result) as one of the user's foods if it isn't already; returns its ref. */
    suspend fun save(food: CatalogFood): String {
        if (food.ref.startsWith("my:") || food.ref.startsWith("usda:")) return food.ref
        food.ref.removePrefix("off:").takeIf { food.source == FoodSource.OPEN_FOOD_FACTS }?.let { code ->
            myFoods.byBarcode(code)?.let { return FoodRef.my(it.id) }
        }
        val id = myFoods.insert(
            MyFood(
                name = food.name,
                source = food.source,
                barcode = food.ref.removePrefix("off:").takeIf { food.source == FoodSource.OPEN_FOOD_FACTS },
                kcal = food.kcal,
                protein = food.protein,
                perPiece = food.perPiece,
                gramsPerPiece = food.gramsPerPiece,
                gramsPerPack = food.gramsPerPack,
                fiveADayKind = food.fiveADayKind,
                estimated = food.estimated,
            ),
        )
        return FoodRef.my(id)
    }

    /** Creates (or updates, when [food] has an id) one of the user's own foods; returns its ref. */
    suspend fun saveCustom(food: MyFood): String =
        if (food.id != 0L) {
            myFoods.update(food)
            FoodRef.my(food.id)
        } else {
            FoodRef.my(myFoods.insert(food))
        }

    suspend fun myFood(ref: String?): MyFood? =
        ref?.takeIf { it.startsWith("my:") }?.substringAfter(':')?.toLongOrNull()?.let { myFoods.get(it) }

    fun nutrition(food: CatalogFood, quantity: Double, unit: String, gramsPerUnit: Double? = null): Nutrition? =
        calculateNutrition(food, quantity, unit, gramsPerUnit)

    private fun fromUsda(f: UsdaFood) = CatalogFood(
        ref = FoodRef.usda(f.id),
        name = f.description,
        source = if (f.dataSet == "FNDDS") FoodSource.USDA_AS_EATEN else FoodSource.USDA,
        kcal = f.kcal,
        protein = f.protein,
        perPiece = false,
        gramsPerPiece = f.gramsPerPiece,
        gramsPerPack = null,
        fiveADayKind = f.fiveADayKind,
        estimated = false,
        portions = f.portions,
    )

    private fun fromMy(f: MyFood) = CatalogFood(
        ref = FoodRef.my(f.id),
        name = f.name,
        source = f.source,
        kcal = f.kcal,
        protein = f.protein,
        perPiece = f.perPiece,
        gramsPerPiece = f.gramsPerPiece,
        gramsPerPack = f.gramsPerPack,
        fiveADayKind = f.fiveADayKind,
        estimated = f.estimated,
    )
}

/**
 * Calories, protein and 5 A Day for [quantity] [unit] of [food]. [gramsPerUnit] overrides the
 * weight of one piece/pack. Null when the amount can't be turned into grams (e.g. "1 pack" of
 * something with no known pack size).
 */
fun calculateNutrition(food: CatalogFood, quantity: Double, unit: String, gramsPerUnit: Double? = null): Nutrition? {
    val pieceGrams = gramsPerUnit.takeIf { unit == "pcs" } ?: food.gramsPerPiece
    val grams: Double? = when (unit) {
        "pcs" -> pieceGrams?.let { quantity * it }
        "pack" -> (gramsPerUnit ?: food.gramsPerPack)?.let { quantity * it }
        // Volumes: close enough to 1 g per ml for the drinks and sauces this is used for.
        "ml", "l" -> Units.convert(quantity, unit, "ml")
        else -> Units.convert(quantity, unit, "g")
    }
    val factor = if (food.perPiece) {
        when {
            unit == "pcs" -> quantity
            grams != null && pieceGrams != null -> grams / pieceGrams
            else -> return null
        }
    } else {
        (grams ?: return null) / 100
    }
    val kind = food.fiveADayKind
    val fiveADay = when {
        grams != null -> FiveADay.portions(kind, grams, if (kind == FiveADayKind.JUICE) "ml" else "g", 0.0)
        kind == FiveADayKind.FRUIT_VEG -> quantity // a counted piece of fruit/veg is about a portion
        else -> 0.0
    }
    return Nutrition(food.kcal * factor, food.protein * factor, kind, fiveADay, food)
}
