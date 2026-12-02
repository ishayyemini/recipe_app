package app.shelflife.ui.food

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** Search for the food [name] really is (or create it as your own), then report its ref. */
@Composable
fun ChangeFoodFlow(name: String, onDismiss: () -> Unit, onChosen: (ref: String) -> Unit) {
    var creating by remember { mutableStateOf<String?>(null) }
    val customName = creating
    if (customName == null) {
        FoodPickerSheet(
            initialQuery = name,
            onDismiss = { if (creating == null) onDismiss() },
            onPick = { onChosen(it.ref) },
            onCreateCustom = { creating = it },
        )
    } else {
        CustomFoodDialog(
            initialName = customName,
            onDismiss = onDismiss,
            onSaved = onChosen,
        )
    }
}
