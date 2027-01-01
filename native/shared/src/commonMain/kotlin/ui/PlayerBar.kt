package app.kinora.ui

import androidx.compose.foundation.border
import app.kinora.player.SUB_COLORS

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.kinora.core.Clock
import app.kinora.player.TrackInfo

/** The player's controls: tools top right, the title over the timeline, one row of buttons under it. */
@Composable
fun NuvioControls(
    title: String, logo: String?, playing: Boolean, position: Long, duration: Long, buffered: Long, info: String,
    onBack: () -> Unit, onToggle: () -> Unit, onSeekBy: (Long) -> Unit, onSeek: (Long) -> Unit, onSources: () -> Unit, onTracks: () -> Unit,
    hasNext: Boolean, onNext: () -> Unit, speed: Float, onSpeed: () -> Unit,
    episode: String, onAudio: () -> Unit, onQuality: () -> Unit, onInfo: () -> Unit, onLock: () -> Unit, onZoom: () -> Unit = {}, loading: Boolean = false, onPip: (() -> Unit)? = null,
    onEpisodes: (() -> Unit)? = null, chapters: List<Long> = emptyList(), onChapters: (() -> Unit)? = null, chapter: String? = null,
    volume: Float = 100f, onVolume: (Float) -> Unit = {},
) {
    val touch = onPip != null // only phones offer picture-in-picture
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(300.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000)))))
        Row(Modifier.align(Alignment.TopEnd).padding(20.dp)) {
            if (touch) { BarButton(Ic.LOCK, onLock); onPip?.let { BarButton(Ic.PIP, it) } } else BarButton(Ic.FULLSCREEN, { WindowControl.toggle() })
            BarButton(if (touch) Ic.BACK else Ic.CLOSE, onBack)
        }
        if (touch && duration > 0) Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(56.dp)) {
            BarButton(Ic.REPLAY, { onSeekBy(-10_000) }, 40, label = "10")
            if (loading) Spacer(Modifier.size(80.dp)) else BarButton(if (playing) Ic.PAUSE else Ic.PLAY, onToggle, 56)
            BarButton(Ic.SKIP, { onSeekBy(10_000) }, 40, label = "10")
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 28.dp, vertical = 16.dp)) {
            Txt(title, T.title(Color.White), maxLines = 1)
            if (episode.isNotEmpty()) Txt(episode, T.body(Color(0xCCFFFFFF)), maxLines = 1)
            chapter?.let { Txt(it, T.small(Color(0x99FFFFFF)), maxLines = 1) }
            TvSeekBar(position, duration, buffered, chapters, onSeek, labels = false)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    if (!touch) Box(Modifier.clip(CircleShape).background(K.text)) { BarButton(if (playing) Ic.PAUSE else Ic.PLAY, onToggle, tint = K.bg) }
                    if (hasNext) BarButton(Ic.NEXT, onNext)
                    BarButton(Ic.CC, onTracks)
                    BarButton(Ic.AUDIO, onAudio)
                    BarButton(Ic.LIST, onSources)
                    onEpisodes?.let { BarButton(Ic.TV, it) }
                    BarButton(Ic.QUALITY, onQuality)
                    BarButton(Ic.SPEED, onSpeed)
                    if (touch) BarButton(Ic.FULLSCREEN, onZoom)
                    onChapters?.let { BarButton(Ic.CHAPTERS, it) }
                    BarButton(Ic.INFO, onInfo)
                }
                if (!touch) Box(
                    Modifier.padding(start = 12.dp).width(120.dp).height(28.dp)
                        .pointerInput(Unit) { detectTapGestures { onVolume(it.x / size.width * 100f) } }
                        .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume(); onVolume(change.position.x / size.width * 100f) } },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x55FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth((volume / 100f).coerceIn(0f, 1f)).background(Color.White)) }
                }
                Txt(Clock.clock(position / 1000) + " / " + Clock.clock(duration / 1000), T.body(Color.White), Modifier.padding(start = 16.dp))
            }
        }
    }
}

