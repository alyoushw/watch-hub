package com.alyoushw.watchhub.player

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient

/** Plays a clip in its publisher's official player: an X post (beIN's goal clips) or a YouTube video. */
class EmbedPlayerActivity : Activity() {
    private var web: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val embed = intent.getStringExtra("embed").orEmpty()
        val w = WebView(this)
        web = w
        w.setBackgroundColor(Color.BLACK)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.mediaPlaybackRequiresUserGesture = false
        w.webChromeClient = WebChromeClient()
        w.webViewClient = WebViewClient()
        setContentView(w)
        val id = embed.substringAfter(':')
        when (embed.substringBefore(':')) {
            "x" -> w.loadUrl("https://platform.twitter.com/embed/Tweet.html?id=$id&theme=dark&dnt=true&lang=ar")
            "yt" -> w.loadDataWithBaseURL(
                "https://watch-hub-ddfg.onrender.com/",
                "<html><body style=\"margin:0;background:#000\"><iframe width=\"100%\" height=\"100%\" style=\"position:absolute;inset:0;border:0\" " +
                    "src=\"https://www.youtube.com/embed/$id?autoplay=1&playsinline=1&rel=0\" allow=\"autoplay; encrypted-media; fullscreen\" allowfullscreen></iframe></body></html>",
                "text/html", "utf-8", null,
            )
            else -> finish()
        }
    }

    override fun onDestroy() {
        web?.destroy(); web = null
        super.onDestroy()
    }

    companion object {
        fun start(context: Context, embed: String) {
            context.startActivity(Intent(context, EmbedPlayerActivity::class.java).putExtra("embed", embed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
