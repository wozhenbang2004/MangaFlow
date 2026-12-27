package dev.mangaflow.ui

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.mangaflow.APP_DISPLAY_NAME
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@androidx.compose.runtime.Composable
internal actual fun rememberAgendaPermission(result: (Boolean) -> Unit): () -> Unit {
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(), result)
    return {
        if (Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        else result(true)
    }
}

private const val CHANNEL = "kayo-personal-calendar"
private const val NOTICE_ID = 40577

private fun permitted(context: Context, manager: NotificationManager): Boolean {
    if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED) return false
    return manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

internal actual suspend fun agendaDelivery(context: Context, enabled: Boolean): AgendaDelivery =
    withContext(Dispatchers.IO) {
        val app = context.applicationContext
        try {
            val manager = app.getSystemService(NotificationManager::class.java)
                ?: return@withContext AgendaDelivery.UNKNOWN
            if (!permitted(app, manager)) return@withContext AgendaDelivery.MUTED
            if (!enabled) return@withContext AgendaDelivery.AVAILABLE
            val work = WorkManager.getInstance(app).getWorkInfosForUniqueWork(CHANNEL).get(8, TimeUnit.SECONDS)
            if (manager.getNotificationChannel(CHANNEL) == null || work.none { !it.state.isFinished })
                AgendaDelivery.MISSING else AgendaDelivery.AVAILABLE
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { AgendaDelivery.UNKNOWN }
    }

internal actual fun openAgendaNotifications(context: Context): Boolean {
    val app = context.applicationContext
    val channel = runCatching {
        app.getSystemService(NotificationManager::class.java)?.takeIf { it.areNotificationsEnabled() }
            ?.getNotificationChannel(CHANNEL)
    }.getOrNull()
    fun launch(intent: Intent) = runCatching {
        app.startActivity(intent.putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (channel != null && launch(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channel.id))) return true
    return launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS))
}

internal actual suspend fun scheduleAgendaReminders(context: Context, enabled: Boolean): String? {
    val app = context.applicationContext
    val manager = app.getSystemService(NotificationManager::class.java)
    val work = WorkManager.getInstance(app)
    if (!enabled) {
        manager?.cancel(NOTICE_ID)
        work.cancelUniqueWork(CHANNEL).result.get(20, TimeUnit.SECONDS)
        return null
    }
    if (manager == null) return "系统通知服务不可用。"
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "追更日历", NotificationManager.IMPORTANCE_DEFAULT))
    if (!permitted(app, manager)) return "请允许应用通知并开启「追更日历」通知类别，再开启提醒。"
    val task = PeriodicWorkRequestBuilder<AgendaReminderWorker>(2, TimeUnit.HOURS).build()
    work.enqueueUniquePeriodicWork(CHANNEL, ExistingPeriodicWorkPolicy.UPDATE, task).result.get(20, TimeUnit.SECONDS)
    return null
}

class AgendaReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        return try {
            showDueAgendaReminder(app) {
                val manager = app.getSystemService(NotificationManager::class.java) ?: return@showDueAgendaReminder false
                if (!permitted(app, manager) || manager.getNotificationChannel(CHANNEL) == null)
                    return@showDueAgendaReminder false
                val launch = app.packageManager.getLaunchIntentForPackage(app.packageName)
                    ?: return@showDueAgendaReminder false
                launch.putExtra("open_agenda", true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                val tap = PendingIntent.getActivity(app, NOTICE_ID, launch,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                manager.notify(NOTICE_ID, Notification.Builder(app, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_menu_today)
                    .setContentTitle("$APP_DISPLAY_NAME · 追更日历")
                    .setContentText("今天有追更或阅读安排，轻触查看。")
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setContentIntent(tap).setAutoCancel(true).build())
                true
            }
            Result.success()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { if (runAttemptCount < 2) Result.retry() else Result.failure() }
    }
}
