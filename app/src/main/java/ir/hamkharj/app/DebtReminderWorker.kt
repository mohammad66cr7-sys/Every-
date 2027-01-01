package ir.hamkharj.app

import ir.hamkharj.app.data.HamKharjDatabase

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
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
import java.util.concurrent.TimeUnit
import java.time.LocalDate

class DebtReminderWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return Result.success()

        val dueDebts = HamKharjDatabase.get(context).dao().findOpenDebtsDueOnOrBefore(LocalDate.now().toEpochDay())
        if (dueDebts.isEmpty()) return Result.success()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "یادآوری بدهی", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("یادآوری سررسید هم‌خرج")
            .setContentText("${dueDebts.size} بدهی سررسیدشده یا عقب‌افتاده داری؛ حساب‌ها را بررسی کن.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        return Result.success()
    }

    companion object {
        const val CHANNEL_ID = "hamkharj_debt_reminders"
        private const val NOTIFICATION_ID = 2601

        fun enable(context: Context) {
            val request = PeriodicWorkRequestBuilder<DebtReminderWorker>(24, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "hamkharj_daily_debt_reminder",
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun disable(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork("hamkharj_daily_debt_reminder")
        }
    }
}
