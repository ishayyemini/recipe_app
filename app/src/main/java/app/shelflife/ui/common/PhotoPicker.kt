package app.shelflife.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.shelflife.ShelfLifeApp
import app.shelflife.data.images.PhotoOption
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.IOException

/** Bottom sheet for picking [name]'s photo from TheMealDB, Wikipedia and Wikimedia Commons. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoPickerSheet(name: String, onDismiss: () -> Unit) {
    val images = (LocalContext.current.applicationContext as ShelfLifeApp).container.foodImages
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf<List<PhotoOption>?>(null) }
    var current by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(name) {
        current = images.urlFor(name)
        options = try {
            images.options(name)
        } catch (e: IOException) {
            error = "Couldn't load photos. Check your connection."
            emptyList()
        }
    }

    fun pick(action: suspend () -> Unit) {
        scope.launch {
            action()
            onDismiss()
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Photo for $name", style = MaterialTheme.typography.titleLarge)
            Text(
                "Used for every batch of this food. Photos from TheMealDB, Wikipedia and Wikimedia Commons.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pick { images.reset(name) } }) { Text("Automatic") }
                OutlinedButton(onClick = { pick { images.choose(name, null) } }) { Text("No photo") }
            }
            when (val list = options) {
                null -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                else -> {
                    if (list.isEmpty()) {
                        Text(error ?: "No photos found for this name. Try a simpler name, like \"Kiwi\".")
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(104.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 32.dp),
                    ) {
                        items(list, key = { it.url }) { option ->
                            PhotoCell(option, selected = option.url == current) { pick { images.choose(name, option.url) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoCell(option: PhotoOption, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AsyncImage(
            model = option.url,
            contentDescription = "Photo from ${option.source}",
            contentScale = if (option.source == "TheMealDB") ContentScale.Fit else ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .then(
                    if (selected) Modifier.border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), shape)
                    else Modifier,
                )
                .clickable(onClick = onClick),
        )
        Text(option.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
