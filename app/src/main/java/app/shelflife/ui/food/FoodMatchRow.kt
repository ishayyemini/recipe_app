package app.shelflife.ui.food

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.shelflife.data.food.CatalogFood
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shows which catalog food an ingredient is, matching it automatically from [name] when it isn't
 * matched yet. "Change" searches every source; "Tweak" turns the numbers into a food of your own.
 * Choices made here are remembered for that name everywhere.
 */
@Composable
fun FoodMatchRow(
    name: String,
    unit: String,
    foodRef: String?,
    onFood: (ref: String?, gramsPerUnit: Double?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    var matching by remember { mutableStateOf(false) }
    var searched by remember(name, unit) { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf<Pair<String, CatalogFood?>?>(null) }
    val food by produceState<CatalogFood?>(null, foodRef) { value = container.foods.get(foodRef) }

    // Auto-match once typing pauses; one Gemini call per new name, then it's remembered.
    LaunchedEffect(name, unit, foodRef) {
        if (foodRef != null || name.isBlank()) return@LaunchedEffect
        delay(800)
        matching = true
        val match = container.foodMatcher.matchOne(name.trim(), unit)
        matching = false
        searched = true
        if (match != null) onFood(match.food.ref, match.gramsPerUnit)
    }

    fun chosen(ref: String) {
        scope.launch { container.foodMatcher.remember(name.trim(), unit, ref) }
        onFood(ref, null)
    }

    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            val f = food
            when {
                matching -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Finding the food…", style = MaterialTheme.typography.bodyMedium)
                }
                f != null -> {
                    Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    Text(
                        "${f.source.label} · ${describePer(f)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                name.isBlank() -> Text("Type a name to find the food.", style = MaterialTheme.typography.bodyMedium)
                else -> Text(
                    if (searched) "No matching food found. Search yourself, or create it as your own food."
                    else "Not matched to a food yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { picking = true }, enabled = name.isNotBlank()) { Text(if (food == null) "Search" else "Change") }
                if (food != null) TextButton(onClick = { custom = name.trim() to food }) { Text("Tweak macros") }
                else TextButton(onClick = { custom = name.trim() to null }, enabled = name.isNotBlank()) { Text("Create my food") }
            }
        }
    }

    if (picking) {
        FoodPickerSheet(
            initialQuery = name.trim(),
            onDismiss = { picking = false },
            onPick = { chosen(it.ref) },
            onCreateCustom = { q -> custom = q to null },
        )
    }
    custom?.let { (n, basedOn) ->
        CustomFoodDialog(initialName = n, basedOn = basedOn, onDismiss = { custom = null }, onSaved = ::chosen)
    }
}
