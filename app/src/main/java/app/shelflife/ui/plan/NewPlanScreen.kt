package app.shelflife.ui.plan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.shelflife.data.plan.DayPlan
import app.shelflife.data.plan.Source
import app.shelflife.ui.common.BestByDatePickerDialog
import app.shelflife.ui.common.formatDate
import app.shelflife.ui.food.ChangeFoodFlow
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewPlanScreen(
    onDone: () -> Unit,
    vm: NewPlanViewModel = viewModel(factory = NewPlanViewModel.Factory),
) {
    BackHandler(enabled = vm.phase == NewPlanPhase.Review) { vm.backToSetup() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (vm.phase == NewPlanPhase.Review) "Your plan" else "New plan") },
                navigationIcon = {
                    IconButton(onClick = { if (vm.phase == NewPlanPhase.Review) vm.backToSetup() else onDone() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    when (vm.phase) {
                        NewPlanPhase.Setup -> Button(onClick = vm::generate, enabled = vm.loaded) { Text("Plan it") }
                        NewPlanPhase.Review -> {
                            OutlinedButton(onClick = vm::generate, enabled = vm.swapping == null) { Text("Start over") }
                            Button(onClick = { vm.save(onDone) }, enabled = vm.swapping == null) { Text("Save plan") }
                        }
                        NewPlanPhase.Generating -> {}
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (vm.phase) {
                NewPlanPhase.Setup -> if (vm.loaded) SetupContent(vm)
                NewPlanPhase.Generating -> Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("Planning ${vm.days} days…")
                }
                NewPlanPhase.Review -> ReviewContent(vm)
            }
        }
    }

    vm.error?.let { message ->
        AlertDialog(
            onDismissRequest = vm::dismissError,
            confirmButton = { TextButton(onClick = vm::dismissError) { Text("OK") } },
            title = { Text("Something went wrong") },
            text = { Text(message) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetupContent(vm: NewPlanViewModel) {
    var pickingStart by remember { mutableStateOf(false) }
    val today = LocalDate.now()

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (vm.targets?.hasTargets == false) {
            Text(
                "You haven't set calorie or protein targets in Settings, so the plan can't aim for them. " +
                    "Set them first for a plan that fits your goals.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (vm.hasCurrentPlan) {
            Text(
                "This replaces your current plan.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Label("Starts")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = vm.start == today, onClick = { vm.changeStart(today) }, label = { Text("Today") })
            FilterChip(selected = vm.start == today.plusDays(1), onClick = { vm.changeStart(today.plusDays(1)) }, label = { Text("Tomorrow") })
            val other = vm.start != today && vm.start != today.plusDays(1)
            FilterChip(
                selected = other,
                onClick = { pickingStart = true },
                label = { Text(if (other) formatDate(vm.start) else "Other day…") },
            )
        }

        Label("Days")
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.changeDays(vm.days - 1) }, enabled = vm.days > 1) {
                Icon(Icons.Filled.Remove, contentDescription = "Fewer days")
            }
            Text("${vm.days}", style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = { vm.changeDays(vm.days + 1) }, enabled = vm.days < NewPlanViewModel.MAX_DAYS) {
                Icon(Icons.Filled.Add, contentDescription = "More days")
            }
            Text(
                "until ${formatDate(vm.dates.last())}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Label("Days you'll have time to cook")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            vm.dates.forEach { date ->
                FilterChip(selected = date in vm.cookDates, onClick = { vm.toggleCook(date) }, label = { Text(formatDate(date)) })
            }
        }
        Hint("On other days you'll eat leftovers, or your no-cook dinner (set it in Settings).")

        Label("Grocery trip")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = vm.groceryTrip == null, onClick = { vm.groceryTrip = null }, label = { Text("None") })
            vm.dates.forEach { date ->
                FilterChip(selected = vm.groceryTrip == date, onClick = { vm.groceryTrip = date }, label = { Text(formatDate(date)) })
            }
        }
        Hint(
            if (vm.groceryTrip == null) "Meals use what you have, with a few minimarket top-ups if needed."
            else "Before the trip, meals use what you have; the shopping list says what to buy.",
        )

        OutlinedTextField(
            value = vm.notes,
            onValueChange = { vm.notes = it },
            label = { Text("Notes for this plan (optional)") },
            placeholder = { Text("e.g. eating out Thursday, want something spicy") },
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (pickingStart) {
        BestByDatePickerDialog(initial = vm.start, onDismiss = { pickingStart = false }, onPicked = vm::changeStart)
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewContent(vm: NewPlanViewModel) {
    var open by remember { mutableStateOf<DayPlan?>(null) }
    var swapAsk by remember { mutableStateOf<DayPlan?>(null) }
    var editingSnack by remember { mutableStateOf<Pair<LocalDate, Int>?>(null) }
    // (date, is a snack, index) of the item whose food is being chosen.
    var changingFood by remember { mutableStateOf<Triple<LocalDate, Boolean, Int>?>(null) }
    val shopping = vm.shopping

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(
                "Check the plan before saving. Tap a day for the recipe, or swap any dinner. Numbers marked ~ are Gemini's estimates.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        items(vm.draft, key = { it.date.toString() }) { day ->
            DayCard(
                day = day,
                all = vm.draft,
                targets = vm.targets,
                swapping = vm.swapping == day.date,
                onOpen = { open = day },
                onSwap = { swapAsk = day },
                rebalancing = vm.rebalancing == day.date,
                onRebalance = { vm.rebalance(day.date) },
            )
        }
        item {
            val trip = shopping.count { it.source == Source.TRIP }
            val mini = shopping.count { it.source == Source.MINIMARKET }
            Text(
                when {
                    shopping.isEmpty() -> "Everything comes from what you have. Nothing to buy."
                    else -> "To buy: " + listOfNotNull(
                        trip.takeIf { it > 0 }?.let { "$it at the grocery trip" },
                        mini.takeIf { it > 0 }?.let { "$it from a minimarket" },
                    ).joinToString(", ") + ". The full list is in the Shopping tab after saving."
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
        }
    }

    open?.let { day ->
        // Show the current version, in case it was swapped while open.
        val current = vm.draft.firstOrNull { it.date == day.date } ?: day
        ModalBottomSheet(onDismissRequest = { open = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(formatDate(current.date), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(current.dinner.title, style = MaterialTheme.typography.titleLarge)
                vm.targets?.let { DayTotalLine(it, current, vm.draft) }
                DinnerDetails(
                    current,
                    vm.draft,
                    onEditSnack = { i -> editingSnack = current.date to i },
                    onChangeFood = { i -> changingFood = Triple(current.date, false, i) },
                )
            }
        }
    }
    editingSnack?.let { (date, index) ->
        val snack = vm.draft.firstOrNull { it.date == date }?.snacks?.getOrNull(index) ?: return@let
        SnackEditDialog(
            snack,
            onDismiss = { editingSnack = null },
            onSave = { q -> vm.editSnack(date, index, q) },
            onChangeFood = { changingFood = Triple(date, true, index) },
        )
    }
    changingFood?.let { (date, snack, index) ->
        val day = vm.draft.firstOrNull { it.date == date } ?: return@let
        val name = (if (snack) day.snacks.getOrNull(index)?.name else day.dinner.ingredients.getOrNull(index)?.name) ?: return@let
        ChangeFoodFlow(name, onDismiss = { changingFood = null }, onChosen = { ref -> vm.changeFood(date, snack, index, ref) })
    }
    swapAsk?.let { day ->
        SwapDialog(day.dinner.title, onDismiss = { swapAsk = null }, onSwap = { hint -> vm.swap(day.date, hint) })
    }
}
