package app.kinora.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.animation.core.animateDecay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kinora.core.Clock
import app.kinora.core.MetaPreview
import app.kinora.core.ProgressEntry
import coil3.compose.AsyncImage

/** Click target with the hover lift (Windows) and press dip (touch) every card and button shares. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Pressable(modifier: Modifier = Modifier, lift: Float = 1.03f, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(
        if (pressed) 0.96f else if (hovered) lift else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
    )
    Box(
        modifier.graphicsLayer { scaleX = s; scaleY = s }.hoverable(src).combinedClickable(interactionSource = src, indication = null, onLongClick = onLongClick, onClick = onClick),
    ) { content() }
}

/**
 * An image from a link. [plain] = no placeholder behind it: title logos and other transparent artwork must not get a dark box, which is
 * what the placeholder looks like around a transparent picture.
 */
@Composable
fun Img(url: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, plain: Boolean = false) {
    Box(if (plain) modifier else modifier.background(K.surface)) {
        if (!url.isNullOrBlank()) AsyncImage(model = url, contentDescription = null, contentScale = scale, modifier = Modifier.fillMaxSize())
    }
}

/** the main action everywhere: Play, Resume, Sign in. Kinora's teal, lit from the top like the glass */
@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, icon: Ic? = null, onClick: () -> Unit) {
    Pressable(modifier, lift = 1.02f, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(100.dp))
                .background(K.text).padding(horizontal = 26.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) { Icon(icon, Color(0xFF04100E), 20.dp); Spacer(Modifier.width(10.dp)) }
            Txt(text, T.button(Color(0xFF04100E)), maxLines = 1)
        }
    }
}

/** secondary action: glass with a label */
@Composable
fun GlassTextButton(text: String, modifier: Modifier = Modifier, icon: Ic? = null, onClick: () -> Unit) {
    Pressable(modifier, lift = 1.02f, onClick = onClick) {
        Row(
            Modifier.height(52.dp).glass(RoundedCornerShape(100.dp), 0.9f, blur = 16.dp).padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) { Icon(icon, K.text, 19.dp); Spacer(Modifier.width(8.dp)) }
            Txt(text, T.button(K.text), maxLines = 1)
        }
    }
}

@Composable
fun GlassButton(ic: Ic, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 46.dp, tint: Color = K.text) {
    Pressable(modifier, onClick = onClick) {
        Box(Modifier.size(size).glass(RoundedCornerShape(100.dp), 0.9f, blur = 18.dp), contentAlignment = Alignment.Center) { Icon(ic, tint, size * 0.46f) }
    }
}

/** a selectable pill: genres, catalogs, seasons, tabs */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Color(0x40FFFFFF) else Color(0x1AFFFFFF))
    val fg by animateColorAsState(if (selected) K.accent else K.text)
    Pressable(onClick = onClick, lift = 1.04f) {
        Box(Modifier.clip(RoundedCornerShape(100.dp)).background(bg).padding(horizontal = 16.dp, vertical = 9.dp)) { Txt(text, T.small(fg), maxLines = 1) }
    }
}

@Composable
fun ImdbChip(rating: String?) {
    if (rating.isNullOrBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.clip(RoundedCornerShape(4.dp)).background(K.imdb).padding(horizontal = 5.dp, vertical = 1.dp)) { Txt("IMDb", T.tiny(Color.Black), maxLines = 1) }
        Txt(rating, T.small(K.imdb), maxLines = 1)
    }
}

/** section title with Kinora's accent notch */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Row(modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(K.accent))
        Spacer(Modifier.width(10.dp))
        Txt(text, T.title(), maxLines = 1)
    }
}

