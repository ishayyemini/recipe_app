package app.shelflife.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.shelflife.data.db.MealLogEntry
import app.shelflife.data.db.MealType
import app.shelflife.data.meals.FiveADay
import app.shelflife.data.meals.formatPortions
import app.shelflife.ui.common.FoodThumb
import app.shelflife.ui.common.formatMacros
import app.shelflife.ui.common.formatAmount
import app.shelflife.ui.common.formatQuantity
import kotlin.math.roundToInt

/** Today's meals: progress toward the targets, the fixed meals, tonight's planned dinner, and what's been logged. */
@Composable
fun TodayTab(
    onLogMeal: (MealType) -> Unit,
    onEditTemplate: (MealType) -> Unit,
    onLogPlanned: (meal: MealType, planDayId: Long, snackIndex: Int) -> Unit,
    onOpenPlanDay: (Long) -> Unit,
    modifier: Modifier = Modifier,
    vm: TodayViewModel = viewModel(factory = TodayViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<MealLogEntry?>(null) }

    if (state.loading) return
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { TargetsCard(state) }
        items(listOf(MealType.BREAKFAST, MealType.SHAKE)) { meal ->
            TemplateMealCard(state, meal, onLog = { onLogMeal(meal) }, onEdit = { onEditTemplate(meal) })
        }
        state.planned?.let { planned ->
            item { PlannedTodayCard(planned, state, onLogPlanned, onOpenPlanDay) }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onLogMeal(MealType.DINNER) }) {
                    Text(if (state.planned != null) "Log another dinner" else "Log dinner")
                }
                OutlinedButton(onClick = { onLogMeal(MealType.SNACK) }) { Text("Log snack") }
            }
        }
        if (state.entries.isNotEmpty()) {
            item {
                Text(
                    "Eaten today",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            items(state.entries, key = { it.id }) { entry ->
                ListItem(
                    headlineContent = { Text("${entry.meal.label} · ${formatMacros(entry.calories, entry.protein, entry.estimated)}") },
                    supportingContent = { Text(entry.summary, maxLines = 2) },
                    trailingContent = {
                        IconButton(onClick = { deleting = entry }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove from today")
                        }
                    },
                )
            }
        }
    }

    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Remove ${entry.meal.label.lowercase()}?") },
            text = { Text("It will no longer count toward today. Ingredients it took from the inventory aren't put back.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(entry)
                    deleting = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PlannedTodayCard(
    planned: PlannedToday,
    state: TodayUiState,
    onLogPlanned: (MealType, Long, Int) -> Unit,
    onOpenPlanDay: (Long) -> Unit,
) {
    val dinner = planned.day.dinner
    val dinnerLogged = state.entries.any { it.meal == MealType.DINNER }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tonight's dinner", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (dinnerLogged) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Logged today", tint = MaterialTheme.colorScheme.primary)
                }
            }
            Text(dinner.title, style = MaterialTheme.typography.bodyLarge)
            Text(
                describeType(dinner) + " · " + formatMacros(planned.portion.calories, planned.portion.protein, estimated = true),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (dinnerLogged) {
                    FilledTonalButton(onClick = { onLogPlanned(MealType.DINNER, planned.rowId, -1) }) { Text("Log again") }
                } else {
                    Button(onClick = { onLogPlanned(MealType.DINNER, planned.rowId, -1) }) { Text("Log dinner") }
                }
                TextButton(onClick = { onOpenPlanDay(planned.rowId) }) { Text("Recipe") }
            }
            planned.day.snacks.forEachIndexed { i, snack ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FoodThumb(snack.name, size = 32.dp)
                    Text(
                        "${snack.name} · ${formatAmount(roundNicely(snack.quantity), snack.unit)}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f).padding(start = 12.dp),
                    )
                    TextButton(onClick = { onLogPlanned(MealType.SNACK, planned.rowId, i) }) { Text("Log") }
                }
            }
        }
    }
}

@Composable
private fun TargetsCard(state: TodayUiState) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val mark = if (state.anyEstimated) "~" else ""
            Progress("Calories", state.calories, state.settings.calorieTarget, "kcal", mark)
            Progress("Protein", state.protein, state.settings.proteinTarget, "g", mark)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("5-a-day: ${formatPortions(state.fiveADay)} / ${FiveADay.TARGET}", style = MaterialTheme.typography.bodyLarge)
                LinearProgressIndicator(
                    progress = { (state.fiveADay / FiveADay.TARGET).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (state.settings.calorieTarget == null || state.settings.proteinTarget == null) {
                Text(
                    "Set your daily targets in Settings to see progress.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Progress(label: String, value: Double, target: Int?, unit: String, mark: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "$label: $mark${value.roundToInt()}${target?.let { " / $it" } ?: ""} $unit",
            style = MaterialTheme.typography.bodyLarge,
        )
        if (target != null) {
            LinearProgressIndicator(progress = { (value / target).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun TemplateMealCard(state: TodayUiState, meal: MealType, onLog: () -> Unit, onEdit: () -> Unit) {
    val template = state.template(meal)
    val logged = state.logged(meal)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(meal.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (logged) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Logged today", tint = MaterialTheme.colorScheme.primary)
                }
            }
            Text(
                if (template.isEmpty()) "Not set up yet."
                else "${template.size} ingredients · " +
                    formatMacros(template.sumOf { it.calories }, template.sumOf { it.protein }, template.any { it.macrosEstimated }) +
                    if (meal == MealType.SHAKE) " + fruit" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (meal == MealType.SHAKE) FruitStockLine(state)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (logged) {
                    FilledTonalButton(onClick = onLog) { Text("Log again") }
                } else {
                    Button(onClick = onLog) { Text("Log ${meal.label.lowercase()}") }
                }
                TextButton(onClick = onEdit) { Text(if (template.isEmpty()) "Set up" else "Edit template") }
            }
        }
    }
}

@Composable
private fun FruitStockLine(state: TodayUiState) {
    val fruit = state.fruit
    val text = buildString {
        append("Frozen fruit: ")
        when {
            fruit.grams <= 0 && fruit.unknownWeightItems == 0 -> append("none in the freezer")
            else -> {
                if (fruit.grams > 0) append("~${fruit.grams.roundToInt()} g")
                if (fruit.unknownWeightItems > 0) {
                    if (fruit.grams > 0) append(" + ")
                    append("${fruit.unknownWeightItems} unweighed")
                }
            }
        }
        if (state.fruitLow) append(" (running low)")
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (state.fruitLow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
