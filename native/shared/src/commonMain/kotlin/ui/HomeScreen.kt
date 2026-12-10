package app.kinora.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.kinora.core.CatalogRef
import app.kinora.core.MetaPreview
import app.kinora.core.ProgressEntry
import app.kinora.data.KinoraRepository
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(repo: KinoraRepository, wide: Boolean, onOpen: (MetaPreview) -> Unit, onResume: (ProgressEntry) -> Unit) {
    val addons by repo.addons.collectAsState()
    val user by repo.user.collectAsState()
    // every catalog the installed add-ons offer becomes a row, however many there are (Xperience's rows included)
    val rows = remember(addons) { repo.homeRows() }
    val cont = remember(user.prog) { user.continueWatching() }
    val pad = if (wide) 28.dp else 16.dp
    val posterW = if (wide) 156.dp else 120.dp

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 150.dp)) {
        item(key = "hero") { Hero(repo, rows, wide, onOpen) }
        if (cont.isNotEmpty()) item(key = "continue") {
            Column(Modifier.padding(top = 8.dp, bottom = 22.dp)) {
                SectionTitle("Continue Watching", Modifier.padding(start = pad))
                LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(cont, key = { it.key }) { WideCard(it, if (wide) 360.dp else 250.dp) { onResume(it) } }
                }
            }
        }
        items(rows, key = { it.addon.url + "|" + it.catalog.type + "|" + it.catalog.id }) { ref -> CatalogRow(repo, ref, pad, posterW, onOpen) }
        if (rows.isEmpty()) item { Empty("Loading your sources ...", Modifier.height(240.dp)) }
    }
}

@Composable
private fun CatalogRow(repo: KinoraRepository, ref: CatalogRef, pad: androidx.compose.ui.unit.Dp, posterW: androidx.compose.ui.unit.Dp, onOpen: (MetaPreview) -> Unit) {
    val items by produceState<List<MetaPreview>?>(null, ref.addon.url, ref.catalog.id, ref.catalog.type) { value = repo.catalog(ref) }
    val list = items
    if (list != null && list.isEmpty()) return // a row that has nothing to show is not shown
    Column(Modifier.padding(bottom = 26.dp)) {
        SectionTitle(ref.title, Modifier.padding(start = pad))
        if (list == null) {
            Row(Modifier.padding(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(6) { Skeleton(Modifier.width(posterW).aspectRatio(2f / 3f)) }
            }
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(list, key = { it.key }) { PosterCard(it, posterW) { onOpen(it) } }
            }
        }
    }
}

@Composable
fun Skeleton(modifier: Modifier) {
    val a by rememberInfiniteTransition().animateFloat(0.28f, 0.5f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse))
    Box(modifier.clip(RoundedCornerShape(K.RADIUS_CARD.dp)).background(K.surfaceHi).alpha(a))
}

/** Rotating banner built from the first rows that carry wide artwork and a good rating. Dots fill as the slide runs out. */
@Composable
private fun Hero(repo: KinoraRepository, rows: List<CatalogRef>, wide: Boolean, onOpen: (MetaPreview) -> Unit) {
    val items by produceState<List<MetaPreview>>(emptyList(), rows.firstOrNull()?.addon?.url, rows.size) {
        val picked = ArrayList<MetaPreview>()
        for (r in rows.take(3)) {
            picked += repo.catalog(r).filter { !it.background.isNullOrBlank() && (it.imdbRating?.toDoubleOrNull() ?: 0.0) >= 6.5 }
            if (picked.size >= 8) break
        }
        value = picked.distinctBy { it.key }.take(8)
    }
    val slideMs = 7000
    var index by remember { mutableIntStateOf(0) }
    val fill = remember { Animatable(0f) }
    LaunchedEffect(items.size, index) {
        if (items.size < 2) return@LaunchedEffect
        fill.snapTo(0f)
        fill.animateTo(1f, tween(slideMs, easing = LinearEasing))
        index = (index + 1) % items.size
    }
    val h = if (wide) 600.dp else 640.dp
    Box(Modifier.fillMaxWidth().height(h)) {
        val m = items.getOrNull(index)
        if (m == null) {
            Skeleton(Modifier.fillMaxSize())
            return@Box
        }
        Crossfade(m, animationSpec = tween(700)) { cur ->
            Box(Modifier.fillMaxSize()) {
                Img(cur.background ?: cur.poster, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to K.bg)))
                if (wide) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xCC000000), 0.55f to Color.Transparent)))
                else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x66000000), 0.25f to Color.Transparent)))
            }
        }
        Column(
            Modifier.align(if (wide) Alignment.BottomStart else Alignment.BottomCenter).padding(start = if (wide) 28.dp else 20.dp, end = 20.dp, bottom = 58.dp)
                .then(if (wide) Modifier.width(560.dp) else Modifier.fillMaxWidth()),
            horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally,
        ) {
            Crossfade(m, animationSpec = tween(500)) { cur ->
                Column(horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally) {
                    if (!cur.logo.isNullOrBlank()) Img(cur.logo, Modifier.height(if (wide) 110.dp else 96.dp).width(300.dp).background(Color.Transparent), ContentScale.Fit)
                    else Txt(cur.name, T.display(), maxLines = 2)
                    Spacer(Modifier.height(14.dp))
                    val meta = listOfNotNull(if (cur.type == "series") "Series" else "Movie", cur.genres.firstOrNull(), cur.runtime, cur.year ?: cur.releaseInfo).joinToString("  •  ")
                    Txt(meta, T.body(K.text))
                    Spacer(Modifier.height(8.dp))
                    ImdbChip(cur.imdbRating)
                    if (wide && !cur.description.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Txt(cur.description.orEmpty(), T.body(Color(0xE6F1EFEA)), maxLines = 3)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            PrimaryButton("View Details", Modifier.width(190.dp)) { onOpen(m) }
        }
        if (items.size > 1) {
            Row(
                Modifier.align(if (wide) Alignment.BottomEnd else Alignment.BottomCenter).padding(end = if (wide) 28.dp else 0.dp, bottom = 26.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { i, _ ->
                    val active = i == index
                    Box(Modifier.height(6.dp).width(if (active) 30.dp else 6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x55FFFFFF))) {
                        if (active) Box(Modifier.fillMaxHeight().fillMaxWidth(fill.value).background(Color.White))
                    }
                }
            }
        }
    }
}
