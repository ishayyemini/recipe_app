package app.shelflife

import android.app.Application
import app.shelflife.data.db.AppDatabase
import app.shelflife.data.food.FoodCatalog
import app.shelflife.data.food.FoodLinker
import app.shelflife.data.food.FoodMatcher
import app.shelflife.data.food.OpenFoodFacts
import app.shelflife.data.food.UsdaFoods
import app.shelflife.data.gemini.GeminiClient
import app.shelflife.data.gemini.MealEstimator
import app.shelflife.data.gemini.MealPlanner
import app.shelflife.data.gemini.ReceiptParser
import app.shelflife.data.images.FoodImageRepository
import app.shelflife.data.meals.MealRepository
import app.shelflife.data.plan.PlanRepository
import app.shelflife.data.settings.SettingsRepository
import app.shelflife.reminders.FrozenFruitReminder
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Holds the app-wide singletons. Simple manual dependency injection. */
class AppContainer(app: Application) {
    /** For work that must finish even when the screen that started it closes (e.g. saving settings). */
    val appScope = CoroutineScope(SupervisorJob())

    val database = AppDatabase.create(app)
    val inventoryDao = database.inventoryDao()
    val mealDao = database.mealDao()
    val mealRepository = MealRepository(database)
    val settings = SettingsRepository(app)
    val gemini = GeminiClient(settings)
    val receiptParser = ReceiptParser(gemini)
    val foodImages = FoodImageRepository(app, database.foodImageDao())
    val foods = FoodCatalog(UsdaFoods(app), database.myFoodDao(), OpenFoodFacts(foodImages.http))
    val foodMatcher = FoodMatcher(foods, database.foodMatchDao(), gemini)
    val mealEstimator = MealEstimator(gemini, foodMatcher)
    val foodLinker = FoodLinker(foods, foodMatcher, inventoryDao, mealDao)
    val planDao = database.planDao()
    val plans = PlanRepository(planDao, MealPlanner(gemini), settings, mealDao, inventoryDao, foodMatcher, foods)
}

class ShelfLifeApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        // Keep the frozen-fruit reminder in step with its settings.
        container.appScope.launch {
            container.settings.settings
                .map { it.fruitReminderEnabled to it.fruitReminderHour }
                .distinctUntilChanged()
                .collect { (enabled, hour) -> FrozenFruitReminder.schedule(this@ShelfLifeApp, enabled, hour) }
        }

        // Link inventory and templates from before the food catalog to foods (needs Gemini for new names).
        container.appScope.launch {
            if (container.settings.settings.first().geminiApiKey.isNotBlank()) container.foodLinker.linkAll()
        }
    }

    /** Coil's image loader for food photos; downloads go through the client that sends our User-Agent. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.foodImages.http })) }
            .crossfade(true)
            .build()
}
