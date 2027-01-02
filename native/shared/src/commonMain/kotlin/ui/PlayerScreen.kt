package app.kinora.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import app.kinora.core.Clock
import app.kinora.core.Hdr
import app.kinora.core.Ranked
import app.kinora.core.SourceKind
import app.kinora.core.Stream
import app.kinora.core.StreamRanking
import app.kinora.data.KinoraRepository
import app.kinora.data.PlatformServices
import app.kinora.data.Prefs
import app.kinora.player.PlayStatus
import app.kinora.player.PlayerController
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Full-screen player. Finds sources (they stream in from every add-on), picks the best playable one (or lets you choose), and starts it;
 * the PlayerController then handles retries, header changes, engine switching and failover. Controls fade when idle.
 */
@Composable
fun PlayerScreen(repo: KinoraRepository, svc: PlatformServices, prefs: Prefs, req: PlayRequest, onBack: () -> Unit, onNext: (PlayRequest) -> Unit) {
    val scope = rememberCoroutineScope()
    var streams by remember { mutableStateOf<List<Stream>>(emptyList()) }
    var searching by remember { mutableStateOf(true) }
    var controller by remember { mutableStateOf<PlayerController?>(null) }
    var showSources by remember { mutableStateOf(false) }
    var showTracks by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var everStarted by remember { mutableStateOf(false) } // the cinematic loader is for the first start only
    var showSpeed by remember { mutableStateOf(false) }
    var showEpisodes by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf<List<Ranked>>(emptyList()) }
    var pickH by remember { mutableStateOf<Int?>(null) }
    var pickL by remember { mutableStateOf<String?>(null) }
    val art = artUrl(req.preview.logo, req.preview.id)
    val rankPrefs = prefs.rankPrefs(Clock.parseRuntime(req.preview.runtime))
    // a State, not a snapshot: the effect below runs for a long time and must see the sources found AFTER it started
    val ranked by remember { derivedStateOf { repo.rank(streams, rankPrefs, repo.netMbps.value) } }

    fun begin(first: Ranked) {
        val at = controller?.engine?.value?.state?.value?.positionMs?.takeIf { it > 0 } ?: req.startMs // switching source keeps your place
        controller?.release()
        val order = listOf(first) + ranked.filter { it.playable && it !== first }.sortedByDescending { it.info.height == first.info.height }
        val seriesVid = if (req.videoId != req.preview.id) req.videoId else null
        queue = order
        controller = PlayerController(svc, scope, order, at, emptyList()) { pos, dur -> repo.saveProgress(req.preview, seriesVid, pos, dur) }.also { it.start() }
        showSources = false
    }

    LaunchedEffect(req) {
        if (req.direct != null) {
            // Live TV: one known link, nothing to search for
            streams = listOf(req.direct); searching = false
            val first = snapshotFlow { ranked.firstOrNull { it.playable } }.first { it != null }
            if (controller == null && first != null) begin(first)
            return@LaunchedEffect
        }
        launch { repo.streams(req.preview.type, req.videoId).collect { streams = it }; searching = false }
        // the user chose one exact source in Details: start that one as soon as it is in the list
        if (req.pickKey != null) {
            val pick = snapshotFlow { ranked.firstOrNull { it.playable && streamKey(it.info.stream) == req.pickKey } }.first { it != null }
            if (controller == null && pick != null) begin(pick)
            return@LaunchedEffect
        }
        snapshotFlow { ranked.any { it.playable } }.first { it }
        delay(2_500) // let the other add-ons answer, then take the best of everything found so far
        if (controller == null) StreamRanking.autoPick(ranked, rankPrefs)?.let { top ->
            // among the best few of the same quality, the add-on that played well last time goes first
            val good = svc.store.get("goodAddon")
            begin(ranked.take(5).firstOrNull { it.playable && it.info.height == top.info.height && it.info.stream.addonName == good } ?: top)
        }
    }
    DisposableEffect(Unit) { onDispose { controller?.release() } }
    DisposableEffect(Unit) { svc.setPlayerLandscape(true); onDispose { svc.setPlayerLandscape(false) } }

    var activity by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(true) }
    val c = controller
    val ui = c?.ui?.collectAsState()?.value
    val engine = c?.engine?.collectAsState()?.value
    val st = ui?.state
    LaunchedEffect(ui?.started) { if (ui?.started == true) everStarted = true }
    // real blur needs Android's Media3 on a TextureView; HDR keeps the normal surface so it stays HDR
    val glass = remember { dev.chrisbanes.haze.HazeState() }
    val playingHdr = queue.getOrNull(ui?.sourceIndex ?: 0)?.info?.hdr
    val canBlur = svc.platform == app.kinora.core.Platform.ANDROID && (playingHdr == null || playingHdr == Hdr.NONE) // set before any engine exists, so the surface never swaps mid-start
    androidx.compose.runtime.SideEffect { VideoGlass.haze = if (canBlur) glass else null; VideoGlass.external = engine?.blursGlass == true }
    DisposableEffect(Unit) { onDispose { VideoGlass.haze = null; VideoGlass.external = false } }
    LaunchedEffect(engine) { snapshotFlow { VideoGlass.rects.values.toList() }.collect { engine?.setGlass(it) } }
    var zoom by remember { mutableStateOf(false) }
    LaunchedEffect(engine) { engine?.setZoom(zoom) }
    val segments by produceState(emptyList<Triple<String, Long, Long>>(), req.videoId) { value = repo.segments(req.videoId) }
    var showQuality by remember { mutableStateOf(false) }
    var audioPanel by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(1f) }
    val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    val sheetOpen = false // sources are always chosen automatically
    val panelOpen = sheetOpen || showTracks || showQuality || showInfo || showSources || showSpeed || showEpisodes || showChapters
    fun closePanels() { showSources = false; showTracks = false; showQuality = false; showInfo = false; showSpeed = false; showEpisodes = false; showChapters = false }
    var volume by remember { mutableStateOf(100f) }
    var bright by remember { mutableStateOf(0.6f) }
    // Settings > Subtitles; changes made while watching are remembered too
    var subScale by remember { mutableStateOf(svc.store.get("subScale")?.toFloatOrNull() ?: 1f) }
    var subDelay by remember { mutableStateOf(0f) }
    var subColor by remember { mutableStateOf(svc.store.get("subColor")?.toIntOrNull() ?: if (svc.store.get("subYellow") == "on") 1 else 0) }
    var subBold by remember { mutableStateOf(svc.store.get("subBold") == "on") }
    // switch to the preferred audio language once per source, then leave the viewer's own choice alone
    var audioPicked by remember(engine, ui?.sourceIndex) { mutableStateOf(false) }
    LaunchedEffect(engine, ui?.sourceIndex, st?.audioTracks?.size) {
        val code = svc.store.get("pref.audio")
        if (audioPicked || code.isNullOrEmpty()) return@LaunchedEffect
        val track = st?.audioTracks?.firstOrNull { it.language?.lowercase()?.startsWith(code) == true } ?: return@LaunchedEffect
        if (!track.selected) engine?.selectAudio(track.id)
        audioPicked = true
    }
    var subBox by remember { mutableStateOf(svc.store.get("subBox") == "on") }
    var subPos by remember { mutableStateOf(svc.store.get("subPos")?.toFloatOrNull() ?: 100f) }
    LaunchedEffect(engine, ui?.started, subScale, subColor, subBold, subBox, subPos) {
        svc.store.put("subScale", subScale.toString()); svc.store.put("subPos", subPos.toString())
        svc.store.put("subColor", subColor.toString()); svc.store.put("subBold", if (subBold) "on" else "off"); svc.store.put("subBox", if (subBox) "on" else "off")
        engine?.tune("sub-scale", subScale); engine?.tune("sub-pos", subPos)
        engine?.tune("sub-color", subColor.toFloat()); engine?.tune("sub-bold", if (subBold) 1f else 0f); engine?.tune("sub-box", if (subBox) 1f else 0f)
    }
    // the series' episodes: for the panel, and so that "next" keeps working past the first hand-over
    var videos by remember { mutableStateOf<List<app.kinora.core.Video>>(emptyList()) }
    LaunchedEffect(Unit) {
        if (req.videoId != req.preview.id) videos = repo.meta(req.preview.type, req.preview.id)?.videos.orEmpty()
            .filter { it.season != null && it.episode != null }.sortedWith(compareBy({ it.season }, { it.episode }))
    }
    fun requestFor(v: app.kinora.core.Video) = PlayRequest(req.preview, v.id, "${req.preview.name}  S${v.season} E${v.episode}", 0)
    val here = videos.indexOfFirst { it.id == req.videoId }
    val nextReq: PlayRequest? = req.next ?: videos.getOrNull(if (here >= 0) here + 1 else -1)?.let { requestFor(it) }
    val chapters = remember(engine, st?.durationMs) { engine?.chapters().orEmpty() }
    var audioDelay by remember { mutableStateOf(0f) }
    var hud by remember { mutableStateOf("") }
    LaunchedEffect(hud) { if (hud.isNotEmpty()) { delay(1_200); hud = "" } }
    DisposableEffect(Unit) { onDispose { svc.setBrightness(-1f) } }
    fun setVol(v: Float) { volume = v.coerceIn(0f, 100f); controller?.engine?.value?.tune("volume", volume); hud = "Volume ${volume.toInt()}%" }
    // Settings > Player
    val holdLabel = svc.store.get("holdSpeed") ?: "2"
    val tapSeek = (svc.store.get("tapSeek")?.toLongOrNull() ?: 10L) * 1_000
    val gestures = svc.store.get("gestures") != "off"
    val pauseScreen = svc.store.get("pauseScreen") != "off"
    val autoNext = svc.store.get("autoNext") != "off"
    var holding by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(svc.store.get("gestureHint") == null) }
    // SmartStream: three long stalls (or one very long one) step down to a lighter source; the position is kept
    var stalls by remember(controller) { mutableStateOf(0) }
    val stalled = everStarted && ui?.started == true && st?.status == PlayStatus.BUFFERING
    LaunchedEffect(stalled) {
        if (!stalled) return@LaunchedEffect
        delay(3_000) // short waits, like after seeking, do not count
        stalls++
        if (stalls < 3) delay(12_000)
        val now = queue.getOrNull(ui?.sourceIndex ?: 0)?.info ?: return@LaunchedEffect
        ranked.firstOrNull { it.playable && it.info.height in 1 until now.height }?.let {
            hud = "Slow connection, switching to ${qName(it.info.height)}"
            begin(it)
        }
    }
    // remember which add-on actually played well
    LaunchedEffect(ui?.started, ui?.sourceIndex) {
        if (ui?.started != true) return@LaunchedEffect
        delay(60_000)
        queue.getOrNull(ui?.sourceIndex ?: 0)?.let { svc.store.put("goodAddon", it.info.stream.addonName) }
    }
    fun stepSpeed(by: Int) {
        speed = speeds[(speeds.indexOf(speed) + by).mod(speeds.size)]
        engine?.setSpeed(speed)
    }
    // a new source or player engine starts at 1x: put the chosen speed back
    LaunchedEffect(engine) { engine?.setSpeed(speed) }
    LaunchedEffect(st?.status) {
        // the next episode follows by itself when this one ends
        val n = nextReq
        if (autoNext && st?.status == PlayStatus.ENDED && n != null) { delay(1_200); onNext(n) }
    }
    val focus = remember { FocusRequester() }
    var mouse by remember { mutableStateOf(false) }
    // the pointer handlers below live as long as the screen: they must always see the CURRENT controller, not the one from the first frame
    val ctl by rememberUpdatedState(controller)
    LaunchedEffect(activity, st?.playing, showSources, showTracks, showQuality, showInfo, showSpeed, showEpisodes, showChapters) {
        visible = true
        if (!showSources && !showTracks && !showQuality && !showInfo && !showSpeed && !showEpisodes && !showChapters) { delay(if (st?.playing == true) 3_200L else 6_000L); visible = false }
    }

    // The picture is drawn first. Everything on top of it (controls, menus) lives in VideoOverlay: on Android that is the same screen; on Windows the
    // video is a native window that always covers what Compose draws and takes the mouse, so the overlay is a transparent window above it.
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        engine?.Surface(Modifier.fillMaxSize())
        VideoOverlay {
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(
        Modifier.fillMaxSize().focusRequester(focus).focusTarget()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                activity++
                if (locked) { if (e.key == Key.Escape) locked = false; return@onPreviewKeyEvent true }
                when (e.key) {
                    Key.I -> { val open = !showInfo; closePanels(); showInfo = open; true }
                    Key.Spacebar, Key.K -> { ctl?.togglePlay(); true }
                    Key.DirectionLeft, Key.J -> { ctl?.seekBy(-10_000); true }
                    Key.DirectionRight, Key.L -> { ctl?.seekBy(10_000); true }
                    Key.DirectionUp -> { setVol(volume + 5f); true }
                    Key.DirectionDown -> { setVol(volume - 5f); true }
                    Key.M -> { setVol(if (volume > 0f) 0f else 100f); true }
                    Key.F -> { WindowControl.toggle(); true }
                    Key.Escape -> { if (panelOpen) closePanels() else onBack(); true }
                    Key.N -> { nextReq?.let(onNext); true }
                    Key.C -> { val open = !showTracks; closePanels(); audioPanel = false; showTracks = open; true }
                    Key.RightBracket -> { stepSpeed(1); true }
                    Key.LeftBracket -> { stepSpeed(-1); true }
                    Key.Zero -> { ctl?.seekTo(0); true }
                    else -> false
                }
            }
            // moving the pointer wakes the controls (mouse); a touch is handled by the tap below
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        mouse = e.changes.firstOrNull()?.type == PointerType.Mouse
                        if (e.type == PointerEventType.Move) activity++
                    }
                }
            }
            // swipe: sideways seeks, up and down changes brightness (left half) or volume (right half); edges are ignored
            .pointerInput(Unit) {
                var from = androidx.compose.ui.geometry.Offset.Zero
                var moved = androidx.compose.ui.geometry.Offset.Zero
                var active = false
                detectDragGestures(
                    onDragStart = { from = it; moved = androidx.compose.ui.geometry.Offset.Zero; active = gestures && !locked && !mouse && it.x > 60f && it.x < size.width - 60f && it.y > 60f && it.y < size.height - 60f },
                    onDragEnd = { if (active && kotlin.math.abs(moved.x) > kotlin.math.abs(moved.y)) ctl?.seekBy((moved.x / size.width * 180_000).toLong()) },
                ) { change, step ->
                    if (active) {
                        change.consume()
                        moved += step
                        if (kotlin.math.abs(moved.x) > kotlin.math.abs(moved.y)) hud = (if (moved.x > 0) "+" else "-") + "${kotlin.math.abs(moved.x / size.width * 180).toInt()} s"
                        else if (from.x > size.width / 2) setVol(volume - step.y / size.height * 130f)
                        else { bright = (bright - step.y / size.height).coerceIn(0.02f, 1f); svc.setBrightness(bright); hud = "Brightness ${(bright * 100).toInt()}%" }
                    }
                }
            }
            .pointerInput(Unit) {
                var lastTap: kotlin.time.TimeMark? = null
                detectTapGestures(
                    // react at once: waiting to rule out a double tap made every tap feel late
                    onTap = { p ->
                        val again = lastTap?.let { it.elapsedNow().inWholeMilliseconds < 280 } == true
                        lastTap = kotlin.time.TimeSource.Monotonic.markNow()
                        if (again && !locked && (p.x < size.width * 0.35f || p.x > size.width * 0.65f)) { ctl?.seekBy(if (p.x < size.width / 2) -tapSeek else tapSeek); visible = false }
                        else if (locked || !visible) { visible = true; activity++ } else if (mouse) ctl?.togglePlay() else visible = false },
                    // hold for 2x, let go to return
                    onLongPress = { if (!locked) { holding = true; ctl?.engine?.value?.setSpeed(holdLabel.toFloatOrNull() ?: 2f) } },
                    onPress = { tryAwaitRelease(); holding = false; ctl?.engine?.value?.setSpeed(speed) },
                )
            },
    ) {

        // while nothing is on screen yet: the title breathes, and the user is told what is happening
        // Phase 2 intro: the artwork and title grow and fade into the picture
        AnimatedVisibility(!everStarted, enter = fadeIn(), exit = fadeOut(tween(700)) + androidx.compose.animation.scaleOut(tween(700), targetScale = 1.12f)) {
        Box(Modifier.fillMaxSize()) {
        val drift by rememberInfiniteTransition().animateFloat(1f, 1.12f, infiniteRepeatable(tween(12_000), RepeatMode.Reverse))
        coil3.compose.AsyncImage(
            model = req.preview.background ?: req.preview.id.takeIf { it.startsWith("tt") }?.let { "https://images.metahub.space/background/medium/" + it.substringBefore(':') + "/img" } ?: req.preview.poster, contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop, alpha = 0.55f, modifier = Modifier.fillMaxSize().background(Color.Black).scale(drift),
        )
        Loading(
            req.title,
            ui?.notice ?: if (ui != null) { if (ui.state.status == PlayStatus.BUFFERING) "Buffering" else "Starting stream" } else when {
                !searching && ranked.none { it.playable } -> "No playable source was found"
                streams.isEmpty() -> "Finding sources ..."
                else -> "Found ${streams.size} sources, picking the best one ..."
            },
            ui?.failed == true || (!searching && ranked.none { it.playable }),
            art,
        )
        } }

        if (holding) Txt("${holdLabel}x", T.body(Color.White), Modifier.align(Alignment.TopCenter).padding(top = 28.dp))
        if (hint && everStarted && gestures && svc.platform == app.kinora.core.Platform.ANDROID) Column(Modifier.align(Alignment.Center).widthIn(max = 360.dp).frost(RoundedCornerShape(18.dp), Color(0xB3000000)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt("Swipe sideways to seek, and up or down for brightness (left) and volume (right). Double-tap to jump, hold to speed up.", T.small(Color.White))
            GlassTextButton("Got it") { hint = false; svc.store.put("gestureHint", "seen") }
        }
        if (hud.isNotEmpty()) Txt(hud, T.body(Color.White), Modifier.align(Alignment.TopCenter).padding(top = 72.dp))

        // what is playing, said once and quietly
        var badge by remember { mutableStateOf(false) }
        LaunchedEffect(everStarted) { if (everStarted) { badge = true; delay(4_500); badge = false } }
        AnimatedVisibility(badge, Modifier.align(Alignment.TopEnd).padding(28.dp), enter = fadeIn(tween(500)), exit = fadeOut(tween(800))) {
            val playing = queue.getOrNull(ui?.sourceIndex ?: 0)?.info
            Txt(
                listOfNotNull(
                    playing?.height?.takeIf { it > 0 }?.let { qName(it) }, playing?.hdr?.takeIf { it != Hdr.NONE }?.let { it.name.replace('_', ' ') },
                    st?.audioTracks?.firstOrNull { it.selected }?.label,
                ).joinToString("    "),
                T.small(Color.White),
            )
        }

        AnimatedVisibility(pauseScreen && everStarted && !visible && !panelOpen && !locked && st?.playing == false && st?.status == PlayStatus.READY, enter = fadeIn(tween(400)), exit = fadeOut(tween(200))) {
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xD9000000), Color.Transparent)))) {
                Column(Modifier.align(Alignment.CenterStart).padding(40.dp).widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt("You’re watching", T.small())
                    TitleArt(req.title, art)
                    Txt(
                        listOfNotNull(
                            req.videoId.split(":").let { if (it.size == 3) "Season ${it[1]}, Episode ${it[2]}" else null },
                            req.preview.year ?: req.preview.releaseInfo, req.preview.imdbRating?.let { "★ $it" }, req.preview.genres.take(2).joinToString(", ").ifEmpty { null },
                        ).joinToString("    "),
                        T.small(Color.White),
                    )
                    req.preview.description?.let { Txt(it, T.body(K.muted), maxLines = 4) }
                    Txt(Clock.clock((st?.positionMs ?: 0L) / 1000) + " of " + Clock.clock((st?.durationMs ?: 0L) / 1000), T.small())
                }
            }
        }

        val switching = everStarted && ui?.started != true && ui?.failed != true
        // loading sits where play/pause is
        if (!panelOpen && (switching || (everStarted && st?.status == PlayStatus.BUFFERING))) Box(Modifier.align(Alignment.Center)) { Spinner() }

        if (locked && visible) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)) {
            GlassTextButton("Unlock controls") { locked = false; activity++ }
        }

        if (!everStarted && mouse && visible) Pressable(Modifier.padding(28.dp), onClick = onBack) { Icon(Ic.CLOSE, Color.White, 22.dp) }
        AnimatedVisibility(visible && everStarted && !sheetOpen && !locked, enter = fadeIn(tween(110)), exit = fadeOut(tween(110))) {
            NuvioControls(
                logo = art, title = req.preview.name, playing = st?.playing == true, position = st?.positionMs ?: 0, duration = st?.durationMs ?: 0, buffered = st?.bufferedMs ?: 0,
                info = listOfNotNull(st?.videoInfo, ui?.engine?.name?.lowercase()).joinToString("  ·  "),
                onBack = onBack, onToggle = { c?.togglePlay() }, onSeekBy = { c?.seekBy(it) }, onSeek = { c?.seekTo(it) },
                onSources = { val o = !showSources; closePanels(); showSources = o },
                onTracks = { val o = !(showTracks && !audioPanel); closePanels(); showTracks = o; audioPanel = false },
                onAudio = { val o = !(showTracks && audioPanel); closePanels(); showTracks = o; audioPanel = true },
                onQuality = { val o = !showQuality; closePanels(); showQuality = o },
                episode = req.videoId.split(":").let { if (it.size == 3) "S${it[1]} E${it[2]}" + videos.getOrNull(here)?.title?.let { t -> " • $t" }.orEmpty() else "" },
                hasNext = nextReq != null, onNext = { nextReq?.let(onNext) },
                speed = speed, onSpeed = { val o = !showSpeed; closePanels(); showSpeed = o },
                onInfo = { closePanels(); showInfo = true }, onLock = { locked = true; visible = false },
                onZoom = { zoom = !zoom; engine?.setZoom(zoom) },
                loading = everStarted && (ui?.started != true || st?.status == PlayStatus.BUFFERING),
                onPip = if (svc.platform == app.kinora.core.Platform.ANDROID) ({ visible = false; svc.enterPip() }) else null,
                volume = volume, onVolume = { setVol(it) },
                onEpisodes = if (videos.isNotEmpty()) ({ val o = !showEpisodes; closePanels(); showEpisodes = o }) else null,
                chapters = chapters.map { it.first },
                chapter = chapters.lastOrNull { it.first <= (st?.positionMs ?: 0L) }?.second,
                onChapters = if (chapters.size > 1) ({ val o = !showChapters; closePanels(); showChapters = o }) else null,
            )
        }

        val seg = segments.firstOrNull { st != null && st.positionMs >= it.second && st.positionMs < it.third - 1_000 }
        if (seg != null && ui?.started == true && !panelOpen && !locked) Box(Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 200.dp)) {
            val nextUp = seg.first == "outro" && nextReq != null
            PrimaryButton(if (nextUp) "Next episode" else if (seg.first == "outro") "Skip credits" else "Skip " + seg.first, Modifier.width(210.dp), icon = Ic.NEXT) {
                if (nextUp) nextReq?.let(onNext) else ctl?.seekTo(seg.third)
            }
        }

        // a tap outside closes whatever is open; only the full source list dims the picture
        if (panelOpen) Box(Modifier.fillMaxSize().background(if (sheetOpen) Color(0x99000000) else Color.Transparent).pointerInput(Unit) { detectTapGestures { closePanels() } })
        val cur = queue.getOrNull(ui?.sourceIndex ?: 0)
        val h = pickH ?: cur?.info?.height
        val lang = pickL ?: cur?.info?.languages?.let { have -> rankPrefs.languages.firstOrNull { it in have } ?: have.firstOrNull() }
        val playable = ranked.filter { it.playable }
        fun inCategory(r: Ranked, q: Int?, l: String?) = (q == null || q == 0 || r.info.height == q) && (l == null || l in r.info.languages)
        fun switchTo(q: Int?, l: String?) { pickH = q; pickL = l; closePanels(); playable.firstOrNull { inCategory(it, q, l) }?.let { begin(it) } }
        val at = Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 150.dp)
        if (showQuality) PopMenu("QUALITY", at) {
            for (q in playable.map { it.info.height }.filter { it > 0 }.distinct().sortedDescending())
                MenuRow(qName(q), q == h) { switchTo(q, lang?.takeIf { l -> playable.any { inCategory(it, q, l) } }) }
        }
        if (showTracks && audioPanel && st != null) PopMenu("AUDIO", at) {
            for (t in st.audioTracks) MenuRow(t.label, t.selected) { engine?.selectAudio(t.id); closePanels() }
            if (engine?.canDelay == true) {
                MenuRow("Audio later  +0.1 s", false) { audioDelay += 0.1f; engine?.tune("audio-delay", audioDelay); hud = "Audio delay ${(audioDelay * 1000).toInt()} ms" }
                MenuRow("Audio earlier  -0.1 s", false) { audioDelay -= 0.1f; engine?.tune("audio-delay", audioDelay); hud = "Audio delay ${(audioDelay * 1000).toInt()} ms" }
            }
            for (l in playable.flatMap { it.info.languages }.distinct().sorted())
                MenuRow(l.uppercase() + " sources", l == lang) { switchTo(h?.takeIf { q -> playable.any { inCategory(it, q, l) } }, l) }
        }
        if (showTracks && !audioPanel && st != null) SubtitlePanel(
            st.subtitleTracks, { engine?.selectSubtitle(it) }, subDelay, { subDelay = it; engine?.tune("sub-delay", it) }, engine?.canDelay == true,
            subScale, { subScale = it.coerceIn(0.6f, 2f) }, subColor, { subColor = it }, subBold, { subBold = !subBold }, subBox, { subBox = !subBox },
            subPos, { subPos = it.coerceIn(60f, 100f) }, ::closePanels,
        )
        if (showSpeed) PopMenu("SPEED", at) {
            for (v in speeds) MenuRow("${v}x", v == speed) { speed = v; engine?.setSpeed(v); closePanels() }
        }
        if (showSources && controller != null) PopMenu(listOfNotNull(h?.takeIf { it > 0 }?.let { qName(it) }, lang?.uppercase()).joinToString(", ").ifEmpty { "SOURCES" }, at) {
            for (r in playable.filter { inCategory(it, h, lang) }.take(30))
                MenuRow(listOfNotNull(sourceName(r.info.stream), r.info.height.takeIf { it > 0 }?.let { qName(it) }, r.info.sizeBytes?.let { gb(it) }).joinToString("   "), cur != null && streamKey(r.info.stream) == streamKey(cur.info.stream)) { closePanels(); begin(r) }
        }
        if (showEpisodes) PopMenu("EPISODES", at) {
            val season = videos.getOrNull(here)?.season
            for (v in videos.filter { it.season == season }) MenuRow("${v.episode}. ${v.title}", v.id == req.videoId) { closePanels(); if (v.id != req.videoId) onNext(requestFor(v)) }
        }
        if (showChapters) PopMenu("CHAPTERS", at) {
            val current = chapters.lastOrNull { it.first <= (st?.positionMs ?: 0L) }
            for (chapter in chapters) MenuRow(Clock.clock(chapter.first / 1000) + "  " + chapter.second, chapter == current) { closePanels(); controller?.seekTo(chapter.first) }
        }
        val details = if (showInfo) remember(engine, st?.positionMs) { engine?.details().orEmpty() } else emptyList()
        if (details.isNotEmpty()) cur?.info?.let { s ->
            InfoPanel(
                Modifier.align(Alignment.BottomStart).padding(start = 32.dp, bottom = 76.dp),
                s.stream.addonName, listOfNotNull(s.stream.title ?: s.stream.name, s.sizeBytes?.let { gb(it) }).joinToString("  ·  "),
                ui?.engine?.name, details,
            )
        }
        // the plain list is the fallback for a player that cannot report its tracks
        if (showInfo && details.isEmpty()) PopMenu("INFO", Modifier.align(Alignment.BottomStart).padding(start = 32.dp, bottom = 76.dp)) {
            val s = cur?.info
            for (line in listOfNotNull(
                req.title,
                listOfNotNull(req.preview.year ?: req.preview.releaseInfo, req.preview.runtime, req.preview.imdbRating?.let { "★ $it" }).joinToString("    ").ifEmpty { null },
                req.preview.genres.joinToString(", ").ifEmpty { null }, req.preview.description,
                st?.videoInfo?.let { "Video: $it" }, s?.hdr?.takeIf { it != Hdr.NONE }?.let { "HDR: " + it.name.replace('_', ' ') },
                s?.audio?.joinToString(", ") { it.name }?.ifEmpty { null }?.let { "Audio: $it" }, st?.audioTracks?.firstOrNull { it.selected }?.let { "Track: " + it.label },
                st?.subtitleTracks?.firstOrNull { it.selected }?.let { "Subtitles: " + it.label },
                s?.sizeBytes?.let { "Size: " + gb(it) }, s?.source?.ifEmpty { null }, s?.stream?.addonName?.let { "From: $it" }, engine?.stats(),
            )) Txt(line, T.mono(Color.White), Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
        }
        /* old side panels, kept until the new menus are confirmed
        if (showQuality) Column(Modifier.align(Alignment.CenterEnd).sidePanel(280.dp).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Txt("Quality", T.title(), Modifier.padding(bottom = 8.dp))
            // the best source of each quality
            for (r in ranked.filter { it.playable && it.info.height > 0 }.distinctBy { it.info.height }.sortedByDescending { it.info.height }) {
                TrackRow((if (r.info.height >= 2160) "4K" else "${r.info.height}p") + (r.info.sizeBytes?.let { "  " + gb(it) } ?: ""), false) { showQuality = false; begin(r) }
            }
        }
        if (showInfo) Column(Modifier.align(Alignment.CenterEnd).sidePanel(360.dp).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt(req.title, T.title())
            val facts = listOfNotNull(req.preview.releaseInfo ?: req.preview.year, req.preview.genres.firstOrNull()).joinToString(", ")
            if (facts.isNotEmpty()) Txt(facts, T.small())
            req.preview.description?.let { Txt(it, T.body(K.muted)) }
            st?.videoInfo?.let { Txt("Video: " + it, T.small(K.text)) }
            st?.audioTracks?.firstOrNull { it.selected }?.let { Txt("Audio: " + it.label, T.small(K.text)) }
            st?.subtitleTracks?.firstOrNull { it.selected }?.let { Txt("Subtitles: " + it.label, T.small(K.text)) }
        }
        if (showTracks && st != null) TracksPanel(
            audioPanel,
            st.audioTracks, st.subtitleTracks, { engine?.selectAudio(it) }, { engine?.selectSubtitle(it) }, { showTracks = false },
            Modifier.align(Alignment.CenterEnd),
        )
        */
        if (ui?.failed == true) Column(Modifier.align(Alignment.Center).width(280.dp).padding(top = 120.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassTextButton("Try again") { ranked.firstOrNull { it.playable }?.let { begin(it) } }
            GlassTextButton("Go back", onClick = onBack)
        }
    }
        }
    }
}

