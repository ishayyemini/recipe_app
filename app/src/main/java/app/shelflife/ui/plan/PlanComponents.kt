package app.shelflife.ui.plan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.IconButton
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import app.shelflife.ShelfLifeApp
import app.shelflife.data.plan.PlannedSnack
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import app.shelflife.data.gemini.TargetCheck
import app.shelflife.data.meals.FiveADay
import app.shelflife.data.meals.formatPortions
import app.shelflife.data.plan.DayPlan
import app.shelflife.data.plan.DayTargets
import app.shelflife.data.plan.DinnerType
import app.shelflife.data.plan.PlannedDinner
import app.shelflife.data.plan.Source
import app.shelflife.data.plan.dinnerPortion
import app.shelflife.ui.common.FoodThumb
import app.shelflife.ui.common.formatAmount
import app.shelflife.ui.common.formatDate
import app.shelflife.ui.common.formatMacros
import app.shelflife.ui.common.formatQuantity
import java.time.LocalDate
import kotlin.math.roundToInt

/** "Cook · makes 3", "Leftovers from Thu 3 Dec", "No cooking". */
fun describeType(dinner: PlannedDinner): String = when (dinner.type) {
    DinnerType.COOK -> if (dinner.portions > 1) "Cook · makes ${dinner.portions}" else "Cook"
    DinnerType.LEFTOVERS -> "Leftovers" + (dinner.leftoversFrom?.let { from ->
        runCatching { " from ${formatDate(LocalDate.parse(from))}" }.getOrDefault("")
    } ?: "")
    DinnerType.NO_COOK -> "No cooking"
}

