package com.prismtv.tv.trailer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.prismtv.core.play.YoutubeEmbed
import com.prismtv.tv.BuildConfig

/**
 * YouTube's player for a trailer: the box's WebView showing [YoutubeEmbed]'s page at the app's own https address
 * (YouTube's client identity for WebView apps). The WebView never takes the focus, so the remote's keys stay with
 * Prism TV, which drives the player through its API ([YoutubeModel]).
 */
@Composable
fun YoutubeView(m: YoutubeModel, modifier: Modifier) {
    val page = m.page ?: return
    val opened = m.opened
    AndroidView(
        factory = { ctx -> YoutubeWeb(ctx, m) },
        update = { web -> web.show(opened, page, m.baseUrl) },
        onRelease = { web -> web.let_go() },
        modifier = modifier,
    )
}

@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
private class YoutubeWeb(context: Context, private val m: YoutubeModel) : WebView(context) {
    private val main = Handler(Looper.getMainLooper())
    private var shown = -1

    init {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(Color.BLACK)
        // a trailer on show keeps the screen on (no screensaver over it)
        keepScreenOn = true
        isFocusable = false
        isFocusableInTouchMode = false
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        settings.javaScriptEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.domStorageEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        webChromeClient = WebChromeClient()
        webViewClient = object : WebViewClient() {
            // the page stays: YouTube's logo and links inside the player open nothing on a TV
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.isForMainFrame
        }
        addJavascriptInterface(Bridge(), YoutubeEmbed.BRIDGE)
    }

    fun show(which: Int, page: String, base: String) {
        if (which == shown) return
        shown = which
        m.run = { js -> main.post { evaluateJavascript(js, null) } }
        loadDataWithBaseURL(base, page, "text/html", "utf-8", null)
    }

    fun let_go() {
        main.removeCallbacksAndMessages(null)
        runCatching {
            stopLoading()
            loadUrl("about:blank")
            removeJavascriptInterface(YoutubeEmbed.BRIDGE)
            destroy()
        }
    }

    /** What the page says (on WebView's own thread): handed to the model on the main thread. */
    private inner class Bridge {
        @JavascriptInterface
        fun ready() {
            note("ready")
            main.post { m.onReady() }
        }

        @JavascriptInterface
        fun state(s: String) {
            note("state $s")
            val code = s.toDoubleOrNull()?.toInt() ?: return
            main.post { m.onState(code) }
        }

        @JavascriptInterface
        fun error(s: String) {
            note("error $s")
            val code = s.toDoubleOrNull()?.toInt() ?: return
            main.post { m.onError(code) }
        }

        @JavascriptInterface
        fun tracks(json: String) {
            note("tracks")
            main.post { m.onTracks(json) }
        }

        @JavascriptInterface
        fun time(a: String, b: String) {
            val at = a.toDoubleOrNull() ?: return
            val total = b.toDoubleOrNull() ?: 0.0
            main.post { m.onTime(at, total) }
        }
    }

    /** Debug builds only: what the player did, for CI's check (no address or id is written). */
    private fun note(what: String) {
        if (BuildConfig.DEBUG) Log.i("PrismYT", what)
    }
}
