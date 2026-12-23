// The "Discover" row of LastStats (DiscoverSection: CarouselRow, DesktopStrip, ArrowButton), for any kind of item.
package com.picochat.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.carousel.CarouselItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.picochat.app.core.platformKey
import com.picochat.app.ui.theme.m3Clickable
import kotlinx.coroutines.launch

/** Side of the covers of an [M3CarouselRow] in a space [width] wide: on phones the large item is about half of it. */
internal fun coverSize(width: Dp, strip: Boolean): Dp = if (strip) 172.dp else (minOf(width, 640.dp) * 0.52f).coerceAtMost(240.dp)

/** Computers get the strip with arrows: a mouse cannot swipe a carousel. */
@Composable
internal fun carouselIsStrip(width: Dp): Boolean {
    val touch = remember { platformKey().let { it.startsWith("android") || it.startsWith("ios") } }
    return !touch || width >= 840.dp
}

/**
 * A row of square covers with a text under each. Phones: the Material 3 multi-browse carousel (large cover,
 * smaller ones beside it). Computers and wide screens: a strip with arrows.
 *
 * [cover] fills the square, [badges] is drawn on it and belongs to fully open items only, [caption] goes under it.
 * A new [group] starts the row again at its first item.
 */
@Composable
fun <T> M3CarouselRow(
    items: List<T>,
    onTap: (T) -> Unit,
    modifier: Modifier = Modifier,
    group: Any = Unit,
    itemKey: (T) -> Any,
    cover: @Composable BoxScope.(T) -> Unit,
    badges: @Composable BoxScope.(T) -> Unit,
    caption: @Composable (T) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val strip = carouselIsStrip(maxWidth)
        val side = coverSize(maxWidth, strip)
        key(group) {
            if (strip) {
                Strip(items, side, itemKey) { item ->
                    Column(Modifier.width(side).m3Clickable(onClick = { onTap(item) })) {
                        Box(Modifier.size(side).clip(RoundedCornerShape(CarouselCorner))) {
                            cover(item)
                            badges(item)
                        }
                        Box(Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)) { caption(item) }
                    }
                }
            } else {
                M3BrowseCarousel(items, side) { item, _ ->
                    Column(Modifier.fillMaxWidth().m3Clickable(onClick = { onTap(item) })) {
                        CarouselTile({ cover(item) }, { badges(item) })
                        CarouselCaption { caption(item) }
                    }
                }
            }
        }
    }
}

/** [CarouselCover] for something drawn instead of a picture: it stays in the middle of the part that shows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CarouselItemScope.CarouselTile(cover: @Composable BoxScope.() -> Unit, badges: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val side = maxWidth
        val px = with(LocalDensity.current) { side.toPx() }
        val info = carouselItemDrawInfo
        // The badges can hold a button: they leave the small items for good, an invisible button must not be tapped.
        val open by remember(info, px) { derivedStateOf { px > 0f && info.maskRect.width / px >= 0.9f } }
        Box(Modifier.size(side).maskClip(RoundedCornerShape(CarouselCorner))) {
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = info.maskRect.center.x - size.width / 2 }, content = cover)
            if (open) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val t = ((info.maskRect.width / px - 0.9f) / 0.1f).coerceIn(0f, 1f)
                        alpha = t
                        scaleX = 0.85f + 0.15f * t
                        scaleY = scaleX
                        transformOrigin = TransformOrigin(1f, 0f)
                    },
                    content = badges,
                )
            }
        }
    }
}

@Composable
private fun <T> Strip(items: List<T>, side: Dp, itemKey: (T) -> Any, tile: @Composable (T) -> Unit) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { ((side + 12.dp) * 3).toPx() }
    Box(Modifier.fillMaxWidth()) {
        // Inset window with rounded ends (as in Metrolist): the covers stop at the margin, never at the edge
        LazyRow(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp)),
            state = listState,
        ) {
            items(items, key = itemKey) { Box(Modifier.padding(end = 12.dp)) { tile(it) } }
        }
        val canBack by remember { derivedStateOf { listState.canScrollBackward } }
        val canForward by remember { derivedStateOf { listState.canScrollForward } }
        // Halfway up the covers, not the covers with their text
        val y = side / 2 - 18.dp
        if (canBack) ArrowButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, Modifier.padding(start = 4.dp).offset(y = y)) {
            scope.launch { listState.animateScrollBy(-step) }
        }
        if (canForward) ArrowButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, Modifier.align(Alignment.TopEnd).padding(end = 4.dp).offset(y = y)) {
            scope.launch { listState.animateScrollBy(step) }
        }
    }
}

@Composable
private fun ArrowButton(icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier.size(36.dp).clip(CircleShape).background(scheme.surfaceContainerHighest.copy(alpha = 0.92f)).m3Clickable(onClick = onClick, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = scheme.onSurface, modifier = Modifier.size(22.dp))
    }
}
