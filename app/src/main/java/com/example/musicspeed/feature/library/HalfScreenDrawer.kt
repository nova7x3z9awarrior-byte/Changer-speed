package com.example.musicspeed.feature.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicspeed.core.ui.TrackArtworkBox
import com.example.musicspeed.feature.DrawerSection
import com.example.musicspeed.playback.MiniPlayerState
import com.example.ui.theme.ChakraPetchFontFamily
import com.example.ui.theme.LocalStudioThemeExtras
import kotlin.math.abs

/**
 * Zero-recomposition state holder for continuous drawer edge dragging & spring settlement.
 * Drag progress updates mutate [dragFraction] synchronously without per-frame coroutine allocations,
 * and UI modifiers read [currentProgress] exclusively during draw / graphicsLayer phases.
 */
@Stable
class DrawerMotionState(
    initialOpen: Boolean = false
) {
    val animatable = Animatable(if (initialOpen) 1f else 0f)
    var dragFraction by mutableFloatStateOf(Float.NaN)
        private set
    var isVisible by mutableStateOf(initialOpen)
        private set
    var drawerWidthPx: Float = 720f

    fun currentProgress(): Float {
        val override = dragFraction
        return if (override.isNaN()) animatable.value else override
    }

    fun setDragAccumulated(accumX: Float) {
        isVisible = true
        val width = drawerWidthPx.coerceAtLeast(300f)
        dragFraction = (accumX / width).coerceIn(0f, 1f)
    }

    fun updateDragDelta(dx: Float) {
        isVisible = true
        val width = drawerWidthPx.coerceAtLeast(300f)
        val base = currentProgress()
        dragFraction = (base + dx / width).coerceIn(0f, 1f)
    }

    suspend fun settleTo(open: Boolean, velocityX: Float = 0f, animate: Boolean = true) {
        val current = currentProgress().coerceIn(0f, 1f)
        dragFraction = Float.NaN
        if (!animate) {
            isVisible = open
            animatable.snapTo(if (open) 1f else 0f)
            return
        }
        if (abs(animatable.value - current) > 0.0005f) {
            animatable.snapTo(current)
        }
        val width = drawerWidthPx.coerceAtLeast(300f)
        val normalizedVel = (velocityX / width).coerceIn(-6f, 6f)
        if (open) {
            isVisible = true
            animatable.animateTo(
                targetValue = 1f,
                initialVelocity = normalizedVel,
                animationSpec = spring(
                    dampingRatio = 0.88f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        } else {
            animatable.animateTo(
                targetValue = 0f,
                initialVelocity = normalizedVel,
                animationSpec = spring(
                    dampingRatio = 0.90f,
                    stiffness = Spring.StiffnessMedium
                )
            )
            isVisible = false
        }
    }
}

/**
 * Left-side full-height (~half-width) navigation drawer overlay driven via [progressProvider] (0f..1f).
 * Progress is read only inside drawBehind/graphicsLayer so opening, dragging, and closing trigger
 * zero per-frame recompositions.
 */
@Composable
fun HalfScreenNavigationOverlay(
    visible: Boolean = false,
    progressProvider: () -> Float = { if (visible) 1f else 0f },
    selectedSection: DrawerSection,
    miniPlayer: MiniPlayerState,
    onDismiss: () -> Unit,
    onDragDelta: ((Float) -> Unit)? = null,
    onDragEnd: ((velocityX: Float) -> Unit)? = null,
    onDrawerWidthMeasured: ((Float) -> Unit)? = null,
    onSelectSection: (DrawerSection) -> Unit,
    onOpenRecorder: () -> Unit,
    onOpenAudioPicker: () -> Unit,
    onScanDevice: () -> Unit,
    onAddFolder: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlayer: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onTogglePlay: () -> Unit = {}
) {
    if (!visible && progressProvider() <= 0.002f) return

    val scrimInteractionSource = remember { MutableInteractionSource() }

    Box(modifier = Modifier.fillMaxSize()) {
        // Proportionally dimmed right-side scrim (tappable & swipeable to dismiss; draw-phase alpha)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val p = progressProvider().coerceIn(0f, 1f)
                    if (p > 0.001f) {
                        drawRect(Color.Black.copy(alpha = 0.62f * p))
                    }
                }
                .pointerInput(onDragDelta, onDragEnd, onDismiss) {
                    val touchSlop = viewConfiguration.touchSlop * 0.6f
                    val velocityTracker = VelocityTracker()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        velocityTracker.resetTracking()
                        velocityTracker.addPosition(down.uptimeMillis, down.position)
                        var totalDx = 0f
                        var totalDy = 0f
                        var locked = false
                        var pointerId = down.id

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                                ?: event.changes.firstOrNull()
                                ?: break
                            pointerId = change.id

                            if (!change.pressed) {
                                if (locked) {
                                    val velX = velocityTracker.calculateVelocity().x
                                    if (onDragEnd != null) {
                                        onDragEnd(velX)
                                    } else if (totalDx < -64f || velX < -220f) {
                                        onDismiss()
                                    }
                                }
                                break
                            }

                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y

                            if (!locked) {
                                if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                                    if (abs(totalDx) > abs(totalDy) * 1.1f) {
                                        locked = true
                                        change.consume()
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        onDragDelta?.invoke(totalDx)
                                    } else {
                                        break
                                    }
                                }
                            } else {
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                onDragDelta?.invoke(delta.x)
                            }
                        }
                    }
                }
                .clickable(
                    interactionSource = scrimInteractionSource,
                    indication = null,
                    onClick = onDismiss
                )
                .testTag("drawer_scrim")
        )

        val extras = LocalStudioThemeExtras.current
        val drawerSurface = extras.drawerBg
        val track = miniPlayer.currentTrack

        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(0.62f)
                .widthIn(min = 244.dp, max = 312.dp)
                .onSizeChanged { sz ->
                    if (sz.width > 0) onDrawerWidthMeasured?.invoke(sz.width.toFloat())
                }
                .graphicsLayer {
                    val p = progressProvider().coerceIn(0f, 1f)
                    translationX = -size.width * (1f - p)
                }
                .pointerInput(onDragDelta, onDragEnd, onDismiss) {
                    val touchSlop = viewConfiguration.touchSlop * 0.65f
                    val velocityTracker = VelocityTracker()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        velocityTracker.resetTracking()
                        velocityTracker.addPosition(down.uptimeMillis, down.position)
                        var totalDx = 0f
                        var totalDy = 0f
                        var locked = false
                        var pointerId = down.id

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                                ?: event.changes.firstOrNull()
                                ?: break
                            pointerId = change.id

                            if (!change.pressed) {
                                if (locked) {
                                    val velX = velocityTracker.calculateVelocity().x
                                    if (onDragEnd != null) {
                                        val effectiveOpen = velX > 100f || (velX >= -220f && progressProvider() >= 0.35f)
                                        if (effectiveOpen) {
                                            onDragEnd(velX.coerceAtLeast(350f))
                                        } else {
                                            onDragEnd(velX)
                                        }
                                    } else if (totalDx < -64f || velX < -220f) {
                                        onDismiss()
                                    }
                                }
                                break
                            }

                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y

                            if (!locked) {
                                if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                                    val canIntercept = (totalDx < 0f || progressProvider() < 0.99f) &&
                                        abs(totalDx) > abs(totalDy) * 1.15f
                                    if (canIntercept) {
                                        locked = true
                                        change.consume()
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        onDragDelta?.invoke(totalDx)
                                    } else {
                                        // Allow vertical menu scrolling inside the drawer without interference
                                        break
                                    }
                                }
                            } else {
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                onDragDelta?.invoke(delta.x)
                            }
                        }
                    }
                }
                .background(drawerSurface)
                .testTag("half_screen_drawer")
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .navigationBarsPadding()
            ) {
                // Full-bleed Top Song Thumbnail Header with Shade-In Gradient + Title & Artist
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(216.dp)
                        .clickable(enabled = track != null) {
                            onDismiss()
                            onOpenPlayer()
                        }
                        .testTag("drawer_now_playing_header")
                ) {
                    TrackArtworkBox(
                        uriString = track?.uriString,
                        albumId = track?.albumId ?: 0L,
                        lastModifiedMs = track?.lastModifiedMs ?: 0L,
                        albumName = track?.album ?: "",
                        cornerRadius = 0.dp,
                        isActive = track != null,
                        fallbackIcon = Icons.Rounded.MusicNote,
                        targetPxOverride = 256,
                        fillContainer = true
                    )

                    // Single-pass top protective gradient + bottom shade-in blend cached in drawWithCache
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val topH = 72.dp.toPx().coerceAtMost(size.height)
                                val topBrush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.42f),
                                        Color.Transparent
                                    ),
                                    startY = 0f,
                                    endY = topH
                                )
                                val bottomBrush = Brush.verticalGradient(
                                    0.0f to Color.Transparent,
                                    0.35f to Color.Transparent,
                                    0.74f to drawerSurface.copy(alpha = 0.78f),
                                    1.0f to drawerSurface,
                                    startY = 0f,
                                    endY = size.height
                                )
                                onDrawBehind {
                                    drawRect(
                                        brush = topBrush,
                                        size = androidx.compose.ui.geometry.Size(size.width, topH)
                                    )
                                    drawRect(brush = bottomBrush)
                                }
                            }
                    )

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = track?.title ?: "Music Speed",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = if (track == null) ChakraPetchFontFamily else MaterialTheme.typography.titleMedium.fontFamily,
                                fontSize = (16f * extras.fontSizeScale).sp,
                                fontWeight = if (track == null) FontWeight.Bold else FontWeight.SemiBold
                            ),
                            color = if (track == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("drawer_header_title")
                        )
                        Text(
                            text = track?.artist?.ifBlank { "<unknown artist>" } ?: "No song selected",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = (12.5f * extras.fontSizeScale).sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("drawer_header_artist")
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                // Scrollable Navigation Items starting directly with Library
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    DrawerMenuRow(
                        label = "Library",
                        icon = Icons.Rounded.LibraryMusic,
                        selected = selectedSection == DrawerSection.LIBRARY,
                        testTag = "drawer_item_library",
                        onClick = {
                            onSelectSection(DrawerSection.LIBRARY)
                            onDismiss()
                        }
                    )
                    DrawerMenuRow(
                        label = "Folders",
                        icon = Icons.Rounded.Folder,
                        selected = selectedSection == DrawerSection.FOLDERS,
                        testTag = "drawer_item_folders",
                        onClick = {
                            onSelectSection(DrawerSection.FOLDERS)
                            onDismiss()
                        }
                    )
                    DrawerMenuRow(
                        label = "Playlists",
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        selected = selectedSection == DrawerSection.PLAYLISTS,
                        testTag = "drawer_item_playlists",
                        onClick = {
                            onSelectSection(DrawerSection.PLAYLISTS)
                            onDismiss()
                        }
                    )
                    DrawerMenuRow(
                        label = "Audio Recorder",
                        icon = Icons.Rounded.Mic,
                        selected = false,
                        testTag = "drawer_item_recorder",
                        onClick = {
                            onDismiss()
                            onOpenRecorder()
                        }
                    )
                    DrawerMenuRow(
                        label = "Audio Picker",
                        icon = Icons.Rounded.AudioFile,
                        selected = false,
                        testTag = "drawer_item_audio_picker",
                        onClick = {
                            onDismiss()
                            onOpenAudioPicker()
                        }
                    )
                    DrawerMenuRow(
                        label = "Scan Device Library",
                        icon = Icons.Rounded.Refresh,
                        selected = false,
                        testTag = "drawer_item_scan",
                        onClick = {
                            onDismiss()
                            onScanDevice()
                        }
                    )
                    DrawerMenuRow(
                        label = "Add Music Folder",
                        icon = Icons.Rounded.CreateNewFolder,
                        selected = false,
                        testTag = "drawer_item_add_folder",
                        onClick = {
                            onDismiss()
                            onAddFolder()
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
                    )

                    DrawerMenuRow(
                        label = "Settings",
                        icon = Icons.Rounded.Settings,
                        selected = false,
                        testTag = "drawer_item_settings",
                        onClick = {
                            onDismiss()
                            onOpenSettings()
                        }
                    )
                }
            }

            // Crisp right-edge separator
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(1.dp)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
            )
        }
    }
}

@Composable
private fun DrawerMenuRow(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val extras = LocalStudioThemeExtras.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val bodyLarge = MaterialTheme.typography.bodyLarge
    val labelStyle = remember(bodyLarge, extras.fontSizeScale, selected, primaryColor, onSurfaceColor) {
        bodyLarge.copy(
            color = if (selected) primaryColor else onSurfaceColor,
            fontSize = (14.5f * extras.fontSizeScale).sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .drawBehind {
                if (selected) {
                    val r = 10.dp.toPx()
                    drawRoundRect(
                        color = extras.accentTint,
                        cornerRadius = CornerRadius(r, r)
                    )
                }
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) primaryColor else onSurfaceVariantColor,
            modifier = Modifier.size(20.dp)
        )
        BasicText(
            text = label,
            style = labelStyle,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
