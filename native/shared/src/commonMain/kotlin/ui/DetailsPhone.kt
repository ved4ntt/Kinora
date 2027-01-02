package app.kinora.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.kinora.core.MetaPreview
import app.kinora.core.Video
import coil3.compose.AsyncImage

class TitleAction(val icon: Ic, val label: String, val on: Boolean, val run: () -> Unit)

/** one glass pill holding the actions for a title, each icon with its name under it */
@Composable
fun ActionBar(actions: List<TitleAction>) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(50))
            .horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 9.dp),
    ) {
        for (a in actions) Pressable(Modifier.width(68.dp), onClick = a.run) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(a.icon, if (a.on) K.accent else K.text, 20.dp)
                Txt(a.label, T.tiny(if (a.on) K.accent else K.text), Modifier.padding(top = 5.dp), maxLines = 1)
            }
        }
    }
}

/** the phone layout of the title block: logo and facts in the middle, one wide Play, then the actions */
@Composable
fun PhoneHeader(m: MetaPreview, playLabel: String, actions: List<TitleAction>, onPlay: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
        if (!m.logo.isNullOrBlank()) AsyncImage(model = m.logo, contentDescription = m.name, contentScale = ContentScale.Fit, modifier = Modifier.height(100.dp).fillMaxWidth(0.75f))
        else Txt(m.name, T.display().copy(textAlign = TextAlign.Center), maxLines = 3)
        Txt((listOfNotNull(m.year ?: m.releaseInfo, m.imdbRating?.let { "★ $it" }) + m.genres.take(2)).joinToString("  ·  "), T.small(K.text), maxLines = 1)
        PrimaryButton(playLabel, Modifier.fillMaxWidth().height(54.dp), icon = Ic.PLAY) { onPlay() }
        ActionBar(actions)
    }
}

/** the pull-up sheet on phones: a handle at the bottom that opens into seasons and episodes */
@Composable
fun EpisodeSheet(
    modifier: Modifier, seasons: List<Int>, season: Int, onSeason: (Int) -> Unit,
    episodes: List<Video>, current: String, watched: Set<String>, onPlay: (Video) -> Unit,
    docked: Boolean, audio: String, onAudio: () -> Unit, details: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var showSeen by remember(season) { mutableStateOf(false) }
    val height by animateFloatAsState(if (docked) 1f else if (open) 0.84f else 0.105f)
    val shape = if (docked) RoundedCornerShape(24.dp) else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Column(modifier.fillMaxWidth().fillMaxHeight(height).clip(shape).background(Color(0xF2141A24)).padding(horizontal = 16.dp)) {
        Column(
            Modifier.fillMaxWidth().clickable { open = !open }
                .pointerInput(Unit) { detectVerticalDragGestures { _, dy -> if (dy < -4) open = true else if (dy > 4) open = false } },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!docked) Box(Modifier.padding(top = 10.dp).width(44.dp).height(4.dp).clip(CircleShape).background(Color(0x66FFFFFF)))
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Txt("Episodes (${episodes.size})", T.heading())
                Txt(if (docked) "" else if (open) "Close" else "Pull up", T.small(K.muted))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Episodes", !more) { more = false }
            Chip("More details", more) { more = true }
        }
        if (more) LazyColumn { item { details() } }
        else {
            LazyRow(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Chip("Audio: $audio", false) { onAudio() } }
                items(seasons) { s -> Chip("Season $s", s == season) { onSeason(s) } }
            }
            // watched episodes fold away so the next one is at the top
            val seen = episodes.filter { it.id in watched && it.id != current }
            LazyColumn(contentPadding = PaddingValues(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (seen.isNotEmpty()) item { Chip(if (showSeen) "Hide watched" else "✓  ${seen.size} watched", false) { showSeen = !showSeen } }
                items(if (showSeen) episodes else episodes - seen.toSet(), key = { it.id }) { v ->
                    val now = v.id == current
                    Pressable(Modifier.fillMaxWidth(), lift = 1.01f, onClick = { onPlay(v) }) {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (now) Color(0x1FFFFFFF) else Color.Transparent).padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(42.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) { Icon(Ic.PLAY, Color.Black, 18.dp) }
                                Column(Modifier.padding(start = 14.dp)) {
                                    Txt(v.title, T.heading(), maxLines = 1)
                                    Txt("Episode ${v.episode}" + if (v.id in watched) "  ·  Watched" else "", T.small(K.muted))
                                }
                            }
                            if (now) Box(Modifier.padding(top = 10.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))) { Img(v.thumbnail, Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }
    }
}
