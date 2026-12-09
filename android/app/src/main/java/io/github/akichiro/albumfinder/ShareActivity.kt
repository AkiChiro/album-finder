package io.github.akichiro.albumfinder

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Invisible entry for "Share → Album Finder" from YouTube Music, Spotify, Shazam…
 * With the bubble floating, the song opens in the bubble; otherwise in the full app.
 */
class ShareActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        val bubble = BubbleService.instance
        if (bubble != null) {
            bubble.openShared(text, title)
        } else {
            startActivity(
                Intent(this, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, title)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
        }
        finish()
    }
}