/** "Day: ~1950 / 2000 kcal · 120 / 150 g protein · 4 / 5-a-day", in red when the day misses a target. */
@Composable
fun DayTotalLine(targets: DayTargets, day: DayPlan, all: List<DayPlan>) {
    val total = targets.total(day, all)
    val off = TargetCheck.isOff(total, targets.calorieTarget, targets.proteinTarget)
    val kcal = "~${total.calories.roundToInt()}" + (targets.calorieTarget?.let { " / $it" } ?: "") + " kcal"
    val protein = "${total.protein.roundToInt()}" + (targets.proteinTarget?.let { " / $it" } ?: "") + " g protein"
    val fruitVeg = "${formatPortions(total.fiveADay)} / ${FiveADay.TARGET}-a-day"
    Text(
        "Day: $kcal · $protein · $fruitVeg",
        style = MaterialTheme.typography.bodySmall,
        color = if (off) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun SmallLabel(text: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

/** One day of a plan: dinner, its portion's macros and the snacks. Tap for the recipe. */
@Composable
fun DayCard(
    day: DayPlan,
    all: List<DayPlan>,
    targets: DayTargets?,
    swapping: Boolean,
    onOpen: () -> Unit,
    onSwap: () -> Unit,
    rebalancing: Boolean = false,
    onRebalance: (() -> Unit)? = null,
) {
    val off = targets != null && targets.total(day, all).let { TargetCheck.isOff(it, targets.calorieTarget, targets.proteinTarget) }
    val portion = dinnerPortion(day, all)
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatDate(day.date) + if (day.date == LocalDate.now()) " · Today" else "",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                SmallLabel(describeType(day.dinner))
            }
            Text(day.dinner.title, style = MaterialTheme.typography.titleMedium)
            Text(
                formatMacros(portion.calories, portion.protein, estimated = true) + " per portion",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (targets != null) DayTotalLine(targets, day, all)
            if (day.snacks.isNotEmpty()) {
                Text(
                    "Snacks: " + day.snacks.joinToString(", ") { it.name },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                if (off && onRebalance != null) {
                    TextButton(onClick = onRebalance, enabled = !rebalancing && !swapping) {
                        Text(if (rebalancing) "Rebalancing…" else "Rebalance")
                    }
                }
                TextButton(onClick = onSwap, enabled = !swapping && !rebalancing) {
                    if (swapping) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(if (swapping) "Swapping…" else "Swap dinner")
                }
            }
        }
    }
}

/** The full recipe: ingredients with where they come from, steps, and the day's snacks. */
@Composable
fun DinnerDetails(
    day: DayPlan,
    all: List<DayPlan>,
    onEditSnack: ((Int) -> Unit)? = null,
    /** Choose the catalog food of dinner ingredient #index. */
    onChangeFood: ((Int) -> Unit)? = null,
) {
    val dinner = day.dinner
    val source = if (dinner.type == DinnerType.LEFTOVERS) all.firstOrNull { it.date.toString() == dinner.leftoversFrom }?.dinner else null
    val portion = dinnerPortion(day, all)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallLabel(describeType(dinner))
            Text(
                formatMacros(portion.calories, portion.protein, estimated = true) + " per portion",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (source != null) {
            val cookedOn = dinner.leftoversFrom?.let { runCatching { formatDate(LocalDate.parse(it)) }.getOrNull() }
            Text(
                "Reheat a portion of the ${source.title} you cooked" + (cookedOn?.let { " on $it" } ?: "") + ".",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (dinner.ingredients.isNotEmpty()) {
            Text(
                if (dinner.portions > 1) "Ingredients (for all ${dinner.portions} portions)" else "Ingredients",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            dinner.ingredients.forEachIndexed { index, ing ->
                Row(
                    modifier = if (onChangeFood != null) Modifier.fillMaxWidth().clickable { onChangeFood(index) } else Modifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FoodThumb(ing.name, size = 36.dp)
                    Column(Modifier.weight(1f)) {
                        Text("${ing.name} · ${formatAmount(roundNicely(ing.quantity), ing.unit)}")
                        Text(
                            formatMacros(ing.calories, ing.protein, estimated = ing.foodRef == null) +
                                if (ing.foodRef == null) " · not matched, tap to choose" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SourceLabel(ing.source)
                }
            }
        }
        if (dinner.steps.isNotEmpty()) {
            Text("Steps", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            dinner.steps.forEachIndexed { i, step -> Text("${i + 1}. $step", style = MaterialTheme.typography.bodyMedium) }
        }
        if (day.snacks.isNotEmpty()) {
            Text("Snacks", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            if (onEditSnack != null) {
                Text(
                    "Tap a snack to change its amount. Snacks you change stay as you set them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            day.snacks.forEachIndexed { index, snack ->
                Row(
                    modifier = if (onEditSnack != null) Modifier.fillMaxWidth().clickable { onEditSnack(index) } else Modifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FoodThumb(snack.name, size = 36.dp)
                    Column(Modifier.weight(1f)) {
                        Text("${snack.name} · ${formatAmount(roundNicely(snack.quantity), snack.unit)}" + if (snack.edited) " (your amount)" else "")
                        Text(
                            formatMacros(snack.calories, snack.protein, estimated = snack.foodRef == null),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SourceLabel(snack.source)
                }
            }
        }
    }
}

@Composable
fun SourceLabel(source: Source) {
    val colors = MaterialTheme.colorScheme
    val (bg, fg) = when (source) {
        Source.INVENTORY -> colors.surfaceVariant to colors.onSurfaceVariant
        Source.TRIP -> colors.primaryContainer to colors.onPrimaryContainer
        Source.MINIMARKET -> colors.tertiaryContainer to colors.onTertiaryContainer
    }
    Surface(color = bg, contentColor = fg, shape = MaterialTheme.shapes.small) {
        Text(source.label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

/** Amounts scaled for portions can come out like 333.3333 g. */
fun roundNicely(q: Double): Double = when {
    q >= 20 -> Math.round(q).toDouble()
    q >= 1 -> Math.round(q * 10) / 10.0
    else -> Math.round(q * 100) / 100.0
}

/** Asks for an optional wish ("something with lentils") before swapping a dinner. */
@Composable
fun SwapDialog(title: String, onDismiss: () -> Unit, onSwap: (hint: String) -> Unit) {
    var hint by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Swap \"$title\"") },
        text = {
            OutlinedTextField(
                value = hint,
                onValueChange = { hint = it },
                label = { Text("Anything you'd like? (optional)") },
                placeholder = { Text("e.g. something with lentils") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onSwap(hint)
                onDismiss()
            }) { Text("Swap") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Change a planned snack's amount (by whole containers for packaged foods), or remove it. */
@Composable
fun SnackEditDialog(
    snack: PlannedSnack,
    onDismiss: () -> Unit,
    onSave: (quantity: Double?) -> Unit,
    onChangeFood: (() -> Unit)? = null,
) {
    val plans = (LocalContext.current.applicationContext as ShelfLifeApp).container.plans
    val container by produceState<Double?>(null, snack) { value = plans.containerSize(snack.name, snack.unit) }
    var text by remember { mutableStateOf(formatQuantity(roundNicely(snack.quantity))) }
    val quantity = text.toDoubleOrNull()?.takeIf { it > 0 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(snack.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    container?.let { step ->
                        IconButton(onClick = { text = formatQuantity(roundNicely(((quantity ?: 0.0) - step).coerceAtLeast(step))) }) {
                            Icon(Icons.Filled.Remove, contentDescription = "One container less")
                        }
                    }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        suffix = { Text(snack.unit) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    container?.let { step ->
                        IconButton(onClick = { text = formatQuantity(roundNicely((quantity ?: 0.0) + step)) }) {
                            Icon(Icons.Filled.Add, contentDescription = "One container more")
                        }
                    }
                }
                container?.let {
                    Text(
                        "1 container = ${formatAmount(roundNicely(it), snack.unit)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onChangeFood != null) {
                    Text(
                        "Food: " + (snack.foodName ?: "not matched to a food"),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (snack.foodRef == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = {
                        onChangeFood()
                        onDismiss()
                    }) { Text("Change food") }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = quantity != null, onClick = {
                onSave(quantity)
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    onSave(null)
                    onDismiss()
                }) { Text("Remove") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
