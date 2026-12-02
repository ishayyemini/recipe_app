package app.shelflife.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDate

enum class StorageLocation(val label: String) {
    FRIDGE("Fridge"),
    FREEZER("Freezer"),
    PANTRY("Pantry"),
}

@Entity(tableName = "inventory_items")
data class InventoryItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** English display name, e.g. "Baby spinach". */
    val name: String,
    /** Original text from the receipt (usually Hebrew), kept for reference. */
    val originalName: String? = null,
    val quantity: Double,
    /** One of [Units.ALL]: g, kg, ml, l, pcs, pack. */
    val unit: String,
    val location: StorageLocation,
    val bestBy: LocalDate?,
    /** True when the date was guessed (e.g. by Gemini from a receipt) rather than read off the package. */
    val bestByEstimated: Boolean = false,
    val addedOn: LocalDate = LocalDate.now(),
    /** Size of one container in [unit] when it comes in several (12 yogurts of 150 g: 0.15 kg). Null = not packaged that way. */
    val packSize: Double? = null,
    /** The catalog food this is (FoodRef), once matched. */
    val foodRef: String? = null,
)

object Units {
    val ALL = listOf("pcs", "g", "kg", "ml", "l", "pack")

    /** Each unit as (base unit, multiplier). Units without an entry can't be converted. */
    private val toBase = mapOf("g" to ("g" to 1.0), "kg" to ("g" to 1000.0), "ml" to ("ml" to 1.0), "l" to ("ml" to 1000.0))

    /** The unit a single container is naturally given in: 150 g rather than 0.15 kg. */
    fun smallUnit(unit: String) = when (unit) { "kg" -> "g"; "l" -> "ml"; else -> unit }

    /** Only weights and volumes can come as "N containers of X". */
    fun canHavePacks(unit: String) = toBase.containsKey(unit)

    /** [quantity] in [from] expressed in [to], or null when the two can't be compared (e.g. g and pcs). */
    fun convert(quantity: Double, from: String, to: String): Double? {
        if (from == to) return quantity
        val (fromBase, fromFactor) = toBase[from] ?: return null
        val (toBaseUnit, toFactor) = toBase[to] ?: return null
        return if (fromBase == toBaseUnit) quantity * fromFactor / toFactor else null
    }
}
