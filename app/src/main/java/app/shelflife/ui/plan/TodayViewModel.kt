package app.shelflife.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.shelflife.data.db.InventoryDao
import app.shelflife.data.db.MealDao
import app.shelflife.data.db.MealLogEntry
import app.shelflife.data.db.MealType
import app.shelflife.data.db.TemplateIngredient
import app.shelflife.data.gemini.Macros
import app.shelflife.data.plan.DayPlan
import app.shelflife.data.plan.PlanDao
import app.shelflife.data.plan.dinnerPortion
import app.shelflife.data.plan.toDayPlan
import app.shelflife.data.meals.FrozenFruit
import app.shelflife.data.meals.FrozenFruitStock
import app.shelflife.data.settings.AppSettings
import app.shelflife.data.settings.SettingsRepository
import app.shelflife.ui.container
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Today's day of the current plan. [portion] is tonight's dinner portion. */
data class PlannedToday(val rowId: Long, val day: DayPlan, val portion: Macros)

data class TodayUiState(
    val loading: Boolean = true,
    val date: LocalDate = LocalDate.now(),
    val entries: List<MealLogEntry> = emptyList(),
    val breakfast: List<TemplateIngredient> = emptyList(),
    val shake: List<TemplateIngredient> = emptyList(),
    val fruit: FrozenFruitStock = FrozenFruitStock(0.0, 0),
    val settings: AppSettings = AppSettings(),
    val planned: PlannedToday? = null,
) {
    val calories get() = entries.sumOf { it.calories }
    val protein get() = entries.sumOf { it.protein }
    /** Each meal's portions are already capped; the day total isn't re-capped across meals. */
    val fiveADay get() = entries.sumOf { it.fiveADay ?: 0.0 }
    val anyEstimated get() = entries.any { it.estimated }
    val fruitLow get() = fruit.isLow(settings.frozenFruitLowGrams)

    fun template(meal: MealType) = if (meal == MealType.BREAKFAST) breakfast else shake
    fun logged(meal: MealType) = entries.any { it.meal == meal }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(
    private val mealDao: MealDao,
    inventoryDao: InventoryDao,
    settings: SettingsRepository,
    planDao: PlanDao,
) : ViewModel() {
    private val today = LocalDate.now()

    private val planned = planDao.observeDayOn(today).flatMapLatest { row ->
        if (row == null) flowOf(null)
        else planDao.observeDays(row.planId).map { rows ->
            val all = rows.map { it.toDayPlan() }
            val day = row.toDayPlan()
            PlannedToday(row.id, day, dinnerPortion(day, all))
        }
    }

    val state: StateFlow<TodayUiState> =
        combine(
            combine(mealDao.observeLog(today), mealDao.observeTemplate(MealType.BREAKFAST), mealDao.observeTemplate(MealType.SHAKE), ::Triple),
            inventoryDao.observeAll(),
            settings.settings,
            planned,
        ) { (entries, breakfast, shake), items, s, plannedToday ->
            TodayUiState(
                loading = false,
                date = today,
                entries = entries,
                breakfast = breakfast,
                shake = shake,
                fruit = FrozenFruit.stock(items),
                settings = s,
                planned = plannedToday,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState())

    /** Removes the entry from today's totals. Whatever it took from the inventory stays taken. */
    fun delete(entry: MealLogEntry) = viewModelScope.launch { mealDao.deleteLog(entry) }

    companion object {
        val Factory = viewModelFactory {
            initializer { TodayViewModel(container.mealDao, container.inventoryDao, container.settings, container.planDao) }
        }
    }
}
