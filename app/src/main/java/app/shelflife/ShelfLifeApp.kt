package app.shelflife

import android.app.Application
import app.shelflife.data.db.AppDatabase
import app.shelflife.data.gemini.GeminiClient
import app.shelflife.data.gemini.ReceiptParser
import app.shelflife.data.settings.SettingsRepository

/** Holds the app-wide singletons. Simple manual dependency injection. */
class AppContainer(app: Application) {
    val database = AppDatabase.create(app)
    val inventoryDao = database.inventoryDao()
    val settings = SettingsRepository(app)
    val gemini = GeminiClient(settings)
    val receiptParser = ReceiptParser(gemini)
}

class ShelfLifeApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
