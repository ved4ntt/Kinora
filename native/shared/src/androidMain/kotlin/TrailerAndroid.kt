package app.kinora.ui

import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

actual val canPlayTrailer: Boolean = true

@Composable
actual fun TrailerPlayer(youtubeId: String, modifier: Modifier) {
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                webChromeClient = WebChromeClient()
                // YouTube refuses embeds that send no referrer, so the page is given an address
                loadDataWithBaseURL(
                    "https://kinora.app",
                    "<body style='margin:0;background:#000'><iframe width='100%' height='100%' frameborder='0' " +
                        "referrerpolicy='strict-origin-when-cross-origin' allow='autoplay; encrypted-media' " +
                        "src='https://www.youtube.com/embed/$youtubeId?autoplay=1&playsinline=1'></iframe></body>",
                    "text/html", "utf-8", null,
                )
            }
        },
        modifier = modifier,
        onRelease = { it.destroy() },
    )
}
