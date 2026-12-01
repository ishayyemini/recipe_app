package app.shelflife.ui.inventory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.shelflife.data.db.InventoryDao
import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.StorageLocation
import app.shelflife.data.settings.SettingsRepository
import app.shelflife.ui.container
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class InventoryUiState(
    val loading: Boolean = true,
    val soonDays: Int = 3,
    /** Expired or expiring within [soonDays], soonest first. */
    val useSoon: List<InventoryItem> = emptyList(),
    /** Everything else, grouped by where it's stored. */
    val byLocation: Map<StorageLocation, List<InventoryItem>> = emptyMap(),
) {
    val isEmpty get() = !loading && useSoon.isEmpty() && byLocation.values.all { it.isEmpty() }
}

class InventoryViewModel(
    private val dao: InventoryDao,
    settings: SettingsRepository,
) : ViewModel() {

    val state: StateFlow<InventoryUiState> =
        combine(dao.observeAll(), settings.settings) { items, s ->
            val cutoff = LocalDate.now().plusDays(s.expiringSoonDays.toLong())
            val (soon, rest) = items.partition { it.bestBy != null && !it.bestBy.isAfter(cutoff) }
            InventoryUiState(
                loading = false,
                soonDays = s.expiringSoonDays,
                useSoon = soon,
                byLocation = StorageLocation.entries.associateWith { loc -> rest.filter { it.location == loc } },
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InventoryUiState())

    fun remove(item: InventoryItem) = viewModelScope.launch { dao.delete(item) }

    fun restore(item: InventoryItem) = viewModelScope.launch { dao.upsert(item) }

    companion object {
        val Factory = viewModelFactory {
            initializer { InventoryViewModel(container.inventoryDao, container.settings) }
        }
    }
}
