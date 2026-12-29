package app.kinora.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** true where a trailer can play inside the app; elsewhere it opens in the browser */
expect val canPlayTrailer: Boolean

/** [background]: the banner version, cropped to fill with no controls */
@Composable
expect fun TrailerPlayer(youtubeId: String, modifier: Modifier, muted: Boolean = false, background: Boolean = false)
