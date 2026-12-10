package app.kinora.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kinora.core.Clock
import app.kinora.core.MetaPreview
import app.kinora.core.ProgressEntry
import coil3.compose.AsyncImage

/** Click target with the hover lift (Windows) and press dip (touch) every card and button shares. */
@Composable
fun Pressable(modifier: Modifier = Modifier, lift: Float = 1.03f, onClick: () -> Unit, content: @Composable () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(
        if (pressed) 0.96f else if (hovered) lift else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
    )
    Box(
        modifier.graphicsLayer { scaleX = s; scaleY = s }.hoverable(src).clickable(interactionSource = src, indication = null, onClick = onClick),
    ) { content() }
}

@Composable
fun Img(url: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    Box(modifier.background(K.surface)) {
        if (!url.isNullOrBlank()) AsyncImage(model = url, contentDescription = null, contentScale = scale, modifier = Modifier.fillMaxSize())
    }
}

/** the white pill every primary action uses: Play, Resume, Sign in */
@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, icon: Ic? = null, onClick: () -> Unit) {
    Pressable(modifier, lift = 1.02f, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(100.dp)).background(Color(0xFFF4F2EE)).padding(horizontal = 26.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) { Icon(icon, K.bg, 20.dp); Spacer(Modifier.width(10.dp)) }
            Txt(text, T.button(), maxLines = 1)
        }
    }
}

@Composable
fun GlassButton(ic: Ic, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 46.dp, tint: Color = K.text) {
    Pressable(modifier, onClick = onClick) {
        Box(Modifier.size(size).glass(RoundedCornerShape(100.dp), 0.9f, blur = 18.dp), contentAlignment = Alignment.Center) { Icon(ic, tint, size * 0.46f) }
    }
}

@Composable
fun ImdbChip(rating: String?) {
    if (rating.isNullOrBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.clip(RoundedCornerShape(4.dp)).background(K.imdb).padding(horizontal = 5.dp, vertical = 1.dp)) { Txt("IMDb", T.tiny(Color.Black)) }
        Txt(rating, T.small(K.imdb))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Txt(text, T.title(), modifier.padding(bottom = 12.dp))

@Composable
fun PosterCard(m: MetaPreview, width: Dp, onClick: () -> Unit) {
    Pressable(Modifier.width(width), onClick = onClick) {
        Column {
            Img(m.poster ?: m.background, Modifier.width(width).aspectRatio(2f / 3f).clip(RoundedCornerShape(K.RADIUS_CARD.dp)))
            Spacer(Modifier.height(8.dp))
            Txt(m.name, T.small(K.text), Modifier.padding(horizontal = 2.dp), maxLines = 1)
        }
    }
}

/** Continue Watching card: wide artwork, time left, progress line */
@Composable
fun WideCard(e: ProgressEntry, width: Dp, onClick: () -> Unit) {
    Pressable(Modifier.width(width), onClick = onClick) {
        Box(Modifier.width(width).aspectRatio(16f / 9f).clip(RoundedCornerShape(K.RADIUS_CARD.dp))) {
            Img(e.poster, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))))
            Box(Modifier.align(Alignment.TopEnd).padding(10.dp).glass(RoundedCornerShape(8.dp), 0.8f, blur = 12.dp).padding(horizontal = 8.dp, vertical = 4.dp)) {
                Txt(Clock.left(e.position, e.duration), T.tiny(K.text))
            }
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                Txt(e.name, T.heading(), maxLines = 1)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x40FFFFFF))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(e.fraction).background(K.accent))
                }
            }
        }
    }
}

@Composable
fun Empty(text: String, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) { Txt(text, T.body(K.muted)) }
