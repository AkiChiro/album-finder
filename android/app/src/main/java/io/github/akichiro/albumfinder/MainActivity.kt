package io.github.akichiro.albumfinder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout

/** Full-screen host of the Album Finder UI. */
class MainActivity : Activity(), BridgeHost {

    private lateinit var web: WebView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = FrameLayout(this).apply { fitsSystemWindows = true; setBackgroundColor(0xFF121318.toInt()) }
        web = WebView(this)
        root.addView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        WebSetup.configure(web, this, this)
        if (state != null) web.restoreState(state) else web.loadUrl(startUrl(intent))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_SEND) web.loadUrl(startUrl(intent))
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); web.saveState(out) }

    private fun startUrl(i: Intent?): String =
        if (i?.action == Intent.ACTION_SEND) WebSetup.url(i.getStringExtra(Intent.EXTRA_TEXT), i.getStringExtra(Intent.EXTRA_SUBJECT))
        else WebSetup.url()

    // ---- BridgeHost

    override fun startBubble(): String {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return "need-permission"
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            // the bubble's notification holds its "turn off" button; ask once, then float either way
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            return "ok"
        }
        floatAway()
        return "ok"
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code == REQ_NOTIF) floatAway()
    }

    private fun floatAway() {
        BubbleService.show(this)
        moveTaskToBack(true)
    }

    private companion object { const val REQ_NOTIF = 7 }
}
