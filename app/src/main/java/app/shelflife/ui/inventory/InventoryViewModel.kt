package app.shelflife.ui.inventory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.shelflife.data.db.InventoryDao
import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.StorageLocation
import app.shelflife.data.meals.Batches
import app.shelflife.data.settings.SettingsRepository
import app.shelflife.ui.common.formatAmount
import app.shelflife.ui.container
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Batches of one food kept in one place, oldest first (e.g. 1 bell pepper from last week, 2 from today). */
data class FoodGroup(val batches: List<InventoryItem>) {
    val oldest get() = batches.first()
    val name get() = oldest.name
    val key get() = "${oldest.location}:${name.trim().lowercase()}"

    /** "3 pcs", or "1 pcs + 500 g" when batches were counted in different units. */
    val quantityText: String
        get() = batches.groupBy { it.unit }.entries
            .joinToString(" + ") { (unit, list) -> formatAmount(list.sumOf { it.quantity }, unit) }
}

data class InventoryUiState(
    val loading: Boolean = true,
    val soonDays: Int = 3,
    /** Foods whose oldest batch is expired or expiring within [soonDays], soonest first. */
    val useSoon: List<FoodGroup> = emptyList(),
    /** Everything else, grouped by where it's stored. */
    val byLocation: Map<StorageLocation, List<FoodGroup>> = emptyMap(),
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
            val groups = items
                .groupBy { it.location to it.name.trim().lowercase() }
                .values
                .map { FoodGroup(it.sortedWith(Batches.oldestFirst)) }
                .sortedWith(compareBy(Batches.oldestFirst) { it.oldest })
            val (soon, rest) = groups.partition { g -> g.oldest.bestBy?.let { !it.isAfter(cutoff) } ?: false }
            InventoryUiState(
                loading = false,
                soonDays = s.expiringSoonDays,
                useSoon = soon,
                byLocation = StorageLocation.entries.associateWith { loc -> rest.filter { it.oldest.location == loc } },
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
