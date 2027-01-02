package app.kinora.ui

import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

actual val canPlayTrailer: Boolean = true

@Composable
actual fun TrailerPlayer(youtubeId: String, modifier: Modifier, muted: Boolean, background: Boolean) {
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                // without this the page can be laid out with no height, so the video never shows
                layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                webChromeClient = WebChromeClient()
                setBackgroundColor(0)
                // as a banner the video is cropped to fill, silent and with no controls
                val frame = if (background) "position:absolute;left:50%;transform:translateX(-50%);height:100%;aspect-ratio:16/9" else "width:100%;height:100%"
                val flags = if (background) "mute=1&controls=0&loop=1&playlist=$youtubeId" else "controls=1"
                // YouTube refuses embeds that send no referrer, so the page is given an address
                loadDataWithBaseURL(
                    "https://app.kinora.next",
                    "<body style='margin:0;overflow:hidden;height:100vh'><iframe id='v' style='border:0;$frame' " +
                        "referrerpolicy='strict-origin-when-cross-origin' allow='autoplay; encrypted-media' " +
                        "src='https://www.youtube.com/embed/$youtubeId?autoplay=1&playsinline=1&enablejsapi=1&$flags'></iframe></body>",
                    "text/html", "utf-8", null,
                )
            }
        },
        modifier = modifier,
        update = { it.evaluateJavascript("document.getElementById('v')?.contentWindow.postMessage(JSON.stringify({event:'command',func:'${if (muted) "mute" else "unMute"}',args:[]}),'*')", null) },
        onRelease = { it.destroy() },
    )
}
