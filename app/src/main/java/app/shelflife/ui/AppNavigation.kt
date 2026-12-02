package app.shelflife.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.shelflife.AppContainer
import app.shelflife.ShelfLifeApp
import app.shelflife.ui.inventory.EditItemScreen
import app.shelflife.ui.inventory.InventoryScreen
import app.shelflife.ui.meals.LogMealScreen
import app.shelflife.ui.meals.TemplateScreen
import app.shelflife.ui.plan.NewPlanScreen
import app.shelflife.ui.plan.PlanDayScreen
import app.shelflife.ui.plan.PlanScreen
import app.shelflife.ui.scan.ScanReceiptScreen
import app.shelflife.ui.settings.SettingsScreen

/** Gives ViewModel factories access to the app's singletons. */
val CreationExtras.container: AppContainer
    get() = (this[APPLICATION_KEY] as ShelfLifeApp).container

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    Inventory("inventory", "Inventory", Icons.Filled.Kitchen),
    Plan("plan", "Meals", Icons.Filled.RestaurantMenu),
    Settings("settings", "Settings", Icons.Filled.Settings),
}

@Composable
fun AppNavigation() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showTabs = Tab.entries.any { it.route == currentRoute }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showTabs) {
                NavigationBar {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Tab.Inventory.route,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            composable(Tab.Inventory.route) {
                InventoryScreen(
                    onAddItem = { nav.navigate("item/0") },
                    onEditItem = { id -> nav.navigate("item/$id") },
                    onAddBatch = { id -> nav.navigate("item/0?copyFrom=$id") },
                    onScanReceipt = { nav.navigate("scan") },
                )
            }
            composable(Tab.Plan.route) {
                PlanScreen(
                    onLogMeal = { meal -> nav.navigate("log/${meal.name}") },
                    onEditTemplate = { meal -> nav.navigate("template/${meal.name}") },
                    onLogPlanned = { meal, dayId, snack -> nav.navigate("log/${meal.name}?planDay=$dayId&snack=$snack") },
                    onOpenPlanDay = { id -> nav.navigate("plan/day/$id") },
                    onNewPlan = { nav.navigate("plan/new") },
                )
            }
            composable(Tab.Settings.route) { SettingsScreen() }
            composable(
                // copyFrom: an existing item whose name, unit and place a new batch starts from.
                "item/{id}?copyFrom={copyFrom}",
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType },
                    navArgument("copyFrom") { type = NavType.LongType; defaultValue = 0L },
                ),
            ) {
                EditItemScreen(onDone = { nav.popBackStack() })
            }
            composable("scan") {
                ScanReceiptScreen(onDone = { nav.popBackStack() })
            }
            // {meal} is a MealType name.
            // planDay/snack: log a meal from the plan (snack = -1 for its dinner).
            composable(
                "log/{meal}?planDay={planDay}&snack={snack}",
                arguments = listOf(
                    navArgument("planDay") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("snack") { type = NavType.IntType; defaultValue = -1 },
                ),
            ) {
                LogMealScreen(onDone = { nav.popBackStack() })
            }
            composable("plan/new") {
                NewPlanScreen(onDone = { nav.popBackStack() })
            }
            composable("plan/day/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                PlanDayScreen(
                    onBack = { nav.popBackStack() },
                    onLog = { meal, dayId, snack -> nav.navigate("log/${meal.name}?planDay=$dayId&snack=$snack") },
                )
            }
            composable("template/{meal}") {
                TemplateScreen(onDone = { nav.popBackStack() })
            }
        }
    }
}
