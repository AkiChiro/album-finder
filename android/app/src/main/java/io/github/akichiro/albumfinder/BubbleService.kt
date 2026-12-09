package io.github.akichiro.albumfinder

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Messenger-style chat head: a draggable circle over every app. Tap it to open a compact
 * Album Finder panel (same web UI, ?bubble=1); tap outside or press Back to fold it away;
 * drag it onto the × at the bottom to close. While the autopilot runs, it shows progress.
 */
class BubbleService : Service(), BridgeHost {

    companion object {
        @Volatile var instance: BubbleService? = null
        private const val ACTION_EXPAND = "expand"
        private const val ACTION_STOP = "stop"
        private const val CHANNEL = "bubble"
        private const val NOTIF_ID = 11
        private const val INK = 0xFF121318.toInt()
        private const val ACCENT = 0xFF2B45F5.toInt()

        fun show(ctx: Context) {
            val i = Intent(ctx, BubbleService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }

    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private val dp by lazy { resources.displayMetrics.density }
    private val prefs by lazy { getSharedPreferences("bubble", MODE_PRIVATE) }

    private lateinit var bubble: FrameLayout
    private lateinit var face: ImageView
    private lateinit var badge: TextView
    private lateinit var bubbleLp: WindowManager.LayoutParams
    private var closeTarget: FrameLayout? = null
    private var panel: FrameLayout? = null
    private var panelLp: WindowManager.LayoutParams? = null
    private var web: WebView? = null
    private var expanded = false
    private var bubbleTouching = false
    private var restX = 0
    private var restY = 0

    private val bubbleSize get() = (56 * dp).toInt()
    private val pad get() = (8 * dp).toInt()          // room for the shadow inside the overlay window
    private val bubbleWin get() = bubbleSize + 2 * pad

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        goForeground()
        addBubble()
        main.post(progressTick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_EXPAND -> expand()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        instance = null
        main.removeCallbacksAndMessages(null)
        listOf<View?>(panel, closeTarget, bubble).forEach { v -> v?.let { if (it.isAttachedToWindow) try { wm.removeView(it) } catch (_: Exception) {} } }
        web?.destroy(); web = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- notification (foreground service)

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Bong bóng nổi", NotificationManager.IMPORTANCE_MIN))
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getService(this, 1, Intent(this, BubbleService::class.java).setAction(ACTION_EXPAND), flags)
        val stop = PendingIntent.getService(this, 2, Intent(this, BubbleService::class.java).setAction(ACTION_STOP), flags)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Album Finder đang nổi trên màn hình")
            .setContentText("Chạm để mở. Kéo bong bóng vào dấu × để tắt.")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null as Icon?, "Tắt bong bóng", stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF_ID, n)
    }

    // ---------------------------------------------------------------- geometry

    private fun screen(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.let { it.width() to it.height() }
        else resources.displayMetrics.let { it.widthPixels to it.heightPixels }

    private fun statusBar(): Int =
        if (Build.VERSION.SDK_INT >= 30)
            wm.currentWindowMetrics.windowInsets.getInsets(android.view.WindowInsets.Type.statusBars()).top
        else (28 * dp).toInt()

    private fun overlayParams(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    // ---------------------------------------------------------------- the bubble

    @SuppressLint("ClickableViewAccessibility")
    private fun addBubble() {
        bubble = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        face = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher_foreground)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(INK); setStroke((1.5f * dp).toInt(), 0x40FFFFFF) }
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            elevation = 6 * dp
            contentDescription = "Album Finder"
        }
        bubble.addView(face, FrameLayout.LayoutParams(bubbleSize, bubbleSize).apply { setMargins(pad, pad, pad, pad) })
        badge = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 11f; gravity = Gravity.CENTER
            setPadding((6 * dp).toInt(), 0, (6 * dp).toInt(), 0)
            minWidth = (20 * dp).toInt(); minHeight = (20 * dp).toInt()
            background = GradientDrawable().apply { cornerRadius = 10 * dp; setColor(ACCENT); setStroke((1.5f * dp).toInt(), INK) }
            elevation = 8 * dp
            visibility = View.GONE
        }
        bubble.addView(badge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (20 * dp).toInt(), Gravity.TOP or Gravity.END))

        val (sw, sh) = screen()
        bubbleLp = overlayParams(bubbleWin, bubbleWin,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
        restX = prefs.getInt("x", sw - bubbleWin)
        restY = prefs.getInt("y", sh / 3)
        bubbleLp.x = restX; bubbleLp.y = restY
        wm.addView(bubble, bubbleLp)

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        bubble.setOnTouchListener(object : View.OnTouchListener {
            var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var dragging = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        bubbleTouching = true
                        downX = e.rawX; downY = e.rawY; startX = bubbleLp.x; startY = bubbleLp.y; dragging = false
                        face.animate().scaleX(.9f).scaleY(.9f).setDuration(120).start()
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downX; val dy = e.rawY - downY
                        if (!dragging && hypot(dx, dy) > slop) {
                            dragging = true
                            if (expanded) collapse(animateBubble = false)
                            showCloseTarget()
                        }
                        if (dragging) {
                            val (w, h) = screen()
                            bubbleLp.x = (startX + dx).toInt().coerceIn(0, w - bubbleWin)
                            bubbleLp.y = (startY + dy).toInt().coerceIn(0, h - bubbleWin)
                            wm.updateViewLayout(bubble, bubbleLp)
                            highlightClose(nearClose())
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        bubbleTouching = false
                        face.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                        if (!dragging) {
                            if (e.actionMasked == MotionEvent.ACTION_UP) { if (expanded) collapse() else expand() }
                        } else {
                            val close = nearClose()
                            hideCloseTarget()
                            if (close) stopSelf() else snapToEdge()
                        }
                    }
                }
                return true
            }
        })
    }

    private fun moveBubble(toX: Int, toY: Int, ms: Long = 220, end: (() -> Unit)? = null) {
        val fx = bubbleLp.x; val fy = bubbleLp.y
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms; interpolator = DecelerateInterpolator(2f)
            addUpdateListener {
                val t = it.animatedValue as Float
                bubbleLp.x = (fx + (toX - fx) * t).toInt(); bubbleLp.y = (fy + (toY - fy) * t).toInt()
                if (bubble.isAttachedToWindow) wm.updateViewLayout(bubble, bubbleLp)
            }
            if (end != null) addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { end() }
            })
            start()
        }
    }

    private fun snapToEdge() {
        val (w, _) = screen()
        val toX = if (bubbleLp.x + bubbleWin / 2 < w / 2) 0 else w - bubbleWin
        restX = toX; restY = bubbleLp.y
        prefs.edit().putInt("x", restX).putInt("y", restY).apply()
        moveBubble(toX, bubbleLp.y)
    }

    // ---------------------------------------------------------------- drag-to-close target

    private fun showCloseTarget() {
        if (closeTarget != null) return
        val size = (64 * dp).toInt()
        val t = FrameLayout(this)
        val circle = ImageView(this).apply {
            setImageResource(R.drawable.ic_close)
            scaleType = ImageView.ScaleType.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xE6121318.toInt()); setStroke((1.5f * dp).toInt(), 0x66FFFFFF) }
            alpha = 0f; translationY = 24 * dp
        }
        t.addView(circle, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        val win = size + 2 * pad
        val (w, h) = screen()
        val lp = overlayParams(win, win,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
        lp.x = (w - win) / 2; lp.y = h - win - (72 * dp).toInt()
        wm.addView(t, lp)
        closeTarget = t
        circle.animate().alpha(1f).translationY(0f).setDuration(180).start()
    }

    private fun closeCenter(): Pair<Int, Int>? {
        val t = closeTarget ?: return null
        val lp = t.layoutParams as WindowManager.LayoutParams
        return (lp.x + lp.width / 2) to (lp.y + lp.height / 2)
    }

    private fun nearClose(): Boolean {
        val (cx, cy) = closeCenter() ?: return false
        val bx = bubbleLp.x + bubbleWin / 2; val by = bubbleLp.y + bubbleWin / 2
        return hypot((bx - cx).toFloat(), (by - cy).toFloat()) < 90 * dp
    }

    private fun highlightClose(on: Boolean) {
        val c = (closeTarget?.getChildAt(0)) ?: return
        val s = if (on) 1.25f else 1f
        if (abs(c.scaleX - s) > 0.01f) c.animate().scaleX(s).scaleY(s).setDuration(120).start()
    }

    private fun hideCloseTarget() {
        val t = closeTarget ?: return
        closeTarget = null
        t.getChildAt(0).animate().alpha(0f).translationY(24 * dp).setDuration(150)
            .withEndAction { try { wm.removeView(t) } catch (_: Exception) {} }.start()
    }

    // ---------------------------------------------------------------- the panel

    /** Root of the panel window: Back and taps outside fold it away. */
    private inner class PanelRoot(ctx: Context) : FrameLayout(ctx) {
        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (e.keyCode == KeyEvent.KEYCODE_BACK) {
                if (e.action == KeyEvent.ACTION_UP) collapse()
                return true
            }
            return super.dispatchKeyEvent(e)
        }

        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                // a tap on the bubble itself is also "outside": the bubble handles that one
                main.postDelayed({ if (!bubbleTouching && expanded) collapse() }, 60)
                return true
            }
            return super.dispatchTouchEvent(e)
        }
    }

    private fun ensurePanel(): FrameLayout {
        panel?.let { return it }
        val root = PanelRoot(this).apply { clipChildren = false; clipToPadding = false; setPadding(pad, pad, pad, pad) }
        val card = FrameLayout(this).apply {
            background = GradientDrawable().apply { cornerRadius = 22 * dp; setColor(INK) }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, 22 * dp) }
            }
            clipToOutline = true
            elevation = 10 * dp
        }
        val w = WebView(this).apply { setBackgroundColor(INK) }
        WebSetup.configure(w, this, this)
        w.loadUrl(WebSetup.url(bubble = true))
        card.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        web = w; panel = root
        return root
    }

    fun expand() {
        if (expanded) return
        expanded = true
        restX = bubbleLp.x; restY = bubbleLp.y
        val (w, h) = screen()
        val top = statusBar() + (4 * dp).toInt()
        moveBubble(w - bubbleWin, top)
        val p = ensurePanel()
        val lp = panelLp ?: overlayParams(0, 0,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN).also { panelLp = it }
        // focusable (no FLAG_NOT_FOCUSABLE) so the keyboard works in the search fields
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
        lp.width = w - (8 * dp).toInt()
        lp.height = ((h - top - bubbleWin) * 0.86f).toInt()
        lp.x = (4 * dp).toInt()
        lp.y = top + bubbleWin - pad
        if (!p.isAttachedToWindow) wm.addView(p, lp) else wm.updateViewLayout(p, lp)
        p.alpha = 0f; p.translationY = -16 * dp; p.scaleX = .97f; p.scaleY = .97f
        p.pivotX = lp.width - bubbleWin / 2f; p.pivotY = 0f
        p.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(DecelerateInterpolator(2f)).start()
    }

    fun collapse(animateBubble: Boolean = true) {
        if (!expanded) return
        expanded = false
        val p = panel
        if (p != null && p.isAttachedToWindow) {
            p.animate().alpha(0f).translationY(-12 * dp).setDuration(150)
                .withEndAction { if (!expanded && p.isAttachedToWindow) try { wm.removeView(p) } catch (_: Exception) {} }.start()
        }
        if (animateBubble) moveBubble(restX, restY)
    }

    /** "Share → Album Finder" while floating: open the song in the bubble. */
    fun openShared(text: String?, title: String?) {
        main.post {
            ensurePanel()
            web?.loadUrl(WebSetup.url(text, title, bubble = true))
            expand()
        }
    }

    // ---------------------------------------------------------------- autopilot progress on the bubble

    private val progressTick = object : Runnable {
        override fun run() {
            if (Run.running && Run.total > 0) {
                badge.text = "${minOf(Run.index + 1, Run.total)}/${Run.total}"
                badge.visibility = View.VISIBLE
            } else badge.visibility = View.GONE
            main.postDelayed(this, 1000)
        }
    }

    /** Called by the autopilot when a run ends: show the results in the bubble. */
    fun onRunFinished() = main.post { expand() }

    // ---------------------------------------------------------------- BridgeHost (the page inside the bubble)

    override fun startBubble() = "ok"
    override fun minimize() = collapse()
    override fun onRunStarted() = collapse() // Seeker must be on screen for the autopilot
    override fun openFull() {
        collapse()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }
}
