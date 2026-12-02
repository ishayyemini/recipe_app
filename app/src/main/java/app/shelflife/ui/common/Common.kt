package app.shelflife.ui.common

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Insets for screens shown above the bottom navigation bar (which already handles the bottom inset). */
val TopLevelInsets: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

fun formatQuantity(q: Double): String =
    if (q == Math.floor(q)) q.toLong().toString() else String.format(java.util.Locale.US, "%.2f", q).trimEnd('0').trimEnd('.')

/** "2 packs", "1 pack", "300 g": the amount with its unit, plural where English needs it. */
fun formatAmount(q: Double, unit: String): String =
    "${formatQuantity(q)} ${if (unit == "pack" && q != 1.0) "packs" else unit}"

private val shortDate = DateTimeFormatter.ofPattern("EEE d MMM")

fun formatDate(date: LocalDate): String = date.format(shortDate)

fun daysUntil(date: LocalDate, today: LocalDate = LocalDate.now()): Long =
    ChronoUnit.DAYS.between(today, date)

fun describeDaysLeft(days: Long): String = when {
    days < -1 -> "Expired ${-days}d ago"
    days == -1L -> "Expired yesterday"
    days == 0L -> "Today"
    days == 1L -> "Tomorrow"
    else -> "${days}d"
}

/** Colored pill showing how long until an item's best-by date. "~" marks estimated dates. */
@Composable
fun DaysLeftChip(bestBy: LocalDate?, estimated: Boolean, soonDays: Int) {
    if (bestBy == null) return
    val days = daysUntil(bestBy)
    val colors = MaterialTheme.colorScheme
    val (bg, fg) = when {
        days <= 1 -> colors.errorContainer to colors.onErrorContainer
        days <= soonDays -> colors.tertiaryContainer to colors.onTertiaryContainer
        else -> colors.surfaceVariant to colors.onSurfaceVariant
    }
    Surface(color = bg, contentColor = fg, shape = MaterialTheme.shapes.small) {
        Text(
            text = (if (estimated) "~" else "") + describeDaysLeft(days),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BestByDatePickerDialog(
    initial: LocalDate?,
    onDismiss: () -> Unit,
    onPicked: (LocalDate) -> Unit,
) {
    // The Material date picker works in UTC milliseconds.
    val state = rememberDatePickerState(
        initialSelectedDateMillis = (initial ?: LocalDate.now())
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let {
                    onPicked(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(state = state)
    }
}

/** "~520 kcal · 32 g protein"; the "~" marks numbers that include a Gemini estimate. */
fun formatMacros(calories: Double, protein: Double, estimated: Boolean): String =
    (if (estimated) "~" else "") + "${calories.roundToInt()} kcal · ${protein.roundToInt()} g protein"
