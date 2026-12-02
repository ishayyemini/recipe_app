package app.shelflife.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import app.shelflife.ui.common.TopLevelInsets
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)) {

    Scaffold(
        contentWindowInsets = TopLevelInsets,
        topBar = { TopAppBar(title = { Text("Settings") }) },
    ) { padding ->
        if (!vm.loaded) return@Scaffold
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle("Daily targets for the meal plan")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField("Calories", vm.calories, "kcal", Modifier.weight(1f)) { vm.calories = it }
                NumberField("Protein", vm.protein, "g", Modifier.weight(1f)) { vm.protein = it }
            }
            Text(
                "Set this to what the planned meals should add up to; leave room for extra snacks if you like.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Diet rules")
            Text(
                "Anything the planner should always respect, in your own words. " +
                    "For example: \"At least 5 portions of fruit and veg a day\", \"No recipes with egg whites\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            vm.rules.forEachIndexed { index, rule ->
                ListItem(
                    headlineContent = { Text(rule) },
                    trailingContent = {
                        IconButton(onClick = { vm.removeRule(index) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Remove rule")
                        }
                    },
                )
            }
            var newRule by remember { mutableStateOf("") }
            fun addRule() {
                vm.addRule(newRule)
                newRule = ""
            }
            OutlinedTextField(
                value = newRule,
                onValueChange = { newRule = it },
                label = { Text("Add a rule") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { addRule() }),
                trailingIcon = {
                    IconButton(onClick = ::addRule, enabled = newRule.isNotBlank()) {
                        Icon(Icons.Filled.Add, contentDescription = "Add rule")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Meal planner")
            NumberField("Days per plan", vm.planDays, "days", Modifier.fillMaxWidth()) { vm.planDays = it.take(1) }
            Text("Days you usually have time to cook", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                weekStartingSunday.forEach { day ->
                    FilterChip(
                        selected = day in vm.cookingDays,
                        onClick = { vm.cookingDays = if (day in vm.cookingDays) vm.cookingDays - day else vm.cookingDays + day },
                        label = { Text(day.short()) },
                    )
                }
            }
            OutlinedTextField(
                value = vm.noCookDinner,
                onValueChange = { vm.noCookDinner = it },
                label = { Text("Dinner when there's no time to cook") },
                placeholder = { Text("e.g. Raw tofu block with seaweed") },
                supportingText = { Text("Leave empty to let Gemini suggest something quick.") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.snackStyle,
                onValueChange = { vm.snackStyle = it },
                label = { Text("Snacks (with the lunch shake)") },
                placeholder = { Text("e.g. 1 yogurt, 1 fruit, 1-2 veg, maybe some edamame") },
                supportingText = { Text("Snacks stay small; the protein goes into dinner.") },
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Usual grocery trip", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = vm.groceryDay == null, onClick = { vm.groceryDay = null }, label = { Text("None") })
                weekStartingSunday.forEach { day ->
                    FilterChip(selected = vm.groceryDay == day, onClick = { vm.groceryDay = day }, label = { Text(day.short()) })
                }
            }
            Text(
                "These are only defaults: each new plan lets you change its days, cooking days and trip.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Inventory")
            NumberField("Show under \"Use soon\" when this many days are left", vm.soonDays, "days", Modifier.fillMaxWidth()) {
                vm.soonDays = it
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Frozen fruit reminder")
            FruitReminderSwitch(vm.fruitReminder) { vm.fruitReminder = it }
            if (vm.fruitReminder) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField("Check at", vm.reminderHour, ":00", Modifier.weight(1f)) { vm.reminderHour = it.take(2) }
                    NumberField("Remind below", vm.fruitLowGrams, "g", Modifier.weight(1f)) { vm.fruitLowGrams = it }
                }
                Text(
                    "Counts fruit in the Freezer section of your inventory. Bags with no weight " +
                        "(e.g. \"1 pack\" without \"800g\" in the name) count as not low.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Gemini")
            Text(
                "Get a free API key at aistudio.google.com (\"Get API key\"). It's stored only on this phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            var showKey by remember { mutableStateOf(false) }
            OutlinedTextField(
                value = vm.apiKey,
                onValueChange = { vm.apiKey = it },
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showKey) "Hide key" else "Show key",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.model,
                onValueChange = { vm.model = it },
                label = { Text("Model") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                "Changes are saved automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                "Nutrition data: USDA FoodData Central (public domain) and Open Food Facts (ODbL, openfoodfacts.org). Food photos: TheMealDB (themealdb.com) and Wikipedia / Wikimedia Commons.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Switch that asks for the notification permission (Android 13+) when turned on. */
@Composable
private fun FruitReminderSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onChange(granted)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Evening reminder when shake fruit runs low",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = { on ->
            val needsPermission = on && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            if (needsPermission) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else onChange(on)
        })
    }
}

/** The Israeli week starts on Sunday. */
private val weekStartingSunday = listOf(DayOfWeek.SUNDAY) + DayOfWeek.entries.filter { it != DayOfWeek.SUNDAY }

private fun DayOfWeek.short() = getDisplayName(TextStyle.SHORT, Locale.US)

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun NumberField(
    label: String,
    value: String,
    suffix: String,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter(Char::isDigit).take(5)) },
        label = { Text(label) },
        suffix = { Text(suffix) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
