package com.example.musicspeed.feature.library

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.musicspeed.core.ui.PlaylistCollageArtwork
import com.example.musicspeed.core.ui.TrackArtworkBox
import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.AppThemeMode
import com.example.musicspeed.domain.model.SortOrder
import com.example.musicspeed.feature.PlaylistUiModel
import com.example.musicspeed.feature.TrackDetailsUiState
import com.example.musicspeed.playback.RecorderStatus
import com.example.musicspeed.playback.RecorderUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SortOrderSheet(
    selectedOrder: SortOrder,
    onSelectOrder: (SortOrder) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = "Sort by",
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Normal),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 4.dp, bottom = 14.dp)
            )

            SortOrder.entries.forEach { order ->
                val selected = selectedOrder == order
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clickable {
                            onSelectOrder(order)
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                        .testTag("sort_option_${order.name.lowercase()}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = {
                            onSelectOrder(order)
                            onDismiss()
                        }
                    )
                    Text(
                        text = order.label,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    track: TrackEntity,
    isFavorite: Boolean,
    playlists: List<PlaylistUiModel>,
    onAddToFavorites: () -> Unit,
    onSelectPlaylist: (PlaylistUiModel) -> Unit,
    onCreateNewPlaylist: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 18.dp)
        ) {
            Text(
                text = "Add to Playlist",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
            )
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            // Favorites option
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clickable {
                        onAddToFavorites()
                        onDismiss()
                    }
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .testTag("add_to_favorites_destination"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Favorites", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (isFavorite) "Already in Favorites" else "Save to Favorites",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
            ) {
                items(playlists, key = { it.playlist.playlistId }) { pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clickable {
                                onSelectPlaylist(pl)
                                onDismiss()
                            }
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                            .testTag("select_playlist_${pl.playlist.playlistId}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        PlaylistCollageArtwork(tracks = pl.tracks, size = 44.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pl.playlist.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${pl.tracks.size} track(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clickable { showCreateDialog = true }
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .testTag("add_to_playlist_create_new"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddCircleOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Create New Playlist",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = "Create New Playlist",
            initialName = "",
            confirmLabel = "Create",
            onConfirm = { name ->
                onCreateNewPlaylist(name)
                showCreateDialog = false
                onDismiss()
            },
            onDismiss = { showCreateDialog = false }
        )
    }
}

@Composable
fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("Playlist name") },
                placeholder = { Text("My Playlist") },
                modifier = Modifier.fillMaxWidth().testTag("playlist_name_input")
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = text.trim()
                    if (trimmed.isNotEmpty()) onConfirm(trimmed)
                },
                modifier = Modifier.testTag("playlist_name_confirm")
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun TrackDetailsDialog(
    state: TrackDetailsUiState,
    onDismiss: () -> Unit
) {
    val t = state.track
    val d = state.details
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Song Details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DetailRow("Title", t.title)
                DetailRow("Artist", t.artist.ifBlank { "<unknown artist>" })
                DetailRow("Album", t.album.ifBlank { "<unknown album>" })
                DetailRow("Duration", FormatUtils.formatTimeMs(t.durationMs))
                DetailRow("File name", d?.fileName ?: t.title)
                DetailRow("Location", d?.fileLocation ?: t.folderPath.ifBlank { t.uriString })
                DetailRow("File size", FormatUtils.formatFileSize(t.sizeBytes))
                DetailRow("Format", t.format)
                val br = d?.bitrateBps ?: t.bitrateBps
                DetailRow("Bitrate", if (br > 0) "${br / 1000} kbps" else "Unavailable")
                val sr = d?.sampleRateHz ?: t.sampleRateHz
                DetailRow("Sample rate", if (sr > 0) "$sr Hz" else "Unavailable")
                if (state.isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun DeleteTrackConfirmationDialog(
    track: TrackEntity,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete from Device?") },
        text = {
            Text(
                "This will permanently delete \"${track.title}\" from your device storage. This action cannot be undone.",
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirmDelete,
                modifier = Modifier.testTag("confirm_delete_track")
            ) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    currentTheme: AppThemeMode,
    hiddenTracks: List<TrackEntity>,
    onSelectTheme: (AppThemeMode) -> Unit,
    onUnhideTrack: (TrackEntity) -> Unit,
    onScanLibrary: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Settings", style = MaterialTheme.typography.titleLarge)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            Text("Theme", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AppThemeMode.entries.forEach { mode ->
                    val selected = currentTheme == mode
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectTheme(mode) }
                            .testTag("settings_theme_${mode.name.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = mode.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Hidden Songs (${hiddenTracks.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                TextButton(onClick = onScanLibrary) {
                    Text("Rescan Device")
                }
            }

            if (hiddenTracks.isEmpty()) {
                Text(
                    text = "No hidden songs. Use a song's three-dot menu to hide tracks without deleting files.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                ) {
                    items(hiddenTracks, key = { it.id }) { track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TrackArtworkBox(track.uriString, track.albumId, size = 38.dp)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp)
                            ) {
                                Text(track.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                            TextButton(onClick = { onUnhideTrack(track) }) {
                                Text("Restore")
                            }
                        }
                    }
                }
            }

            Text(
                text = "Audio Engine: Signalsmith Stretch + 32-bit float Oboe/AudioTrack pipeline (100% offline)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioRecorderSheet(
    recorderState: RecorderUiState,
    onStartRecording: () -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onStopAndSave: (openInPlayer: Boolean) -> Unit,
    onDiscard: () -> Unit,
    onClearError: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var pendingStartAfterPerm by remember { mutableStateOf(false) }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && pendingStartAfterPerm) {
            pendingStartAfterPerm = false
            onStartRecording()
        }
    }

    fun triggerRecordWithPermission() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            onStartRecording()
        } else {
            pendingStartAfterPerm = true
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Audio Recorder", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "Destination: ${recorderState.destinationLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = FormatUtils.formatTimePreciseMs(recorderState.elapsedMs),
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Medium),
                color = if (recorderState.status == RecorderStatus.RECORDING) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )

            // Live input level bar
            LinearProgressIndicator(
                progress = { recorderState.amplitudeNormalized },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            recorderState.errorMessage?.let { err ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClearError) { Text("OK") }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (recorderState.status) {
                    RecorderStatus.IDLE -> {
                        Button(
                            onClick = ::triggerRecordWithPermission,
                            shape = CircleShape,
                            modifier = Modifier.defaultMinSize(minWidth = 140.dp, minHeight = 52.dp).testTag("recorder_start_button")
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Record")
                        }
                    }
                    RecorderStatus.RECORDING -> {
                        OutlinedButton(
                            onClick = onDiscard,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) { Text("Discard") }
                        Button(
                            onClick = onPauseRecording,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("recorder_pause_button")
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Pause")
                        }
                        Button(
                            onClick = { onStopAndSave(false) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("recorder_stop_save_button")
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Save")
                        }
                    }
                    RecorderStatus.PAUSED -> {
                        OutlinedButton(
                            onClick = onDiscard,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) { Text("Discard") }
                        Button(
                            onClick = onResumeRecording,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("recorder_resume_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Resume")
                        }
                        Button(
                            onClick = { onStopAndSave(false) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("recorder_stop_save_button")
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Save")
                        }
                    }
                }
            }

            recorderState.lastSavedName?.let { last ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Last saved: $last",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
