package app.shelflife.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.shelflife.data.db.MealType
import app.shelflife.data.gemini.GeminiException
import app.shelflife.data.gemini.TargetCheck
import app.shelflife.data.plan.DayPlan
import app.shelflife.data.plan.DayTargets
import app.shelflife.data.plan.PlanDao
import app.shelflife.data.plan.PlanRepository
import app.shelflife.data.plan.toDayPlan
import app.shelflife.ui.common.formatDate
import app.shelflife.ui.food.ChangeFoodFlow
import app.shelflife.ui.container
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One day of the saved plan, kept up to date (e.g. after a swap). */
data class PlanDayState(val planId: Long, val day: DayPlan, val all: List<DayPlan>)

@OptIn(ExperimentalCoroutinesApi::class)
class PlanDayViewModel(savedState: SavedStateHandle, dao: PlanDao, private val plans: PlanRepository) : ViewModel() {
    val id: Long = savedState["id"] ?: 0L

    val state: StateFlow<PlanDayState?> = flow {
        val row = dao.getDay(id) ?: return@flow emit(null)
        emitAll(
            dao.observeDays(row.planId).map { rows ->
                rows.firstOrNull { it.id == id }?.let { PlanDayState(row.planId, it.toDayPlan(), rows.map { r -> r.toDayPlan() }) }
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var swapping by mutableStateOf(false)
        private set
    var rebalancing by mutableStateOf(false)
        private set
    var targets by mutableStateOf<DayTargets?>(null)
        private set

    init {
        viewModelScope.launch { targets = plans.dayTargets() }
    }

    fun editSnack(index: Int, quantity: Double?) = viewModelScope.launch { plans.editSavedSnack(id, index, quantity) }

    fun changeFood(snack: Boolean, index: Int, ref: String) = viewModelScope.launch { plans.changeSavedFood(id, snack, index, ref) }

    fun rebalance() {
        val s = state.value ?: return
        rebalancing = true
        viewModelScope.launch {
            try {
                plans.rebalanceSaved(s.planId, s.day.date)
            } catch (e: GeminiException) {
                error = e.message
            } finally {
                rebalancing = false
            }
        }
    }
    var error by mutableStateOf<String?>(null)
        private set

    fun swap(hint: String) {
        val s = state.value ?: return
        swapping = true
        viewModelScope.launch {
            try {
                plans.swapSaved(s.planId, s.day.date, hint)
            } catch (e: GeminiException) {
                error = e.message
            } finally {
                swapping = false
            }
        }
    }

    fun dismissError() {
        error = null
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { PlanDayViewModel(createSavedStateHandle(), container.planDao, container.plans) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlanDayScreen(
    onBack: () -> Unit,
    onLog: (meal: MealType, planDayId: Long, snackIndex: Int) -> Unit,
    vm: PlanDayViewModel = viewModel(factory = PlanDayViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var swapAsk by remember { mutableStateOf(false) }
    var editingSnack by remember { mutableStateOf<Int?>(null) }
    var changingFood by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state?.day?.date?.let(::formatDate) ?: "") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    val s = state
                    val targets = vm.targets
                    val off = s != null && targets != null &&
                        TargetCheck.isOff(targets.total(s.day, s.all), targets.calorieTarget, targets.proteinTarget)
                    if (off) {
                        TextButton(onClick = vm::rebalance, enabled = !vm.rebalancing && !vm.swapping) {
                            Text(if (vm.rebalancing) "Rebalancing…" else "Rebalance")
                        }
                    }
                    OutlinedButton(onClick = { swapAsk = true }, enabled = state != null && !vm.swapping && !vm.rebalancing) {
                        Text(if (vm.swapping) "Swapping…" else "Swap dinner")
                    }
                    Button(onClick = { onLog(MealType.DINNER, vm.id, -1) }, enabled = state != null && !vm.swapping) {
                        Text("Log dinner")
                    }
                }
            }
        },
    ) { padding ->
        val s = state ?: return@Scaffold
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(s.day.dinner.title, style = MaterialTheme.typography.headlineSmall)
            vm.targets?.let { DayTotalLine(it, s.day, s.all) }
            DinnerDetails(s.day, s.all, onEditSnack = { editingSnack = it }, onChangeFood = { changingFood = false to it })
            if (s.day.snacks.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    s.day.snacks.forEachIndexed { i, snack ->
                        TextButton(onClick = { onLog(MealType.SNACK, vm.id, i) }) { Text("Log ${snack.name.lowercase()}") }
                    }
                }
            }
        }
    }

    editingSnack?.let { index ->
        state?.day?.snacks?.getOrNull(index)?.let { snack ->
            SnackEditDialog(
                snack,
                onDismiss = { editingSnack = null },
                onSave = { q -> vm.editSnack(index, q) },
                onChangeFood = { changingFood = true to index },
            )
        }
    }
    changingFood?.let { (snack, index) ->
        val day = state?.day ?: return@let
        val name = (if (snack) day.snacks.getOrNull(index)?.name else day.dinner.ingredients.getOrNull(index)?.name) ?: return@let
        ChangeFoodFlow(name, onDismiss = { changingFood = null }, onChosen = { ref -> vm.changeFood(snack, index, ref) })
    }
    if (swapAsk) {
        state?.let { s -> SwapDialog(s.day.dinner.title, onDismiss = { swapAsk = false }, onSwap = vm::swap) }
    }
    vm.error?.let { message ->
        AlertDialog(
            onDismissRequest = vm::dismissError,
            confirmButton = { TextButton(onClick = vm::dismissError) { Text("OK") } },
            title = { Text("Gemini couldn't do that") },
            text = { Text(message) },
        )
    }
}
