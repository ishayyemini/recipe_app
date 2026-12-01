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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.shelflife.data.db.InventoryItem
import app.shelflife.ui.common.DaysLeftChip
import app.shelflife.ui.common.TopLevelInsets
import app.shelflife.ui.common.formatQuantity
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryScreen(
    onAddItem: () -> Unit,
    onEditItem: (Long) -> Unit,
    onScanReceipt: () -> Unit,
    vm: InventoryViewModel = viewModel(factory = InventoryViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun usedUp(item: InventoryItem) {
        vm.remove(item)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar("Removed ${item.name}", actionLabel = "Undo")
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
            section(
                title = "Use soon",
                items = state.useSoon,
                soonDays = state.soonDays,
                showLocation = true,
                highlight = true,
                onClick = onEditItem,
                onUsedUp = ::usedUp,
            )
            state.byLocation.forEach { (location, items) ->
                section(
                    title = location.label,
                    items = items,
                    soonDays = state.soonDays,
                    showLocation = false,
                    highlight = false,
                    onClick = onEditItem,
                    onUsedUp = ::usedUp,
                )
            }
        }
    }
}

private fun LazyListScope.section(
    title: String,
    items: List<InventoryItem>,
    soonDays: Int,
    showLocation: Boolean,
    highlight: Boolean,
    onClick: (Long) -> Unit,
    onUsedUp: (InventoryItem) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = "header-$title") {
        Text(
            text = "$title (${items.size})",
            style = MaterialTheme.typography.titleSmall,
            color = if (highlight) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
        )
    }
    items(items, key = { it.id }) { item ->
        ListItem(
            modifier = Modifier.clickable { onClick(item.id) },
            headlineContent = { Text(item.name) },
            supportingContent = {
                val parts = buildList {
                    add("${formatQuantity(item.quantity)} ${item.unit}")
                    if (showLocation) add(item.location.label)
                }
                Text(parts.joinToString(" · "))
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DaysLeftChip(item.bestBy, item.bestByEstimated, soonDays)
                    IconButton(onClick = { onUsedUp(item) }) {
                        Icon(Icons.Filled.CheckCircleOutline, contentDescription = "Used up")
                    }
                }
            },
        )
    }
}
