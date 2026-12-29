package app.kinora.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Windows has no built-in web view, so trailers open in the browser there */
actual val canPlayTrailer: Boolean = false

@Composable
actual fun TrailerPlayer(youtubeId: String, modifier: Modifier, muted: Boolean, background: Boolean) {}
