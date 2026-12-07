package com.example.musicspeed.feature.library

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Slim right-edge fast-scroll bar with draggable pill thumb and zero popup preview overhead.
 * Uses a single conflated scroll-request channel to avoid allocating coroutines per drag frame,
 * auto-hides smoothly when idle, and never interferes with list item taps or horizontal swiping.
 */
@Composable
fun BoxScope.LazyListFastScrollbar(
    listState: LazyListState,
    itemCount: Int
) {
    if (itemCount <= 12) return

    val density = LocalDensity.current
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var showOverlay by remember { mutableStateOf(false) }

    val scrollTargets = remember(listState) { Channel<Int>(Channel.CONFLATED) }

    LaunchedEffect(listState) {
        var lastDispatched = -1
        for (target in scrollTargets) {
            if (target != lastDispatched) {
                lastDispatched = target
                listState.scrollToItem(target)
            }
        }
    }

    val thumbHeightPx = with(density) { 42.dp.toPx() }
    val verticalPadPx = with(density) { 8.dp.toPx() }

    val scrollFraction by remember(itemCount) {
        derivedStateOf {
            val info = listState.layoutInfo
            val visibleCount = info.visibleItemsInfo.size.coerceAtLeast(1)
            val totalScrollable = (itemCount - visibleCount).coerceAtLeast(1)
            val firstIdx = listState.firstVisibleItemIndex.coerceIn(0, totalScrollable)
            val firstItemSize = info.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
            val subFraction = (listState.firstVisibleItemScrollOffset.toFloat() / firstItemSize.toFloat()).coerceIn(0f, 1f)
            ((firstIdx.toFloat() + subFraction) / totalScrollable.toFloat()).coerceIn(0f, 1f)
        }
    }

    val activeFraction = if (isDragging) dragFraction else scrollFraction

    LaunchedEffect(listState.isScrollInProgress, isDragging) {
        if (listState.isScrollInProgress || isDragging) {
            showOverlay = true
        } else {
            delay(1150L)
            showOverlay = false
        }
    }

    val overlayAlpha by animateFloatAsState(
        targetValue = if (showOverlay) 1f else 0f,
        animationSpec = tween(durationMillis = if (showOverlay) 140 else 320),
        label = "fast_scroll_alpha"
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (isDragging) 6.dp else 4.dp,
        animationSpec = tween(120),
        label = "fast_scroll_thumb_w"
    )

    val usableTravelPx = (viewportHeightPx.toFloat() - verticalPadPx * 2f - thumbHeightPx).coerceAtLeast(1f)
    val thumbTopPx = verticalPadPx + activeFraction * usableTravelPx

    Box(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .width(34.dp)
            .onSizeChanged { viewportHeightPx = it.height }
            .pointerInput(itemCount, viewportHeightPx) {
                detectTapGestures { offset ->
                    if (viewportHeightPx <= 0) return@detectTapGestures
                    val frac = ((offset.y - verticalPadPx - thumbHeightPx / 2f) / usableTravelPx).coerceIn(0f, 1f)
                    dragFraction = frac
                    showOverlay = true
                    val target = (frac * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
                    scrollTargets.trySend(target)
                }
            }
            .pointerInput(itemCount, viewportHeightPx) {
                detectDragGestures(
                    onDragStart = { startOffset ->
                        isDragging = true
                        showOverlay = true
                        if (viewportHeightPx > 0) {
                            val frac = ((startOffset.y - verticalPadPx - thumbHeightPx / 2f) / usableTravelPx).coerceIn(0f, 1f)
                            dragFraction = frac
                            val target = (frac * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
                            scrollTargets.trySend(target)
                        }
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onDrag = { change, _ ->
                        change.consume()
                        if (viewportHeightPx > 0) {
                            val frac = ((change.position.y - verticalPadPx - thumbHeightPx / 2f) / usableTravelPx).coerceIn(0f, 1f)
                            dragFraction = frac
                            val target = (frac * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
                            scrollTargets.trySend(target)
                        }
                    }
                )
            }
            .testTag("fast_scroll_thumb")
    ) {
        if (overlayAlpha > 0.01f) {
            if (isDragging) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 5.dp, top = 8.dp, bottom = 8.dp)
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f * overlayAlpha))
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(x = -with(density) { 4.dp.roundToPx() }, y = thumbTopPx.roundToInt()) }
                    .alpha(overlayAlpha)
                    .width(thumbWidth)
                    .height(42.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}
