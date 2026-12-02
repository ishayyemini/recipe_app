package app.shelflife.ui.scan

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.shelflife.data.db.InventoryDao
import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.StorageLocation
import app.shelflife.data.gemini.GeminiException
import app.shelflife.data.gemini.ReceiptParser
import app.shelflife.ui.common.formatQuantity
import app.shelflife.ui.container
import app.shelflife.util.ImageUtils
import kotlinx.coroutines.launch
import java.time.LocalDate

/** One editable line on the review screen. */
data class ReviewRow(
    val key: Int,
    val include: Boolean = true,
    val name: String,
    val originalName: String?,
    val quantity: String,
    val unit: String,
    val location: StorageLocation,
    val bestBy: LocalDate?,
    /** False until the user picks the date themselves. */
    val dateConfirmed: Boolean = false,
    /** One container's size in the receipt's unit (read from the receipt; edit it later on the item). */
    val packSize: Double? = null,
    val originalUnit: String = unit,
)

enum class ScanPhase { Capture, Reading, Review }

class ScanViewModel(
    private val parser: ReceiptParser,
    private val dao: InventoryDao,
) : ViewModel() {
    val photos = mutableStateListOf<ByteArray>()
    val rows = mutableStateListOf<ReviewRow>()
    var phase by mutableStateOf(ScanPhase.Capture)
        private set
    var loadingPhoto by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun addPhotos(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val appContext = context.applicationContext
        viewModelScope.launch {
            loadingPhoto = true
            uris.forEach { uri ->
                runCatching { ImageUtils.loadForUpload(appContext, uri) }
                    .onSuccess { photos.add(it) }
                    .onFailure { error = "Couldn't load that photo." }
            }
            loadingPhoto = false
        }
    }

    fun removePhoto(index: Int) {
        photos.removeAt(index)
    }

    fun dismissError() {
        error = null
    }

    fun read() {
        if (photos.isEmpty()) return
        phase = ScanPhase.Reading
        error = null
        viewModelScope.launch {
            try {
                val lines = parser.parse(photos.toList())
                rows.clear()
                rows.addAll(
                    lines.mapIndexed { i, l ->
                        ReviewRow(
                            key = i,
                            name = l.name,
                            originalName = l.originalName,
                            quantity = formatQuantity(l.quantity),
                            unit = l.unit,
                            location = l.location,
                            bestBy = l.bestBy,
                            packSize = l.packSize,
                        )
                    },
                )
                if (rows.isEmpty()) {
                    error = "No food items found on this receipt."
                    phase = ScanPhase.Capture
                } else {
                    phase = ScanPhase.Review
                }
            } catch (e: GeminiException) {
                error = e.message
                phase = ScanPhase.Capture
            }
        }
    }

    fun backToCapture() {
        phase = ScanPhase.Capture
    }

    fun update(key: Int, change: (ReviewRow) -> ReviewRow) {
        val i = rows.indexOfFirst { it.key == key }
        if (i >= 0) rows[i] = change(rows[i])
    }

    val selectedCount get() = rows.count { it.include && it.name.isNotBlank() }

    fun save(onDone: () -> Unit) = viewModelScope.launch {
        val today = LocalDate.now()
        dao.insertAll(
            rows.filter { it.include && it.name.isNotBlank() }.map { r ->
                InventoryItem(
                    name = r.name.trim(),
                    originalName = r.originalName,
                    quantity = r.quantity.toDoubleOrNull()?.takeIf { it > 0 } ?: 1.0,
                    unit = r.unit,
                    location = r.location,
                    bestBy = r.bestBy,
                    bestByEstimated = r.bestBy != null && !r.dateConfirmed,
                    addedOn = today,
                    // Only valid while the unit is the one it was read in.
                    packSize = r.packSize?.takeIf { r.unit == r.originalUnit },
                )
            },
        )
        onDone()
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { ScanViewModel(container.receiptParser, container.inventoryDao) }
        }
    }
}
