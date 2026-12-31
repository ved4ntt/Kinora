package app.kinora.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.kinora.core.Clock
import app.kinora.core.Stream
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalDensity
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

/** set by the player while the video can be blurred */
/** the desktop app plugs its full-screen switch in here */
object WindowControl { var toggle: () -> Unit = {} }

object VideoGlass {
    var haze by mutableStateOf<HazeState?>(null)
    /** the engine blurs the picture itself (Windows): it needs to know where the panels are */
    var external by mutableStateOf(false)
    val rects = mutableStateMapOf<Any, List<Float>>()
}

/** pure blur, no colour tint; `fill` is only for surfaces that cannot be blurred */
@Composable
fun Modifier.frost(shape: Shape, fill: Color = Color(0x14FFFFFF)): Modifier {
    val haze = VideoGlass.haze
    val id = remember { Any() }
    val round = with(LocalDensity.current) { 18.dp.toPx() }
    DisposableEffect(id) { onDispose { VideoGlass.rects.remove(id) } }
    val base = onGloballyPositioned { c ->
        val r = c.boundsInRoot()
        val s = c.findRootCoordinates().size
        if (s.width > 0 && s.height > 0) VideoGlass.rects[id] = listOf(r.left / s.width, r.top / s.height, r.width / s.width, r.height / s.height, (if (shape == CircleShape) minOf(r.width, r.height) / 2 else round) / s.height)
    }.clip(shape)
    val flat = if (VideoGlass.external && fill.alpha > 0.5f) Color(0x1F000000) else fill
    return (if (haze != null) base.hazeEffect(haze) { blurRadius = 22.dp; tints = emptyList(); noiseFactor = 0f } else base.background(flat))
        .border(1.dp, Color(0x2EFFFFFF), shape)
}

/** the title's own lettering: the add-on's logo, else Metahub's for IMDb ids */
fun artUrl(logo: String?, id: String): String? =
    logo?.takeIf { it.isNotBlank() } ?: if (id.startsWith("tt")) "https://images.metahub.space/logo/medium/" + id.substringBefore(':') + "/img" else null

/** just the source's own name: quality and size are shown separately */
fun sourceName(s: Stream): String =
    s.name?.replace('\n', ' ')
        ?.replace(Regex("""(?i)\b(4k|2160p|1440p|1080p|720p|480p|360p|hdr10|hdr|dv|sdr)\b|\d+(\.\d+)?\s?[GM]B|[^\p{L}\p{N} .\-]"""), " ")
        ?.replace(Regex("""\s+"""), " ")?.trim()?.takeIf { it.isNotEmpty() } ?: s.addonName

fun qName(height: Int) = if (height >= 2160) "4K" else "${height}p"

@Composable
fun TitleArt(title: String, logo: String?, modifier: Modifier = Modifier, align: Alignment = Alignment.BottomStart) {
    var failed by remember(logo) { mutableStateOf(false) }
    if (logo == null || failed) Txt(title, T.display(Color.White), modifier, maxLines = 2)
    else AsyncImage(
        model = logo, contentDescription = title, onError = { failed = true }, alignment = align,
        contentScale = ContentScale.Fit, modifier = modifier.width(280.dp).height(76.dp),
    )
}

@Composable
fun TvControls(
    title: String, logo: String?, playing: Boolean, position: Long, duration: Long, buffered: Long, info: String,
    onBack: () -> Unit, onToggle: () -> Unit, onSeekBy: (Long) -> Unit, onSeek: (Long) -> Unit, onSources: () -> Unit, onTracks: () -> Unit,
    hasNext: Boolean, onNext: () -> Unit, speed: Float, onSpeed: () -> Unit,
    episode: String, onAudio: () -> Unit, onQuality: () -> Unit, onInfo: () -> Unit, onLock: () -> Unit, onZoom: () -> Unit = {}, loading: Boolean = false, onPip: (() -> Unit)? = null,
    onEpisodes: (() -> Unit)? = null, chapters: List<Long> = emptyList(), onChapters: (() -> Unit)? = null, chapter: String? = null,
) {
    // show the new play state the instant it is tapped, before the engine reports it
    var tapped by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(playing, tapped) { if (tapped == playing) tapped = null else if (tapped != null) { kotlinx.coroutines.delay(1_500); tapped = null } }
    val toggle = { tapped = !(tapped ?: playing); onToggle() }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(260.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000)))))
        Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Cap { CapIcon(Ic.CLOSE, onBack) }
            Cap { CapIcon(Ic.LOCK, onLock) }
        }
        if (duration > 0) Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(56.dp)) {
            Skip(Ic.REPLAY) { onSeekBy(-10_000) }
            Pressable(onClick = toggle) {
                Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) { if (!loading) Icon(if (tapped ?: playing) Ic.PAUSE else Ic.PLAY, Color.White, 46.dp) }
            }
            Skip(Ic.SKIP) { onSeekBy(10_000) }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 32.dp).padding(bottom = 16.dp)) {
            Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    if (episode.isNotEmpty()) Txt(episode, T.small(Color.White), maxLines = 1)
                    Txt(title, T.title(Color.White), maxLines = 1)
                    chapter?.let { Txt(it, T.small(Color(0xCCFFFFFF)), maxLines = 1) }
                }
                Cap {
                    CapIcon(Ic.QUALITY, onQuality)
                    CapIcon(Ic.SPEED, onSpeed)
                    CapIcon(Ic.AUDIO, onAudio)
                    CapIcon(Ic.CC, onTracks)
                    CapIcon(Ic.LIST, onSources)
                }
            }
            TvSeekBar(position, duration, buffered, chapters, onSeek)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Cap { CapIcon(if (tapped ?: playing) Ic.PAUSE else Ic.PLAY, toggle); if (hasNext) CapIcon(Ic.NEXT, onNext) }
                Cap { CapIcon(Ic.INFO, onInfo) }
                Cap { CapIcon(Ic.FULLSCREEN, onZoom) }
                onPip?.let { Cap { CapIcon(Ic.PIP, it) } }
                onEpisodes?.let { Cap { CapIcon(Ic.TV, it) } }
                onChapters?.let { Cap { CapIcon(Ic.CHAPTERS, it) } }
            }
        }
    }
}

