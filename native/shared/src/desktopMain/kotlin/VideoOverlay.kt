package app.kinora.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState

/** The content that must be shown in the transparent overlay window above the video (null: no video on screen). Main.kt draws it. */
object OverlayHost {
    val content = mutableStateOf<(@Composable () -> Unit)?>(null)
}

@Composable
actual fun VideoOverlay(content: @Composable () -> Unit) {
    val latest by rememberUpdatedState(content)
    DisposableEffect(Unit) {
        val host: @Composable () -> Unit = { latest() }
        OverlayHost.content.value = host
        onDispose { OverlayHost.content.value = null }
    }
}
