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
)

object Units {
    val ALL = listOf("pcs", "g", "kg", "ml", "l", "pack")
}