@Composable
private fun Loading(title: String, message: String, failed: Boolean, logo: String?) {
    val t = rememberInfiniteTransition()
    val s by t.animateFloat(0.94f, 1.06f, infiniteRepeatable(tween(2200), RepeatMode.Reverse))
    val a by t.animateFloat(0.55f, 1f, infiniteRepeatable(tween(2200), RepeatMode.Reverse))
    Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        TitleArt(title, logo, Modifier.scale(if (failed) 1f else s), Alignment.Center)
        Txt(message, T.small(Color.White.copy(alpha = 0.55f)), Modifier.padding(top = 18.dp))
    }
}

@Composable
private fun Controls(
    title: String, playing: Boolean, position: Long, duration: Long, buffered: Long, info: String,
    onBack: () -> Unit, onToggle: () -> Unit, onSeekBy: (Long) -> Unit, onSeek: (Long) -> Unit, onSources: () -> Unit, onTracks: () -> Unit,
    hasNext: Boolean, onNext: () -> Unit, speed: Float, onSpeed: () -> Unit,
    episode: String, onAudio: () -> Unit, onQuality: () -> Unit, onInfo: () -> Unit, onLock: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(280.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))))
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            GlassButton(Ic.BACK, onBack)
            Spacer(Modifier.weight(1f))
            GlassButton(Ic.INFO, onInfo)
            GlassButton(Ic.LOCK, onLock)
        }
        if (duration > 0) Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(52.dp)) {
            TenSeconds(Ic.REPLAY) { onSeekBy(-10_000) }
            Pressable(onClick = onToggle) { Box(Modifier.size(76.dp).darkGlass(CircleShape), contentAlignment = Alignment.Center) { Icon(if (playing) Ic.PAUSE else Ic.PLAY, Color.White, 34.dp) } }
            TenSeconds(Ic.SKIP) { onSeekBy(10_000) }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 32.dp).padding(bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Txt(listOf(episode, info).filter { it.isNotBlank() }.joinToString("  ·  "), T.small(K.muted), maxLines = 1)
                    if (duration > 0) Txt(title, T.title(Color.White), maxLines = 1)
                }
                Row(Modifier.darkGlass(CircleShape).padding(horizontal = 4.dp)) {
                Round(onQuality) { Icon(Ic.QUALITY, Color.White, 20.dp) }
                Round(onAudio) { Icon(Ic.AUDIO, Color.White, 20.dp) }
                Round(onTracks) { Icon(Ic.CC, Color.White, 20.dp) }
                Round(onSources) { Icon(Ic.LIST, Color.White, 20.dp) }
                Round(onSpeed) { Txt(if (speed == 1f) "1x" else "${speed}x", T.tiny(Color.White)) }
                if (hasNext) Round(onNext) { Icon(Ic.NEXT, Color.White, 20.dp) }
                }
            }
            SeekBar(position, duration, buffered, onSeek)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Txt(Clock.clock(position / 1000), T.small(K.text))
                Txt(if (duration > 0) "-" + Clock.clock((duration - position) / 1000) else "", T.small(K.text))
            }
        }
    }
}

