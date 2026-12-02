package app.shelflife.ui.food

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.shelflife.AppContainer
import app.shelflife.ShelfLifeApp
import app.shelflife.data.food.CatalogFood
import app.shelflife.data.meals.FiveADayKind
import kotlin.math.roundToInt

/** The app's singletons, for the food composables that look things up themselves. */
@Composable
internal fun appContainer(): AppContainer = (LocalContext.current.applicationContext as ShelfLifeApp).container

/** "144 kcal · 17 g protein per 100 g · fruit/veg". */
fun describePer(food: CatalogFood): String {
    val kind = when (food.fiveADayKind) {
        FiveADayKind.FRUIT_VEG -> " · fruit/veg"
        FiveADayKind.DRIED -> " · dried fruit"
        FiveADayKind.JUICE -> " · juice"
        FiveADayKind.PULSES -> " · pulses"
        else -> ""
    }
    val est = if (food.estimated) "~" else ""
    return "$est${food.kcal.roundToInt()} kcal · ${Math.round(food.protein * 10) / 10.0} g protein ${food.per}$kind"
}
