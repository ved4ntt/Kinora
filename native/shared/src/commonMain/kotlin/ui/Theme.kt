package app.kinora.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.kinora.res.Res
import app.kinora.res.geist_bold
import app.kinora.res.geist_medium
import app.kinora.res.geist_mono
import app.kinora.res.geist_regular
import app.kinora.res.geist_semibold
import org.jetbrains.compose.resources.Font as ResFont

/** Kinora's design tokens. Same language as the website: near-black canvas, soft glass, one calm teal accent, white pill buttons. */
object K {
    val bg = Color(0xFF07080B)
    val surface = Color(0xFF111318)
    val surfaceHi = Color(0xFF1A1D24)
    val text = Color(0xFFF1EFEA)
    val muted = Color(0xFF9BA1AB)
    val faint = Color(0x66F1EFEA)
    val accent = Color(0xFFF1EFEA)
    val imdb = Color(0xFFF5C518)
    val danger = Color(0xFFFF6B6B)
    val hairline = Color(0x1FFFFFFF)

    const val RADIUS_CARD = 14
    const val RADIUS_PILL = 100
}

private val LocalFamily = compositionLocalOf<FontFamily> { FontFamily.SansSerif }

@Composable
fun KinoraTheme(content: @Composable () -> Unit) {
    val family = FontFamily(
        ResFont(Res.font.geist_regular, FontWeight.Normal),
        ResFont(Res.font.geist_medium, FontWeight.Medium),
        ResFont(Res.font.geist_semibold, FontWeight.SemiBold),
        ResFont(Res.font.geist_bold, FontWeight.Bold),
    )
    CompositionLocalProvider(LocalFamily provides family, content = content)
}

object T {
    @Composable
    private fun s(size: Int, weight: FontWeight, color: Color, line: Int = 0, spacing: Float = 0f): TextStyle =
        TextStyle(fontFamily = LocalFamily.current, fontSize = size.sp, fontWeight = weight, color = color, lineHeight = if (line > 0) line.sp else TextStyle.Default.lineHeight, letterSpacing = spacing.sp)

    @Composable fun display(color: Color = K.text) = s(34, FontWeight.SemiBold, color, 40, -0.8f)
    @Composable fun title(color: Color = K.text) = s(22, FontWeight.SemiBold, color, 28, -0.4f)
    @Composable fun heading(color: Color = K.text) = s(17, FontWeight.SemiBold, color, 23, -0.2f)
    @Composable fun body(color: Color = K.text) = s(14, FontWeight.Normal, color, 21)
    @Composable fun small(color: Color = K.muted) = s(12, FontWeight.Normal, color, 17)
    @Composable fun tiny(color: Color = K.muted) = s(11, FontWeight.Medium, color, 14, 0.2f)
    @Composable fun button(color: Color = K.bg) = s(15, FontWeight.Medium, color, 20)
    @Composable fun mono(color: Color = K.muted) = small(color).copy(fontFamily = FontFamily(ResFont(Res.font.geist_mono))) // mono
}

@Composable
fun Txt(text: String, style: TextStyle, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier, maxLines: Int = Int.MAX_VALUE) {
    BasicText(text, modifier, style, maxLines = maxLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}
