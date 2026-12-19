package app.kinora.ui

import androidx.compose.runtime.Composable

/**
 * Everything the user sees on top of the video (controls, menus, the source list) is drawn inside this.
 *
 * Android: drawn right here, on top of the picture.
 * Windows: the picture is a native window created by libmpv; it always covers what Compose draws in the main window and it takes the mouse,
 * so the content is shown in a transparent window of its own that lies exactly over the main window (see OverlayHost and Main.kt).
 */
@Composable
expect fun VideoOverlay(content: @Composable () -> Unit)
