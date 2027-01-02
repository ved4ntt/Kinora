package app.kinora.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawWithContent
import app.kinora.core.Clock
import app.kinora.core.Hdr
import app.kinora.core.Meta
import app.kinora.core.MetaPreview
import app.kinora.core.ProgressEntry
import app.kinora.core.Ranked
import app.kinora.core.SourceKind
import app.kinora.core.Stream
import app.kinora.core.Video
import app.kinora.data.KinoraRepository
import app.kinora.data.Prefs
import app.kinora.data.TmdbClient

/**
 * Details, in Kinora's own layout: the artwork fills the screen, a glass sheet carries the title, the actions and three tabs
 * (Overview: story, facts, cast, trailers / Episodes / Sources: every source found, best first, pick one to play it).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DetailsScreen(repo: KinoraRepository, prefs: Prefs, preview: MetaPreview, wide: Boolean, onBack: () -> Unit, openUrl: (String) -> Unit, onPlay: (PlayRequest) -> Unit) {
    val meta by produceState<Meta?>(null, preview.key) { value = repo.meta(preview.type, preview.id) }
    val m = meta?.preview?.let { it.copy(poster = it.poster ?: preview.poster, background = it.background ?: preview.background, logo = it.logo ?: preview.logo) } ?: preview
    val user by repo.user.collectAsState()
    val key = repo.libraryKey(m)
    val saved = user.inLibrary(key)
    val loved = (user.st[key] as? String) == "love"
    val latest: ProgressEntry? = remember(user.prog, m.id) {
        user.prog.values.map { ProgressEntry("", it) }.filter { it.id == m.id && it.type == m.type }.maxByOrNull { it.at }
    }
    val isSeries = meta?.isSeries == true
    val pad = if (wide) 40.dp else 18.dp
    var tab by remember { mutableStateOf<String?>(null) }
    var season by remember(meta) { mutableStateOf<Int?>(null) }
    var epPicked by remember(meta) { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var trailer by remember { mutableStateOf<String?>(null) }
    var muted by remember { mutableStateOf(true) }
    var audio by remember { mutableStateOf(prefs.audioLang) }
    val seasons = meta?.seasons.orEmpty()
    val activeSeason = season ?: latest?.videoId?.let { v -> meta?.videos?.firstOrNull { it.id == v }?.season } ?: seasons.firstOrNull()
    val ordered = remember(meta) { meta?.videos?.filter { (it.season ?: 0) > 0 }?.sortedWith(compareBy({ it.season }, { it.episode })).orEmpty() }
    val firstEp = meta?.let { if (isSeries) it.episodes(activeSeason ?: 1).firstOrNull() else null }
    val activeTab = if (!wide || isSeries) "Overview" else tab ?: "Overview"
    val tabs = buildList { add("Overview"); if (isSeries) add("Episodes") }
    val sourceVideoId = if (isSeries) (epPicked ?: latest?.videoId ?: firstEp?.id ?: m.id) else m.id

    fun request(videoId: String, title: String, startMs: Long = 0, pickKey: String? = null): PlayRequest {
        val i = ordered.indexOfFirst { it.id == videoId }
        val next = ordered.getOrNull(i + 1)?.takeIf { i >= 0 }?.let { PlayRequest(m, it.id, "${m.name}  S${it.season} E${it.episode}", 0) }
        return PlayRequest(m, videoId, title, startMs, pickKey, next)
    }
    fun episodeTitle(v: Video) = "${m.name}  S${v.season} E${v.episode}"

    // phone layout: one wide Play and a bar of actions
    val resumeEp = ordered.firstOrNull { it.id == latest?.videoId }
    val playEp = resumeEp ?: firstEp.takeIf { latest == null }
    val playLabel = (if (latest != null) "Resume" else "Play") + (playEp?.let { " S${it.season} E${it.episode}" } ?: "") + (m.runtime?.let { "  ·  $it" } ?: "")
    val playNow: () -> Unit = {
        when {
            latest != null -> onPlay(request(latest.videoId ?: m.id, resumeEp?.let { episodeTitle(it) } ?: m.name, (latest.position * 1000).toLong()))
            firstEp != null -> onPlay(request(firstEp.id, episodeTitle(firstEp)))
            else -> onPlay(request(m.id, m.name))
        }
    }
    val laterList by repo.later.collectAsState()
    val reaction = user.st[key] as? String
    val seenId = if (isSeries) sourceVideoId else m.id
    val watched = user.ew.containsKey(seenId)
    val actions = listOfNotNull(
        meta?.trailers?.firstOrNull()?.source?.let { id -> TitleAction(Ic.TRAILER_ON, "Trailer", false) { if (canPlayTrailer) trailer = id else openUrl("https://www.youtube.com/watch?v=$id") } },
        TitleAction(if (saved) Ic.CHECK else Ic.PLUS, "Watchlist", saved) { repo.toggleLibrary(m) },
        TitleAction(Ic.LIKE, "Like", reaction == "like") { repo.setReaction(m, if (reaction == "like") null else "like") },
        TitleAction(Ic.DISLIKE, "Not for me", reaction == "dislike") { repo.setReaction(m, if (reaction == "dislike") null else "dislike") },
        TitleAction(Ic.HEART, "Love", reaction == "love") { repo.setReaction(m, if (reaction == "love") null else "love") },
        TitleAction(Ic.EYE, "Watched", watched) { repo.markEpisode(seenId, !watched) },
        TitleAction(Ic.LATER, "Later", laterList.any { it.key == m.key }) { repo.toggleLater(m) },
    )

    Box(Modifier.fillMaxSize()) {
        AsyncImage(model = m.background ?: m.poster, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        // the first trailer plays over the artwork (Android), silent until the speaker is tapped
        val hero = if (canPlayTrailer && trailer == null) meta?.trailers?.firstOrNull()?.source else null
        if (hero != null) TrailerPlayer(hero, Modifier.fillMaxWidth().height(340.dp), muted = muted, background = true)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x22000000), 0.45f to Color(0x80000000), 0.95f to Color(0xF207080B))))
        if (wide) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xE6000000), 0.55f to Color.Transparent)))

        // sharp at the top, melting into the title's own blurred artwork
        val list = androidx.compose.foundation.lazy.rememberLazyListState()
        Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0.3f to Color.Transparent, 0.85f to Color.Black), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn) }.background(K.bg)) { Ambient(m.background ?: m.poster, alpha = 0.75f) }

        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = pad, end = if (wide && isSeries) 450.dp else pad, top = if (wide) 300.dp else 300.dp, bottom = 90.dp)) {
            if (!wide) item { PhoneHeader(m, playLabel, actions, playNow) } else item {
                Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    Column(Modifier.weight(1f)) {
                        if (!m.logo.isNullOrBlank()) AsyncImage(model = m.logo, contentDescription = m.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, modifier = Modifier.height(if (wide) 130.dp else 96.dp).width(if (wide) 380.dp else 280.dp))
                        else Txt(m.name, T.display(), maxLines = 3)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            ImdbChip(m.imdbRating)
                            Txt((listOfNotNull(m.year ?: m.releaseInfo, m.runtime) + m.genres.take(2)).joinToString("    "), T.small(K.text), maxLines = 1)
                        }
                        if (!m.description.isNullOrBlank()) Txt(m.description.orEmpty(), T.body(Color(0xD9F1EFEA)), Modifier.padding(top = 10.dp).then(if (wide) Modifier.width(520.dp) else Modifier), maxLines = 3)
                        Spacer(Modifier.height(18.dp))
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val label = when {
                                latest != null -> "Resume"
                                isSeries && firstEp != null -> "Play S${firstEp.season} E${firstEp.episode}"
                                else -> "Play"
                            }
                            var open by remember { mutableStateOf(false) }
                            val start: () -> Unit = {
                                when {
                                    latest != null -> onPlay(request(latest.videoId ?: m.id, if (latest.videoId != null && isSeries) ordered.firstOrNull { it.id == latest.videoId }?.let(::episodeTitle) ?: m.name else m.name, (latest.position * 1000).toLong()))
                                    firstEp != null -> onPlay(request(firstEp.id, episodeTitle(firstEp)))
                                    else -> onPlay(request(m.id, m.name))
                                }
                            }
                            // opening the dots shrinks Play to its icon and lays out every action
                            if (!open) PrimaryButton(label, Modifier.width(if (wide) 180.dp else 170.dp), icon = Ic.PLAY) { start() }
                            else Pressable(onClick = start) { Box(Modifier.size(52.dp).clip(CircleShape).background(K.text), contentAlignment = Alignment.Center) { Icon(Ic.PLAY, K.bg, 20.dp) } }
                            if (open) {
                            GlassButton(if (saved) Ic.CHECK else Ic.PLUS, { repo.toggleLibrary(m) }, size = 52.dp)
                            val later by repo.later.collectAsState()
                            GlassButton(Ic.LATER, { repo.toggleLater(m) }, size = 52.dp, tint = if (later.any { it.key == m.key }) Color(0xFF7FB4FF) else K.text)
                            val seenId = if (isSeries) sourceVideoId else m.id
                            val seen = user.ew.containsKey(seenId)
                            GlassButton(Ic.EYE, { repo.markEpisode(seenId, !seen) }, size = 52.dp, tint = if (seen) Color(0xFF7FB4FF) else K.text)
                            }
                            val options = listOf(Ic.HEART to "love", Ic.LIKE to "like", Ic.DISLIKE to "dislike")
                            val mine = options.firstOrNull { user.st[key] == it.second }
                            // three dots that open out into love, like and dislike
                            Pressable(onClick = { open = !open }) {
                                Box(Modifier.size(52.dp).clip(CircleShape).background(if (open) K.text else Color(0x24FFFFFF)), contentAlignment = Alignment.Center) {
                                    Txt("\u22EE", T.title(if (open) K.bg else if (mine != null) Color(0xFFFF7A9C) else K.text))
                                }
                            }
                            androidx.compose.animation.AnimatedVisibility(
                                open,
                                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 400f), initialScale = 0.6f) + androidx.compose.animation.expandHorizontally(),
                                exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = 0.6f) + androidx.compose.animation.shrinkHorizontally(),
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    for ((ic, r) in options) GlassButton(ic, { repo.setReaction(m, if (mine?.second == r) null else r); open = false }, size = 52.dp, tint = if (mine?.second == r) Color(0xFFFF7A9C) else K.text)
                                }
                            }
                        }
                    }
                }
            }
            if (wide && !isSeries) item {
                LazyRow(Modifier.padding(top = 26.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tabs) { t -> Chip(t, t == activeTab) { tab = t } }
                }
            }

            when (activeTab) {
                "Overview" -> {
                    item {
                        Column(Modifier.padding(top = 14.dp).then(if (wide) Modifier.width(760.dp) else Modifier.fillMaxWidth())) {
                            if (!m.description.isNullOrBlank()) {
                                Txt(m.description.orEmpty(), T.body(Color(0xE6F1EFEA)), maxLines = if (expanded) 60 else 5)
                                Pressable(onClick = { expanded = !expanded }) { Txt(if (expanded) "Show less" else "Read more", T.small(K.accent), Modifier.padding(top = 6.dp)) }
                            }
                        }
                    }
                    val facts = listOfNotNull(
                        meta?.directors?.takeIf { it.isNotEmpty() }?.let { "Director" to it.joinToString(", ") },
                        meta?.writers?.takeIf { it.isNotEmpty() }?.let { "Writer" to it.joinToString(", ") },
                        meta?.country?.let { "Country" to it },
                        meta?.awards?.let { "Awards" to it },
                    )
                    if (facts.isNotEmpty()) item {
                        Column(Modifier.padding(top = 22.dp).then(if (wide) Modifier.width(760.dp) else Modifier.fillMaxWidth()).clip(RoundedCornerShape(20.dp)).background(Color(0x14FFFFFF)).padding(horizontal = 18.dp, vertical = 6.dp)) {
                            for ((k, v) in facts) Row(Modifier.fillMaxWidth().padding(vertical = 11.dp)) { Txt(k, T.small(K.muted), Modifier.width(96.dp)); Txt(v, T.small(K.text)) }
                        }
                    }
                    item { CastRow(repo, m, meta) }
                    item { Trailers(meta) { if (canPlayTrailer) trailer = it else openUrl("https://www.youtube.com/watch?v=$it") } }
                }
                "Episodes" -> {
                    item {
                        SectionTitle("Seasons", Modifier.padding(top = 14.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons) { s -> Chip("Season $s", s == activeSeason) { season = s } }
                        }
                        LazyRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(meta?.episodes(activeSeason ?: 1).orEmpty(), key = { it.id }) { v ->
                                val p = user.prog[v.id]?.let { ProgressEntry(v.id, it) }
                                EpisodeRow(v, wide, watched = user.ew.containsKey(v.id), progress = p?.fraction ?: 0f) { onPlay(request(v.id, episodeTitle(v), p?.let { (it.position * 1000).toLong() } ?: 0)) }
                            }
                        }
                    }
                    item { CastRow(repo, m, meta) }
                    item { Trailers(meta) { if (canPlayTrailer) trailer = it else openUrl("https://www.youtube.com/watch?v=$it") } }
                    item { ShowDetails(m, meta, wide) }
                }
                else -> item { SourcesTab(repo, prefs, m, sourceVideoId, ordered.firstOrNull { it.id == sourceVideoId }?.let { "Season ${it.season}, episode ${it.episode}" }, wide) { picked -> onPlay(request(sourceVideoId, ordered.firstOrNull { it.id == sourceVideoId }?.let(::episodeTitle) ?: m.name, 0, picked)) } }
            }
        }
        // episodes: a pull-up sheet on phones, a docked column on the right on Windows
        if (isSeries && seasons.isNotEmpty()) EpisodeSheet(
            if (wide) Modifier.align(Alignment.CenterEnd).padding(top = 84.dp, end = 20.dp, bottom = 20.dp).width(400.dp) else Modifier.align(Alignment.BottomCenter), seasons, activeSeason ?: 1, { season = it }, meta?.episodes(activeSeason ?: 1).orEmpty(), sourceVideoId, user.ew.keys.toSet(),
            onPlay = { v -> onPlay(request(v.id, episodeTitle(v), user.prog[v.id]?.let { (ProgressEntry(v.id, it).position * 1000).toLong() } ?: 0L)) },
            docked = wide, audio = when (audio) { "hi" -> "Hindi"; "en" -> "English"; else -> "Default" },
            onAudio = { audio = when (audio) { "" -> "hi"; "hi" -> "en"; else -> "" }; prefs.audioLang = audio },
        ) { ShowDetails(m, meta, false) }
        trailer?.let { id ->
            androidx.compose.ui.window.Dialog(onDismissRequest = { trailer = null }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    TrailerPlayer(id, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    PrimaryButton("Open in YouTube", Modifier.width(210.dp)) { openUrl("https://www.youtube.com/watch?v=$id") }
                }
            }
        }
        // once the title has scrolled away, a bar keeps its logo, back and add within reach
        val scrolled by remember { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 420 } }
        val barTop = if (wide) 20.dp else 34.dp
        androidx.compose.animation.AnimatedVisibility(scrolled, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to K.bg, 0.7f to Color(0xE607080B), 1f to Color.Transparent)).padding(start = 80.dp, end = 80.dp, top = barTop, bottom = 24.dp), contentAlignment = Alignment.Center) {
                if (!m.logo.isNullOrBlank()) AsyncImage(model = m.logo, contentDescription = m.name, contentScale = ContentScale.Fit, modifier = Modifier.height(44.dp).width(180.dp))
                else Txt(m.name, T.heading(), maxLines = 1)
            }
        }
        GlassButton(Ic.BACK, onBack, Modifier.padding(start = if (wide) 24.dp else 14.dp, top = barTop))
        if (!scrolled && hero != null) GlassButton(if (muted) Ic.TRAILER_OFF else Ic.TRAILER_ON, { muted = !muted }, Modifier.align(Alignment.TopEnd).padding(end = if (wide) 24.dp else 14.dp, top = barTop))
        if (scrolled) GlassButton(if (saved) Ic.CHECK else Ic.PLUS, { repo.toggleLibrary(m) }, Modifier.align(Alignment.TopEnd).padding(end = if (wide) 24.dp else 14.dp, top = barTop))
    }
}

/** trailer cards with their YouTube pictures */
@Composable
private fun Trailers(meta: Meta?, onPick: (String) -> Unit) {
    val trailers = meta?.trailers.orEmpty()
    if (trailers.isEmpty()) return
    Column(Modifier.padding(top = 26.dp)) {
        SectionTitle("Trailers")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(trailers) { t ->
                Pressable(Modifier.width(230.dp), onClick = { onPick(t.source) }) {
                    Column {
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))) { Img("https://img.youtube.com/vi/${t.source}/hqdefault.jpg", Modifier.fillMaxSize()) }
                        Txt(t.type, T.small(K.text), Modifier.padding(top = 8.dp), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShowDetails(m: MetaPreview, meta: Meta?, wide: Boolean) {
    val rows = listOfNotNull(
        (m.releaseInfo ?: m.year)?.let { "Release Info" to it },
        m.runtime?.let { "Runtime" to it },
        meta?.country?.let { "Origin Country" to it },
        meta?.writers?.takeIf { it.isNotEmpty() }?.let { "Writer" to it.joinToString(", ") },
        meta?.awards?.let { "Awards" to it },
    )
    if (rows.isEmpty()) return
    Column(Modifier.padding(top = 30.dp).then(if (wide) Modifier.width(760.dp) else Modifier.fillMaxWidth())) {
        SectionTitle("Show Details")
        for ((k, v) in rows) {
            Row(Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
                Txt(k, T.body(K.muted), Modifier.width(120.dp))
                Txt(v, T.body().copy(textAlign = androidx.compose.ui.text.style.TextAlign.End), Modifier.weight(1f))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(K.hairline))
        }
    }
}

@Composable
private fun CastRow(repo: KinoraRepository, m: MetaPreview, meta: Meta?) {
    val names = meta?.cast.orEmpty()
    val photos by produceState<List<TmdbClient.Person>>(emptyList(), m.id) { value = repo.cast(m) }
    val people = if (photos.isNotEmpty()) photos else names.take(24).map { TmdbClient.Person(it, null, null) }
    if (people.isEmpty()) return
    var picked by remember { mutableStateOf<TmdbClient.Person?>(null) }
    picked?.let { p -> PersonDialog(repo, p) { picked = null } }
    Column(Modifier.padding(top = 28.dp)) {
        SectionTitle("Cast")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(people) { p ->
                Column(Modifier.width(88.dp).clickable { picked = p }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(72.dp).clip(CircleShape).background(K.surfaceHi), contentAlignment = Alignment.Center) {
                        if (p.photo != null) Img(p.photo, Modifier.fillMaxSize()) else Txt(p.name.split(' ').take(2).mapNotNull { it.firstOrNull() }.joinToString(""), T.heading(K.muted))
                    }
                    Spacer(Modifier.height(8.dp))
                    Txt(p.name, T.small(K.text), maxLines = 2)
                    if (p.role != null) Txt(p.role, T.tiny(), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun PersonDialog(repo: KinoraRepository, p: TmdbClient.Person, onClose: () -> Unit) {
    val bio by produceState("Loading ...", p.name) { value = repo.about(p.name) }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(420.dp).clip(RoundedCornerShape(24.dp)).background(K.surfaceHi).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (p.photo != null) Img(p.photo, Modifier.size(110.dp).clip(CircleShape))
            Txt(p.name, T.title())
            p.role?.let { Txt("as $it", T.small()) }
            Txt(bio, T.body(), maxLines = 10)
            PrimaryButton("More on TMDB", Modifier.width(180.dp)) { uri.openUri("https://www.themoviedb.org/search/person?query=" + p.name.replace(' ', '+')) }
        }
    }
}

@Composable
private fun EpisodeRow(v: Video, wide: Boolean, watched: Boolean, progress: Float, onPlay: () -> Unit) {
    Pressable(Modifier.width(if (wide) 360.dp else 290.dp), lift = 1.02f, onClick = onPlay) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 11f).clip(RoundedCornerShape(K.RADIUS_CARD.dp)).background(Color(0x14FFFFFF))) {
            Img(v.thumbnail, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 1f to Color(0xF2000000))))
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Tag("S${v.season} E${v.episode}" + if (watched) "  \u2713" else "")
                Txt(v.title, T.heading(), maxLines = 1)
                if (!v.overview.isNullOrBlank()) Txt(v.overview.orEmpty(), T.small(Color(0xCCF1EFEA)), maxLines = 2)
            }
            if (progress > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x55FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(K.accent)) }
        }
    }
}

