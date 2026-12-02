package app.shelflife.ui.inventory

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.shelflife.data.db.StorageLocation
import app.shelflife.data.db.Units
import app.shelflife.ui.common.BestByDatePickerDialog
import app.shelflife.ui.common.FoodThumb
import app.shelflife.ui.common.PhotoPickerSheet
import app.shelflife.ui.food.FoodMatchRow
import app.shelflife.ui.common.formatDate
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditItemScreen(
    onDone: () -> Unit,
    vm: EditItemViewModel = viewModel(factory = EditItemViewModel.Factory),
) {
    var pickingDate by remember { mutableStateOf(false) }
    var pickingPhoto by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (vm.isNewBatch) "Add batch" else if (vm.isNew) "Add item" else "Edit item") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (!vm.isNew) {
                        IconButton(onClick = { vm.delete(onDone) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete")
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (!vm.loaded) return@Scaffold
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            vm.photoName?.let { photoName ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    FoodThumb(photoName, Modifier.clickable { pickingPhoto = true }, size = 72.dp)
                    TextButton(onClick = { pickingPhoto = true }) { Text("Change photo") }
                }
            }
            OutlinedTextField(
                value = vm.name,
                onValueChange = {
                    // A different name is a different food: match it again.
                    if (it.trim() != vm.name.trim()) vm.foodRef = null
                    vm.name = it
                },
                label = { Text("Name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                supportingText = if (vm.originalName != null) {
                    { Text("On receipt: ${vm.originalName}") }
                } else null,
                modifier = Modifier.fillMaxWidth(),
            )

            FoodMatchRow(name = vm.name, unit = vm.unit, foodRef = vm.foodRef, onFood = { ref, _ -> vm.foodRef = ref })

            OutlinedTextField(
                value = vm.quantity,
                onValueChange = { vm.quantity = it },
                label = { Text("Quantity") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Units.ALL.forEach { u ->
                    FilterChip(selected = vm.unit == u, onClick = { vm.unit = u }, label = { Text(u) })
                }
            }

            if (Units.canHavePacks(vm.unit)) {
                OutlinedTextField(
                    value = vm.packSize,
                    onValueChange = { vm.packSize = it },
                    label = { Text("One container (optional)") },
                    suffix = { Text(Units.smallUnit(vm.unit)) },
                    supportingText = { Text("E.g. 150 for yogurts of 150 g, so meal plans use whole containers.") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Text("Stored in", style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                StorageLocation.entries.forEachIndexed { i, loc ->
                    SegmentedButton(
                        selected = vm.location == loc,
                        onClick = { vm.location = loc },
                        shape = SegmentedButtonDefaults.itemShape(i, StorageLocation.entries.size),
                    ) { Text(loc.label) }
                }
            }

            Text("Best by", style = MaterialTheme.typography.labelLarge)
            OutlinedButton(onClick = { pickingDate = true }, modifier = Modifier.fillMaxWidth()) {
                Text(
                    vm.bestBy?.let { formatDate(it) + if (vm.bestByEstimated) " (estimated)" else "" }
                        ?: "No date – tap to set",
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val today = LocalDate.now()
                listOf("+3 days" to 3L, "+1 week" to 7L, "+2 weeks" to 14L, "+1 month" to 30L, "+6 months" to 182L)
                    .forEach { (label, days) ->
                        AssistChip(onClick = { vm.setDate(today.plusDays(days)) }, label = { Text(label) })
                    }
                if (vm.bestBy != null) {
                    AssistChip(onClick = { vm.setDate(null) }, label = { Text("No date") })
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(onClick = { vm.save(onDone) }, enabled = vm.canSave) { Text("Save") }
            }
        }
    }

    if (pickingPhoto) {
        vm.photoName?.let { PhotoPickerSheet(it, onDismiss = { pickingPhoto = false }) }
    }
    if (pickingDate) {
        BestByDatePickerDialog(
            initial = vm.bestBy,
            onDismiss = { pickingDate = false },
            onPicked = vm::setDate,
        )
    }
}