@Composable
private fun Cap(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.frost(CircleShape).padding(horizontal = 4.dp), content = content)

@Composable
private fun CapIcon(ic: Ic, onClick: () -> Unit) {
    Pressable(onClick = onClick) { Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(ic, Color.White, 20.dp) } }
}

@Composable
private fun Skip(ic: Ic, onClick: () -> Unit) {
    Pressable(onClick = onClick) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            Icon(ic, Color.White, 36.dp)
            Txt("10", T.tiny(Color.White), Modifier.padding(top = 4.dp))
        }
    }
}

/** thin bar, a tick as the playhead, elapsed time travelling under it */
@Composable
fun TvSeekBar(position: Long, duration: Long, buffered: Long, marks: List<Long>, onSeek: (Long) -> Unit, labels: Boolean = true) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val frac = drag ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val buf = if (duration > 0) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val shown = drag?.let { (it * duration).toLong() } ?: position
    Column(
        Modifier.fillMaxWidth()
            .pointerInput(duration) { detectTapGestures { o -> if (duration > 0) onSeek((o.x / size.width * duration).toLong()) } }
            .pointerInput(duration) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { drag?.let { if (duration > 0) onSeek((it * duration).toLong()) }; drag = null },
                    onDragCancel = { drag = null },
                ) { change, amount -> change.consume(); drag = ((drag ?: 0f) + amount / size.width).coerceIn(0f, 1f) }
            },
    ) {
        Canvas(Modifier.fillMaxWidth().height(22.dp)) {
            val h = (if (drag != null) 9.dp else 5.dp).toPx()
            val y = (size.height - h) / 2
            val r = CornerRadius(h / 2)
            drawRoundRect(Color(0x4DFFFFFF), Offset(0f, y), Size(size.width, h), r)
            drawRoundRect(Color(0x40FFFFFF), Offset(0f, y), Size(size.width * buf, h), r)
            drawRoundRect(Color(0xD9FFFFFF), Offset(0f, y), Size(size.width * frac, h), r)
            // chapter breaks
            if (duration > 0) for (m in marks) if (m > 0 && m < duration) drawRect(Color(0xB3000000), Offset(size.width * m / duration, y), Size(2.dp.toPx(), h))
            drawRect(Color.White, Offset(size.width * frac - 1.dp.toPx(), y - 3.dp.toPx()), Size(2.dp.toPx(), h + 6.dp.toPx()))
        }
        if (labels) Box(Modifier.fillMaxWidth()) {
            Txt(Clock.clock(shown / 1000), T.small(Color.White), Modifier.align(BiasAlignment((frac * 2 - 1).coerceAtMost(0.75f), -1f)))
            if (duration > 0) Txt("-" + Clock.clock((duration - shown) / 1000), T.small(Color.White), Modifier.align(Alignment.TopEnd))
        }
    }
}

/** the one small menu every button opens, just above the buttons */
@Composable
fun PopMenu(title: String, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    // menus grow out of their buttons
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    androidx.compose.animation.AnimatedVisibility(
        shown, modifier,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = 0.92f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.8f, 1f)),
    ) {
    Column(
        Modifier.width(280.dp).heightIn(max = 300.dp).frost(RoundedCornerShape(18.dp), Color(0xB3000000))
            .pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState()).padding(8.dp),
    ) {
        Txt(title, T.tiny(Color(0xB3FFFFFF)), Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
        content()
    } }
}

@Composable
fun MenuRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(if (selected) Color.White else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(label, T.small(if (selected) Color.Black else Color.White), Modifier.weight(1f), maxLines = 2)
        if (selected) Icon(Ic.CHECK, Color.Black, 14.dp)
    }
}
