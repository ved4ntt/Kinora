package app.kinora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.kinora.core.Channel
import app.kinora.core.M3u
import app.kinora.core.MetaPreview
import app.kinora.core.Stream
import app.kinora.data.KinoraRepository

/** Live TV: pick a country, filter by name or group, tap a channel to watch it. Channel lists are the public iptv-org playlists. */
@Composable
fun LiveScreen(repo: KinoraRepository, wide: Boolean, onPlay: (PlayRequest) -> Unit) {
    var country by remember { mutableStateOf(repo.liveCountry) }
    var filter by remember { mutableStateOf("") }
    var group by remember(country) { mutableStateOf<String?>(null) }
    val channels by produceState<List<Channel>?>(null, country) { value = null; value = repo.channels(country) }
    val pad = if (wide) 32.dp else 16.dp
    val cell = if (wide) 190.dp else 150.dp

    val all = channels
    val groups = remember(all) { all.orEmpty().mapNotNull { it.group }.flatMap { it.split(';') }.map { it.trim() }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(14).map { it.key } }
    val shown = remember(all, filter, group) {
        all.orEmpty().filter { c -> (filter.isBlank() || c.name.contains(filter.trim(), ignoreCase = true)) && (group == null || c.group?.contains(group!!, ignoreCase = true) == true) }
    }

    Column(Modifier.fillMaxSize().padding(top = if (wide) 92.dp else 54.dp)) {
        Txt("Live TV", T.display(), Modifier.padding(horizontal = pad))
        LazyRow(Modifier.padding(top = 14.dp), contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(M3u.countries) { (code, name) -> Chip(name, code == country) { country = code; repo.liveCountry = code } }
        }
        SearchField(filter, { filter = it }, Modifier.padding(start = pad, end = pad, top = 12.dp))
        if (groups.isNotEmpty()) LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Chip("All", group == null) { group = null } }
            items(groups) { g -> Chip(g, group == g) { group = g } }
        }
        when {
            all == null -> LazyVerticalGrid(
                GridCells.Adaptive(cell), contentPadding = PaddingValues(start = pad, end = pad, top = 18.dp, bottom = 150.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { items(12) { Skeleton(Modifier.height(cell * 0.62f)) } }
            shown.isEmpty() -> Empty(if (all.isEmpty()) "This country's channel list could not be loaded. Try another one." else "No channel matches.")
            else -> LazyVerticalGrid(
                GridCells.Adaptive(cell), contentPadding = PaddingValues(start = pad, end = pad, top = 18.dp, bottom = 150.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(shown, key = { it.url }) { c -> ChannelCard(c) { onPlay(requestFor(c)) } }
            }
        }
    }
}

private fun requestFor(c: Channel) = PlayRequest(
    preview = MetaPreview(id = "live:" + c.url.hashCode(), type = "tv", name = c.name, poster = c.logo),
    videoId = "live", title = c.name, startMs = 0,
    direct = Stream(
        name = c.name, title = null, description = null, url = c.url, ytId = null, infoHash = null, fileIdx = null, externalUrl = null,
        notWebReady = false, bingeGroup = null, filename = null, videoSize = null, requestHeaders = c.headers, subtitles = emptyList(),
        addonId = "live", addonName = "Live TV",
    ),
)

@Composable
private fun ChannelCard(c: Channel, onClick: () -> Unit) {
    Pressable(onClick = onClick) {
        Column {
            Box(Modifier.aspectRatio(16f / 10f).clip(RoundedCornerShape(K.RADIUS_CARD.dp)).background(Color(0xFF14171D)), contentAlignment = Alignment.Center) {
                if (c.logo != null) Img(c.logo, Modifier.fillMaxSize().padding(18.dp), ContentScale.Fit, plain = true)
                else Txt(c.name.take(2).uppercase(), T.title(K.muted))
                Box(Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCCE5484D)).padding(horizontal = 6.dp, vertical = 2.dp)) { Txt("LIVE", T.tiny(Color.White)) }
            }
            Txt(c.name, T.small(K.text), Modifier.padding(top = 8.dp, start = 2.dp), maxLines = 1)
        }
    }
}
