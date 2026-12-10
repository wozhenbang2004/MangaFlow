package dev.mangaflow.sync

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.MangaApplicationServices
import dev.mangaflow.ui.SettingsToggle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

@Composable
internal actual fun LanBackgroundReceiveSetting(controller: LanReadingSyncController, state: LanReadingSyncState) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startLanReadingReceiver(context, controller)
        else controller.receptionFailed("请允许通知，后台和锁屏时才能看到同步邀请。")
    }
    SettingsToggle("后台和锁屏接收邀请", state.backgroundReceiving, Icons.Outlined.Notifications,
        enabled = state.enabled || state.backgroundReceiving, onCheckedChange = { enabled ->
            if (!enabled) {
                controller.setBackgroundReceiving(false)
                context.stopService(Intent(context, LanReadingReceiverService::class.java))
            } else if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else startLanReadingReceiver(context, controller)
        })
}

private fun startLanReadingReceiver(context: Context, controller: LanReadingSyncController) {
    if (!controller.state.value.enabled) return
    val notifications = requireNotNull(context.getSystemService(NotificationManager::class.java))
    notifications.createLanReadingChannels()
    if (!notifications.canNotifyLanReading()) {
        controller.receptionFailed("请在系统设置里允许「局域网同步邀请」通知，再开启后台接收。")
        return
    }
    try {
        ContextCompat.startForegroundService(context, Intent(context, LanReadingReceiverService::class.java))
    } catch (_: IllegalStateException) {
        controller.receptionFailed("请保持 $APP_DISPLAY_NAME 打开，再开启后台接收。")
    } catch (_: SecurityException) {
        controller.receptionFailed("系统未允许后台接收，请检查应用权限。")
    }
}

private const val STATUS_CHANNEL = "kayo_lan_receiver"
private const val INVITE_CHANNEL = "kayo_lan_invites"

private fun NotificationManager.createLanReadingChannels() = createNotificationChannels(listOf(
    NotificationChannel(STATUS_CHANNEL, "局域网后台接收", NotificationManager.IMPORTANCE_LOW),
    NotificationChannel(INVITE_CHANNEL, "局域网同步邀请", NotificationManager.IMPORTANCE_HIGH),
))

private fun NotificationManager.canNotifyLanReading() = areNotificationsEnabled() &&
    getNotificationChannel(INVITE_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

class LanReadingReceiverService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controller by lazy { MangaApplicationServices.get(applicationContext).lanReadingSync }
    private val notifications by lazy { requireNotNull(getSystemService(NotificationManager::class.java)) }
    private var observation: Job? = null
    private var multicast: WifiManager.MulticastLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            controller.setBackgroundReceiving(false)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (observation != null) return START_STICKY
        notifications.createLanReadingChannels()
        try {
            val status = statusNotification()
            if (Build.VERSION.SDK_INT >= 29) startForeground(STATUS_ID, status, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(STATUS_ID, status)
            if (!controller.state.value.enabled || !notifications.canNotifyLanReading()) {
                if (controller.state.value.enabled)
                    controller.receptionFailed("请在系统设置里允许「局域网同步邀请」通知，再开启后台接收。")
                stopSelf(startId)
                return START_NOT_STICKY
            }
            val wifi = applicationContext.getSystemService(WifiManager::class.java)
            multicast = wifi?.createMulticastLock("kayo-lan-invite")?.also {
                it.setReferenceCounted(false)
                it.acquire()
            }
        } catch (_: SecurityException) {
            controller.receptionFailed("系统未允许后台接收，请检查应用权限。")
            stopSelf(startId)
            return START_NOT_STICKY
        }
        controller.setBackgroundReceiving(true)
        observation = scope.launch {
            var displayed: String? = null
            controller.state.collect { state ->
                if (!state.enabled || !notifications.canNotifyLanReading()) {
                    controller.setBackgroundReceiving(false)
                    stopSelf()
                    return@collect
                }
                val request = state.invitation?.takeIf { it.incoming && !it.accepted && !state.foreground }
                if (request?.session == displayed) return@collect
                displayed = request?.session
                if (request == null) notifications.cancel(INVITE_ID)
                else notifications.notify(INVITE_ID, Notification.Builder(this@LanReadingReceiverService, INVITE_CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_notify_sync)
                    .setContentTitle("$APP_DISPLAY_NAME 收到局域网同步邀请")
                    .setContentText("打开后核对校验码并选择同步方向")
                    .setContentIntent(openApp(INVITE_ID))
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setAutoCancel(true)
                    .build())
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        controller.setBackgroundReceiving(false)
        notifications.cancel(INVITE_ID)
        multicast?.let { if (it.isHeld) it.release() }
        multicast = null
        super.onDestroy()
    }

    private fun openApp(requestCode: Int): PendingIntent? =
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, requestCode, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

    private fun statusNotification(): Notification {
        val stop = PendingIntent.getService(this, STATUS_ID, Intent(this, LanReadingReceiverService::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, STATUS_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("$APP_DISPLAY_NAME 正在接收局域网邀请")
            .setContentIntent(openApp(STATUS_ID))
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "停止接收", stop).build())
            .build()
    }

    private companion object {
        const val STOP = "dev.mangaflow.sync.STOP_RECEIVER"
        const val STATUS_ID = 27021
        const val INVITE_ID = 27022
    }
}
