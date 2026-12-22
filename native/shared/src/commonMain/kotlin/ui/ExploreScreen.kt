package app.kinora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kinora.core.AddonProtocol
import app.kinora.core.MetaPreview
import app.kinora.data.KinoraRepository

/**
 * Explore: pick Movies or Series, pick one of the catalogs the sources offer, narrow by genre, and scroll: more titles load as you reach the end.
 */
@Composable
fun ExploreScreen(repo: KinoraRepository, wide: Boolean, onOpen: (MetaPreview) -> Unit) {
    val addons by repo.addons.collectAsState()
    var type by remember { mutableStateOf("movie") }
    var query by remember { mutableStateOf("") }
    val sr by searchState(repo, if (wide) "" else query)
    val catalogs = remember(addons, type) { AddonProtocol.browsableCatalogs(addons, setOf(type)) }
    var sel by remember(type) { mutableIntStateOf(0) }
    val ref = catalogs.getOrNull(sel)
    var genre by remember(ref) { mutableStateOf<String?>(null) }
    val items = remember(ref, genre) { mutableStateListOf<MetaPreview>() }
    var loading by remember(ref, genre) { mutableStateOf(false) }
    var end by remember(ref, genre) { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    val pad = if (wide) 32.dp else 16.dp
    val cell = if (wide) 158.dp else 112.dp

    suspend fun more() {
        val r = ref ?: return
        if (loading || end) return
        loading = true
        val page = repo.catalog(r, skip = items.size, genre = genre).filter { n -> items.none { it.key == n.key } }
        if (page.isEmpty()) end = true else items.addAll(page)
        loading = false
    }
    LaunchedEffect(ref, genre) { more() }
    LaunchedEffect(ref, genre) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last -> if (items.isNotEmpty() && last >= items.size - 8) more() }
    }

    Column(Modifier.fillMaxSize().padding(top = if (wide) 92.dp else 54.dp)) {
        Row(Modifier.padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt("Explore", T.display(), Modifier.padding(end = 10.dp))
            Chip("Movies", type == "movie") { type = "movie" }
            Chip("Series", type == "series") { type = "series" }
        }
        if (!wide) SearchField(query, { query = it }, Modifier.padding(start = pad, end = pad, top = 14.dp))
        // phones: Explore and Search are one page. Typing replaces the catalogs with the results, which appear as the sources answer.
        if (!wide && query.trim().length >= 2) { SearchResultsGrid(sr, query, false, onOpen); return@Column }
        if (catalogs.size > 1) LazyRow(Modifier.padding(top = 14.dp), contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(catalogs.size) { i -> Chip(catalogs[i].catalog.name.ifBlank { catalogs[i].catalog.id }, i == sel) { sel = i } }
        }
        val genres = ref?.catalog?.genres.orEmpty()
        if (genres.isNotEmpty()) LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Chip("All", genre == null) { genre = null } }
            items(genres) { g -> Chip(g, genre == g) { genre = g } }
        }
        when {
            ref == null -> Empty("No catalogs available yet")
            items.isEmpty() && loading -> LazyVerticalGrid(
                GridCells.Adaptive(cell * 1.35f), contentPadding = PaddingValues(start = pad, end = pad, top = 18.dp, bottom = 150.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            ) { items(18) { Skeleton(Modifier.height(cell * 0.76f)) } }
            items.isEmpty() -> Empty("Nothing here")
            else -> LazyVerticalGrid(
                GridCells.Adaptive(cell * 1.35f), state = grid, contentPadding = PaddingValues(start = pad, end = pad, top = 18.dp, bottom = 150.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items, key = { it.key }) { PosterCard(it, cell) { onOpen(it) } }
                if (loading) items(6) { Skeleton(Modifier.height(cell * 0.76f)) }
            }
        }
    }
}
