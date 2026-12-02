package app.shelflife.ui.meals

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.shelflife.data.db.InventoryItem
import app.shelflife.data.db.MealType
import app.shelflife.data.meals.formatPortions
import app.shelflife.ui.common.FoodThumb
import app.shelflife.ui.common.formatAmount
import app.shelflife.ui.common.formatDate
import app.shelflife.ui.common.formatMacros
import app.shelflife.ui.common.formatQuantity
import app.shelflife.util.ImageUtils

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LogMealScreen(
    onDone: () -> Unit,
    vm: LogMealViewModel = viewModel(factory = LogMealViewModel.Factory),
) {
    var adding by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf<Int?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Log ${vm.meal.label.lowercase()}") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            formatMacros(vm.calories, vm.protein, vm.anyEstimated) + " · ${formatPortions(vm.fiveADay)} of 5-a-day",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (vm.portions > 1) {
                            Text("1 of ${vm.portions} portions", style = MaterialTheme.typography.bodySmall)
                        }
                        if (vm.anyMissing) {
                            Text(
                                "Some macros are missing",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    Button(onClick = { vm.save(onDone) }, enabled = vm.canSave) { Text("Log it") }
                }
            }
        },
    ) { padding ->
        if (!vm.loaded) return@Scaffold
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            vm.note?.let { note ->
                item { Text(note, style = MaterialTheme.typography.bodyMedium) }
            }
            if (vm.templateEmpty) {
                item {
                    Text(
                        "Your ${vm.meal.label.lowercase()} template is empty. Add ingredients here, " +
                            "or set up the template from the Meals tab so they're filled in next time.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            items(vm.lines, key = { it.key }) { line ->
                LineCard(
                    line = line,
                    vm = vm,
                    onEdit = { editingKey = line.key },
                )
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("Add ingredient", Icons.Filled.Add, enabled = vm.working == null) { adding = true }
                    if (vm.meal == MealType.SHAKE) FruitPhotoButtons(vm)
                    if (vm.anyNeedsEstimate) {
                        ActionButton(if (vm.anyMissing) "Estimate missing macros" else "Estimate 5-a-day", Icons.Filled.AutoAwesome, enabled = vm.working == null) {
                            vm.estimateMissing()
                        }
                    }
                }
            }
            vm.working?.let { label ->
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(label)
                    }
                }
            }
            if (vm.lines.any { it.estimated }) {
                item {
                    Text(
                        "Numbers marked ~ are Gemini's estimates. Tap an ingredient to correct it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (adding) {
        IngredientDialog(title = "Add ingredient", onDismiss = { adding = false }, onSave = vm::add)
    }
    editingKey?.let { key ->
        val line = vm.lines.firstOrNull { it.key == key } ?: return@let
        IngredientDialog(
            title = "Edit ingredient",
            initialName = line.name,
            initialQuantity = line.qty.takeIf { it > 0 },
            initialUnit = line.unit,
            initialCalories = line.calories.takeIf { line.macrosKnown },
            initialProtein = line.protein.takeIf { line.macrosKnown },
            onDismiss = { editingKey = null },
            onSave = { vm.edit(key, it) },
        )
    }
    vm.error?.let { message ->
        AlertDialog(
            onDismissRequest = vm::dismissError,
            confirmButton = { TextButton(onClick = vm::dismissError) { Text("OK") } },
            title = { Text("Something went wrong") },
            text = { Text(message) },
        )
    }
}

@Composable
private fun LineCard(line: LogLine, vm: LogMealViewModel, onEdit: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FoodThumb(line.name, Modifier.padding(end = 12.dp), size = 40.dp)
                Column(Modifier.weight(1f).clickable(onClick = onEdit)) {
                    Text(line.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (line.macrosKnown) formatMacros(line.calories, line.protein, line.estimated) else "Macros missing",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (line.macrosKnown) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                }
                OutlinedTextField(
                    value = line.quantity,
                    onValueChange = { v -> vm.update(line.key) { it.copy(quantity = v) } },
                    singleLine = true,
                    isError = line.qty <= 0,
                    suffix = { Text(line.unit) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.End),
                    modifier = Modifier.width(112.dp),
                )
                IconButton(onClick = { vm.remove(line.key) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Remove ${line.name}")
                }
            }
            InventoryPicker(line, vm)
        }
    }
}

/** "Take from: Rolled oats (−0.05 kg)" with a menu to pick another item or none. */
@Composable
private fun InventoryPicker(line: LogLine, vm: LogMealViewModel) {
    var open by remember { mutableStateOf(false) }
    val item = vm.item(line.itemId)
    val auto = vm.autoAmount(line)

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(
                    when {
                        item == null -> "Not taken from inventory"
                        auto != null -> "From ${item.name}: −${formatAmount(roundAmount(auto), item.unit)}"
                        else -> "From ${item.name} (${formatAmount(item.quantity, item.unit)})"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                val (matches, others) = vm.choicesFor(line)
                fun pick(id: Long?) {
                    vm.update(line.key) { it.copy(itemId = id, manualAmount = "") }
                    open = false
                }
                DropdownMenuItem(text = { Text("Don't take from inventory") }, onClick = { pick(null) })
                if (matches.isNotEmpty()) HorizontalDivider()
                matches.forEach { DropdownMenuItem(text = { ItemLabel(it) }, onClick = { pick(it.id) }) }
                if (others.isNotEmpty()) HorizontalDivider()
                others.forEach { DropdownMenuItem(text = { ItemLabel(it) }, onClick = { pick(it.id) }) }
            }
        }
        // Units that don't convert (e.g. 50 g from "1 pack"): ask how much of the item was used.
        if (item != null && auto == null) {
            OutlinedTextField(
                value = line.manualAmount,
                onValueChange = { v -> vm.update(line.key) { it.copy(manualAmount = v) } },
                singleLine = true,
                placeholder = { Text("0") },
                prefix = { Text("−") },
                suffix = { Text(item.unit) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.End),
                modifier = Modifier.width(112.dp),
            )
        }
    }
}

@Composable
private fun ItemLabel(item: InventoryItem) {
    val bestBy = item.bestBy?.let { " · best by ${if (item.bestByEstimated) "~" else ""}${formatDate(it)}" } ?: ""
    Text("${item.name} · ${formatAmount(item.quantity, item.unit)} · ${item.location.label}$bestBy")
}

private fun roundAmount(q: Double) = Math.round(q * 1000) / 1000.0

@Composable
private fun FruitPhotoButtons(vm: LogMealViewModel) {
    val context = LocalContext.current
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCameraUri
        if (ok && uri != null) vm.addFruitFromPhoto(context, uri)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.addFruitFromPhoto(context, uri)
    }
    ActionButton("Fruit from blender photo", Icons.Filled.CameraAlt, enabled = vm.working == null) {
        val uri = ImageUtils.newCameraUri(context)
        pendingCameraUri = uri
        camera.launch(uri)
    }
    ActionButton("From gallery", Icons.Filled.PhotoLibrary, enabled = vm.working == null) {
        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
}

@Composable
private fun ActionButton(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}
