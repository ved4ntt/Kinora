package app.kinora.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.kinora.data.PlatformBackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.mutableStateOf
import app.kinora.core.CatalogRef
import app.kinora.core.MetaPreview
import app.kinora.core.ProgressEntry
import app.kinora.core.str
import app.kinora.data.KinoraRepository

@Composable
fun HomeScreen(repo: KinoraRepository, wide: Boolean, onOpen: (MetaPreview) -> Unit, onResume: (ProgressEntry) -> Unit) {
    val addons by repo.addons.collectAsState()
    val user by repo.user.collectAsState()
    // every catalog the installed add-ons and private sources offer becomes a row, however many there are
    val rows = remember(addons) { repo.homeRows() }
    val cont = remember(user.prog) { user.continueWatching() }
    val saved = remember(user.lib) {
        user.lib.values.sortedByDescending { (it["at"] as? Number)?.toLong() ?: 0L }.mapNotNull { o ->
            val id = o["id"].str() ?: return@mapNotNull null
            MetaPreview(id, o["type"].str() ?: "movie", o["name"].str().orEmpty(), o["poster"].str(), o["background"].str(), imdbRating = o["imdbRating"].str())
        }.take(20)
    }
    val pad = if (wide) 32.dp else 16.dp
    val hidden by repo.hiddenRows.collectAsState()
    val scale by repo.posterScale.collectAsState()
    val posterW = (if (wide) 146.dp else 118.dp) * scale

    // catalogs that belong to a streaming service sit behind its tile instead of filling Home
    val services = remember(rows) { rows.filter { platformOf(it) != null }.groupBy { platformOf(it).orEmpty() } }
    var service by remember { mutableStateOf<String?>(null) }
    PlatformBackHandler(enabled = service != null) { service = null }
    val open = service
    if (open != null) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 28.dp, bottom = 150.dp)) {
            item {
                Column(Modifier.padding(start = pad, bottom = 20.dp)) {
                    SectionTitle("\u2039  $open", Modifier.padding(bottom = 12.dp).clickable { service = null })
                    ServiceTile(open, if (wide) 440.dp else 300.dp) {}
                }
            }
            items(services[open].orEmpty(), key = { it.addon.url + "|" + it.catalog.type + "|" + it.catalog.id }) { ref -> CatalogRow(repo, ref, pad, posterW, onOpen, portrait = true) }
        }
        return
    }

    // holding a Continue watching card: what you can do with it
    var held by remember { mutableStateOf<ProgressEntry?>(null) }
    held?.let { e ->
        val key = e.videoId ?: e.id
        OptionsMenu(e.name, listOf<Pair<String, () -> Unit>>(
            "Go to details" to { onOpen(MetaPreview(e.id, e.type, e.name, poster = e.poster)) },
            "Start from the beginning" to { user.prog[key]?.let { onResume(ProgressEntry(key, it + ("t" to 0.0))) }; Unit },
            "Mark as watched" to { repo.markEpisode(key, true); repo.removeFromContinue(e.id) },
            "Remove" to { repo.removeFromContinue(e.id) },
        )) { held = null }
    }
    var art by remember { mutableStateOf<String?>(null) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
    // the blurred artwork starts where the banner ends and moves with it, so it never shows inside the banner
    Crossfade(art, Modifier.graphicsLayer { translationY = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "spotlight" }?.let { (it.offset + it.size).toFloat() } ?: 0f }.drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0f to K.bg, 0.3f to Color.Transparent)) }, animationSpec = tween(900)) { url ->
        if (url != null) AsyncImage(
            model = ImageRequest.Builder(LocalPlatformContext.current).data(url).size(96, 54).build(),
            contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.42f,
            modifier = Modifier.fillMaxSize().blur(64.dp),
        )
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 150.dp)) {
        item(key = "spotlight") { Box(if (wide) Modifier.fillMaxWidth().fillParentMaxHeight(0.84f) else Modifier.fillMaxWidth().height(700.dp)) { Spotlight(repo, rows, wide, onOpen) { art = it; bannerArt = it } } }
        if (cont.isNotEmpty() && "continue" !in hidden) item(key = "continue") {
            Column(Modifier.padding(top = 10.dp, bottom = 26.dp)) {
                SectionTitle("Continue watching", Modifier.padding(start = pad))
                CardRow(cont, pad) { WideCard(it, if (wide) 308.dp else 250.dp, onLongClick = { held = it }) { onResume(it) } }
            }
        }
        if (services.isNotEmpty() && "services" !in hidden) item(key = "services") {
            // the one row that stands out: bigger tiles on a soft accent glow, most popular first
            Column(Modifier.padding(bottom = 30.dp).padding(vertical = 16.dp)) {
                SectionTitle("Streaming", Modifier.padding(start = pad))
                CardRow(services.keys.sortedBy { POPULAR.indexOf(it).let { i -> if (i < 0) 99 else i } }, pad) { name -> ServiceTile(name, if (wide) 272.dp else 196.dp) { service = name } }
            }
        }
        item(key = "later") {
            val later by repo.later.collectAsState()
            if (later.isNotEmpty() && "later" !in hidden) Column(Modifier.padding(bottom = 26.dp)) {
                SectionTitle("Watch later", Modifier.padding(start = pad))
                CardRow(later, pad) { PosterCard(it, posterW) { onOpen(it) } }
            }
        }
        if (saved.isNotEmpty() && "mylist" !in hidden) item(key = "mylist") {
            Column(Modifier.padding(bottom = 26.dp)) {
                SectionTitle("Your list", Modifier.padding(start = pad))
                CardRow(saved, pad) { PosterCard(it, posterW) { onOpen(it) } }
            }
        }
        items(mainRows(rows).filter { repo.rowKey(it) !in hidden }, key = { it.addon.url + "|" + it.catalog.type + "|" + it.catalog.id }) { ref -> CatalogRow(repo, ref, pad, posterW, onOpen) }
        if (rows.isEmpty()) item { Empty("Loading your sources ...", Modifier.height(240.dp)) }
    }
    }
}