/** The bar sits in its own row above the time labels, never behind the buttons; dragging shows where you will land before you let go. */
@Composable
private fun SeekBar(position: Long, duration: Long, buffered: Long, onSeek: (Long) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    var widthPx by remember { mutableIntStateOf(1) }
    val frac = drag ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val buf = if (duration > 0) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Box(
        Modifier.fillMaxWidth().height(30.dp)
            .pointerInput(duration) {
                detectTapGestures { o -> if (duration > 0) onSeek((o.x / size.width * duration).toLong()) }
            }
            .pointerInput(duration) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { drag?.let { f -> if (duration > 0) onSeek((f * duration).toLong()) }; drag = null },
                    onDragCancel = { drag = null },
                ) { change, amount -> change.consume(); drag = ((drag ?: 0f) + amount / size.width).coerceIn(0f, 1f) }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x40FFFFFF)).onSizeChanged { widthPx = it.width }) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(buf).background(Color(0x55FFFFFF)))
            Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Color.White))
        }
        val density = androidx.compose.ui.platform.LocalDensity.current
        Box(Modifier.offset(x = with(density) { (widthPx * frac).toDp() } - 2.dp).width(4.dp).height(if (drag != null) 26.dp else 16.dp).clip(RoundedCornerShape(2.dp)).background(Color.White))
    }
}

