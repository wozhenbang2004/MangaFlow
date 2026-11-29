package dev.mangaflow.novel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.mangaflow.MangaApplicationServices
import dev.mangaflow.platform.PlatformContext
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal actual suspend fun scheduleNovelDownloadExecution(context: PlatformContext, recover: Boolean): Unit =
    withContext(Dispatchers.IO) {
        val request = OneTimeWorkRequestBuilder<NovelDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .build()
        // An enqueue can arrive after an active drain has read its final snapshot.
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "mangaflow-novel-downloads",
            if (recover) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.APPEND_OR_REPLACE,
            request,
        ).result.get(20L, TimeUnit.SECONDS)
        Unit
    }

/** A foreground execution lease for the single process-owned novel queue. */
class NovelDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val services = withContext(Dispatchers.Main.immediate) {
            MangaApplicationServices.get(applicationContext).novels
        }
        if (!services.hasPendingDownloads()) return Result.success()
        return try {
            applicationContext.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "轻小说下载", NotificationManager.IMPORTANCE_LOW),
            )
            setForeground(foreground())
            services.runDownloadWorker { setForeground(foreground(it)) }
            Result.success()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Foreground limits and a failed queue write leave the request persisted for recovery.
            Result.retry()
        }
    }

    private fun foreground(item: NovelDownloadJob? = null): ForegroundInfo {
        val context = applicationContext
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(item?.book?.title ?: "轻小说下载")
            .setContentText(item?.chapter?.title ?: "正在准备下载")
            .setProgress(0, 0, true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .apply {
                launch?.let { setContentIntent(PendingIntent.getActivity(context, NOTIFICATION_ID, it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)) }
            }.build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTIFICATION_ID, notification)
    }

    private companion object {
        const val CHANNEL = "mangaflow-novel-downloads"
        const val NOTIFICATION_ID = -84238
    }
}
