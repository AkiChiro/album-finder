package io.github.akichiro.albumfinder

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.WebViewAssetLoader

/** Hosts the same Album Finder web UI as the PWA, plus the `window.Autopilot` bridge. */
class MainActivity : Activity() {

    private lateinit var web: WebView
    private val host = "appassets.androidplatform.net"
    private val home = "https://$host/assets/web/index.html"
    private val loader by lazy {
        WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = FrameLayout(this).apply { fitsSystemWindows = true; setBackgroundColor(0xFF121318.toInt()) }
        web = WebView(this)
        root.addView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        web.addJavascriptInterface(Bridge(), "Autopilot")
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(req.url)

            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                if (req.url.host == host) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, req.url)) } catch (_: Exception) {}
                return true // external links (MusicBrainz, Last.fm…) open in the browser
            }
        }
        if (state != null) web.restoreState(state) else web.loadUrl(startUrl(intent))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_SEND) web.loadUrl(startUrl(intent))
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); web.saveState(out) }

    /** Shared text from YouTube Music, Spotify, Shazam… goes to the page as ?text=&title=, like the PWA share target. */
    private fun startUrl(i: Intent?): String {
        if (i?.action != Intent.ACTION_SEND) return home
        return Uri.parse(home).buildUpon()
            .appendQueryParameter("text", i.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
            .appendQueryParameter("title", i.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty())
            .build().toString()
    }

    /** Exposed to the page as window.Autopilot. */
    inner class Bridge {
        @JavascriptInterface fun isServiceEnabled(): Boolean = AutopilotService.instance != null

        @JavascriptInterface fun isSeekerInstalled(): Boolean = try {
            packageManager.getPackageInfo(AutopilotService.SEEKER, 0); true
        } catch (_: Exception) { false }

        @JavascriptInterface fun openAccessibilitySettings() = runOnUiThread {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        @JavascriptInterface fun copy(text: String) = runOnUiThread {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Album Finder", text))
        }

        /** Opens Seeker's "Search Here" with the query, without the share sheet. */
        @JavascriptInterface fun sendToSeeker(q: String): Boolean = try {
            startActivity(Intent(Intent.ACTION_SEND).setPackage(AutopilotService.SEEKER).setType("text/plain").putExtra(Intent.EXTRA_TEXT, q))
            true
        } catch (_: Exception) { false }

        @JavascriptInterface fun start(items: String, opts: String): Boolean {
            val svc = AutopilotService.instance ?: return false
            return try { svc.start(Run.parseItems(items), Run.parseOpts(opts)) } catch (_: Exception) { false }
        }

        @JavascriptInterface fun stop() { Run.stopReq = true }

        @JavascriptInterface fun getState(): String = Run.json()
    }
}