@Composable
private fun TracksPanel(audioOnly: Boolean, audio: List<app.kinora.player.TrackInfo>, subs: List<app.kinora.player.TrackInfo>, onAudio: (String) -> Unit, onSub: (String?) -> Unit, onClose: () -> Unit, modifier: Modifier) {
    Column(modifier.sidePanel(320.dp).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (audioOnly) {
            Txt("Audio", T.title(), Modifier.padding(bottom = 8.dp))
            for (t in audio) TrackRow(t.label, t.selected) { onAudio(t.id) }
            if (audio.isEmpty()) Txt("No other audio tracks", T.small())
        } else {
        Txt("Subtitles", T.title(), Modifier.padding(bottom = 8.dp))
        TrackRow("Off", subs.none { it.selected }) { onSub(null) }
        for (t in subs) TrackRow(t.label, t.selected) { onSub(t.id) }
        if (subs.isEmpty()) Txt("No subtitles in this file", T.small(), Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(6.dp))
        Pressable(onClick = onClose) { Txt("Close", T.small(K.accent)) }
    }
}

@Composable
private fun TrackRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Pressable(Modifier.fillMaxWidth(), lift = 1.01f, onClick = onClick) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (selected) Color.White else Color.Transparent).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(label, T.body(if (selected) Color.Black else K.text), Modifier.weight(1f), maxLines = 1)
            if (selected) Icon(Ic.CHECK, Color.Black, 16.dp)
        }
    }
}

