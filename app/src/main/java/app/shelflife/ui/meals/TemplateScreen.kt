package app.shelflife.ui.meals

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.shelflife.data.db.MealType
import app.shelflife.data.db.TemplateIngredient
import app.shelflife.data.meals.FiveADay
import app.shelflife.data.meals.FiveADayPart
import app.shelflife.data.meals.formatPortions
import app.shelflife.ui.common.FoodThumb
import app.shelflife.ui.common.formatMacros
import app.shelflife.ui.common.formatAmount
import app.shelflife.ui.common.formatQuantity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplateScreen(
    onDone: () -> Unit,
    vm: TemplateViewModel = viewModel(factory = TemplateViewModel.Factory),
) {
    val ingredients by vm.ingredients.collectAsStateWithLifecycle()
    // null = closed; a blank ingredient (id 0) means "add new".
    var editing by remember { mutableStateOf<TemplateIngredient?>(null) }
    val newIngredient = TemplateIngredient(meal = vm.meal, name = "", quantity = 0.0, unit = "g", calories = 0.0, protein = 0.0)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${vm.meal.label} template") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editing = newIngredient },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add ingredient") },
            )
        },
    ) { padding ->
        val list = ingredients ?: return@Scaffold
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            item {
                Text(
                    when (vm.meal) {
                        MealType.SHAKE ->
                            "The part of your shake that stays the same (protein powder, milk…). " +
                                "Add the fruit when you log it, from a photo of the blender."
                        else ->
                            "What you eat every time. Logging it counts these macros toward the day " +
                                "and takes the ingredients out of your inventory."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
            items(list, key = { it.id }) { ing ->
                ListItem(
                    modifier = Modifier.clickable { editing = ing },
                    leadingContent = { FoodThumb(ing.name) },
                    headlineContent = { Text(ing.name) },
                    supportingContent = {
                        val amount = "${formatAmount(ing.quantity, ing.unit)}"
                        val fruitVeg = ing.fiveADay?.takeIf { it > 0 }?.let { " · ${formatPortions(it)} of 5-a-day" } ?: ""
                        Text(
                            if (ing.macrosMissing) "$amount · macros missing"
                            else "$amount · ${formatMacros(ing.calories, ing.protein, ing.macrosEstimated)}$fruitVeg",
                            color = if (ing.macrosMissing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        IconButton(onClick = { vm.delete(ing) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove ${ing.name}")
                        }
                    },
                )
            }
            if (list.isNotEmpty()) {
                item {
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("Total", style = MaterialTheme.typography.titleSmall) },
                        supportingContent = {
                            val fruitVeg = FiveADay.dayTotal(list.mapNotNull { i -> i.fiveADayKind?.let { FiveADayPart(it, i.fiveADay ?: 0.0) } })
                            Text(
                                formatMacros(list.sumOf { it.calories }, list.sumOf { it.protein }, list.any { it.macrosEstimated }) +
                                    " · ${formatPortions(fruitVeg)} of 5-a-day",
                            )
                        },
                    )
                }
            }
            if (vm.meal == MealType.SHAKE) {
                item {
                    OutlinedTextField(
                        value = vm.fruitGrams,
                        onValueChange = vm::changeFruitGrams,
                        label = { Text("Fruit in a usual shake") },
                        suffix = { Text("g") },
                        supportingText = { Text("Lets meal plans count the fruit (and its 5-a-day) before you log shakes.") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            if (list.any { it.needsEstimate }) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = vm::estimateMissing, enabled = !vm.estimating) {
                            if (vm.estimating) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(if (list.any { it.macrosMissing }) "Estimate missing macros" else "Estimate 5-a-day")
                        }
                    }
                }
            }
        }
    }

    editing?.let { ing ->
        val isNew = ing.id == 0L
        IngredientDialog(
            title = if (isNew) "Add ingredient" else "Edit ingredient",
            initialName = ing.name,
            initialQuantity = ing.quantity.takeIf { it > 0 },
            initialUnit = ing.unit,
            initialCalories = ing.calories.takeUnless { isNew || ing.macrosMissing },
            initialProtein = ing.protein.takeUnless { isNew || ing.macrosMissing },
            onDismiss = { editing = null },
            onSave = { input -> vm.save(ing.takeUnless { isNew }, input) },
        )
    }

    vm.error?.let { message ->
        AlertDialog(
            onDismissRequest = vm::dismissError,
            confirmButton = { TextButton(onClick = vm::dismissError) { Text("OK") } },
            title = { Text("Couldn't estimate") },
            text = { Text(message) },
        )
    }
}
