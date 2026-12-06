package com.example.musicspeed.feature.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicspeed.core.ui.TrackArtworkBox
import com.example.musicspeed.feature.DrawerSection
import com.example.musicspeed.playback.MiniPlayerState
import kotlin.math.roundToInt

/**
 * Half-screen navigation drawer (~54% height) keeping Library visibly behind a dimmed scrim.
 * Supports outside tap and downward swipe to dismiss, plus pinned Currently Playing strip at bottom.
 */
@Composable
fun HalfScreenNavigationOverlay(
    visible: Boolean,
    selectedSection: DrawerSection,
    miniPlayer: MiniPlayerState,
    onDismiss: () -> Unit,
    onSelectSection: (DrawerSection) -> Unit,
    onOpenRecorder: () -> Unit,
    onOpenAudioPicker: () -> Unit,
    onScanDevice: () -> Unit,
    onAddFolder: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlayer: () -> Unit,
    onTogglePlay: () -> Unit
) {
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(visible) {
        if (!visible) dragOffsetY = 0f
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Dimmed scrim over visible Library background
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
                    .testTag("drawer_scrim")
            )

            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.56f)
                        .offset { IntOffset(0, dragOffsetY.roundToInt().coerceAtLeast(0)) }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    if (dragOffsetY > 120f) onDismiss()
                                    dragOffsetY = 0f
                                },
                                onDragCancel = { dragOffsetY = 0f },
                                onVerticalDrag = { change, dragAmount ->
                                    if (dragOffsetY > 0f || dragAmount > 0f) {
                                        change.consume()
                                        dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                                    }
                                }
                            )
                        }
                        .testTag("half_screen_drawer")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                    ) {
                        // Drag pill + compact title
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f))
                            )
                        }

                        // Scrollable organized menu options (Theme & Sort By removed from main drawer)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 2.dp),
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

                        // Compact Currently Playing footer at bottom of drawer
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        val track = miniPlayer.currentTrack
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 60.dp)
                                .clickable(enabled = track != null) {
                                    onDismiss()
                                    onOpenPlayer()
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("drawer_now_playing"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TrackArtworkBox(
                                uriString = track?.uriString,
                                albumId = track?.albumId ?: 0L,
                                size = 42.dp,
                                cornerRadius = 6.dp,
                                isActive = track != null
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = track?.title ?: "Nothing playing",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (track != null) {
                                        val stateLabel = when {
                                            miniPlayer.isLoadingTrack -> "Loading..."
                                            miniPlayer.isPlaying -> "Playing"
                                            else -> "Paused"
                                        }
                                        "${track.artist.ifBlank { "<unknown artist>" }} • $stateLabel"
                                    } else {
                                        "Select a song to start playback"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (track != null) {
                                IconButton(
                                    onClick = onTogglePlay,
                                    enabled = !miniPlayer.isLoadingTrack,
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        imageVector = if (miniPlayer.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (miniPlayer.isPlaying) "Pause" else "Play",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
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
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(21.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
