package app.kinora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import app.kinora.core.MetaPreview
import app.kinora.core.Stream
import app.kinora.core.str
import app.kinora.data.KinoraRepository
import kotlinx.coroutines.delay

sealed interface Route {
    data class TabRoute(val tab: Tab) : Route
    data class Details(val preview: MetaPreview) : Route
    data class Play(val request: PlayRequest) : Route
}

/**
 * What to play. [pickKey] = the exact source the user chose in the Sources tab (null: the player picks the best one). [next] = the following
 * episode, offered at the end of this one.
 */
data class PlayRequest(
    val preview: MetaPreview, val videoId: String, val title: String, val startMs: Long,
    val pickKey: String? = null, val next: PlayRequest? = null,
    /** a link that is already known (Live TV): nothing is searched, this is played */
    val direct: Stream? = null,
)

fun streamKey(s: Stream): String = s.url ?: s.infoHash ?: s.externalUrl ?: s.ytId ?: s.name.orEmpty()

/** Search as you type (no Enter needed): a Movies row, then a Series row. */
@Composable
fun SearchScreen(repo: KinoraRepository, wide: Boolean, onOpen: (MetaPreview) -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<MetaPreview>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val pad = if (wide) 28.dp else 16.dp
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = null; busy = false; return@LaunchedEffect }
        busy = true
        delay(350) // a pause in typing, then one search
        results = repo.search(query)
        busy = false
    }
    Column(Modifier.fillMaxSize().padding(top = if (wide) 92.dp else 54.dp)) {
        Row(
            Modifier.padding(horizontal = pad).fillMaxWidth().height(54.dp).glass(RoundedCornerShape(100.dp), 0.9f).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Ic.SEARCH, K.muted, 20.dp)
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Txt("Search movies and series", T.body(K.faint))
                BasicTextField(query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, textStyle = T.body(), cursorBrush = SolidColor(K.accent))
            }
            if (query.isNotEmpty()) Pressable(onClick = { query = "" }) { Icon(Ic.CLOSE, K.muted, 18.dp) }
        }
        val r = results
        when {
            r == null -> Empty(if (busy) "Searching ..." else "Type at least two letters")
            r.isEmpty() && !busy -> Empty("Nothing found for \"$query\"")
            else -> LazyColumn(contentPadding = PaddingValues(top = 22.dp, bottom = 150.dp)) {
                for ((label, type) in listOf("Movies" to "movie", "Series" to "series")) {
                    val list = r.filter { it.type == type }
                    if (list.isEmpty()) continue
                    item(key = type) {
                        Column(Modifier.padding(bottom = 24.dp)) {
                            SectionTitle(label, Modifier.padding(start = pad))
                            LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                items(list, key = { it.key }) { PosterCard(it, if (wide) 150.dp else 118.dp) { onOpen(it) } }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(repo: KinoraRepository, wide: Boolean, onOpen: (MetaPreview) -> Unit) {
    val user by repo.user.collectAsState()
    val pad = if (wide) 28.dp else 16.dp
    val items = remember(user.lib) {
        user.lib.values.sortedByDescending { (it["at"] as? Number)?.toLong() ?: 0L }.mapNotNull { o ->
            val id = o["id"].str() ?: return@mapNotNull null
            MetaPreview(id, o["type"].str() ?: "movie", o["name"].str().orEmpty(), o["poster"].str(), o["background"].str(), imdbRating = o["imdbRating"].str())
        }
    }
    Column(Modifier.fillMaxSize().padding(top = if (wide) 92.dp else 54.dp)) {
        Txt("Library", T.display(), Modifier.padding(horizontal = pad, vertical = 8.dp))
        val later by repo.later.collectAsState()
        if (later.isNotEmpty()) {
            SectionTitle("Watch later", Modifier.padding(start = pad))
            LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(later, key = { it.key }) { PosterCard(it, if (wide) 150.dp else 112.dp, portrait = true) { onOpen(it) } }
            }
            SectionTitle("Saved", Modifier.padding(start = pad, top = 12.dp))
        }
        if (items.isEmpty()) Empty("Titles you save show up here, on every device.")
        else LazyVerticalGrid(
            GridCells.Adaptive(if (wide) 202.dp else 151.dp), contentPadding = PaddingValues(start = pad, end = pad, top = 18.dp, bottom = 150.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(items, key = { it.key }) { m ->
                Column {
                    PosterCard(m, if (wide) 150.dp else 112.dp) { onOpen(m) }
                    val reaction = user.st[repo.libraryKey(m)] as? String
                    if (reaction == "love") Icon(Ic.HEART, Color(0xFFFF7A9C), 14.dp, Modifier.padding(top = 4.dp, start = 2.dp))
                }
            }
        }
    }
}
