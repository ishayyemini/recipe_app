package app.shelflife.ui.meals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.shelflife.data.db.Units
import app.shelflife.ui.common.formatQuantity
import kotlin.math.roundToInt

/** What the user typed into [IngredientDialog]. Macros are null when left blank. */
data class IngredientInput(
    val name: String,
    val quantity: Double,
    val unit: String,
    val calories: Double?,
    val protein: Double?,
    /** False when the macro fields were left as they were, so the caller can rescale them to a new quantity. */
    val macrosEdited: Boolean,
)

/** Add or edit one ingredient. Leave the macros blank to have Gemini estimate them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IngredientDialog(
    title: String,
    initialName: String = "",
    initialQuantity: Double? = null,
    initialUnit: String = "g",
    initialCalories: Double? = null,
    initialProtein: Double? = null,
    onDismiss: () -> Unit,
    onSave: (IngredientInput) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var quantity by remember { mutableStateOf(initialQuantity?.let(::formatQuantity) ?: "") }
    var unit by remember { mutableStateOf(initialUnit) }
    val startCalories = remember { initialCalories?.roundToInt()?.toString() ?: "" }
    val startProtein = remember { initialProtein?.let { formatQuantity(Math.round(it * 10) / 10.0) } ?: "" }
    var calories by remember { mutableStateOf(startCalories) }
    var protein by remember { mutableStateOf(startProtein) }
    val qty = quantity.toDoubleOrNull()?.takeIf { it > 0 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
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
                        FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = calories,
                        onValueChange = { calories = it },
                        label = { Text("Calories") },
                        suffix = { Text("kcal") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = protein,
                        onValueChange = { protein = it },
                        label = { Text("Protein") },
                        suffix = { Text("g") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    "Macros are for the whole amount. Leave them blank and tap \"Estimate\" to let Gemini fill them in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && qty != null,
                onClick = {
                    val edited = calories != startCalories || protein != startProtein
                    onSave(
                        IngredientInput(
                            name = name.trim(),
                            quantity = qty ?: return@TextButton,
                            unit = unit,
                            calories = calories.toDoubleOrNull()?.coerceAtLeast(0.0),
                            protein = protein.toDoubleOrNull()?.coerceAtLeast(0.0),
                            macrosEdited = edited,
                        ),
                    )
                    onDismiss()
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
