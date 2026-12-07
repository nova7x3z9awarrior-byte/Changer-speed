package com.example.musicspeed.feature.library

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicspeed.core.ui.AlbumArtCache
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Immutable
data class FastScrollPreviewItem(
    val title: String,
    val uriString: String? = null,
    val albumId: Long = 0L,
    val lastModifiedMs: Long = 0L
)

/**
 * Slim right-edge fast-scroll bar with draggable pill thumb and floating compact
 * thumbnail + title preview card that stays anchored beside the thumb during scroll/drag.
 * Auto-hides smoothly when idle and never interferes with list item taps or horizontal swiping.
 */
@Composable
fun BoxScope.LazyListFastScrollbar(
    listState: LazyListState,
    itemCount: Int,
    previewForIndex: (Int) -> FastScrollPreviewItem?
) {
    if (itemCount <= 12) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var showOverlay by remember { mutableStateOf(false) }

    val thumbHeightPx = with(density) { 42.dp.toPx() }
    val previewHeightPx = with(density) { 54.dp.toPx() }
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
    val activeIndex = ((activeFraction * (itemCount - 1)).roundToInt()).coerceIn(0, itemCount - 1)
    val previewItem = remember(activeIndex, itemCount, previewForIndex) {
        previewForIndex(activeIndex)
    }

    // Track user scrolling & auto-hide cleanly when idle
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
    val previewAlpha by animateFloatAsState(
        targetValue = if (isDragging || listState.isScrollInProgress) 1f else 0f,
        animationSpec = tween(durationMillis = if (isDragging || listState.isScrollInProgress) 120 else 280),
        label = "fast_scroll_preview_alpha"
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (isDragging) 6.dp else 4.dp,
        animationSpec = tween(120),
        label = "fast_scroll_thumb_w"
    )

    // Two-tier artwork lookup for floating preview (sync RAM cache + lightly debounced disk/decode on settle)
    val cachedThumb = remember(previewItem?.uriString, previewItem?.albumId, previewItem?.lastModifiedMs) {
        AlbumArtCache.getCachedThumbnail(
            uriString = previewItem?.uriString,
            albumId = previewItem?.albumId ?: 0L,
            targetPx = 144,
            lastModifiedMs = previewItem?.lastModifiedMs ?: 0L
        )
    }
    var asyncThumb by remember(previewItem?.uriString, previewItem?.albumId, previewItem?.lastModifiedMs) {
        mutableStateOf<ImageBitmap?>(null)
    }
    LaunchedEffect(previewItem?.uriString, previewItem?.albumId, previewItem?.lastModifiedMs, cachedThumb, showOverlay) {
        if (showOverlay && cachedThumb == null && previewItem != null && !previewItem.uriString.isNullOrBlank() &&
            !AlbumArtCache.isKnownMissing(
                previewItem.uriString,
                previewItem.albumId,
                targetPx = 144,
                lastModifiedMs = previewItem.lastModifiedMs
            )
        ) {
            // Brief debounce during high-velocity fling avoids wasted off-screen image decodes
            delay(38L)
            asyncThumb = AlbumArtCache.loadThumbnailBitmap(
                context = context,
                uriString = previewItem.uriString,
                albumId = previewItem.albumId,
                targetPx = 144,
                lastModifiedMs = previewItem.lastModifiedMs
            )
        }
    }

    val usableTravelPx = (viewportHeightPx.toFloat() - verticalPadPx * 2f - thumbHeightPx).coerceAtLeast(1f)
    val thumbTopPx = verticalPadPx + activeFraction * usableTravelPx
    val previewTopPx = (thumbTopPx + thumbHeightPx / 2f - previewHeightPx / 2f)
        .coerceIn(verticalPadPx, (viewportHeightPx.toFloat() - previewHeightPx - verticalPadPx).coerceAtLeast(verticalPadPx))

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
                    scope.launch { listState.scrollToItem(target) }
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
                            scope.launch { listState.scrollToItem(target) }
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
                            scope.launch { listState.scrollToItem(target) }
                        }
                    }
                )
            }
            .testTag("fast_scroll_thumb")
    ) {
        if (overlayAlpha > 0.01f) {
            // Subtle slim vertical guide track while dragging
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
            // Blue draggable thumb pill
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

    // Floating compact album art + title preview popup beside the right thumb
    if (previewAlpha > 0.02f && previewItem != null) {
        val displayImg = cachedThumb ?: asyncThumb
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline),
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(x = -with(density) { 26.dp.roundToPx() }, y = previewTopPx.roundToInt()) }
                .alpha(previewAlpha)
                .widthIn(min = 124.dp, max = 224.dp)
                .height(54.dp)
                .testTag("fast_scroll_preview")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    if (displayImg != null) {
                        Image(
                            bitmap = displayImg,
                            contentDescription = previewItem.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = previewItem.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
