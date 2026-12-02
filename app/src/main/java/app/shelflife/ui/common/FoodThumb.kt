package app.shelflife.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.shelflife.ShelfLifeApp
import coil3.compose.AsyncImage

/**
 * A small photo of [name] (from TheMealDB or Wikipedia), on a tinted tile that shows the first
 * letter while the photo loads or when there isn't one.
 */
@Composable
fun FoodThumb(name: String, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val app = LocalContext.current.applicationContext as ShelfLifeApp
    val images = app.container.foodImages
    // Reload when the user picks a different photo for this (or any) food.
    val revision by images.revision.collectAsState()
    val url by produceState<String?>(null, name, revision) { value = images.urlFor(name) }
    val colors = MaterialTheme.colorScheme
    // A stable tint per name so the letter tiles don't all look the same.
    val tints = listOf(colors.primaryContainer, colors.secondaryContainer, colors.tertiaryContainer)
    val tint = tints[(name.lowercase().hashCode() and Int.MAX_VALUE) % tints.size]

    Box(
        modifier.size(size).clip(RoundedCornerShape(12.dp)).background(tint),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurfaceVariant,
        )
        url?.let {
            var loaded by remember(it) { mutableStateOf(false) }
            // TheMealDB pictures are cut-outs, so fit them with a margin on a plain tile.
            val cutout = "themealdb" in it
            AsyncImage(
                model = it,
                contentDescription = null,
                contentScale = if (cutout) ContentScale.Fit else ContentScale.Crop,
                onSuccess = { loaded = true },
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (loaded) Modifier.background(if (cutout) colors.surfaceContainerHighest else tint) else Modifier)
                    .padding(if (cutout) 4.dp else 0.dp),
            )
        }
    }
}
