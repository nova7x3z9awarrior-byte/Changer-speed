package com.example.musicspeed.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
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

/**
 * Left-side full-height (~half-width) navigation drawer overlay driven continuously by [progress] (0f..1f):
 * - Opens 1:1 with finger drag from the left edge and settles smoothly via spring physics
 * - Full-bleed album art (or centered music-note icon fallback) at top with vertical shade-in gradient
 * - Supports left-swipe anywhere on the drawer or outside-tap on dimmed scrim to dismiss cleanly
 */
@Composable
fun HalfScreenNavigationOverlay(
    visible: Boolean = false,
    progress: Float = if (visible) 1f else 0f,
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
    val clampedProgress = progress.coerceIn(0f, 1f)
    if (clampedProgress <= 0.002f) return

    var localDragAccumX by remember { mutableFloatStateOf(0f) }

    Box(modifier = Modifier.fillMaxSize()) {
        // Proportionally dimmed right-side scrim (tappable & swipeable to dismiss)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f * clampedProgress))
                .pointerInput(onDragDelta, onDragEnd) {
                    val velocityTracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            localDragAccumX = 0f
                            velocityTracker.resetTracking()
                        },
                        onDragEnd = {
                            val velX = velocityTracker.calculateVelocity().x
                            if (onDragEnd != null) {
                                onDragEnd(velX)
                            } else if (localDragAccumX < -80f || velX < -500f) {
                                onDismiss()
                            }
                            localDragAccumX = 0f
                        },
                        onDragCancel = {
                            onDragEnd?.invoke(0f)
                            localDragAccumX = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            localDragAccumX += dragAmount
                            onDragDelta?.invoke(dragAmount)
                        }
                    )
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .testTag("drawer_scrim")
        )

        val drawerSurface = MaterialTheme.colorScheme.surface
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
                    translationX = -size.width * (1f - clampedProgress)
                }
                .pointerInput(onDragDelta, onDragEnd) {
                    val velocityTracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            localDragAccumX = 0f
                            velocityTracker.resetTracking()
                        },
                        onDragEnd = {
                            val velX = velocityTracker.calculateVelocity().x
                            if (onDragEnd != null) {
                                onDragEnd(velX)
                            } else if (localDragAccumX < -80f || velX < -500f) {
                                onDismiss()
                            }
                            localDragAccumX = 0f
                        },
                        onDragCancel = {
                            onDragEnd?.invoke(0f)
                            localDragAccumX = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (dragAmount < 0f || localDragAccumX < 0f || clampedProgress < 1f) {
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                localDragAccumX += dragAmount
                                onDragDelta?.invoke(dragAmount)
                            }
                        }
                    )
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
                        cornerRadius = 0.dp,
                        isActive = track != null,
                        fallbackIcon = Icons.Rounded.MusicNote,
                        targetPxOverride = 512,
                        fillContainer = true
                    )

                    // Subtle top protective gradient for status bar icons
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(72.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.42f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )

                    // Shade-in effect at bottom blending artwork smoothly into drawer surface
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to Color.Transparent,
                                    0.35f to Color.Transparent,
                                    0.74f to drawerSurface.copy(alpha = 0.78f),
                                    1.0f to drawerSurface
                                )
                            )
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
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("drawer_header_title")
                        )
                        Text(
                            text = track?.artist?.ifBlank { "<unknown artist>" } ?: "No song selected",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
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
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 46.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 14.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
