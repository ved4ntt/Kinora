package app.kinora.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Tab(val label: String, val ic: Ic) {
    Home("Home", Ic.HOME),
    Explore("Explore", Ic.COMPASS),
    Search("Search", Ic.SEARCH),
    Library("Library", Ic.LIBRARY),
    Settings("Settings", Ic.SETTINGS),
}

@Composable
fun Avatar(name: String, size: Dp = 32.dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF4CC3AE), Color(0xFF2B6F8F)))),
        contentAlignment = Alignment.Center,
    ) { Txt((name.trim().firstOrNull() ?: 'K').uppercase(), T.tiny(Color(0xFF04100E))) }
}

/** Windows / wide screens: two floating glass pills at the top. The active item opens up into icon + name with a spring. */
@Composable
fun TopDock(current: Tab, profileName: String, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 16.dp, start = 24.dp, end = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassPill {
            for (t in listOf(Tab.Home, Tab.Explore, Tab.Search, Tab.Library)) DockItem(t.ic, t.label, current == t) { onSelect(t) }
        }
        Spacer(Modifier.weight(1f))
        GlassPill {
            DockItem(Tab.Settings.ic, Tab.Settings.label, current == Tab.Settings) { onSelect(Tab.Settings) }
            Pressable(onClick = { onSelect(Tab.Settings) }) { Box(Modifier.padding(horizontal = 6.dp)) { Avatar(profileName, 34.dp) } }
        }
    }
}

@Composable
private fun DockItem(ic: Ic, label: String, active: Boolean, onClick: () -> Unit) {
    Pressable(onClick = onClick, lift = 1.05f) {
        Row(
            Modifier.height(44.dp).clip(RoundedCornerShape(100.dp))
                .background(if (active) Color(0x24FFFFFF) else Color.Transparent)
                .animateContentSize(spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow))
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ic, if (active) K.text else K.muted, 22.dp)
            AnimatedVisibility(active, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                Txt(label, T.body(), Modifier.padding(start = 9.dp), maxLines = 1)
            }
        }
    }
}

/** Phones: one floating glass pill at the bottom; a glass "lens" slides under the selected icon. */
@Composable
fun BottomDock(current: Tab, profileName: String, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val tabs = listOf(Tab.Home, Tab.Explore, Tab.Search, Tab.Library, Tab.Settings)
    val cell = 58.dp
    val x by animateDpAsState(cell * tabs.indexOf(current), spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
    Box(modifier.padding(bottom = 18.dp)) {
        Box(Modifier.glass(RoundedCornerShape(100.dp)).padding(6.dp)) {
            Box(Modifier.offset(x = x).size(cell, 54.dp).clip(RoundedCornerShape(100.dp)).background(Color(0x2AFFFFFF)))
            Row(horizontalArrangement = Arrangement.Start) {
                for (t in tabs) {
                    Pressable(Modifier.width(cell).height(54.dp), lift = 1.06f, onClick = { onSelect(t) }) {
                        Box(Modifier.width(cell).height(54.dp), contentAlignment = Alignment.Center) {
                            if (t == Tab.Settings) Avatar(profileName, 28.dp) else Icon(t.ic, if (current == t) K.text else K.muted, 24.dp)
                        }
                    }
                }
            }
        }
    }
}