@Composable
private fun CatalogRow(repo: KinoraRepository, ref: CatalogRef, pad: Dp, posterW: Dp, onOpen: (MetaPreview) -> Unit, portrait: Boolean = false) {
    // what the row showed last time appears at once, then it is refreshed
    val items by produceState<List<MetaPreview>?>(repo.cachedCatalog(ref), ref.addon.url, ref.catalog.id, ref.catalog.type) { value = repo.catalog(ref).ifEmpty { value } }
    val list = items
    if (list != null && list.isEmpty()) return // a row with nothing to show is not shown
    Column(Modifier.padding(bottom = 28.dp)) {
        SectionTitle(ref.title, Modifier.padding(start = pad))
        if (list == null) {
            Row(Modifier.padding(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(6) { Skeleton(Modifier.width(posterW * 1.7f).aspectRatio(16f / 9f)) }
            }
        } else {
            CardRow(list, pad) { PosterCard(it, posterW, portrait) { onOpen(it) } }
        }
    }
}

/** Android has no hover, so there the tiles on screen play by themselves */
var previewsAutoplay by mutableStateOf(false)
private val POPULAR = listOf("Netflix", "Prime Video", "JioHotstar", "Disney+", "Apple TV+", "HBO Max", "SonyLIV", "ZEE5", "Crunchyroll", "Hulu", "Discovery+", "MUBI", "Viki", "MagellanTV", "CuriosityStream")

/** service artwork lives in media/services in the repository, so it can change without an app update */
private const val SERVICE_MEDIA = "https://raw.githubusercontent.com/ved4ntt/Kinora/main/media/services/"

/** the service's artwork; on hover, or while held on a phone, its intro plays from a sheet of 80 frames (8 across, 10 down) */
@Composable
private fun ServiceTile(name: String, width: Dp, onClick: () -> Unit) {
    val slug = name.lowercase().filter { it.isLetterOrDigit() }
    var active by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var frame by remember { mutableStateOf(0) }
    var resting by remember { mutableStateOf(false) }
    val playing = active || previewsAutoplay
    LaunchedEffect(playing, ready) {
        frame = 0
        resting = false
        while (playing && ready) {
            delay(66)
            frame = (frame + 1) % 80
            if (frame == 0) { resting = true; delay(2_500); resting = false } // hold the logo between loops
        }
    }
    Box(
        Modifier.width(width).aspectRatio(16f / 9f).clip(RoundedCornerShape(K.RADIUS_CARD.dp)).background(K.surfaceHi).border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(K.RADIUS_CARD.dp))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val type = awaitPointerEvent().type
                        if (type == PointerEventType.Enter) active = true
                        if (type == PointerEventType.Exit) active = false
                    }
                }
            }
            .pointerInput(name) { detectTapGestures(onTap = { onClick() }, onLongPress = { active = true }, onPress = { tryAwaitRelease(); active = false }) },
        contentAlignment = Alignment.Center,
    ) {
        Txt(name, T.title(), maxLines = 1) // covered by the artwork when there is some
        AsyncImage(model = "$SERVICE_MEDIA$slug.png", contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (playing) AsyncImage(
            model = ImageRequest.Builder(LocalPlatformContext.current).data("$SERVICE_MEDIA$slug.jpg").size(coil3.size.Size.ORIGINAL).build(),
            contentDescription = null, contentScale = ContentScale.FillBounds, onSuccess = { ready = true },
            modifier = Modifier.fillMaxSize().graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = 8f
                scaleY = 10f
                translationX = -(frame % 8) * size.width
                translationY = -(frame / 8) * size.height
                alpha = if (ready && !resting) 1f else 0f
            },
        )
    }
}