/** the sources found for this title (or episode), best first; picking one plays exactly that one */
@Composable
private fun SourcesTab(repo: KinoraRepository, prefs: Prefs, m: MetaPreview, videoId: String, label: String?, wide: Boolean, onPick: (String) -> Unit) {
    var done by remember(videoId) { mutableStateOf(false) }
    val found by produceState<List<Stream>>(emptyList(), videoId) { repo.streams(m.type, videoId).collect { value = it }; done = true }
    val ranked = remember(found) { repo.rank(found, prefs.rankPrefs(Clock.parseRuntime(m.runtime)), repo.netMbps.value) }
    Column(Modifier.padding(top = 16.dp).then(if (wide) Modifier.width(760.dp) else Modifier.fillMaxWidth()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(if (!done) "Looking for sources${label?.let { " · $it" }.orEmpty()} ... ${ranked.size} found" else "${ranked.size} sources${label?.let { " · $it" }.orEmpty()}, best first", T.small())
        if (ranked.isEmpty() && done) Txt("No sources were found for this title.", T.body(K.muted), Modifier.padding(top = 10.dp))
        for (r in ranked) SourceRow(r) { if (r.playable) onPick(streamKey(r.info.stream)) }
        if (!done && ranked.isEmpty()) for (i in 0 until 3) Skeleton(Modifier.fillMaxWidth().height(64.dp))
    }
}

@Composable
fun SourceRow(r: Ranked, onClick: () -> Unit) {
    val i = r.info
    val badges = listOfNotNull(
        if (i.height > 0) (if (i.height >= 2160) "4K" else "${i.height}p") else null,
        i.codec.name.takeIf { it != "OTHER" },
        when (i.hdr) { Hdr.DOLBY_VISION -> "Dolby Vision"; Hdr.HDR10_PLUS -> "HDR10+"; Hdr.HDR10 -> "HDR"; else -> null },
        i.audio.firstOrNull()?.name?.replace('_', '-'),
        i.sizeBytes?.let { val t = it / 100_000_000; "${t / 10}.${t % 10} GB" },
        if (i.kind == SourceKind.TORRENT) "torrent" else null,
    )
    Pressable(Modifier.fillMaxWidth(), lift = 1.01f, onClick = onClick) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(if (r.playable) 0x14FFFFFF else 0x0AFFFFFF)).padding(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                for (b in badges.take(4)) Tag(b)
            }
            Txt(i.stream.addonName + (i.stream.name?.let { "  —  " + it.replace('\n', ' ') } ?: ""), T.small(if (r.playable) K.text else K.faint), Modifier.padding(top = 8.dp), maxLines = 1)
            if (!r.playable) Txt(r.notes.firstOrNull() ?: "cannot play here", T.tiny(K.danger), Modifier.padding(top = 3.dp))
            else if (r.notes.isNotEmpty()) Txt(r.notes.first(), T.tiny(K.faint), Modifier.padding(top = 3.dp), maxLines = 1)
        }
    }
}