/** poster with a rating chip; on Windows the pointer reveals year and genre */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PosterCard(m: MetaPreview, width: Dp, portrait: Boolean = false, onClick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val repo = LocalRepo.current
    if (menu && repo != null) CardMenu(repo, m, onClick) { menu = false }
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.96f else if (hovered) 1.08f else 1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
    val veil by animateFloatAsState(if (hovered) 1f else 0f)
    val width = if (portrait) width else width * 1.7f // landscape cards unless a poster is asked for
    Column(Modifier.width(width).graphicsLayer { scaleX = s; scaleY = s }.hoverable(src).combinedClickable(interactionSource = src, indication = null, onLongClick = { menu = true }, onClick = onClick)) {
        Box(Modifier.width(width).aspectRatio(if (portrait) 2f / 3f else 16f / 9f).clip(RoundedCornerShape(K.RADIUS_CARD.dp))) {
            Img(if (portrait) m.poster ?: m.background else m.background ?: m.poster, Modifier.fillMaxSize())
            if (veil > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = veil }.background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xE6000000)))) {
                Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                    Txt(listOfNotNull(m.year ?: m.releaseInfo, m.genres.firstOrNull()).joinToString("  ·  "), T.tiny(K.text), maxLines = 1)
                }
            }
            if (!m.imdbRating.isNullOrBlank()) Box(
                Modifier.align(Alignment.TopStart).padding(8.dp).glass(RoundedCornerShape(8.dp), 0.8f, blur = 10.dp).padding(horizontal = 7.dp, vertical = 3.dp),
            ) { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) { Icon(Ic.STAR, K.imdb, 10.dp); Txt(m.imdbRating.orEmpty(), T.tiny(K.text)) } }
        }
        Spacer(Modifier.height(8.dp))
        Txt(m.name, T.small(K.text), Modifier.padding(horizontal = 2.dp), maxLines = 1)
    }
}

/** a row you can swipe by finger or drag with the mouse; the leading card pops up as you go */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun <T> CardRow(list: List<T>, pad: Dp, card: @Composable (T) -> Unit) {
    // a small "See all" on the title line turns the row into a grid of everything in it
    var all by remember { mutableStateOf(false) }
    if (list.size > 3) Box(
        Modifier.fillMaxWidth().layout { measurable, constraints ->
            val p = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            layout(p.width, 0) { p.place(0, -p.height - 14.dp.roundToPx()) }
        }.padding(end = pad),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Pressable(onClick = { all = true }) { Txt("\u203A", T.title(K.muted), Modifier.padding(horizontal = 8.dp)) }
    }
    if (all) androidx.compose.ui.window.Dialog({ all = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(K.bg).padding(horizontal = pad, vertical = 32.dp)) {
            Pressable(onClick = { all = false }) { Txt("\u2039  Back", T.title()) }
            androidx.compose.foundation.lazy.LazyColumn(Modifier.padding(top = 20.dp)) {
                item { androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { list.forEach { card(it) } } }
            }
        }
    }
    val state = rememberLazyListState()
    val lead by remember { derivedStateOf { if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) -1 else state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > 80) 1 else 0 } }
    LazyRow(
        // drag with the mouse and let go: the row glides on
        Modifier.draggable(rememberDraggableState { state.dispatchRawDelta(-it) }, Orientation.Horizontal, onDragStopped = { velocity ->
            state.scroll {
                var last = 0f
                androidx.compose.animation.core.AnimationState(0f, -velocity).animateDecay(androidx.compose.animation.core.exponentialDecay()) { scrollBy(value - last); last = value }
            }
        }),
        state = state, contentPadding = PaddingValues(horizontal = pad, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(list) { i, item ->
            val s by animateFloatAsState(if (i == lead) 1.07f else 1f)
            Box(Modifier.graphicsLayer { scaleX = s; scaleY = s }) { card(item) }
        }
    }
}

@Composable
fun Ring(progress: Float, size: Dp, stroke: Dp = 3.dp, track: Color = Color(0x40FFFFFF), color: Color = K.accent) {
    Canvas(Modifier.size(size)) {
        val s = stroke.toPx()
        val box = Size(this.size.width - s, this.size.height - s)
        drawArc(track, 0f, 360f, false, Offset(s / 2, s / 2), box, style = Stroke(s, cap = StrokeCap.Round))
        drawArc(color, -90f, 360f * progress.coerceIn(0f, 1f), false, Offset(s / 2, s / 2), box, style = Stroke(s, cap = StrokeCap.Round))
    }
}