/** which streaming service a catalog belongs to, read from its id and name */
private val SERVICES = listOf(
    "Netflix" to "netflix|\\bnfx\\b|\\bnfk\\b", "Prime Video" to "prime|amazon|\\bamp\\b", "Disney+" to "disney|\\bdnp\\b",
    "JioHotstar" to "hotstar|\\bjhs\\b", "Apple TV+" to "apple|\\batp\\b", "HBO Max" to "hbo|\\bhbm\\b", "Hulu" to "hulu|\\bhlu\\b",
    "Crunchyroll" to "crunchyroll|\\bcru\\b", "SonyLIV" to "sony ?liv", "ZEE5" to "\\bzee5?\\b", "MUBI" to "mubi|\\bmbi\\b",
    "Discovery+" to "discovery|\\bdpe\\b", "Viki" to "\\bviki?\\b", "MagellanTV" to "magellan|\\bmgl\\b", "CuriosityStream" to "curiosity|\\bcts\\b",
).map { it.first to Regex(it.second) }

/** the rows Home lists itself: at most a dozen per add-on, so one big catalog pack cannot swamp the page */
fun mainRows(rows: List<CatalogRef>) = rows.filter { platformOf(it) == null }.groupBy { it.addon.url }.values.flatMap { it.take(12) }

fun platformOf(ref: CatalogRef): String? {
    val text = (ref.catalog.id + " " + ref.catalog.name).lowercase().replace('_', ' ').replace('.', ' ').replace('-', ' ')
    return SERVICES.firstOrNull { it.second.containsMatchIn(text) }?.first
}

@Composable
fun Skeleton(modifier: Modifier) {
    val a by rememberInfiniteTransition().animateFloat(0.28f, 0.5f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse))
    Box(modifier.clip(RoundedCornerShape(K.RADIUS_CARD.dp)).background(K.surfaceHi).alpha(a))
}

/**
 * Kinora's Spotlight: a full-bleed backdrop, a glass info card, and a rail of the next titles you can jump to. The active one fills a thin
 * line as its slide runs out. (Wide: the rail stands at the right edge. Phone: a strip under the card.)
 */
