package app.shelflife.ui.food

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.shelflife.data.food.CatalogFood
import app.shelflife.data.food.FoodSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Search every food source (my foods, USDA, Open Food Facts) and pick one. Open Food Facts results
 * are saved locally when picked. When nothing fits, [onCreateCustom] starts a custom food.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodPickerSheet(
    initialQuery: String,
    onDismiss: () -> Unit,
    onPick: (CatalogFood) -> Unit,
    onCreateCustom: (name: String) -> Unit,
) {
    val foods = appContainer().foods
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(initialQuery) }
    var offline by remember { mutableStateOf<List<CatalogFood>>(emptyList()) }
    var online by remember { mutableStateOf<List<CatalogFood>?>(null) }
    var onlineError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(query) {
        delay(200)
        offline = foods.searchOffline(query, limit = 15)
    }
    LaunchedEffect(query) {
        online = null
        onlineError = null
        if (query.isBlank()) return@LaunchedEffect
        delay(700) // wait for a pause in typing before going online
        online = try {
            foods.searchOnline(query)
        } catch (e: IOException) {
            onlineError = "Open Food Facts isn't reachable right now."
            emptyList()
        }
    }

    fun pick(food: CatalogFood) {
        scope.launch {
            // Open Food Facts products are copied into "my foods" so they work offline from now on.
            val ref = foods.save(food)
            onPick(food.copy(ref = ref))
            onDismiss()
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("Search foods (English or Hebrew)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                items(offline, key = { it.ref }) { food -> FoodRow(food) { pick(food) } }
                item {
                    Text(
                        "Open Food Facts (packaged products)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                }
                val results = online
                when {
                    query.isBlank() -> {}
                    results == null -> item {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    }
                    results.isEmpty() -> item {
                        Text(
                            onlineError ?: "No products with nutrition data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> items(results, key = { it.ref }) { food -> FoodRow(food) { pick(food) } }
                }
                item {
                    OutlinedButton(
                        onClick = {
                            onCreateCustom(query.trim())
                            onDismiss()
                        },
                        enabled = query.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text(" Not here? Create \"${query.trim()}\" as my food")
                    }
                }
            }
        }
    }
}

@Composable
private fun FoodRow(food: CatalogFood, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(food.name, maxLines = 2) },
        supportingContent = {
            Text(
                "${food.source.label} · ${describePer(food)}",
                style = MaterialTheme.typography.bodySmall,
                color = if (food.source == FoodSource.CUSTOM) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}
