package li.power.app.wifitandroid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import li.power.app.wifitandroid.core.UsbStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class WifiSessionService : Service() {
    companion object {
        const val CHANNEL_ID = "wifi_session"
        const val NOTIF_ID = 4101
        const val ACTION_STOP = "li.power.app.wifitandroid.action.STOP_SESSION"

        fun ensureStarted(context: Context) {
            try {
                val i = Intent(context, WifiSessionService::class.java)
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
            } catch (_: Exception) { }
        }

        fun stop(context: Context) {
            try { context.stopService(Intent(context, WifiSessionService::class.java)) } catch (_: Exception) { }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine get() = (application as WifiApplication).engine

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Wi-Fi session", NotificationManager.IMPORTANCE_LOW))
        }
        // Must call startForeground within 5 s of startForegroundService. Do it before any
        // lazy engine initialization/collection so a slow init can never trigger
        // ForegroundServiceDidNotStartInTimeException.
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification("Starting USB session…"),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0)
        scope.launch {
            try {
                engine.ui.collectLatest { ui ->
                    val text = when (val st = ui.usb) {
                        is UsbStatus.Scanning -> "${st.device.chip.label} · ch ${ui.currentChannel ?: "-"} · ${ui.rows.size} APs"
                        is UsbStatus.Loading -> "Loading ${st.device.chip.label} · ${(st.progress * 100).toInt()}% ${st.message}"
                        is UsbStatus.Disconnected -> "Adapter disconnected — waiting/reconnecting (${st.attempt}/${st.maxAttempts})"
                        else -> "Idle"
                    }
                    nm.notify(NOTIF_ID, buildNotification(text))
                }
            } catch (_: Exception) { }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            try { engine.shutdownSession() } catch (_: Exception) { }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification("Starting USB session…"),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0)
        return START_NOT_STICKY
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_IMMUTABLE else 0))
        val stop = PendingIntent.getService(this, 2, Intent(this, WifiSessionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_IMMUTABLE else 0))
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Channel · android")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
