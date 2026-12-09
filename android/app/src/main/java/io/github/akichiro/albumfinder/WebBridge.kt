package io.github.akichiro.albumfinder

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Whoever hosts a WebView of the UI: the full-screen activity or the floating bubble. */
interface BridgeHost {
    /** "ok", "need-permission" or "error". */
    fun startBubble(): String
    fun minimize() {}
    fun openFull() {}
    fun onRunStarted() {}
}

/** Exposed to the page as window.Autopilot, in the activity and in the bubble alike. */
class WebBridge(private val ctx: Context, private val host: BridgeHost) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface fun isServiceEnabled(): Boolean = AutopilotService.instance != null

    @JavascriptInterface fun isSeekerInstalled(): Boolean = try {
        ctx.packageManager.getPackageInfo(AutopilotService.SEEKER, 0); true
    } catch (_: Exception) { false }

    @JavascriptInterface fun openAccessibilitySettings() {
        main.post {
            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            host.minimize()
        }
    }

    @JavascriptInterface fun copy(text: String) {
        main.post {
            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("Album Finder", text))
        }
    }

    /** Opens Seeker's "Search Here" with the query, without the share sheet. */
    @JavascriptInterface fun sendToSeeker(q: String): Boolean = try {
        ctx.startActivity(
            Intent(Intent.ACTION_SEND).setPackage(AutopilotService.SEEKER).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        main.post { host.minimize() } // in the bubble: get out of Seeker's way
        true
    } catch (_: Exception) { false }

    @JavascriptInterface fun start(items: String, opts: String): Boolean {
        val svc = AutopilotService.instance ?: return false
        val ok = try { svc.start(Run.parseItems(items), Run.parseOpts(opts)) } catch (_: Exception) { false }
        if (ok) main.post { host.onRunStarted() }
        return ok
    }

    @JavascriptInterface fun stop() { Run.stopReq = true }

    @JavascriptInterface fun getState(): String = Run.json()

    @JavascriptInterface fun startBubble(): String {
        val done = CountDownLatch(1)
        var r = "error"
        main.post { r = try { host.startBubble() } catch (_: Exception) { "error" }; done.countDown() }
        done.await(3, TimeUnit.SECONDS)
        return r
    }

    @JavascriptInterface fun minimize() { main.post { host.minimize() } }

    @JavascriptInterface fun openFull() { main.post { host.openFull() } }
}

/** Shared WebView setup: the bundled UI served from https://appassets.androidplatform.net. */
object WebSetup {
    const val HOST = "appassets.androidplatform.net"
    private const val HOME = "https://$HOST/assets/web/index.html"

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(web: WebView, ctx: Context, host: BridgeHost) {
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx)).build()
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        web.addJavascriptInterface(WebBridge(ctx, host), "Autopilot")
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(req.url)

            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                if (req.url.host == HOST) return false
                try { ctx.startActivity(Intent(Intent.ACTION_VIEW, req.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                host.minimize()
                return true // MusicBrainz, Last.fm… open in the browser
            }
        }
    }

    /** Page URL; shared text arrives as ?text=&title= exactly like the PWA share target. */
    fun url(text: String? = null, title: String? = null, bubble: Boolean = false): String {
        val b = Uri.parse(HOME).buildUpon()
        if (bubble) b.appendQueryParameter("bubble", "1")
        if (!text.isNullOrEmpty() || !title.isNullOrEmpty()) {
            b.appendQueryParameter("text", text.orEmpty()).appendQueryParameter("title", title.orEmpty())
        }
        return b.build().toString()
    }
}
