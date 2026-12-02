package app.shelflife.ui.inventory

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.shelflife.data.db.InventoryItem
import app.shelflife.data.meals.Packs
import app.shelflife.ui.common.DaysLeftChip
import app.shelflife.ui.common.FoodThumb
import app.shelflife.ui.common.TopLevelInsets
import app.shelflife.ui.common.formatAmount
import app.shelflife.ui.common.formatDate
import app.shelflife.ui.common.formatQuantity
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryScreen(
    onAddItem: () -> Unit,
    onEditItem: (Long) -> Unit,
    onAddBatch: (copyFromId: Long) -> Unit,
    onScanReceipt: () -> Unit,
    vm: InventoryViewModel = viewModel(factory = InventoryViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var expanded by remember { mutableStateOf(emptySet<String>()) }

    fun usedUp(item: InventoryItem, oneOfSeveral: Boolean) {
        vm.remove(item)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val what = if (oneOfSeveral) "${item.name} (${formatAmount(item.quantity, item.unit)}, oldest batch)" else item.name
            val result = snackbar.showSnackbar("Used up $what", actionLabel = "Undo")
            if (result == SnackbarResult.ActionPerformed) vm.restore(item)
        }
    }

    Scaffold(
        contentWindowInsets = TopLevelInsets,
        topBar = { TopAppBar(title = { Text("Inventory") }) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallFloatingActionButton(onClick = onScanReceipt) {
                    Icon(Icons.Filled.CameraAlt, contentDescription = "Scan receipt")
                }
                ExtendedFloatingActionButton(
                    onClick = onAddItem,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Add item") },
                )
            }
        },
    ) { padding ->
        if (state.isEmpty) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Nothing here yet.\nScan a supermarket receipt or add items by hand.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 160.dp),
        ) {
            val actions = GroupActions(
                soonDays = state.soonDays,
                isExpanded = { it.key in expanded },
                onToggle = { g -> expanded = if (g.key in expanded) expanded - g.key else expanded + g.key },
                onEdit = onEditItem,
                onAddBatch = onAddBatch,
                onUsedUp = ::usedUp,
            )
            section("Use soon", state.useSoon, showLocation = true, highlight = true, actions)
            state.byLocation.forEach { (location, groups) ->
                section(location.label, groups, showLocation = false, highlight = false, actions)
            }
        }
    }
}

private class GroupActions(
    val soonDays: Int,
    val isExpanded: (FoodGroup) -> Boolean,
    val onToggle: (FoodGroup) -> Unit,
    val onEdit: (Long) -> Unit,
    val onAddBatch: (Long) -> Unit,
    /** The batch, and whether other batches of the same food remain. */
    val onUsedUp: (InventoryItem, Boolean) -> Unit,
)

private fun LazyListScope.section(
    title: String,
    groups: List<FoodGroup>,
    showLocation: Boolean,
    highlight: Boolean,
    actions: GroupActions,
) {
    if (groups.isEmpty()) return
    item(key = "header-$title") {
        Text(
            text = "$title (${groups.size})",
            style = MaterialTheme.typography.titleSmall,
            color = if (highlight) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
        )
    }
    groups.forEach { group ->
        val several = group.batches.size > 1
        val open = several && actions.isExpanded(group)
        item(key = "group-${group.key}") {
            ListItem(
                // One batch: open it. Several: show them.
                modifier = Modifier.clickable {
                    if (several) actions.onToggle(group) else actions.onEdit(group.oldest.id)
                },
                leadingContent = { FoodThumb(group.name) },
                headlineContent = { Text(group.name) },
                supportingContent = {
                    val parts = buildList {
                        add(group.quantityText + (Packs.describe(group.oldest)?.takeIf { !several }?.let { " ($it)" } ?: ""))
                        if (several) add("${group.batches.size} batches")
                        if (showLocation) add(group.oldest.location.label)
                    }
                    Text(parts.joinToString(" · "))
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DaysLeftChip(group.oldest.bestBy, group.oldest.bestByEstimated, actions.soonDays)
                        if (several) {
                            Icon(
                                if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (open) "Hide batches" else "Show batches",
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                        IconButton(onClick = { actions.onUsedUp(group.oldest, several) }) {
                            Icon(
                                Icons.Filled.CheckCircleOutline,
                                contentDescription = if (several) "Used up oldest batch" else "Used up",
                            )
                        }
                    }
                },
            )
        }
        if (open) {
            items(group.batches, key = { it.id }) { batch -> BatchRow(batch, actions) }
            item(key = "add-batch-${group.key}") {
                TextButton(
                    onClick = { actions.onAddBatch(group.oldest.id) },
                    modifier = Modifier.padding(start = 72.dp),
                ) { Text("Add another batch") }
            }
        }
    }
}

@Composable
private fun BatchRow(batch: InventoryItem, actions: GroupActions) {
    ListItem(
        modifier = Modifier.clickable { actions.onEdit(batch.id) }.padding(start = 56.dp),
        headlineContent = {
            Text("${formatAmount(batch.quantity, batch.unit)}" + (Packs.describe(batch)?.let { " ($it)" } ?: ""))
        },
        supportingContent = { Text("Added ${formatDate(batch.addedOn)}") },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DaysLeftChip(batch.bestBy, batch.bestByEstimated, actions.soonDays)
                IconButton(onClick = { actions.onUsedUp(batch, true) }) {
                    Icon(Icons.Filled.CheckCircleOutline, contentDescription = "Used up this batch")
                }
            }
        },
    )
}
