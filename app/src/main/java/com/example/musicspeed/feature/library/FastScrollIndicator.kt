package com.example.musicspeed.feature.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Ultra-lightweight right-edge fast-scroll bar with zero scroll-frame or animation recompositions:
 * - Reads LazyListState scroll metrics and Animatable alpha/width exclusively inside drawBehind
 * - Uses a single pointerInput awaitEachGesture block to handle both tap jumps and drag scrubbing
 * - Uses a slim 20dp right-edge hit target so it never collides with track row 3-dot buttons
 */
@Composable
fun BoxScope.LazyListFastScrollbar(
    listState: LazyListState,
    itemCount: Int
) {
    if (itemCount <= 12) return

    val density = LocalDensity.current
    val itemCountState = rememberUpdatedState(itemCount)
    val viewportHeightPx = remember { mutableIntStateOf(0) }
    val isDragging = remember { mutableStateOf(false) }
    val dragFraction = remember { mutableFloatStateOf(0f) }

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
    val thumbRightPadPx = with(density) { 3.dp.toPx() }
    val normalWidthPx = with(density) { 4.dp.toPx() }
    val dragWidthPx = with(density) { 6.dp.toPx() }
    val trackWidthPx = with(density) { 2.dp.toPx() }

    val overlayAlpha = remember { Animatable(0f) }
    val thumbWidth = remember(normalWidthPx) { Animatable(normalWidthPx) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress || isDragging.value }
            .distinctUntilChanged()
            .collectLatest { active ->
                if (active) {
                    overlayAlpha.animateTo(1f, animationSpec = tween(120))
                } else {
                    delay(1100L)
                    overlayAlpha.animateTo(0f, animationSpec = tween(280))
                }
            }
    }

    LaunchedEffect(normalWidthPx, dragWidthPx) {
        snapshotFlow { isDragging.value }
            .distinctUntilChanged()
            .collectLatest { dragging ->
                thumbWidth.animateTo(
                    targetValue = if (dragging) dragWidthPx else normalWidthPx,
                    animationSpec = tween(100)
                )
            }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .width(20.dp)
            .onSizeChanged { viewportHeightPx.intValue = it.height }
            .pointerInput(listState) {
                fun jumpToY(y: Float) {
                    val h = viewportHeightPx.intValue
                    val count = itemCountState.value
                    if (h <= 0 || count <= 1) return
                    val usable = (h.toFloat() - verticalPadPx * 2f - thumbHeightPx).coerceAtLeast(1f)
                    val frac = ((y - verticalPadPx - thumbHeightPx * 0.5f) / usable).coerceIn(0f, 1f)
                    dragFraction.floatValue = frac
                    val target = (frac * (count - 1)).roundToInt().coerceIn(0, count - 1)
                    scrollTargets.trySend(target)
                }

                val touchSlop = viewConfiguration.touchSlop * 0.5f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var dragged = false
                    var pointerId = down.id
                    var startY = down.position.y

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId }
                            ?: event.changes.firstOrNull()
                            ?: break
                        pointerId = change.id

                        if (!change.pressed) {
                            if (!dragged) {
                                jumpToY(change.position.y)
                            }
                            isDragging.value = false
                            break
                        }

                        val dy = change.position.y - startY
                        if (!dragged && abs(dy) > touchSlop) {
                            dragged = true
                            isDragging.value = true
                            change.consume()
                            jumpToY(change.position.y)
                        } else if (dragged) {
                            change.consume()
                            jumpToY(change.position.y)
                        }
                    }
                }
            }
            .drawBehind {
                val alpha = overlayAlpha.value
                if (alpha <= 0.01f) return@drawBehind
                val count = itemCountState.value
                val dragging = isDragging.value
                val usable = (size.height - verticalPadPx * 2f - thumbHeightPx).coerceAtLeast(1f)
                val fraction = if (dragging) {
                    dragFraction.floatValue
                } else {
                    val info = listState.layoutInfo
                    val visibleCount = info.visibleItemsInfo.size.coerceAtLeast(1)
                    val totalScrollable = (count - visibleCount).coerceAtLeast(1)
                    val firstIdx = listState.firstVisibleItemIndex.coerceIn(0, totalScrollable)
                    val firstSize = info.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
                    val sub = (listState.firstVisibleItemScrollOffset.toFloat() / firstSize.toFloat()).coerceIn(0f, 1f)
                    ((firstIdx.toFloat() + sub) / totalScrollable.toFloat()).coerceIn(0f, 1f)
                }

                if (dragging) {
                    val trackX = size.width - thumbRightPadPx - normalWidthPx * 0.5f - trackWidthPx * 0.5f
                    drawRect(
                        color = trackColor.copy(alpha = 0.22f * alpha),
                        topLeft = Offset(trackX, verticalPadPx),
                        size = Size(trackWidthPx, size.height - verticalPadPx * 2f)
                    )
                }

                val tw = thumbWidth.value
                val topY = verticalPadPx + fraction * usable
                val leftX = size.width - thumbRightPadPx - tw
                val radius = tw * 0.5f
                drawRoundRect(
                    color = primaryColor.copy(alpha = alpha),
                    topLeft = Offset(leftX, topY),
                    size = Size(tw, thumbHeightPx),
                    cornerRadius = CornerRadius(radius, radius)
                )
            }
            .testTag("fast_scroll_thumb")
    )
}
