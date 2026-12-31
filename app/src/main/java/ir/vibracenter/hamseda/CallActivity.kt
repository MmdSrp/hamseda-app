package ir.vibracenter.hamseda

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import java.util.concurrent.Executors

/**
 * Full-screen incoming call screen: shown over the lock screen / other apps when a Hamseda
 * call arrives and the app is closed or in the background. Uses the phone's default ringtone.
 */
class CallActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_NAME = "call_name"
        const val EXTRA_AVATAR = "call_avatar"
        const val EXTRA_CODE = "call_code"
        const val EXTRA_FROM = "call_from"
        const val EXTRA_URL = "call_url"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val iconExecutor = Executors.newSingleThreadExecutor()
    private var timeoutRunnable: Runnable? = null
    private var name = "هم‌صدا"
    private var code = ""
    private var from = ""
    private var url = ""
    private var avatar: String? = null

    private lateinit var avatarView: ImageView
    private lateinit var initialView: TextView
    private lateinit var nameView: TextView
    private lateinit var statusView: TextView
    private var sahel: Typeface? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sahel = ResourcesCompat.getFont(this, R.font.sahel_bold)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildUi())
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = decline()
        })
        readIntent(intent)
        startRing()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
        startRing()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun pill(color: Int, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(40).toFloat()
        setColor(color)
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun circle(colors: IntArray): GradientDrawable = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
        shape = GradientDrawable.OVAL
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean = true): TextView = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = sahel
        else typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    private fun buildUi(): View {
        val root = FrameLayout(this)
        root.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#22307D"), Color.parseColor("#101538"), Color.parseColor("#060917"))
        )

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val top = text("هم‌صدا · تماس صوتی ورودی", 13f, 0xE0FFFFFF.toInt(), false).apply {
            background = pill(0x1FFFFFFF, 0x33FFFFFF)
            setPadding(dp(16), dp(7), dp(16), dp(7))
        }
        col.addView(top)

        val avWrap = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(140), dp(140)).apply { topMargin = dp(34) }
        }
        avWrap.background = circle(intArrayOf(Color.parseColor("#4F8DFF"), Color.parseColor("#7B5CFF")))
        initialView = text("؟", 46f, Color.WHITE).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        avatarView = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        avWrap.addView(initialView)
        avWrap.addView(avatarView)
        col.addView(avWrap)

        nameView = text("هم‌صدا", 27f, Color.WHITE).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(22) }
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        col.addView(nameView)

        statusView = text("در حال زنگ زدن…", 15f, 0xCCFFFFFF.toInt(), false).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        col.addView(statusView)

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, 0, 1f)
        }
        col.addView(spacer)

        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val declineBtn = callButton("رد کردن", "ic_call_phone", intArrayOf(Color.parseColor("#FF6259"), Color.parseColor("#E0241C")), true)
        declineBtn.setOnClickListener { decline() }
        val answerBtn = callButton("جواب دادن", "ic_call_phone", intArrayOf(Color.parseColor("#3EE087"), Color.parseColor("#16A34A")), false)
        answerBtn.setOnClickListener { answer() }
        btns.addView(declineBtn)
        btns.addView(answerBtn)
        col.addView(btns)

        val bottom = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, dp(46))
        }
        col.addView(bottom)
        root.addView(col)
        return root
    }

    private fun callButton(label: String, iconRes: String, colors: IntArray, rotate: Boolean): LinearLayout {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(dp(132), ViewGroup.LayoutParams.WRAP_CONTENT)
            isClickable = true
            isFocusable = true
        }
        val circleView = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
            background = circle(colors)
            elevation = dp(10).toFloat()
        }
        val iv = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
            setImageResource(resources.getIdentifier(iconRes, "drawable", packageName))
            setColorFilter(Color.WHITE)
            if (rotate) rotation = 135f
        }
        circleView.addView(iv)
        wrap.addView(circleView)
        val tx = text(label, 14f, Color.WHITE).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        wrap.addView(tx)
        return wrap
    }

    private fun readIntent(intent: Intent?) {
        if (intent == null) return
        name = intent.getStringExtra(EXTRA_NAME)?.takeIf { it.isNotBlank() } ?: "هم‌صدا"
        code = intent.getStringExtra(EXTRA_CODE) ?: ""
        from = intent.getStringExtra(EXTRA_FROM) ?: ""
        url = intent.getStringExtra(EXTRA_URL) ?: ""
        avatar = intent.getStringExtra(EXTRA_AVATAR)
        nameView.text = name
        val ch = name.trim().firstOrNull()?.toString() ?: "؟"
        initialView.text = ch
        avatarView.visibility = View.GONE
        val av = avatar
        if (av.isNullOrBlank()) return
        // reset so a new call does not show the previous caller's picture
        avatarView.setImageDrawable(null)
        iconExecutor.execute {
            val bmp = NotificationHelper.fetchIcon(av)
            if (bmp != null) {
                val rbd = RoundedBitmapDrawableFactory.create(resources, bmp)
                rbd.isCircular = true
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    avatarView.setImageDrawable(rbd)
                    avatarView.visibility = View.VISIBLE
                    initialView.visibility = View.GONE
                }
            }
        }
    }

    private fun startRing() {
        if (!Ringer.isActive()) Ringer.start(applicationContext, true)
        timeoutRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable {
            if (!isFinishing && !isDestroyed) {
                Ringer.stop()
                NotificationHelper.cancelInvite(this)
                finish()
            }
        }
        timeoutRunnable = r
        handler.postDelayed(r, Config.INVITE_RING_MS + 1000L)
    }

    private fun answer() {
        Ringer.stop()
        NotificationHelper.cancelInvite(this)
        val target = url.ifBlank {
            if (code.isNotBlank()) Config.ORIGIN + "/#/r/" + code + "?ref=" + from else Config.START_URL
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(MainActivity.EXTRA_URL, target)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            // ignore
        }
        finish()
    }

    private fun decline() {
        Ringer.stop()
        NotificationHelper.cancelInvite(this)
        // stop the call screen and stop checking the call on the site side
        finish()
    }

    override fun onDestroy() {
        timeoutRunnable?.let { handler.removeCallbacks(it) }
        handler.removeCallbacksAndMessages(null)
        try {
            iconExecutor.shutdownNow()
        } catch (e: Exception) {
            // ignore
        }
        super.onDestroy()
    }
}
