package app.kinora.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/* ---------------------------------------------------------------- liquid glass
 * Four layers, like the website: a real blur of what is behind (Haze), a faint tint, a diagonal sheen, and a thin specular edge that is
 * brighter on top than at the bottom. Where a backdrop blur is not available the surface falls back to the tint + sheen + edge,
 * which still reads as glass over dark artwork. Glass is used sparingly: dock, popups, controls.
 */

val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

@Composable
fun Modifier.glass(
    shape: Shape = RoundedCornerShape(24.dp),
    strength: Float = 1f,
    blur: Dp = 24.dp,
    tint: Color = Color.White,
): Modifier {
    val haze = LocalHaze.current
    val base = this.clip(shape)
    val blurred = if (haze != null) {
        base.hazeEffect(haze) {
            blurRadius = blur
            tints = listOf(HazeTint(tint.copy(alpha = 0.06f * strength)))
            noiseFactor = 0.02f
        }
    } else base.background(Color(0xCC15171C))
    return blurred
        .background(Brush.linearGradient(listOf(Color.White.copy(0.13f * strength), Color.White.copy(0.02f * strength), Color.White.copy(0.06f * strength))))
        .border(
            1.dp,
            Brush.verticalGradient(listOf(Color.White.copy(0.34f * strength), Color.White.copy(0.07f), Color.White.copy(0.16f * strength))),
            shape,
        )
}

@Composable
fun GlassPill(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(6.dp), content: @Composable () -> Unit) {
    Row(
        modifier.dockGlass(RoundedCornerShape(100.dp)).padding(padding),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** the glass of the docks: blur, sheen and edge as everywhere, plus a dark base so icons stay readable over bright posters */
@Composable
fun Modifier.dockGlass(shape: Shape): Modifier = this.glass(shape, 1.1f, blur = 30.dp).background(Color(0xA60A0C10), shape)

/* ---------------------------------------------------------------- icons: simple 24x24 outlines drawn from path data */

enum class Ic(val d: String, val filled: Boolean = false, val width: Float = 1.8f) {
    HOME("M4 10.5 12 4l8 6.5V19a1 1 0 0 1-1 1h-4.5v-5.5h-5V20H5a1 1 0 0 1-1-1z"),
    SEARCH("M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13z M20 20l-4.9-4.9"),
    LIBRARY("M4 5h3.5v14H4z M9.5 5H13v14H9.5z M15 6.2l3.3-.9 3.1 12.6-3.3.9z"),
    SETTINGS("M4 7h9 M17 7h3 M15 4.5v5 M4 17h3 M11 17h9 M9 14.5v5"),
    PLAY("M8 5.2v13.6L19 12z", filled = true),
    PAUSE("M8.5 5v14 M15.5 5v14", width = 2.6f),
    BACK("M19 12H5 M11 6l-6 6 6 6"),
    PLUS("M12 5v14 M5 12h14"),
    CHECK("M5 12.5l4.5 4.5L19 7.5", width = 2.2f),
    MORE("M5.5 12h.01 M12 12h.01 M18.5 12h.01", width = 3.2f),
    CLOSE("M6 6l12 12 M18 6 6 18"),
    CC("M5 6h14a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1z M8 11.5h3 M13 11.5h3 M8 14.5h1.5 M12 14.5h4"),
    AUDIO("M4 10v4h3.5L12 18V6L7.5 10z M15.5 9a4 4 0 0 1 0 6 M18 6.5a7.5 7.5 0 0 1 0 11"),
    HEART("M12 19.5s-7-4.3-7-9.4A4 4 0 0 1 12 8a4 4 0 0 1 7 2.1c0 5.1-7 9.4-7 9.4z"),
    BOOKMARK("M7 4.5h10v15l-5-3.5-5 3.5z"),
    USER("M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8z M4.5 20a7.5 7.5 0 0 1 15 0"),
    REWIND("M11 6 5 12l6 6 M19 6l-6 6 6 6"),
    FORWARD("M13 6l6 6-6 6 M5 6l6 6-6 6"),
    CHEVRON("M6 9l6 6 6-6"),
    FULLSCREEN("M4 9V4h5 M20 9V4h-5 M4 15v5h5 M20 15v5h-5"),
    STAR("M12 3.5l2.7 5.6 6.1.8-4.5 4.2 1.1 6.1L12 17.3 6.6 20.2l1.1-6.1L3.2 9.9l6.1-.8z", filled = true),
    GLOBE("M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18z M3 12h18 M12 3c2.5 2.6 3.7 5.6 3.7 9S14.5 18.4 12 21c-2.5-2.6-3.7-5.6-3.7-9S9.5 5.6 12 3z"),
    LIST("M8 6h12 M8 12h12 M8 18h12 M4 6h.01 M4 12h.01 M4 18h.01", width = 2.2f),
    COMPASS("M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18z M15.6 8.4l-2.1 5.1-5.1 2.1 2.1-5.1z"),
    NEXT("M6 5l9 7-9 7z M18 5v14"),
    QUALITY("M4 5h16a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z M7 9v6 M7 12h3.5 M10.5 9v6 M14 9v6h1.5a3 3 0 0 0 0-6z", width = 1.6f),
    REPLAY("M12 5a8 8 0 1 1-8 8 M14.5 2 11.5 5l3 3"),
    SKIP("M12 5a8 8 0 1 0 8 8 M9.5 2l3 3-3 3"),
    TV("M4 7h16v11H4z M8.5 21h7 M9 3l3 4 3-4"),
    INFO("M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18z M12 11v5 M12 8h.01", width = 2f),
    LOCK("M6 11h12v9H6z M8.5 11V8a3.5 3.5 0 0 1 7 0v3"),
    PIP("M3 5h18v14H3z M12 12h7v5h-7z"),
    TRAILER_ON("M4 9h4l5-4v14l-5-4H4z M16 9a4 4 0 0 1 0 6"),
    TRAILER_OFF("M4 9h4l5-4v14l-5-4H4z M16 9l5 6 M21 9l-5 6"),
    LATER("M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18z M12 7v5l3 2"),
    EYE("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7z M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z"),
    LIKE("M4 10h3v10H4z M7 10l4-7a2 2 0 0 1 3 2l-1 5h5a2 2 0 0 1 2 2.3l-1.2 6a2 2 0 0 1-2 1.7H7"),
    DISLIKE("M4 4h3v10H4z M7 14l4 7a2 2 0 0 0 3-2l-1-5h5a2 2 0 0 0 2-2.3l-1.2-6a2 2 0 0 0-2-1.7H7"),
    CHAPTERS("M6 4h12v16l-6-4-6 4z"),
    SPEED("M12 4a9 9 0 0 0-9 9c0 2 .6 3.8 1.7 5.3h14.6A9 9 0 0 0 12 4z M12 13l4-4"),
}

@Composable
fun Icon(ic: Ic, tint: Color = K.text, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val path = remember(ic) { PathParser().parsePathString(ic.d).toPath() }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, this.size.width / 24f, pivot = Offset.Zero) {
            if (ic.filled) drawPath(path, tint, style = Fill)
            drawPath(path, tint, style = Stroke(width = ic.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
