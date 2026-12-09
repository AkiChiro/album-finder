package io.github.akichiro.albumfinder

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Drives Seeker (com.companyname.andriodapp1) like a person would:
 * share the album query to Seeker → tap Search → wait for results → read the rows →
 * tap the best folder → tap "Download Folder". Nodes are found by Seeker's view IDs
 * (taken from its open-source layouts), not by screen coordinates.
 */
class AutopilotService : AccessibilityService() {

    companion object {
        const val SEEKER = "com.companyname.andriodapp1"
        @Volatile var instance: AutopilotService? = null
    }

    private enum class Res { OK, NO_MATCH, ERROR, STOP, FATAL }
    private class Found(val row: ResultRow, val node: AccessibilityNodeInfo)

    private val main = Handler(Looper.getMainLooper())
    private var overlay: TextView? = null

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; Run.stopReq = true; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; Run.stopReq = true; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun start(items: List<Item>, opts: Opts): Boolean {
        if (Run.running || items.isEmpty()) return false
        Run.reset(items.size, opts.dryRun)
        thread(name = "autopilot") { runAll(items, opts) }
        return true
    }

    // ---------------------------------------------------------------- run loop

    private fun runAll(items: List<Item>, o: Opts) {
        showOverlay()
        try {
            Run.log("Bắt đầu ${items.size} album · ưu tiên FLAC: ${if (o.preferFlac) "có" else "không"} · chờ ${o.waitSec}s" + if (o.dryRun) " · CHẠY THỬ (không bấm tải)" else "")
            for ((i, it) in items.withIndex()) {
                if (Run.stopReq) break
                Run.index = i; Run.current = it.title; updateOverlay()
                Run.log("[${i + 1}/${items.size}] ${it.title} — ${it.artist}")
                var outcome = "failed"
                var fatal = false
                for (q in it.queries) {
                    if (Run.stopReq) break
                    val r = try { tryQuery(it, q, o) } catch (e: Exception) { Run.log("  lỗi: ${e.javaClass.simpleName}: ${e.message}"); Res.ERROR }
                    if (r == Res.OK) { outcome = if (o.dryRun) "dry" else "done"; break }
                    if (r == Res.FATAL) { fatal = true; break }
                    if (r == Res.STOP) break
                }
                if (!Run.stopReq) Run.result(it.id, outcome)
                if (fatal) { Run.stopReq = true; break }
            }
        } finally {
            val stopped = Run.stopReq
            Run.finish()
            Run.log(if (stopped) "Đã dừng. ${Run.ok} được, ${Run.fail} không được." else "Xong. ${Run.ok} được, ${Run.fail} không được.")
            hideOverlay()
            bringAppToFront()
        }
    }

