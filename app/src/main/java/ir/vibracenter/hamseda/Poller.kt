package ir.vibracenter.hamseda

import android.content.Context
import android.webkit.CookieManager
import org.json.JSONObject

/**
 * Background poller: asks the site for new private messages, calls and room invitations,
 * and shows Android notifications with the sender's name and avatar. Works while the app is in
 * the background or fully closed (the foreground service + alarm watchdog keep it alive).
 */
object Poller {
    private const val PREFS = "hamseda_poll"
    private const val KEY_SINCE = "dm_since"
    private const val KEY_FEED = "feed_since"

    @Synchronized
    fun poll(ctx: Context) {
        val app = ctx.applicationContext
        try { CookieManager.getInstance().flush() } catch (e: Exception) {}
        if (!SiteApi.hasSession(app)) return
        val sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val nowSec = System.currentTimeMillis() / 1000L
        val savedFeed = sp.getLong(KEY_FEED, 0L)
        val feedSince = if (savedFeed <= 0L || savedFeed > nowSec) nowSec - 1L else savedFeed
        var since = sp.getLong(KEY_SINCE, 0L)
        val r = SiteApi.post(
            app, "feed",
            JSONObject().put("since", feedSince).put("dm_since", since),
            9000
        ) ?: return
        if (r.optString("status") != "success") return

        // room invitations (the site sends these as a list, not as dm messages)
        val invs = r.optJSONArray("invites")
        if (invs != null && !AppState.visible) {
            for (i in 0 until invs.length()) {
                val x = invs.optJSONObject(i) ?: continue
                val code = x.optString("code")
                if (code.isEmpty()) continue
                val from = x.optString("from").ifEmpty { "یک دوست" }
                val room = x.optString("name")
                val n = NotificationHelper.SiteNotification(
                    from, "🚪 تو را به اتاق «$room» دعوت کرد",
                    "inv-$code", "/#/r/$code", null
                )
                NotificationHelper.showSite(app, n)
            }
        }
        val serverNow = r.optLong("now", nowSec)
        sp.edit().putLong(KEY_FEED, if (serverNow > 0) serverNow else nowSec).apply()

        var max = r.optLong("dm_max", 0L)
        if (since <= 0L) {
            // First run: remember the latest message id, do not replay old messages.
            sp.edit().putLong(KEY_SINCE, max).apply()
            return
        }
        if (max in 1 until since) {
            // account switched or database reset: start again from the real latest id
            since = max
            sp.edit().putLong(KEY_SINCE, max).apply()
        }
        val arr = r.optJSONArray("dm_new") ?: return
        var last = since
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val id = m.optLong("id", 0L)
            if (id <= last) continue
            last = id
            try {
                handleMessage(app, m)
            } catch (e: Exception) {
                // one broken message must not stop the poller
            }
        }
        val next = if (arr.length() >= 5) last else maxOf(max, last)
        if (next != since) sp.edit().putLong(KEY_SINCE, next).apply()
    }

    /** Called when the user logs out from the site (stop replaying old messages on next login). */
    fun reset(ctx: Context) {
        try {
            ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(KEY_SINCE).remove(KEY_FEED).apply()
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun handleMessage(app: Context, m: JSONObject) {
        if (AppState.visible) return
        val from = m.optInt("from", 0)
        val name = m.optString("name").ifEmpty { "هم‌صدا" }
        val kind = m.optString("kind")
        val text = m.optString("text")
        val now = System.currentTimeMillis() / 1000L
        val time = m.optLong("time", now)
        val av = m.optInt("av", 0)
        val icon = Config.ORIGIN + "/avatar.php?u=" + from + (if (av > 0) "&v=" + av else "")

        if (kind == "call") {
            if (from <= 0) return
            if (now - time > 50L) return
            val d = try {
                JSONObject(text)
            } catch (e: Exception) {
                return
            }
            val code = d.optString("c")
            if (code.isEmpty()) return
            val caller = d.optString("from").ifEmpty { name }
            val n = NotificationHelper.SiteNotification(
                caller, "📞 تماس صوتی ورودی — برای پاسخ بزن",
                "call-$from", "/#/r/$code?ref=$from", icon,
                callCode = code, callFrom = from.toString()
            )
            Ringer.start(app, true)
            NotificationHelper.showInvite(app, n)
            return
        }
        if (now - time > 1800L) return // do not pop up messages older than 30 minutes
        val body = when (kind) {
            "voice" -> if (text.isNotEmpty()) "🎵 موسیقی" else "🎤 پیام صوتی"
            "vnote" -> "🎥 پیام ویدیویی"
            "image" -> "🖼 عکس"
            "gif" -> "GIF"
            "invite" -> "🚪 دعوت به اتاق"
            "aidoc" -> "📄 فایل"
            else -> text.ifEmpty { "پیام جدید" }
        }
        val n = NotificationHelper.SiteNotification(name, body, "dm-$from", "/#/chat/u/$from", icon)
        NotificationHelper.showSite(app, n)
    }
}