@Composable
private fun Spotlight(repo: KinoraRepository, rows: List<CatalogRef>, wide: Boolean, onOpen: (MetaPreview) -> Unit, onArt: (String?) -> Unit) {
    val items by produceState<List<MetaPreview>>(emptyList(), rows.firstOrNull()?.addon?.url, rows.size) {
        val picked = ArrayList<MetaPreview>()
        for (r in rows.take(3)) {
            picked += (repo.cachedCatalog(r) ?: repo.catalog(r)).filter { !it.background.isNullOrBlank() && (it.imdbRating?.toDoubleOrNull() ?: 0.0) >= 6.5 }
            if (picked.size >= 8) break
        }
        value = picked.distinctBy { it.key }.take(6)
    }
    var index by remember { mutableIntStateOf(0) }
    // moves on by itself every 8 seconds; picking a title on the rail restarts the wait
    LaunchedEffect(index, items.size) { if (items.size > 1) { delay(8_000); index = (index + 1) % items.size } }
    var dx by remember { mutableStateOf(0f) }
    val swipe = rememberDraggableState { dx += it }
    Box(Modifier.fillMaxSize().draggable(swipe, Orientation.Horizontal, onDragStopped = {
        if (items.size > 1 && (dx > 60f || dx < -60f)) index = (index + if (dx < 0) 1 else items.size - 1) % items.size
        dx = 0f
    })) {
        val m = items.getOrNull(index)
        if (m == null) { Skeleton(Modifier.fillMaxSize()); return@Box }
        LaunchedEffect(m) { onArt(m.background ?: m.poster) }
        Crossfade(m, animationSpec = tween(750)) { cur ->
            Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { onOpen(cur) }) {
                AsyncImage(model = cur.background ?: cur.poster, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to K.bg)))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x80000000), 0.22f to Color.Transparent)))
                if (wide) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xCC000000), 0.6f to Color.Transparent)))
            }
        }

        // the info card
        Column(
            Modifier.align(if (wide) Alignment.BottomStart else Alignment.BottomCenter)
                .padding(start = if (wide) 32.dp else 14.dp, end = if (wide) 0.dp else 14.dp, bottom = if (wide) 48.dp else 36.dp)
                .then(if (wide) Modifier.width(520.dp) else Modifier.fillMaxWidth())
                .padding(8.dp),
        ) {
            Crossfade(m, animationSpec = tween(450)) { cur ->
                Column {
                    if (!cur.logo.isNullOrBlank()) Img(cur.logo, Modifier.height(if (wide) 78.dp else 66.dp).width(260.dp), ContentScale.Fit, plain = true)
                    else Txt(cur.name, T.display(), maxLines = 2)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tag(if (cur.type == "series") "Series" else "Film")
                        cur.genres.firstOrNull()?.let { Tag(it) }
                        (cur.year ?: cur.releaseInfo)?.let { Txt(it, T.small(K.text)) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        ImdbChip(cur.imdbRating)
                        cur.runtime?.let { Txt(it, T.small(K.muted), maxLines = 1) }
                    }
                    if (!cur.description.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Txt(cur.description.orEmpty(), T.body(Color(0xD9F1EFEA)), maxLines = if (wide) 3 else 2)
                    }
                }
            }
        }

        // the rail
        if (items.size > 1) {
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = if (wide) 28.dp else 14.dp), Arrangement.spacedBy(6.dp)) {
                repeat(items.size) { i -> Box(Modifier.width(if (i == index) 18.dp else 6.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(if (i == index) 0.9f else 0.35f)).clickable { index = i }) }
            }
        }
    }
}

@Composable
private fun RailThumb(m: MetaPreview, active: Boolean, onClick: () -> Unit) {
    val w by animateDpAsState(if (active) 60.dp else 44.dp, tween(260))
    Pressable(onClick = onClick, lift = 1.05f) {
        Column {
            Box(Modifier.width(w).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).then(if (active) Modifier.border(1.5.dp, Color.White.copy(0.9f), RoundedCornerShape(12.dp)) else Modifier.alpha(0.7f))) {
                Img(m.poster ?: m.background, Modifier.fillMaxSize())
            }
            Box(Modifier.padding(top = 5.dp).width(w).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x40FFFFFF))) {
                if (active) Box(Modifier.fillMaxHeight().fillMaxWidth().background(K.accent))
            }
        }
    }
}

@Composable
fun Tag(text: String) {
    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x26FFFFFF)).padding(horizontal = 9.dp, vertical = 3.dp)) { Txt(text, T.tiny(K.text), maxLines = 1) }
}
