package app.shelflife.ui.plan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.shelflife.data.db.MealType
import app.shelflife.data.plan.DayPlan
import app.shelflife.data.plan.ShoppingLine
import app.shelflife.data.plan.Source
import app.shelflife.ui.common.FoodThumb
import app.shelflife.ui.common.TopLevelInsets
import app.shelflife.ui.common.formatAmount
import app.shelflife.ui.common.formatDate
import app.shelflife.ui.common.formatQuantity

/** The Meals tab: today, the current plan, and its shopping list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(
    onLogMeal: (MealType) -> Unit,
    onEditTemplate: (MealType) -> Unit,
    onLogPlanned: (meal: MealType, planDayId: Long, snackIndex: Int) -> Unit,
    onOpenPlanDay: (Long) -> Unit,
    onNewPlan: () -> Unit,
    vm: PlanViewModel = viewModel(factory = PlanViewModel.Factory),
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        contentWindowInsets = TopLevelInsets,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Meals") },
                    actions = {
                        if (tab == 1 && state.plan != null) {
                            TextButton(onClick = onNewPlan) {
                                Icon(Icons.Filled.Add, contentDescription = null)
                                Text("New plan")
                            }
                        }
                    },
                )
                PrimaryTabRow(selectedTabIndex = tab) {
                    listOf("Today", "Plan", "Shopping").forEachIndexed { i, label ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
                    }
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (tab) {
            0 -> TodayTab(onLogMeal, onEditTemplate, onLogPlanned, onOpenPlanDay, modifier)
            1 -> PlanTab(state, vm, onOpenPlanDay, onNewPlan, modifier)
            else -> ShoppingTab(state, vm, onNewPlan, modifier)
        }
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

@Composable
private fun NoPlan(text: String, onNewPlan: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
            Button(onClick = onNewPlan) { Text("Make a plan") }
        }
    }
}

@Composable
private fun PlanTab(state: PlanUiState, vm: PlanViewModel, onOpenDay: (Long) -> Unit, onNewPlan: () -> Unit, modifier: Modifier) {
    val plan = state.plan
    if (state.loading) return
    if (plan == null) {
        NoPlan("No plan yet. Gemini plans your dinners and snacks around what you have and what's about to expire.", onNewPlan, modifier)
        return
    }
    var swapAsk by remember { mutableStateOf<DayPlan?>(null) }
    val all = state.dayPlans

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "${formatDate(plan.startDate)} – ${formatDate(plan.endDate)}" +
                    (plan.groceryTrip?.let { " · grocery trip ${formatDate(it)}" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(state.days, key = { it.first }) { (id, day) ->
            DayCard(
                day = day,
                all = all,
                targets = vm.targets,
                swapping = vm.swapping == day.date,
                onOpen = { onOpenDay(id) },
                onSwap = { swapAsk = day },
                rebalancing = vm.rebalancing == day.date,
                onRebalance = { vm.rebalance(day.date) },
            )
        }
    }

    swapAsk?.let { day ->
        SwapDialog(day.dinner.title, onDismiss = { swapAsk = null }, onSwap = { hint -> vm.swap(day.date, hint) })
    }
}

@Composable
private fun ShoppingTab(state: PlanUiState, vm: PlanViewModel, onNewPlan: () -> Unit, modifier: Modifier) {
    val plan = state.plan
    if (state.loading) return
    if (plan == null) {
        NoPlan("The shopping list comes from your meal plan.", onNewPlan, modifier)
        return
    }
    if (state.shopping.isEmpty()) {
        Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text("Nothing to buy: the plan uses what you have.", textAlign = TextAlign.Center)
        }
        return
    }
    val trip = state.shopping.filter { it.source == Source.TRIP }
    val mini = state.shopping.filter { it.source == Source.MINIMARKET }

    LazyColumn(modifier = modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        if (trip.isNotEmpty()) {
            item { Header("Grocery trip" + (plan.groceryTrip?.let { " · ${formatDate(it)}" } ?: "")) }
            items(trip, key = { it.key }) { line -> ShoppingRow(line, line.key in state.checked) { vm.toggle(line) } }
        }
        if (mini.isNotEmpty()) {
            item { Header("Minimarket top-ups") }
            items(mini, key = { it.key }) { line -> ShoppingRow(line, line.key in state.checked) { vm.toggle(line) } }
        }
        item {
            Text(
                "Ticking an item doesn't add it to the inventory: scan the receipt (or add it) when you're home.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun ShoppingRow(line: ShoppingLine, checked: Boolean, onToggle: () -> Unit) {
    ListItem(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle),
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = { onToggle() })
                FoodThumb(line.name, size = 36.dp)
            }
        },
        headlineContent = {
            Text(
                "${line.name} · ${formatAmount(roundNicely(line.quantity), line.unit)}",
                textDecoration = if (checked) TextDecoration.LineThrough else null,
            )
        },
        supportingContent = {
            Text("For ${line.meals.joinToString(", ")} · needed ${formatDate(line.neededBy)}", maxLines = 2)
        },
    )
}
