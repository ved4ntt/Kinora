package app.kinora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kinora.core.Platform
import app.kinora.data.PlatformServices
import app.kinora.player.SUB_COLORS

/** Shows the subtitle choices as they are changed, over a dim stand-in for the video. */
@Composable
fun SubtitlePreview(size: Float, color: Int, bold: Boolean, box: Boolean, position: Float) {
    val rgb = SUB_COLORS.getOrElse(color) { SUB_COLORS[0] }.second
    Box(
        Modifier.fillMaxWidth().padding(12.dp).height(110.dp).background(Color(0xFF2A2F3A), RoundedCornerShape(12.dp)),
        contentAlignment = if (position < 90f) Alignment.Center else Alignment.BottomCenter,
    ) {
        Txt(
            "This is how subtitles will look",
            T.body(Color(0xFF000000 or rgb.toLong())).copy(fontSize = (15f * size).sp, lineHeight = (20f * size).sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal),
            Modifier.padding(10.dp).background(if (box) Color(0xB0000000) else Color.Transparent),
        )
    }
}

/** The keys the Windows player answers to. Not shown on phones. */
@Composable
fun ShortcutList(svc: PlatformServices) {
    if (svc.platform == Platform.ANDROID) return
    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
        for (line in listOf(
            "Space or K: play or pause", "Left, Right or J, L: skip 10 seconds", "Up, Down: volume.  M: mute",
            "F: full screen.  Esc: close", "I: info.  C: subtitles.  N: next episode", "[ and ]: speed.  0: start over",
        )) Txt(line, T.small(Color.White), Modifier.padding(vertical = 2.dp))
    }
}
