package app.shelflife.ui.meals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.shelflife.data.db.Units
import app.shelflife.data.food.Nutrition
import app.shelflife.data.meals.formatPortions
import app.shelflife.ui.common.formatMacros
import app.shelflife.ui.common.formatQuantity
import app.shelflife.ui.food.FoodMatchRow
import app.shelflife.ui.food.appContainer

/** What the user entered in [IngredientDialog]: the amount, and the catalog food it is. */
data class IngredientInput(
    val name: String,
    val quantity: Double,
    val unit: String,
    /** The matched catalog food (FoodRef); its nutrition is what counts. */
    val foodRef: String,
    /** Grams in one piece/pack when the match said so; null = the food's own default. */
    val gramsPerUnit: Double?,
)

/**
 * Add or edit one ingredient. The name is matched to a catalog food automatically; the user can pick
 * another, tweak its numbers into a food of their own, or create a custom food when nothing fits.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IngredientDialog(
    title: String,
    initialName: String = "",
    initialQuantity: Double? = null,
    initialUnit: String = "g",
    initialFoodRef: String? = null,
    onDismiss: () -> Unit,
    onSave: (IngredientInput) -> Unit,
) {
    val container = appContainer()
    var name by remember { mutableStateOf(initialName) }
    var quantity by remember { mutableStateOf(initialQuantity?.let(::formatQuantity) ?: "") }
    var unit by remember { mutableStateOf(initialUnit) }
    var foodRef by remember { mutableStateOf(initialFoodRef) }
    var gramsPerUnit by remember { mutableStateOf<Double?>(null) }
    val qty = quantity.toDoubleOrNull()?.takeIf { it > 0 }

    val preview by produceState<Nutrition?>(null, foodRef, qty, unit, gramsPerUnit) {
        value = container.foods.get(foodRef)?.let { food -> qty?.let { container.foods.nutrition(food, it, unit, gramsPerUnit) } }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        // A different name is a different food: match it again.
                        if (it.trim() != name.trim()) {
                            foodRef = null
                            gramsPerUnit = null
                        }
                        name = it
                    },
                    label = { Text("Name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = quantity,
                    onValueChange = { quantity = it },
                    label = { Text("Amount") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Units.ALL.forEach { u ->
                        FilterChip(selected = unit == u, onClick = { unit = u; gramsPerUnit = null }, label = { Text(u) })
                    }
                }
                FoodMatchRow(
                    name = name,
                    unit = unit,
                    foodRef = foodRef,
                    onFood = { ref, grams ->
                        foodRef = ref
                        gramsPerUnit = grams
                    },
                )
                val n = preview
                when {
                    n != null -> Text(
                        "This amount: " + formatMacros(n.calories, n.protein, n.food.estimated) +
                            if (n.fiveADay > 0) " · ${formatPortions(n.fiveADay)} of 5-a-day" else "",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    foodRef != null && qty != null -> Text(
                        "Can't weigh \"${formatQuantity(qty)} $unit\" of this food. Use grams, or give the food a piece weight (Tweak macros).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && qty != null && foodRef != null,
                onClick = {
                    onSave(IngredientInput(name.trim(), qty ?: return@TextButton, unit, foodRef ?: return@TextButton, gramsPerUnit))
                    onDismiss()
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
