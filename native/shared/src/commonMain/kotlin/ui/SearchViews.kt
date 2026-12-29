package app.kinora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import app.kinora.core.MetaPreview
import app.kinora.data.KinoraRepository
import kotlinx.coroutines.delay

data class SearchState(val items: List<MetaPreview>, val loading: Boolean)

/**
 * The search itself. A short pause after the last key, then every source is asked at once; each answer updates the list straight away,
 * so the best matches show up first and the slower sources fill in behind them. A new key cancels the old search.
 */
@Composable
fun searchState(repo: KinoraRepository, query: String): State<SearchState> =
    produceState(SearchState(emptyList(), query.trim().length >= 2), query) {
        if (query.trim().length < 2) { value = SearchState(emptyList(), false); return@produceState }
        value = SearchState(emptyList(), true)
        delay(150)
        repo.searchFlow(query).collect { value = SearchState(it, true) }
        value = value.copy(loading = false)
    }

/** phones: the results replace the Explore grid */
@Composable
fun SearchResultsGrid(state: SearchState, query: String, wide: Boolean, onOpen: (MetaPreview) -> Unit) {
    val cell = if (wide) 150.dp else 112.dp
    val pad = if (wide) 32.dp else 16.dp
    when {
        state.items.isEmpty() && state.loading -> LazyVerticalGrid(
            GridCells.Adaptive(cell), contentPadding = PaddingValues(start = pad, end = pad, top = 18.dp, bottom = 150.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) { items(9) { Skeleton(Modifier.height(cell * 1.5f)) } }
        state.items.isEmpty() -> Empty("Nothing found for \"$query\"")
        else -> LazyVerticalGrid(
            GridCells.Adaptive(cell), contentPadding = PaddingValues(start = pad, end = pad, top = 18.dp, bottom = 150.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(state.items, key = { it.key }) { PosterCard(it, cell, portrait = true) { onOpen(it) } }
            if (state.loading) item(span = { GridItemSpan(maxLineSpan) }) { Txt("Searching more sources ...", T.small(), Modifier.padding(vertical = 10.dp)) }
        }
    }
}

/** Windows: the results open under the search bar as a compact list; the first match is there as soon as the first source answers */
@Composable
fun SearchDropdown(state: SearchState, query: String, onOpen: (MetaPreview) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.width(460.dp).heightIn(max = 640.dp).dockGlass(RoundedCornerShape(24.dp)).padding(10.dp)) {
        if (state.items.isEmpty()) Txt(if (state.loading) "Searching ..." else "Nothing found for \"$query\"", T.body(K.muted), Modifier.padding(14.dp))
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(state.items.take(30), key = { it.key }) { m ->
                Pressable(Modifier.fillMaxWidth(), lift = 1.01f, onClick = { onOpen(m) }) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Img(m.poster ?: m.background, Modifier.width(40.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.weight(1f)) {
                            Txt(m.name, T.body(), maxLines = 1)
                            Txt(listOfNotNull(if (m.type == "series") "Series" else "Film", m.year ?: m.releaseInfo, m.genres.firstOrNull()).joinToString("  ·  "), T.tiny(), maxLines = 1)
                        }
                        if (!m.imdbRating.isNullOrBlank()) ImdbChip(m.imdbRating)
                    }
                }
            }
            if (state.loading) item { Txt("Searching more sources ...", T.tiny(), Modifier.padding(12.dp)) }
        }
    }
}

/** full-page results: Movies, then Series, then one row per other add-on catalog, all as posters */
@Composable
fun SearchRows(repo: KinoraRepository, query: String, wide: Boolean, onOpen: (MetaPreview) -> Unit, modifier: Modifier = Modifier) {
    val addons by repo.addons.collectAsState()
    val refs = remember(addons) { app.kinora.core.AddonProtocol.searchCatalogs(addons) }
    val q = query.trim()
    val found = remember(q, refs) { mutableStateMapOf<Int, List<MetaPreview>>() }
    LaunchedEffect(q, refs) { delay(250); refs.forEachIndexed { i, r -> launch { found[i] = repo.searchIn(r, q) } } }
    val main = listOf("movie", "series").map { t -> refs.indexOfFirst { it.catalog.type == t } }.filter { it >= 0 }
    val shown = main.flatMap { found[it].orEmpty() }.map { it.key }.toSet()
    val rows = (main + (refs.indices - main.toSet())).mapNotNull { i ->
        val list = found[i].orEmpty().filter { i in main || it.key !in shown }
        if (list.isEmpty()) null else Triple(i, if (i !in main) refs[i].title else if (refs[i].catalog.type == "movie") "Movies" else "Series", list)
    }
    val pad = if (wide) 32.dp else 16.dp
    Box(modifier.pointerInput(Unit) {}) {
    Ambient(bannerArt ?: rows.firstOrNull()?.third?.firstOrNull()?.let { it.background ?: it.poster })
    LazyColumn(contentPadding = PaddingValues(top = if (wide) 94.dp else 18.dp, bottom = 150.dp)) {
        if (rows.isEmpty()) item { Txt(if (found.size < refs.size) "Searching ..." else "Nothing found for \"$q\"", T.body(K.muted), Modifier.padding(pad)) }
        items(rows, key = { it.first }) { (_, title, list) ->
            Column(Modifier.padding(bottom = 24.dp)) {
                SectionTitle(title, Modifier.padding(start = pad))
                CardRow(list, pad) { PosterCard(it, if (wide) 150.dp else 112.dp, portrait = true) { onOpen(it) } }
            }
        }
    }
    }
}

/** the search field of the phone's Explore page */
@Composable
fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(52.dp).dockGlass(RoundedCornerShape(100.dp)).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Ic.SEARCH, K.text, 20.dp)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Txt("Search movies and series", T.body(Color(0x99F1EFEA)), maxLines = 1)
            BasicTextField(query, onQuery, Modifier.fillMaxWidth(), singleLine = true, textStyle = T.body(), cursorBrush = SolidColor(K.accent))
        }
        if (query.isNotEmpty()) Pressable(onClick = { onQuery("") }) { Icon(Ic.CLOSE, K.muted, 18.dp) }
    }
}