@Composable
private fun BarButton(ic: Ic, onClick: () -> Unit, size: Int = 22, tint: Color = Color.White, label: String = "") {
    Pressable(onClick = onClick) {
        Box(Modifier.size((size + 24).dp), contentAlignment = Alignment.Center) {
            Icon(ic, tint, size.dp)
            if (label.isNotEmpty()) Txt(label, T.tiny(tint), Modifier.padding(top = 4.dp))
        }
    }
}

/** languages, the tracks in one language, and how they look: three columns over the picture */
@Composable
fun SubtitlePanel(
    tracks: List<TrackInfo>, onPick: (String?) -> Unit, delay: Float, onDelay: (Float) -> Unit, canDelay: Boolean,
    scale: Float, onScale: (Float) -> Unit, color: Int, onColor: (Int) -> Unit, bold: Boolean, onBold: () -> Unit, darkBox: Boolean, onDarkBox: () -> Unit,
    position: Float, onPosition: (Float) -> Unit, onClose: () -> Unit,
) {
    var picked by remember { mutableStateOf<String?>(null) }
    val languages = tracks.groupBy { it.language ?: "Unknown" }
    val language = picked ?: tracks.firstOrNull { it.selected }?.let { it.language ?: "Unknown" } ?: languages.keys.firstOrNull()
    Row(Modifier.fillMaxSize().background(Color(0xE6000000)).pointerInput(Unit) { detectTapGestures { } }.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(0.8f).verticalScroll(rememberScrollState())) {
            Txt("Languages", T.heading(Color.White), Modifier.padding(bottom = 10.dp))
            MenuRow("None", tracks.none { it.selected }) { onPick(null) }
            for ((name, list) in languages) MenuRow("$name   ${list.size}", name == language) { picked = name }
        }
        Column(Modifier.weight(1.2f).verticalScroll(rememberScrollState())) {
            Txt("Subtitles", T.heading(Color.White), Modifier.padding(bottom = 10.dp))
            for (t in languages[language].orEmpty()) MenuRow(t.label, t.selected) { onPick(t.id) }
            if (tracks.isEmpty()) Txt("No subtitles for this video", T.small())
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt("Style", T.heading(Color.White))
            if (canDelay) Step("Delay", "${kotlin.math.round(delay * 10) / 10}s", { onDelay(delay - 0.5f) }, { onDelay(delay + 0.5f) })
            if (canDelay && delay != 0f) MenuRow("Reset delay", false) { onDelay(0f) }
            Step("Size", "${kotlin.math.round(scale * 100).toInt()}%", { onScale(scale - 0.2f) }, { onScale(scale + 0.2f) })
            Step("Height", "${(100 - position).toInt()}", { onPosition(position + 4f) }, { onPosition(position - 4f) })
            Txt("Colour", T.small(Color.White))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SUB_COLORS.forEachIndexed { i, (_, rgb) ->
                    Pressable(onClick = { onColor(i) }) {
                        Box(Modifier.size(34.dp).border(2.dp, if (i == color) Color.White else Color.Transparent, CircleShape).padding(5.dp).clip(CircleShape).background(Color(0xFF000000 or rgb.toLong())))
                    }
                }
            }
            MenuRow("Bold", bold, onBold)
            MenuRow("Dark box behind text", darkBox, onDarkBox)
            MenuRow("Close", false, onClose)
        }
    }
}

@Composable
private fun Step(label: String, value: String, less: () -> Unit, more: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(label, T.small(Color.White), Modifier.weight(1f))
        for ((mark, act) in listOf("\u2212" to less, "+" to more)) {
            if (mark == "+") Txt(value, T.small(Color.White))
            Pressable(onClick = act) { Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0x24FFFFFF)), contentAlignment = Alignment.Center) { Txt(mark, T.body(Color.White)) } }
        }
    }
}