/** Continue Watching: landscape artwork, a progress ring around the play mark, the time left on a glass strip */
@Composable
fun WideCard(e: ProgressEntry, width: Dp, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Pressable(Modifier.width(width), onClick = onClick, onLongClick = onLongClick) {
        Box(Modifier.width(width).aspectRatio(16f / 9f).clip(RoundedCornerShape(K.RADIUS_CARD.dp))) {
            Img(e.poster, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xD9000000))))
            Box(Modifier.align(Alignment.Center), contentAlignment = Alignment.Center) {
                Box(Modifier.size(52.dp).glass(RoundedCornerShape(100.dp), 0.9f, blur = 14.dp))
                Ring(e.fraction, 52.dp, 3.dp)
                Icon(Ic.PLAY, K.text, 18.dp)
            }
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Txt(e.name, T.heading(), maxLines = 1)
                    val ep = e.videoId?.let { v -> app.kinora.core.AddonProtocol.splitVideoId(v) }?.let { (_, s, n) -> if (s != null && n != null) "S$s · E$n  ·  " else "" }.orEmpty()
                    Txt(ep + Clock.left(e.position, e.duration), T.tiny(K.muted), maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun Empty(text: String, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) { Txt(text, T.body(K.muted)) }

val LocalRepo = androidx.compose.runtime.staticCompositionLocalOf<app.kinora.data.KinoraRepository?> { null }

/** a short list of actions over the screen */
@Composable
fun OptionsMenu(title: String, options: List<Pair<String, () -> Unit>>, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(300.dp).clip(RoundedCornerShape(24.dp)).background(K.surfaceHi).padding(14.dp)) {
            Txt(title, T.heading(), Modifier.padding(10.dp), maxLines = 1)
            for ((label, act) in options) Txt(label, T.body(if (label == "Remove") K.danger else K.text), Modifier.fillMaxWidth().clickable { onClose(); act() }.padding(12.dp))
        }
    }
}

/** what holding a poster offers */
@Composable
private fun CardMenu(repo: app.kinora.data.KinoraRepository, m: MetaPreview, onOpen: () -> Unit, onClose: () -> Unit) {
    val saved = repo.user.value.inLibrary(repo.libraryKey(m))
    val seen = repo.user.value.ew.containsKey(m.id)
    val options = listOf<Pair<String, () -> Unit>>(
        "Details" to onOpen,
        (if (saved) "Remove from your list" else "Add to your list") to { repo.toggleLibrary(m) },
        (if (repo.later.value.any { it.key == m.key }) "Remove from Watch later" else "Watch later") to { repo.toggleLater(m) },
        (if (seen) "Mark as unwatched" else "Mark as watched") to { repo.markEpisode(m.id, !seen) },
    ).filterIndexed { i, _ -> i < 3 || m.type != "series" }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(300.dp).clip(RoundedCornerShape(24.dp)).background(K.surfaceHi).padding(14.dp)) {
            Txt(m.name, T.heading(), Modifier.padding(10.dp), maxLines = 1)
            for ((label, act) in options) Txt(label, T.body(), Modifier.fillMaxWidth().clickable { onClose(); act() }.padding(12.dp))
        }
    }
}

/** the artwork on the Home banner, so search can sit on the same backdrop */
var bannerArt by mutableStateOf<String?>(null)

/** artwork blurred into a soft backdrop */
@Composable
fun Ambient(url: String?, modifier: Modifier = Modifier, alpha: Float = 0.4f) {
    if (url != null) AsyncImage(
        model = coil3.request.ImageRequest.Builder(coil3.compose.LocalPlatformContext.current).data(url).size(96, 54).build(),
        contentDescription = null, contentScale = ContentScale.Crop, alpha = alpha,
        modifier = modifier.fillMaxSize().blur(64.dp),
    )
}
