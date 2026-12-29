package app.kinora.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.scale
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

enum class Tab(val label: String, val ic: Ic) {
    Home("Home", Ic.HOME),
    Explore("Explore", Ic.COMPASS),
    Live("Live TV", Ic.TV),
    Library("Library", Ic.LIBRARY),
    Settings("Profile", Ic.SETTINGS),
}

private val dockText = Color(0xCCF1EFEA)
private val highlight = Color(0x33FFFFFF)
private val glide = spring<Int>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)

/** the liquid-glass shine: light pooled at the top and bottom, and a rim that is brightest where light would catch it */
private fun Modifier.liquid(): Modifier = RoundedCornerShape(100.dp).let { shape ->
    background(Brush.verticalGradient(0f to Color(0x2EFFFFFF), 0.45f to Color(0x05FFFFFF), 1f to Color(0x1AFFFFFF)), shape)
        .border(1.dp, Brush.verticalGradient(listOf(Color(0x8CFFFFFF), Color(0x12FFFFFF), Color(0x40FFFFFF))), shape)
}

@Composable
fun Avatar(name: String, size: Dp = 32.dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF5A6172), Color(0xFF2A2E38)))),
        contentAlignment = Alignment.Center,
    ) { Txt((name.trim().firstOrNull() ?: 'K').uppercase(), T.tiny(K.text)) }
}

/**
 * Windows / wide screens: a glass pill at the top left with icon + name for every page, and a highlight that glides to the page you open
 * (it follows the measured position of each item, with a spring). On the right a search bar and your profile.
 * Search here is a bar, not a page: the results open under it.
 */
@Composable
fun TopDock(current: Tab, profileName: String, query: String, onQuery: (String) -> Unit, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 14.dp, start = 24.dp, end = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.liquid()) { GlassPill(padding = androidx.compose.foundation.layout.PaddingValues(5.dp)) {
            val tabs = listOf(Tab.Home, Tab.Explore, Tab.Live, Tab.Library)
            val pos = remember { mutableStateMapOf<Tab, Pair<Int, Int>>() }
            var over by remember { mutableStateOf<Tab?>(null) }
            val lit = over ?: current // the highlight follows the pointer, then settles back
            val target = pos[lit]
            val x by animateIntAsState(target?.first ?: 0, glide)
            val w by animateIntAsState(target?.second ?: 0, glide)
            val density = LocalDensity.current
            Box {
                if (target != null && lit in tabs) Box(Modifier.offset { IntOffset(x, 0) }.width(with(density) { w.toDp() }).height(42.dp).clip(RoundedCornerShape(100.dp)).background(K.text))
                Row {
                    for (t in tabs) {
                        val active = t == lit
                        Pressable(Modifier.onGloballyPositioned { pos[t] = it.positionInParent().x.toInt() to it.size.width }.pointerInput(t) {
                            awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Enter) over = t else if (e.type == PointerEventType.Exit && over == t) over = null } }
                        }, lift = 1.04f, onClick = { onSelect(t) }) {
                            Row(Modifier.height(42.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Pop(active) { Icon(t.ic, if (active) K.bg else dockText, 20.dp) }
                                Spacer(Modifier.width(8.dp))
                                Txt(t.label, T.body(if (active) K.bg else dockText).copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 1)
                            }
                        }
                    }
                }
            }
        } }
        Spacer(Modifier.weight(1f))
        DockSearch(query, onQuery)
        Spacer(Modifier.width(10.dp))
        GlassPill(padding = androidx.compose.foundation.layout.PaddingValues(5.dp)) {
            Pressable(onClick = { onSelect(Tab.Settings) }, lift = 1.08f) { Box(Modifier.padding(horizontal = 5.dp, vertical = 3.dp)) { Avatar(profileName, 34.dp) } }
        }
        Spacer(Modifier.width(128.dp)) // the window buttons sit in the corner: keep the dock clear of them
    }
}

/** the search bar of the top dock: a round button that opens up into a field while you use it */
@Composable
private fun DockSearch(query: String, onQuery: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var hadFocus by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val width by animateDpAsState(if (open || query.isNotEmpty()) 320.dp else 54.dp, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
    LaunchedEffect(open) { if (open) runCatching { focus.requestFocus() } }
    Row(
        Modifier.width(width).height(52.dp).dockGlass(RoundedCornerShape(100.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { open = true }.padding(horizontal = 17.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.SEARCH, K.text, 20.dp)
        if (open || query.isNotEmpty()) {
            Box(Modifier.weight(1f).padding(start = 10.dp)) {
                if (query.isEmpty()) Txt("Search movies and series", T.body(Color(0x99F1EFEA)), maxLines = 1)
                BasicTextField(
                    query, onQuery, Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { if (it.isFocused) hadFocus = true else if (hadFocus && query.isEmpty()) { hadFocus = false; open = false } },
                    singleLine = true, textStyle = T.body(), cursorBrush = SolidColor(K.accent),
                )
            }
            if (query.isNotEmpty()) Pressable(onClick = { onQuery("") }) { Icon(Ic.CLOSE, dockText, 16.dp) }
        }
    }
}

/** the icon of the page you open springs up */
@Composable
private fun Pop(active: Boolean, content: @Composable () -> Unit) {
    val s by animateFloatAsState(if (active) 1.18f else 1f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMediumLow))
    Box(Modifier.scale(s)) { content() }
}

/** Phones: one glass pill at the bottom, icon + name on every page, and a highlight that glides under the page you are on. */
@Composable
fun BottomDock(current: Tab, profileName: String, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val tabs = Tab.entries
    val cell = 64.dp
    var drag by remember { mutableStateOf<Int?>(null) } // the tab under a sliding finger
    val lit = drag?.let { tabs[it] } ?: current
    val x by animateDpAsState(cell * tabs.indexOf(lit), spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow))
    Box(modifier.padding(bottom = 16.dp)) {
        Box(Modifier.dockGlass(RoundedCornerShape(100.dp)).liquid().padding(6.dp)) {
            Box(Modifier.offset(x = x).size(cell, 56.dp).clip(RoundedCornerShape(100.dp)).background(K.text))
            Row(Modifier.pointerInput(current) {
                fun at(px: Float) = (px / cell.toPx()).toInt().coerceIn(0, tabs.lastIndex)
                detectHorizontalDragGestures(
                    onDragStart = { drag = at(it.x) },
                    onDragEnd = { drag?.let { onSelect(tabs[it]) }; drag = null },
                    onDragCancel = { drag = null },
                ) { change, _ -> drag = at(change.position.x) }
            }) {
                for (t in tabs) {
                    val active = t == lit
                    Pressable(Modifier.width(cell).height(56.dp), lift = 1.06f, onClick = { onSelect(t) }) {
                        Column(Modifier.width(cell).height(56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Pop(active) { if (t == Tab.Settings) Avatar(profileName, 22.dp) else Icon(t.ic, if (active) K.bg else dockText, 22.dp) }
                            Spacer(Modifier.height(3.dp))
                            Txt(t.label, T.tiny(if (active) K.bg else dockText), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