    private fun tryQuery(item: Item, q: String, o: Opts): Res {
        Run.log("  tìm: $q")
        if (!launchSeeker(q)) { Run.log("  không mở được Seeker (chưa cài?)"); return Res.FATAL }

        val btn = waitFor(15_000) { findId("searchButton") }
            ?: run { Run.log("  không thấy hộp tìm của Seeker. Id đang thấy: ${dumpIds()}"); return if (Run.stopReq) Res.STOP else Res.ERROR }
        findId("editText")?.let { et ->
            if (et.text?.toString()?.trim() != q) {
                et.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, q)
                })
            }
        }
        if (!click(btn)) { Run.log("  không bấm được nút Search"); return Res.ERROR }

        // results stream in over several seconds
        if (!pause(o.waitSec * 1000L)) return Res.STOP
        var rows = collectRows()
        if (rows.isEmpty()) { if (!pause(5_000)) return Res.STOP; rows = collectRows() }
        Run.log("  thấy ${rows.size} kết quả trên màn hình")
        rows.take(8).forEach { Run.log("    · ${it.row.folder} | ${it.row.type} | ${it.row.speed} | hàng đợi ${it.row.avail.ifBlank { "0" }} | ${it.row.user}") }

        val target = Target(item.titles, item.artist, item.tracks)
        var best = Scorer.pick(rows.map { it.row }, target, o.preferFlac)
        if (best == null && rows.isNotEmpty()) {
            // nothing on the first screen matches: look one page further down
            findId("recyclerViewSearches")?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            if (!pause(1_000)) return Res.STOP
            rows = collectRows()
            best = Scorer.pick(rows.map { it.row }, target, o.preferFlac)
        }
        if (best == null) { Run.log("  không có thư mục nào khớp album"); return Res.NO_MATCH }

        val chosen = rows[best.first]
        Run.log("  chọn: ${chosen.row.folder} (${chosen.row.user}, ${chosen.row.type.ifBlank { "?" }}, điểm ${best.second.toInt()})")
        if (o.dryRun) return Res.OK

        if (!click(chosen.node) && !tap(chosen.node)) { Run.log("  không bấm được vào thư mục"); return Res.ERROR }
        val dl = waitFor(10_000) { findId("buttonDownload") }
            ?: run { Run.log("  không mở được hộp tải. Id đang thấy: ${dumpIds()}"); return if (Run.stopReq) Res.STOP else Res.ERROR }
        findId("folderNameHeader")?.text?.let { Run.log("  hộp tải: $it") }
        if (!click(dl)) { Run.log("  không bấm được Download Folder"); return Res.ERROR }
        pause(1_500)
        if (findId("buttonDownload") != null) {
            // still open (Seeker may show a question here): log it and close
            Run.log("  hộp tải chưa đóng. Id đang thấy: ${dumpIds()}")
            findId("buttonClose")?.let { click(it) } ?: performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        }
        Run.log("  đã bấm tải ✓")
        return Res.OK
    }

    // ---------------------------------------------------------------- Seeker screen helpers

    private fun launchSeeker(q: String): Boolean = try {
        startActivity(
            Intent(Intent.ACTION_SEND).setPackage(SEEKER).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ); true
    } catch (e: ActivityNotFoundException) { false } catch (e: SecurityException) { false }

    /** Seeker's windows, the focused one first (dialogs and bottom sheets are separate windows). */
    private fun roots(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        rootInActiveWindow?.let { if (it.packageName == SEEKER) out.add(it) }
        try { windows?.forEach { w -> w.root?.let { r -> if (r.packageName == SEEKER && out.none { it == r }) out.add(r) } } } catch (_: Exception) {}
        return out
    }

    private fun findAll(id: String): List<AccessibilityNodeInfo> =
        roots().flatMap { it.findAccessibilityNodeInfosByViewId("$SEEKER:id/$id") ?: emptyList() }

    private fun findId(id: String): AccessibilityNodeInfo? = findAll(id).firstOrNull { it.isVisibleToUser }

    private fun collectRows(): List<Found> {
        val out = ArrayList<Found>()
        val seen = HashSet<String>()
        for (f in findAll("folderNameTextView")) {
            if (!f.isVisibleToUser) continue
            val row = rowRoot(f) ?: continue
            fun t(id: String) = row.findAccessibilityNodeInfosByViewId("$SEEKER:id/$id")?.firstOrNull()?.text?.toString().orEmpty()
            val r = ResultRow(f.text?.toString().orEmpty(), t("userNameTextView"), t("speedTextView"), t("fileTypeTextView"), t("availability"), t("fileCountTextView"))
            if (seen.add(r.folder + "|" + r.user)) out.add(Found(r, clickableOf(f, row)))
        }
        return out
    }

    /** The result row = the ancestor whose parent is the results RecyclerView. */
    private fun rowRoot(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur = n
        repeat(12) {
            val p = cur.parent ?: return null
            if (p.viewIdResourceName?.endsWith(":id/recyclerViewSearches") == true ||
                p.className?.toString()?.endsWith("RecyclerView") == true) return cur
            cur = p
        }
        return null
    }

    private fun clickableOf(start: AccessibilityNodeInfo, stopAt: AccessibilityNodeInfo): AccessibilityNodeInfo {
        var cur: AccessibilityNodeInfo? = start
        while (cur != null) {
            if (cur.isClickable) return cur
            if (cur == stopAt) break
            cur = cur.parent
        }
        return stopAt
    }

    private fun click(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        repeat(4) {
            val c = cur ?: return false
            if (c.isClickable && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = c.parent
        }
        return tap(n)
    }

    /** Real finger tap at the centre of a node, for views that ignore ACTION_CLICK. */
    private fun tap(n: AccessibilityNodeInfo): Boolean {
        val r = Rect(); n.getBoundsInScreen(r)
        if (r.isEmpty) return false
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }, 0, 60))
            .build()
        val latch = CountDownLatch(1)
        var ok = false
        main.post {
            val sent = dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) { ok = true; latch.countDown() }
                override fun onCancelled(d: GestureDescription?) { latch.countDown() }
            }, null)
            if (!sent) latch.countDown()
        }
        latch.await(3, TimeUnit.SECONDS)
        return ok
    }

    private fun dumpIds(): String {
        val ids = LinkedHashSet<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 25 || ids.size > 60) return
            n.viewIdResourceName?.substringAfter(":id/")?.let { ids.add(it) }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        roots().forEach { walk(it, 0) }
        return if (ids.isEmpty()) "(Seeker không ở trên màn hình)" else ids.joinToString(", ")
    }

    private fun <T> waitFor(ms: Long, probe: () -> T?): T? {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            if (Run.stopReq) return null
            probe()?.let { return it }
            Thread.sleep(300)
        }
        return null
    }

    /** Sleeps in small steps; false if the user pressed stop. */
    private fun pause(ms: Long): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            if (Run.stopReq) return false
            Thread.sleep(250)
        }
        return !Run.stopReq
    }

    // ---------------------------------------------------------------- floating stop button

    private fun showOverlay() = main.post {
        if (overlay != null) return@post
        val tv = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 14f
            setPadding(40, 24, 40, 24)
            background = GradientDrawable().apply { cornerRadius = 64f; setColor(0xEE2B45F5.toInt()) }
            keepScreenOn = true // the run needs the screen on
            text = "■ Dừng tự tải"
            setOnClickListener { Run.stopReq = true; text = "Đang dừng…" }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = 180 }
        try { (getSystemService(WINDOW_SERVICE) as WindowManager).addView(tv, lp); overlay = tv } catch (_: Exception) {}
    }

    private fun updateOverlay() = main.post {
        overlay?.text = "■ Dừng · ${Run.index + 1}/${Run.total} · ${Run.current.take(22)}"
    }

    private fun hideOverlay() = main.post {
        overlay?.let { try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } catch (_: Exception) {} }
        overlay = null
    }

    private fun bringAppToFront() {
        // floating bubble: show the results there instead of the full app
        BubbleService.instance?.let { it.onRunFinished(); return }
        try {
            startActivity(Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Exception) {}
    }
}
