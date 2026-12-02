package app.shelflife.ui.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.shelflife.data.gemini.GeminiException
import app.shelflife.data.plan.DayPlan
import app.shelflife.data.plan.DayTargets
import app.shelflife.data.plan.MealPlan
import app.shelflife.data.plan.PlanDao
import app.shelflife.data.plan.PlanRepository
import app.shelflife.data.plan.ShoppingCheck
import app.shelflife.data.plan.ShoppingLine
import app.shelflife.data.plan.ShoppingList
import app.shelflife.data.plan.toDayPlan
import app.shelflife.ui.container
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class PlanUiState(
    val loading: Boolean = true,
    val plan: MealPlan? = null,
    /** Each day with its database row id, for opening and logging it. */
    val days: List<Pair<Long, DayPlan>> = emptyList(),
    val shopping: List<ShoppingLine> = emptyList(),
    val checked: Set<String> = emptySet(),
) {
    val dayPlans get() = days.map { it.second }
}

/** The saved plan and its shopping list (Plan and Shopping tabs). */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanViewModel(private val dao: PlanDao, private val plans: PlanRepository) : ViewModel() {
    val state: StateFlow<PlanUiState> = dao.observeCurrent().flatMapLatest { plan ->
        if (plan == null) flowOf(PlanUiState(loading = false))
        else combine(dao.observeDays(plan.id), dao.observeChecks(plan.id)) { rows, checks ->
            val days = rows.map { it.id to it.toDayPlan() }
            PlanUiState(
                loading = false,
                plan = plan,
                days = days,
                shopping = ShoppingList.build(days.map { it.second }),
                checked = checks.toSet(),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlanUiState())

    /** Fixed meals and targets, for each day's total. Reloaded when the plan changes (it may follow a settings change). */
    var targets by mutableStateOf<DayTargets?>(null)
        private set

    init {
        viewModelScope.launch { state.collect { targets = plans.dayTargets() } }
    }

    var swapping by mutableStateOf<LocalDate?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun swap(date: LocalDate, hint: String) {
        val plan = state.value.plan ?: return
        if (swapping != null) return
        swapping = date
        viewModelScope.launch {
            try {
                plans.swapSaved(plan.id, date, hint)
            } catch (e: GeminiException) {
                error = e.message
            } finally {
                swapping = null
            }
        }
    }

    var rebalancing by mutableStateOf<LocalDate?>(null)
        private set

    fun rebalance(date: LocalDate) {
        val plan = state.value.plan ?: return
        if (rebalancing != null || swapping != null) return
        rebalancing = date
        viewModelScope.launch {
            try {
                plans.rebalanceSaved(plan.id, date)
            } catch (e: GeminiException) {
                error = e.message
            } finally {
                rebalancing = null
            }
        }
    }

    fun toggle(line: ShoppingLine) = viewModelScope.launch {
        val plan = state.value.plan ?: return@launch
        if (line.key in state.value.checked) dao.uncheck(plan.id, line.key) else dao.check(ShoppingCheck(plan.id, line.key))
    }

    fun dismissError() {
        error = null
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { PlanViewModel(container.planDao, container.plans) }
        }
    }
}
