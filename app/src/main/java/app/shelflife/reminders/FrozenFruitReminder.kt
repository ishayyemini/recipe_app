package app.shelflife.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.shelflife.MainActivity
import app.shelflife.R
import app.shelflife.ShelfLifeApp
import app.shelflife.data.meals.FrozenFruit
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** Once a day, in the evening, checks the freezer and nudges you to buy shake fruit if it's running low. */
class FrozenFruitWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as ShelfLifeApp).container
        val settings = container.settings.settings.first()
        if (!settings.fruitReminderEnabled) return Result.success()

        val stock = FrozenFruit.stock(container.inventoryDao.getAll())
        if (stock.isLow(settings.frozenFruitLowGrams)) {
            FrozenFruitReminder.notify(
                applicationContext,
                if (stock.grams <= 0) "You're out of frozen fruit for your shake."
                else "Only about ${stock.grams.roundToInt()} g of frozen fruit left for your shake.",
            )
        }
        return Result.success()
    }
}

object FrozenFruitReminder {
    private const val WORK_NAME = "frozen_fruit_reminder"
    private const val CHANNEL_ID = "frozen_fruit"
    private const val NOTIFICATION_ID = 1

    /** Runs the check daily at [hour]:00, or stops it when [enabled] is false. */
    fun schedule(context: Context, enabled: Boolean, hour: Int) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(WORK_NAME)
            return
        }
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(hour.coerceIn(0, 23), 0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val request = PeriodicWorkRequestBuilder<FrozenFruitWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(Duration.between(now, next).toMinutes(), TimeUnit.MINUTES)
            .build()
        // Replace any earlier schedule so a changed hour takes effect.
        work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)
    }

    fun notify(context: Context, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Frozen fruit reminder", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Frozen fruit running low")
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }
}
