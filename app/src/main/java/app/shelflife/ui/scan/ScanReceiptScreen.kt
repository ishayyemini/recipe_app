package app.shelflife.ui.scan

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.shelflife.data.db.StorageLocation
import app.shelflife.data.db.Units
import app.shelflife.ui.common.BestByDatePickerDialog
import app.shelflife.ui.common.daysUntil
import app.shelflife.ui.common.describeDaysLeft
import app.shelflife.ui.common.formatDate
import app.shelflife.ui.common.formatQuantity
import app.shelflife.util.ImageUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanReceiptScreen(
    onDone: () -> Unit,
    vm: ScanViewModel = viewModel(factory = ScanViewModel.Factory),
) {
    BackHandler(enabled = vm.phase == ScanPhase.Review) { vm.backToCapture() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (vm.phase == ScanPhase.Review) "Check items" else "Scan receipt") },
                navigationIcon = {
                    IconButton(onClick = { if (vm.phase == ScanPhase.Review) vm.backToCapture() else onDone() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            if (vm.phase == ScanPhase.Review) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(onClick = { vm.save(onDone) }, enabled = vm.selectedCount > 0) {
                        Text("Add ${vm.selectedCount} items")
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (vm.phase) {
                ScanPhase.Capture -> CaptureContent(vm)
                ScanPhase.Reading -> Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("Reading your receipt…")
                }
                ScanPhase.Review -> ReviewContent(vm)
            }
        }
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
private fun CaptureContent(vm: ScanViewModel) {
    val context = LocalContext.current
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCameraUri
        if (ok && uri != null) vm.addPhotos(context, listOf(uri))
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) { uris ->
        vm.addPhotos(context, uris)
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            "Take a photo of your supermarket receipt. Long receipt? Add several photos, top to bottom.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                val uri = ImageUtils.newCameraUri(context)
                pendingCameraUri = uri
                camera.launch(uri)
            }) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Take photo")
            }
            OutlinedButton(onClick = {
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Gallery")
            }
        }

        if (vm.photos.isNotEmpty() || vm.loadingPhoto) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(vm.photos) { index, bytes ->
                    Thumbnail(bytes, onRemove = { vm.removePhoto(index) })
                }
                if (vm.loadingPhoto) {
                    item {
                        Box(Modifier.size(96.dp, 128.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))
        Button(
            onClick = vm::read,
            enabled = vm.photos.isNotEmpty() && !vm.loadingPhoto,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (vm.photos.size > 1) "Read ${vm.photos.size} photos" else "Read receipt")
        }
    }
}

@Composable
private fun Thumbnail(bytes: ByteArray, onRemove: () -> Unit) {
    val bitmap = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
    Box(Modifier.size(96.dp, 128.dp)) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        FilledIconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd).size(28.dp)) {
            Icon(Icons.Filled.Close, contentDescription = "Remove photo", modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun ReviewContent(vm: ScanViewModel) {
    var datePickerFor by remember { mutableStateOf<ReviewRow?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "Untick anything you don't want to track. Dates marked ~ are Gemini's guesses — tap to fix.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        items(vm.rows, key = { it.key }) { row ->
            ReviewCard(
                row = row,
                onChange = { change -> vm.update(row.key, change) },
                onPickDate = { datePickerFor = row },
            )
        }
    }

    datePickerFor?.let { row ->
        BestByDatePickerDialog(
            initial = row.bestBy,
            onDismiss = { datePickerFor = null },
            onPicked = { date -> vm.update(row.key) { it.copy(bestBy = date, dateConfirmed = true) } },
        )
    }
}

@Composable
private fun ReviewCard(
    row: ReviewRow,
    onChange: ((ReviewRow) -> ReviewRow) -> Unit,
    onPickDate: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = row.include, onCheckedChange = { c -> onChange { it.copy(include = c) } })
                OutlinedTextField(
                    value = row.name,
                    onValueChange = { v -> onChange { it.copy(name = v) } },
                    singleLine = true,
                    enabled = row.include,
                    modifier = Modifier.weight(1f),
                )
            }
            row.packSize?.takeIf { row.include && row.unit == row.originalUnit }?.let { size ->
                Text(
                    "Containers of ${formatQuantity(size)} ${row.unit}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 48.dp),
                )
            }
            row.originalName?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 48.dp),
                )
            }
            if (row.include) {
                Row(
                    Modifier.padding(start = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = row.quantity,
                        onValueChange = { v -> onChange { it.copy(quantity = v) } },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.End),
                        modifier = Modifier.width(80.dp),
                    )
                    Picker(row.unit, Units.ALL, { it }) { u -> onChange { it.copy(unit = u) } }
                    Picker(row.location, StorageLocation.entries, { it.label }) { l -> onChange { it.copy(location = l) } }
                }
                TextButton(onClick = onPickDate, modifier = Modifier.padding(start = 36.dp)) {
                    val date = row.bestBy
                    Text(
                        if (date == null) "Set best-by date"
                        else "Best by ${if (row.dateConfirmed) "" else "~"}${formatDate(date)} (${describeDaysLeft(daysUntil(date))})",
                    )
                }
            }
        }
    }
}

/** A text button that opens a dropdown of [options]. */
@Composable
private fun <T> Picker(value: T, options: List<T>, label: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text(label(value))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(label(option)) }, onClick = { onPick(option); open = false })
            }
        }
    }
}
