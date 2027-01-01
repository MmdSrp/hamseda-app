package ir.vibracenter.hamseda

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** Starts the notification service after a phone reboot or app update, so messages still arrive when the app is closed. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val a = intent.action ?: return
        if (a != Intent.ACTION_BOOT_COMPLETED && a != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!Config.KEEP_ALIVE) return
        KeepAlive.schedule(context)
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, RoomService::class.java).putExtra(RoomService.EXTRA_IN_ROOM, false)
            )
        } catch (e: Exception) {
            // the system refused to start it right now
        }
    }
}
