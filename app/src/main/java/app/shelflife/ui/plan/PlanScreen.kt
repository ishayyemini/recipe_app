package app.shelflife.ui.plan

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.shelflife.ui.common.TopLevelInsets

/** Placeholder until the meal planner is built. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen() {
    Scaffold(
        contentWindowInsets = TopLevelInsets,
        topBar = { TopAppBar(title = { Text("Meal plan") }) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                "The weekly planner is coming next.\nFor now, set your targets and diet rules in Settings.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
