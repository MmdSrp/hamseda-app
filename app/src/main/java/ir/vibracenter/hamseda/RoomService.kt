package ir.vibracenter.hamseda

import android.Manifest
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.webkit.CookieManager
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps the app alive while it is open (also in the background) and after it is swiped away,
 * so room invitations, private messages and calls keep arriving (through the native Poller).
 * Android shows an ongoing notification for it ("اتاق در پس‌زمینه فعاله" inside a room, otherwise "Hamseda فعاله").
 */
class RoomService : Service() {

    companion object {
        const val EXTRA_IN_ROOM = "in_room"
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private val pollHandler = Handler(Looper.getMainLooper())
    private val pollExecutor = Executors.newSingleThreadExecutor()
    private val pollBusy = AtomicBoolean(false)

    private val pollRun = object : Runnable {
        override fun run() {
            if (pollBusy.compareAndSet(false, true)) {
                try {
                    pollExecutor.execute {
                        try {
                            Poller.poll(applicationContext)
                        } catch (e: Exception) {
                            // network error: try again next tick
                        } finally {
                            pollBusy.set(false)
                        }
                    }
                } catch (e: Exception) {
                    pollBusy.set(false)
                }
            }
            if (Config.KEEP_ALIVE) acquireWakeLock()
            pollHandler.postDelayed(this, Config.POLL_INTERVAL_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Config.KEEP_ALIVE) {
            // First poll quickly, then every few seconds.
            pollHandler.postDelayed(pollRun, 1200L)
            try { CookieManager.getInstance().flush() } catch (e: Exception) {}
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val inRoom = intent?.getBooleanExtra(EXTRA_IN_ROOM, false) ?: false
        val notification = NotificationHelper.roomNotification(this, inRoom)
        if (!startInForeground(notification, inRoom)) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Keep the CPU awake while waiting for calls/messages, even with the screen off.
        // Otherwise Doze stops the poller and calls never ring when the phone is asleep.
        if (Config.KEEP_ALIVE || inRoom) acquireWakeLock() else releaseWakeLock()
        if (Config.KEEP_ALIVE) {
            KeepAlive.schedule(this)
            try { CookieManager.getInstance().flush() } catch (e: Exception) {}
        }
        // START_STICKY: if Android kills the process, it restarts the service so notifications keep coming.
        return if (Config.KEEP_ALIVE) START_STICKY else START_NOT_STICKY
    }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun startInForeground(notification: Notification, inRoom: Boolean): Boolean {
        return try {
            start(notification, types(inRoom))
            true
        } catch (e: Exception) {
            if (!inRoom) return false
            try {
                start(notification, mediaOnlyType())
                true
            } catch (e2: Exception) {
                false
            }
        }
    }

    private fun start(notification: Notification, types: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NotificationHelper.ROOM_NOTIFICATION_ID, notification, types)
        } else {
            startForeground(NotificationHelper.ROOM_NOTIFICATION_ID, notification)
        }
    }

    private fun mediaOnlyType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0

    private fun types(inRoom: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        if (!inRoom) {
            // idle: waiting for messages / invitations / calls
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
        }
        var t = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (granted(Manifest.permission.RECORD_AUDIO)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (granted(Manifest.permission.CAMERA)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        return t
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hamseda:room").apply {
                    setReferenceCounted(false)
                }
            }
            // refresh the timeout on every poll so it never silently expires
            wakeLock?.acquire(6 * 60 * 60 * 1000L)
        } catch (e: Exception) {
            // not critical
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Exception) {
            // ignore
        }
        wakeLock = null
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away must NOT stop notifications: keep polling for messages and calls.
        // The user can stop it with the "خروج" button in the ongoing notification.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        pollHandler.removeCallbacksAndMessages(null)
        try {
            pollExecutor.shutdownNow()
        } catch (e: Exception) {
            // ignore
        }
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
