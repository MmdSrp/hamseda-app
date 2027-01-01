package ir.vibracenter.hamseda

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * Alarm watchdog: wakes the app about once a minute (also in Doze) to poll the site and
 * restart the foreground service, so calls and messages still arrive when the app is closed,
 * swiped away, or after the phone has been sleeping for a long time.
 */
object KeepAlive {
    const val ACTION = "ir.vibracenter.hamseda.KEEP_ALIVE"
    private const val REQUEST = 9001
    private const val INTERVAL_MS = 60_000L

    fun schedule(ctx: Context) {
        try {
            val app = ctx.applicationContext
            val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = PendingIntent.getBroadcast(
                app, REQUEST,
                Intent(app, KeepAliveReceiver::class.java).setAction(ACTION),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            am.cancel(pi)
            val at = SystemClock.elapsedRealtime() + INTERVAL_MS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            }
        } catch (e: Exception) {
            // ignore: the foreground service still polls on its own
        }
    }
}

class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != KeepAlive.ACTION) return
        val app = context.applicationContext
        if (!Config.KEEP_ALIVE) return
        val pending = goAsync()
        val executor = Executors.newSingleThreadExecutor()
        try {
            ContextCompat.startForegroundService(
                app, Intent(app, RoomService::class.java).putExtra(RoomService.EXTRA_IN_ROOM, false)
            )
        } catch (e: Exception) {
            // system refused to start the service right now; polling directly still works
        }
        executor.execute {
            try {
                Poller.poll(app)
            } catch (e: Exception) {
                // network error: next alarm tries again
            } finally {
                KeepAlive.schedule(app)
                try {
                    executor.shutdown()
                } catch (e: Exception) {
                    // ignore
                }
                pending.finish()
            }
        }
    }
}