@Composable
private fun SourceSheet(ranked: List<Ranked>, searching: Boolean, currentIndex: Int?, failed: Boolean, onPick: (Ranked) -> Unit, onClose: () -> Unit, modifier: Modifier) {
    Column(modifier.sidePanel(460.dp).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(if (failed) "None of the sources worked" else "Sources", T.title())
                Txt(if (searching) "Still searching ... ${ranked.size} found" else "${ranked.size} found, best first", T.small())
            }
            Pressable(onClick = onClose) { Icon(Ic.CLOSE, K.text, 22.dp) }
        }
        Spacer(Modifier.height(12.dp))
        var quality by remember { mutableStateOf<Int?>(null) }
        var lang by remember { mutableStateOf<String?>(null) }
        Chips(ranked.map { it.info.height }.filter { it > 0 }.distinct().sortedDescending(), quality, { if (it >= 2160) "4K" else "${it}p" }) { quality = it }
        Chips(ranked.flatMap { it.info.languages }.distinct().sorted(), lang, { it.uppercase() }) { lang = it }
        val shown = ranked.filter { (quality == null || it.info.height == quality) && (lang == null || lang in it.info.languages) }
        if (ranked.isEmpty()) Empty(if (searching) "Looking for sources ..." else "No sources were found for this title.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(shown) { i, r ->
                val i2 = r.info
                val badges = listOfNotNull(
                    if (i2.height > 0) (if (i2.height >= 2160) "4K" else "${i2.height}p") else null,
                    i2.codec.name.takeIf { it != "OTHER" },
                    when (i2.hdr) { Hdr.DOLBY_VISION -> "Dolby Vision"; Hdr.HDR10_PLUS -> "HDR10+"; Hdr.HDR10 -> "HDR"; else -> null },
                    i2.audio.firstOrNull()?.name?.replace('_', '-'),
                    i2.sizeBytes?.let { gb(it) },
                    if (i2.kind == SourceKind.TORRENT) "torrent" else null,
                )
                Pressable(Modifier.fillMaxWidth(), lift = 1.01f, onClick = { if (r.playable) onPick(r) }) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (i == currentIndex) Color(0x26FFFFFF) else Color(0x14FFFFFF)).padding(14.dp)) {
                        Txt(badges.joinToString("  ·  "), T.heading(if (r.playable) K.text else K.faint))
                        Txt(i2.stream.addonName + (i2.stream.name?.let { "  —  " + it.replace('\n', ' ') } ?: ""), T.small(), Modifier.padding(top = 2.dp), maxLines = 1)
                        if (!r.playable) Txt(r.notes.firstOrNull() ?: "cannot play here", T.small(K.danger), Modifier.padding(top = 2.dp))
                        else if (r.notes.isNotEmpty()) Txt(r.notes.first(), T.small(K.faint), Modifier.padding(top = 2.dp), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun <V> Chips(values: List<V>, selected: V?, label: (V) -> String, onPick: (V?) -> Unit) {
    if (values.size < 2) return
    LazyRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(values) { v ->
            val on = v == selected
            Pressable(onClick = { onPick(if (on) null else v) }) {
                Box(Modifier.clip(CircleShape).background(if (on) Color.White else Color(0x1FFFFFFF)).padding(horizontal = 14.dp, vertical = 7.dp)) {
                    Txt(label(v), T.small(if (on) Color.Black else K.text))
                }
            }
        }
    }
}

/** the one shape every menu uses: a sheet against the right edge */
private fun Modifier.sidePanel(width: Dp): Modifier = this.fillMaxHeight().width(width)
    .clip(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)).background(Color(0xF5141418))
    .pointerInput(Unit) { detectTapGestures { } } // a tap inside must not close it

@Composable
private fun Round(onClick: () -> Unit, content: @Composable () -> Unit) {
    Pressable(onClick = onClick) { Box(Modifier.size(44.dp).clip(CircleShape), contentAlignment = Alignment.Center) { content() } }
}

/** a round arrow with the 10 inside it */
@Composable
private fun TenSeconds(ic: Ic, onClick: () -> Unit) {
    Pressable(onClick = onClick) { Box(Modifier.size(60.dp).darkGlass(CircleShape), contentAlignment = Alignment.Center) { Icon(ic, Color.White, 34.dp); Txt("10", T.tiny(Color.White), Modifier.padding(top = 4.dp)) } }
}

private fun Modifier.darkGlass(shape: Shape): Modifier = clip(shape).background(Color(0x8C101014)).border(1.dp, Color(0x24FFFFFF), shape)

@Composable
private fun Spinner() {
    val angle by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)))
    Box(Modifier.rotate(angle)) { Ring(0.25f, 44.dp, 3.dp, color = Color.White) }
}

private fun gb(bytes: Long): String {
    val tenths = bytes / 100_000_000
    return "${tenths / 10}.${tenths % 10} GB"
}
