package app.shelflife.ui.inventory

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.shelflife.data.db.InventoryDao
import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.StorageLocation
import app.shelflife.data.db.Units
import app.shelflife.ui.common.formatQuantity
import app.shelflife.ui.container
import kotlinx.coroutines.launch
import java.time.LocalDate

class EditItemViewModel(
    savedState: SavedStateHandle,
    private val dao: InventoryDao,
) : ViewModel() {
    private val id: Long = savedState["id"] ?: 0L
    val isNew = id == 0L
    private val copyFrom: Long = savedState["copyFrom"] ?: 0L
    /** Adding another batch of a food that's already in the inventory. */
    val isNewBatch = isNew && copyFrom != 0L
    private var original: InventoryItem? = null

    var loaded by mutableStateOf(isNew && !isNewBatch)
        private set
    var name by mutableStateOf("")
    var quantity by mutableStateOf("1")
    var unit by mutableStateOf("pcs")
    var location by mutableStateOf(StorageLocation.FRIDGE)
    var bestBy by mutableStateOf<LocalDate?>(null)
    var bestByEstimated by mutableStateOf(false)
    /** One container's size, in [Units.smallUnit] of [unit] (150 for 150 g). Blank = not packaged that way. */
    var packSize by mutableStateOf("")
    /** The catalog food this is (FoodRef). */
    var foodRef by mutableStateOf<String?>(null)
    val originalName get() = original?.originalName
    /** The saved name the photo belongs to; null for a brand-new item until it has one. */
    var photoName by mutableStateOf<String?>(null)
        private set

    init {
        if (isNewBatch) viewModelScope.launch {
            dao.get(copyFrom)?.let { item ->
                photoName = item.name
                name = item.name
                unit = item.unit
                location = item.location
                packSize = packText(item)
                foodRef = item.foodRef
            }
            loaded = true
        }
        if (!isNew) viewModelScope.launch {
            dao.get(id)?.let { item ->
                original = item
                photoName = item.name
                name = item.name
                quantity = formatQuantity(item.quantity)
                unit = item.unit
                location = item.location
                bestBy = item.bestBy
                bestByEstimated = item.bestByEstimated
                packSize = packText(item)
                foodRef = item.foodRef
            }
            loaded = true
        }
    }

    private fun packText(item: InventoryItem) = item.packSize
        ?.let { Units.convert(it, item.unit, Units.smallUnit(item.unit)) }
        ?.let { formatQuantity(Math.round(it * 10) / 10.0) } ?: ""

    val canSave get() = name.isNotBlank() && (quantity.toDoubleOrNull() ?: 0.0) > 0

    fun setDate(date: LocalDate?) {
        bestBy = date
        bestByEstimated = false // the user chose it, so it's no longer a guess
    }

    fun save(onDone: () -> Unit) = viewModelScope.launch {
        val base = original ?: InventoryItem(name = "", quantity = 1.0, unit = unit, location = location, bestBy = null)
        dao.upsert(
            base.copy(
                name = name.trim(),
                quantity = quantity.toDoubleOrNull() ?: 1.0,
                unit = unit,
                location = location,
                bestBy = bestBy,
                bestByEstimated = bestByEstimated,
                packSize = packSize.toDoubleOrNull()?.takeIf { it > 0 && Units.canHavePacks(unit) }
                    ?.let { Units.convert(it, Units.smallUnit(unit), unit) },
                foodRef = foodRef,
            ),
        )
        onDone()
    }

    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        original?.let { dao.delete(it) }
        onDone()
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { EditItemViewModel(createSavedStateHandle(), container.inventoryDao) }
        }
    }
}
