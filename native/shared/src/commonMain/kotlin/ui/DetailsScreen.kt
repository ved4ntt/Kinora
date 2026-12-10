package app.kinora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import app.kinora.core.Meta
import app.kinora.core.MetaPreview
import app.kinora.core.ProgressEntry
import app.kinora.core.Video
import app.kinora.data.KinoraRepository

@Composable
fun DetailsScreen(repo: KinoraRepository, preview: MetaPreview, wide: Boolean, onBack: () -> Unit, onPlay: (PlayRequest) -> Unit) {
    val meta by produceState<Meta?>(null, preview.key) { value = repo.meta(preview.type, preview.id) }
    val m = meta?.preview?.let { it.copy(poster = it.poster ?: preview.poster, background = it.background ?: preview.background, logo = it.logo ?: preview.logo) } ?: preview
    val user by repo.user.collectAsState()
    val key = repo.libraryKey(m)
    val saved = user.inLibrary(key)
    val reaction = user.st[key] as? String
    val latest: ProgressEntry? = remember(user.prog, m.id) {
        user.prog.values.map { ProgressEntry("", it) }.filter { it.id == m.id && it.type == m.type }.maxByOrNull { it.at }
    }
    val pad = if (wide) 40.dp else 20.dp
    var season by remember(meta) { mutableStateOf<Int?>(null) }
    var expanded by remember { mutableStateOf(false) }
    val seasons = meta?.seasons.orEmpty()
    val activeSeason = season ?: latest?.videoId?.let { v -> meta?.videos?.firstOrNull { it.id == v }?.season } ?: seasons.firstOrNull()
    val firstVideo = meta?.let { mm -> if (mm.isSeries) mm.episodes(activeSeason ?: 1).firstOrNull() else null }

    fun play(videoId: String, title: String, startMs: Long = 0) = onPlay(PlayRequest(m, videoId, title, startMs))

    Box(Modifier.fillMaxSize()) {
        Img(m.background ?: m.poster, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x33000000), 0.38f to Color(0x99000000), 0.7f to K.bg)))
        if (wide) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xD9000000), 0.6f to Color.Transparent)))

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad, end = pad, top = if (wide) 250.dp else 330.dp, bottom = 80.dp)) {
            item {
                Column(Modifier.then(if (wide) Modifier.width(620.dp) else Modifier.fillMaxWidth())) {
                    if (!m.logo.isNullOrBlank()) Img(m.logo, Modifier.height(if (wide) 120.dp else 100.dp).width(320.dp), ContentScale.Fit)
                    else Txt(m.name, T.display(), maxLines = 3)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Txt(listOfNotNull(m.year ?: m.releaseInfo, m.runtime).joinToString("   "), T.body())
                        ImdbChip(m.imdbRating)
                    }
                    if (m.genres.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Txt(m.genres.take(4).joinToString("  •  "), T.small()) }
                    if (!m.description.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Txt(m.description.orEmpty(), T.body(Color(0xE6F1EFEA)), Modifier.clickable { expanded = !expanded }, maxLines = if (expanded) 40 else 4)
                        Txt(if (expanded) "Show less" else "Show more", T.small(), Modifier.clickable { expanded = !expanded }.padding(top = 4.dp))
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        val label = when {
                            latest != null -> "Resume"
                            meta?.isSeries == true && firstVideo != null -> "Play S${firstVideo.season} E${firstVideo.episode}"
                            else -> "Play"
                        }
                        PrimaryButton(label, Modifier.weight(1f), icon = Ic.PLAY) {
                            if (latest != null) play(latest.videoId ?: m.id, m.name, (latest.position * 1000).toLong())
                            else if (firstVideo != null) play(firstVideo.id, "${m.name}  S${firstVideo.season} E${firstVideo.episode}")
                            else play(m.id, m.name)
                        }
                        GlassButton(if (saved) Ic.CHECK else Ic.BOOKMARK, { repo.toggleLibrary(m) }, tint = if (saved) K.accent else K.text)
                        GlassButton(Ic.HEART, { repo.setReaction(m, if (reaction == "love") null else "love") }, tint = if (reaction == "love") Color(0xFFFF7A9C) else K.text)
                    }
                }
            }
            val cast = meta?.cast.orEmpty()
            if (cast.isNotEmpty()) item {
                Column(Modifier.padding(top = 30.dp)) {
                    SectionTitle("Cast")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(cast.take(24)) { name ->
                            Column(Modifier.width(84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(66.dp).clip(CircleShape).background(K.surfaceHi), contentAlignment = Alignment.Center) {
                                    Txt(name.split(' ').take(2).mapNotNull { it.firstOrNull() }.joinToString(""), T.heading(K.muted))
                                }
                                Spacer(Modifier.height(8.dp))
                                Txt(name, T.small(K.text), maxLines = 2)
                            }
                        }
                    }
                }
            }
            if (meta?.isSeries == true) {
                item {
                    Column(Modifier.padding(top = 30.dp)) {
                        SectionTitle("Episodes")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons) { s ->
                                val on = s == activeSeason
                                Pressable(onClick = { season = s }) {
                                    Box(Modifier.clip(RoundedCornerShape(100.dp)).background(if (on) Color(0xFFF4F2EE) else Color(0x1FFFFFFF)).padding(horizontal = 18.dp, vertical = 9.dp)) {
                                        Txt("Season $s", T.body(if (on) K.bg else K.text))
                                    }
                                }
                            }
                        }
                    }
                }
                items(meta?.episodes(activeSeason ?: 1).orEmpty(), key = { it.id }) { v ->
                    EpisodeRow(v, wide, watched = user.ew.containsKey(v.id), progress = user.prog[v.id]?.let { ProgressEntry(v.id, it).fraction } ?: 0f) {
                        play(v.id, "${m.name}  S${v.season} E${v.episode}", user.prog[v.id]?.let { (ProgressEntry(v.id, it).position * 1000).toLong() } ?: 0)
                    }
                }
            }
            val facts = listOfNotNull(
                meta?.directors?.takeIf { it.isNotEmpty() }?.let { "Director" to it.joinToString(", ") },
                meta?.writers?.takeIf { it.isNotEmpty() }?.let { "Writer" to it.joinToString(", ") },
                meta?.country?.let { "Country" to it },
            )
            if (facts.isNotEmpty()) item {
                Column(Modifier.padding(top = 30.dp)) {
                    SectionTitle("Details")
                    for ((k, v) in facts) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) { Txt(k, T.body(K.muted), Modifier.width(110.dp)); Txt(v, T.body()) }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(K.hairline))
                    }
                }
            }
        }
        GlassButton(Ic.BACK, onBack, Modifier.padding(start = if (wide) 24.dp else 14.dp, top = if (wide) 20.dp else 34.dp))
    }
}

@Composable
private fun EpisodeRow(v: Video, wide: Boolean, watched: Boolean, progress: Float, onClick: () -> Unit) {
    Pressable(Modifier.padding(top = 14.dp).fillMaxWidth(), lift = 1.01f, onClick = onClick) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(K.RADIUS_CARD.dp)).background(Color(0x14FFFFFF)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.width(if (wide) 200.dp else 128.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))) {
                Img(v.thumbnail, Modifier.fillMaxSize())
                if (progress > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x55FFFFFF))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(K.accent))
                }
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt("E${v.episode}", T.tiny(K.accent))
                    if (watched) Icon(Ic.CHECK, K.accent, 14.dp)
                }
                Txt(v.title, T.heading(), maxLines = 1)
                if (!v.overview.isNullOrBlank()) Txt(v.overview.orEmpty(), T.small(), Modifier.padding(top = 3.dp), maxLines = if (wide) 3 else 2)
            }
        }
    }
}
