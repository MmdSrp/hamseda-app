package ir.vibracenter.hamseda

import android.content.Context
import android.webkit.CookieManager
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Talks to the Hamseda site (same origin, same session cookie as the WebView). */
object SiteApi {
    private const val MAX_RESPONSE = 256 * 1024

    fun post(app: Context, action: String, body: JSONObject, timeoutMs: Int = 8000): JSONObject? {
        var c: HttpsURLConnection? = null
        return try {
            val url = URL(Config.ORIGIN + "/api.php")
            c = url.openConnection() as HttpsURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.doOutput = true
            c.useCaches = false
            c.instanceFollowRedirects = false
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("X-HS", "1")
            c.setRequestProperty("Origin", Config.ORIGIN)
            c.setRequestProperty("User-Agent", userAgent(app))
            try {
                val cookie = CookieManager.getInstance().getCookie(Config.ORIGIN + "/")
                if (!cookie.isNullOrEmpty()) c.setRequestProperty("Cookie", cookie)
            } catch (e: Exception) {
                // no cookie yet
            }
            val payload = JSONObject(body.toString()).put("action", action).toString().toByteArray(Charsets.UTF_8)
            c.outputStream.use { it.write(payload) }
            if (c.responseCode != 200) return null
            val txt = c.inputStream.bufferedReader(Charsets.UTF_8).use { input ->
                val sb = StringBuilder()
                val buf = CharArray(4096)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    sb.append(buf, 0, n)
                    if (sb.length > MAX_RESPONSE) return null
                }
                sb.toString()
            }
            JSONObject(txt)
        } catch (e: Exception) {
            null
        } finally {
            try {
                c?.disconnect()
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    /** true if the WebView still has the site's login cookie. */
    fun hasSession(app: Context): Boolean {
        return try {
            val c = CookieManager.getInstance().getCookie(Config.ORIGIN + "/")
            !c.isNullOrEmpty() && c.contains("hs_sid")
        } catch (e: Exception) {
            false
        }
    }

    /** Same user agent as the WebView, so the server sees the same device. */
    fun userAgent(app: Context): String {
        val saved = try {
            app.getSharedPreferences("hamseda", Context.MODE_PRIVATE).getString("ua", "") ?: ""
        } catch (e: Exception) {
            ""
        }
        if (saved.isNotEmpty()) return saved
        return try {
            android.webkit.WebSettings.getDefaultUserAgent(app) + " HamsedaApp/2.0"
        } catch (e: Exception) {
            "Mozilla/5.0 (Linux; Android) HamsedaApp/2.0"
        }
    }
}
