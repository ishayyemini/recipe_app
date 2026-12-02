package app.shelflife.ui.food

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.shelflife.data.food.CatalogFood
import app.shelflife.data.food.FoodSource
import app.shelflife.data.food.MyFood
import app.shelflife.data.gemini.GeminiException
import app.shelflife.data.meals.FiveADayKind
import app.shelflife.ui.common.formatQuantity
import kotlinx.coroutines.launch

/**
 * Creates one of "my foods", or edits one. With [basedOn], starts from another catalog food's numbers
 * ("tweak"), so the correction becomes a food of its own and sticks wherever it's used.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomFoodDialog(
    initialName: String,
    basedOn: CatalogFood? = null,
    onDismiss: () -> Unit,
    onSaved: (ref: String) -> Unit,
) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    // Tweaking one of my own foods edits it in place; anything else gets a new food.
    var existing by remember { mutableStateOf<MyFood?>(null) }
    LaunchedEffect(basedOn) {
        existing = container.foods.myFood(basedOn?.ref)?.takeIf { it.source == FoodSource.CUSTOM }
    }

    fun num(d: Double?) = d?.let { formatQuantity(Math.round(it * 10) / 10.0) } ?: ""
    var name by remember { mutableStateOf(basedOn?.let { if (it.source == FoodSource.CUSTOM) it.name else "$initialName (mine)" } ?: initialName) }
    var perPiece by remember { mutableStateOf(basedOn?.perPiece ?: false) }
    var kcal by remember { mutableStateOf(num(basedOn?.kcal)) }
    var protein by remember { mutableStateOf(num(basedOn?.protein)) }
    var pieceGrams by remember { mutableStateOf(num(basedOn?.gramsPerPiece)) }
    var kind by remember { mutableStateOf(basedOn?.fiveADayKind ?: FiveADayKind.NONE) }
    var estimated by remember { mutableStateOf(basedOn?.estimated ?: false) }
    var guessing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val kcalValue = kcal.toDoubleOrNull()
    val proteinValue = protein.toDoubleOrNull()
    val valid = name.isNotBlank() && kcalValue != null && proteinValue != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing != null) "Edit my food" else "My food") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Nutrition from the label", style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = !perPiece, onClick = { perPiece = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) {
                        Text("Per 100 g")
                    }
                    SegmentedButton(selected = perPiece, onClick = { perPiece = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) {
                        Text("Per piece")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = kcal,
                        onValueChange = { kcal = it; estimated = false },
                        label = { Text("Calories") },
                        suffix = { Text("kcal") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = protein,
                        onValueChange = { protein = it; estimated = false },
                        label = { Text("Protein") },
                        suffix = { Text("g") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = pieceGrams,
                    onValueChange = { pieceGrams = it },
                    label = { Text("One piece weighs (optional)") },
                    suffix = { Text("g") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Counts toward 5-a-day as", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        FiveADayKind.NONE to "Doesn't count",
                        FiveADayKind.FRUIT_VEG to "Fruit/veg",
                        FiveADayKind.DRIED to "Dried fruit",
                        FiveADayKind.JUICE to "Juice",
                        FiveADayKind.PULSES to "Pulses",
                    ).forEach { (k, label) ->
                        FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(label) })
                    }
                }
                if (basedOn == null) {
                    OutlinedButton(
                        enabled = name.isNotBlank() && !guessing,
                        onClick = {
                            guessing = true
                            error = null
                            scope.launch {
                                try {
                                    val g = container.mealEstimator.guessPer100g(name.trim())
                                    perPiece = false
                                    kcal = num(g.calories)
                                    protein = num(g.protein)
                                    kind = g.fiveADayKind
                                    estimated = true
                                } catch (e: GeminiException) {
                                    error = e.message
                                } finally {
                                    guessing = false
                                }
                            }
                        },
                    ) {
                        if (guessing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Fill in with Gemini (estimate)")
                    }
                }
                if (estimated) {
                    Text(
                        "These numbers are an estimate. The package label is better if you have it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    scope.launch {
                        val food = (existing ?: MyFood(name = "", source = FoodSource.CUSTOM, kcal = 0.0, protein = 0.0)).copy(
                            name = name.trim(),
                            kcal = kcalValue ?: return@launch,
                            protein = proteinValue ?: return@launch,
                            perPiece = perPiece,
                            gramsPerPiece = pieceGrams.toDoubleOrNull()?.takeIf { it > 0 },
                            gramsPerPack = existing?.gramsPerPack ?: basedOn?.gramsPerPack,
                            fiveADayKind = kind,
                            estimated = estimated,
                            basedOn = existing?.basedOn ?: basedOn?.ref,
                        )
                        onSaved(container.foods.saveCustom(food))
                        onDismiss()
                    }
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
