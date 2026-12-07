package com.example.musicspeed.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicspeed.core.ui.CompactEffectSliderRow
import com.example.musicspeed.core.ui.TrackArtworkBox
import com.example.musicspeed.core.ui.WaveformBarView
import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.domain.model.PlaybackMode
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.feature.library.AddToPlaylistSheet
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    viewModel: MainViewModel,
    onMinimizeToLibrary: () -> Unit,
    onDragMinimizeDelta: ((Float) -> Unit)? = null,
    onDragMinimizeEnd: ((Boolean, Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val playingNext by viewModel.playingNextTrack.collectAsStateWithLifecycle()
    val queueItems by viewModel.queueItems.collectAsStateWithLifecycle()
    val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
    val customPresets by viewModel.customReverbPresets.collectAsStateWithLifecycle()
    val favoriteTrackIds by viewModel.favoriteTrackIds.collectAsStateWithLifecycle()
    val playlistUiModels by viewModel.playlistUiModels.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()

    var reverbExpanded by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showStopAtDialog by remember { mutableStateOf(false) }
    var showAddToPlaylistSheet by remember { mutableStateOf(false) }
    var showExportNameDialog by remember { mutableStateOf(false) }
    var exportNameInput by remember { mutableStateOf("") }
    var totalDragDownY by remember { mutableFloatStateOf(0f) }

    val reverbArrowRotation by animateFloatAsState(
        targetValue = if (reverbExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "reverb_arrow_rotation"
    )

    val track = playerState.currentTrack
    val isFavorite = track != null && track.id in favoriteTrackIds
    val dsp = playerState.dspState
    val normalizedPitch = if (abs(dsp.pitchSemitones) < 0.005f) 0f else dsp.pitchSemitones
    val formattedPitch = String.format(Locale.US, "%+.2f", normalizedPitch)
    val formattedTempo = "${dsp.tempoPercent.toInt()}%"

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. Top Header Bar (Interactive smooth downward drag minimizes directly to Mini-Player)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .pointerInput(onDragMinimizeDelta, onDragMinimizeEnd) {
                    val velocityTracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            totalDragDownY = 0f
                            velocityTracker.resetTracking()
                        },
                        onDragEnd = {
                            val velY = velocityTracker.calculateVelocity().y
                            val shouldMinimize = totalDragDownY > 110f || velY > 650f
                            if (onDragMinimizeEnd != null) {
                                onDragMinimizeEnd(shouldMinimize, velY)
                            } else if (shouldMinimize) {
                                onMinimizeToLibrary()
                            }
                            totalDragDownY = 0f
                            velocityTracker.resetTracking()
                        },
                        onDragCancel = {
                            onDragMinimizeEnd?.invoke(false, 0f)
                            totalDragDownY = 0f
                            velocityTracker.resetTracking()
                        },
                        onVerticalDrag = { change, dragAmount ->
                            if (totalDragDownY > 0f || dragAmount > 0f) {
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                totalDragDownY = (totalDragDownY + dragAmount).coerceAtLeast(0f)
                                onDragMinimizeDelta?.invoke(totalDragDownY)
                            }
                        }
                    )
                }
                .padding(horizontal = 4.dp)
                .testTag("player_header_swipe_area"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onMinimizeToLibrary,
                modifier = Modifier.size(48.dp).testTag("player_minimize_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Minimize player",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            TrackArtworkBox(
                uriString = track?.uriString,
                albumId = track?.albumId ?: 0L,
                lastModifiedMs = track?.lastModifiedMs ?: 0L,
                size = 34.dp,
                cornerRadius = 5.dp,
                isActive = true
            )

            Text(
                text = track?.title ?: "No track selected",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Normal),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            )

            Box {
                IconButton(
                    onClick = { showOverflowMenu = true },
                    modifier = Modifier.size(48.dp).testTag("player_overflow_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "More player options",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Save Edited Track") },
                        leadingIcon = { Icon(Icons.Rounded.SaveAlt, contentDescription = null) },
                        enabled = track != null && exportState?.isExporting != true,
                        onClick = {
                            showOverflowMenu = false
                            track?.let { t ->
                                exportNameInput = "${t.title}_tempo${dsp.tempoPercent.toInt()}"
                                showExportNameDialog = true
                            }
                        },
                        modifier = Modifier.testTag("player_menu_save_edited")
                    )
                    DropdownMenuItem(
                        text = { Text("Add to Playlist") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                        enabled = track != null,
                        onClick = {
                            showOverflowMenu = false
                            if (track != null) showAddToPlaylistSheet = true
                        },
                        modifier = Modifier.testTag("player_menu_add_to_playlist")
                    )
                    DropdownMenuItem(
                        text = { Text(if (isFavorite) "Remove from Favorites" else "Add to Favorites") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                                tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        enabled = track != null,
                        onClick = {
                            showOverflowMenu = false
                            track?.let { viewModel.toggleFavorite(it.id) }
                        },
                        modifier = Modifier.testTag("player_menu_favorite")
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    DropdownMenuItem(
                        text = { Text("Reset Tempo, Pitch & Reverb") },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                        onClick = {
                            showOverflowMenu = false
                            viewModel.resetAllEffects()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Queue (${queueItems.size})") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                        onClick = {
                            showOverflowMenu = false
                            showQueueSheet = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Playback Mode: ${playerState.playbackMode.label}") },
                        leadingIcon = { Icon(playbackModeIcon(playerState.playbackMode), contentDescription = null) },
                        onClick = {
                            showOverflowMenu = false
                            val next = viewModel.coordinator.cyclePlaybackMode()
                            if (next == PlaybackMode.STOP_AT) showStopAtDialog = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Stop playing at...") },
                        leadingIcon = { Icon(Icons.Rounded.Timer, contentDescription = null) },
                        onClick = {
                            showOverflowMenu = false
                            showStopAtDialog = true
                        }
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // 2. Tempo Control Row (15%..500%, default 100% centered parallel with Pitch)
        CompactEffectSliderRow(
            label = "Tempo",
            value = dsp.tempoPercent,
            minValue = 15f,
            maxValue = 500f,
            defaultValue = 100f,
            centerValue = 100f,
            step = 1f,
            formattedValue = formattedTempo,
            onValueChange = viewModel::setTempoPercent,
            testTagPrefix = "tempo",
            unitSuffix = "%",
            decimals = 0
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // 3. Pitch Control Row (-24..+24 semitones, exact 0.10 step increments)
        CompactEffectSliderRow(
            label = "Pitch",
            value = dsp.pitchSemitones,
            minValue = -24f,
            maxValue = 24f,
            defaultValue = 0f,
            centerValue = 0f,
            step = 0.10f,
            formattedValue = formattedPitch,
            onValueChange = viewModel::setPitchSemitones,
            testTagPrefix = "pitch",
            unitSuffix = "st",
            decimals = 2
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // 4. Reverb Header Row (Exact match to reference screenshot: Reverb v/ʌ   [Switch] [Reset])
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { reverbExpanded = !reverbExpanded }
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(end = 12.dp)
                    .testTag("reverb_expand_button")
            ) {
                Text(
                    text = "Reverb",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.width(12.dp))
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (reverbExpanded) "Collapse reverb controls" else "Expand reverb controls",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.graphicsLayer { rotationZ = reverbArrowRotation }
                )
            }

            Spacer(Modifier.weight(1f))

            Switch(
                checked = dsp.reverbEnabled,
                onCheckedChange = viewModel::setReverbEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.primary,
                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surface,
                    uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.testTag("reverb_switch")
            )

            IconButton(
                onClick = { viewModel.restoreDefaultReverb(disableReverb = true) },
                modifier = Modifier.size(48.dp).testTag("reverb_reset_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reset Reverb",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }

        // 5. Dynamic Middle Stage: Waveform smoothly exits when Reverb expands downward & returns on collapse
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            // Waveform layer (slides/fades out gracefully when Reverb opens)
            androidx.compose.animation.AnimatedVisibility(
                visible = !reverbExpanded,
                enter = fadeIn(tween(240)) + slideInVertically(
                    animationSpec = tween(280, easing = FastOutSlowInEasing),
                    initialOffsetY = { it / 3 }
                ),
                exit = fadeOut(tween(180)) + slideOutVertically(
                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                    targetOffsetY = { it / 2 }
                ),
                modifier = Modifier.fillMaxSize()
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    PlayerWaveformSection(
                        viewModel = viewModel,
                        waveformPeaks = playerState.waveformPeaks,
                        durationMs = playerState.durationMs,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }

            // Expanded 6-control Reverb layer (smoothly unfurls into freed space)
            androidx.compose.animation.AnimatedVisibility(
                visible = reverbExpanded,
                enter = fadeIn(tween(220)) + expandVertically(
                    animationSpec = tween(280, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Top
                ),
                exit = fadeOut(tween(180)) + shrinkVertically(
                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Top
                ),
                modifier = Modifier.fillMaxSize()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    ReverbExpandedPanel(
                        reverbEnabled = dsp.reverbEnabled,
                        params = dsp.reverbParams,
                        activePresetId = dsp.reverbPresetId,
                        customPresets = customPresets,
                        onUpdateParams = viewModel::updateReverbParameters,
                        onSelectBuiltInPreset = viewModel::selectBuiltInReverbPreset,
                        onSelectCustomPreset = viewModel::applyCustomReverbPreset,
                        onSaveCustomPreset = viewModel::saveCustomReverbPreset,
                        onDeleteCustomPreset = viewModel::deleteCustomReverbPreset,
                        onRestoreDefault = { viewModel.restoreDefaultReverb(disableReverb = false) }
                    )
                }
            }

            // Keep loading/error status visible regardless of Waveform vs Reverb state
            if (playerState.isLoadingTrack) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    tonalElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .testTag("player_loading_indicator")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text("Loading audio...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else if (playerState.loadError != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 20.dp)
                        .testTag("player_error_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            playerState.loadError ?: "Playback error",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { track?.let { viewModel.playTrack(it) } }) { Text("Retry") }
                            TextButton(onClick = viewModel.coordinator::clearLoadError) { Text("Dismiss") }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

        // 6. Seek Bar Row (Always pinned cleanly above Transport)
        PlayerSeekSliderRow(
            viewModel = viewModel,
            durationMs = playerState.durationMs
        )

        // 7. 7-Icon Transport Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(contentAlignment = Alignment.Center) {
                IconButton(
                    onClick = {
                        val next = viewModel.coordinator.cyclePlaybackMode()
                        if (next == PlaybackMode.STOP_AT) {
                            showStopAtDialog = true
                        }
                    },
                    modifier = Modifier.size(48.dp).testTag("transport_playback_mode_button")
                ) {
                    val isDefaultMode = playerState.playbackMode == PlaybackMode.PLAY_TO_END
                    Icon(
                        imageVector = playbackModeIcon(playerState.playbackMode),
                        contentDescription = "Playback mode: ${playerState.playbackMode.label}",
                        tint = if (isDefaultMode) {
                            MaterialTheme.colorScheme.onBackground
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                }
            }

            IconButton(
                onClick = viewModel.coordinator::skipToPrevious,
                modifier = Modifier.size(48.dp).testTag("transport_previous_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous track",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            IconButton(
                onClick = { viewModel.coordinator.seekRelativeSeconds(-10) },
                modifier = Modifier.size(48.dp).testTag("transport_rewind_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FastRewind,
                    contentDescription = "Rewind 10 seconds",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(enabled = track != null && !playerState.isLoadingTrack) {
                        viewModel.coordinator.togglePlayPause()
                    }
                    .testTag("transport_play_pause_button")
            ) {
                if (playerState.isLoadingTrack) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp,
                        color = Color.White
                    )
                } else {
                    Icon(
                        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            IconButton(
                onClick = { viewModel.coordinator.seekRelativeSeconds(10) },
                modifier = Modifier.size(48.dp).testTag("transport_forward_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FastForward,
                    contentDescription = "Forward 10 seconds",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            IconButton(
                onClick = { viewModel.coordinator.skipToNext() },
                modifier = Modifier.size(48.dp).testTag("transport_next_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next track",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            IconButton(
                onClick = viewModel.coordinator::toggleShuffle,
                modifier = Modifier.size(48.dp).testTag("transport_shuffle_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "Toggle shuffle",
                    tint = if (playerState.shuffleEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    }
                )
            }
        }

        if (playerState.playbackMode == PlaybackMode.STOP_AT) {
            val timerText = playerState.stopAtRemainingMs?.let {
                "Stop at: ${FormatUtils.formatTimeMs(it)} (tap to change)"
            } ?: "Stop at: ${playerState.stopAtOption.label} (tap to change)"
            Text(
                text = timerText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { showStopAtDialog = true }
                    .padding(horizontal = 10.dp, vertical = 2.dp)
                    .testTag("stop_at_status_label")
            )
        }

        // 8. "Playing next:" Footer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 40.dp)
                .clickable { showQueueSheet = true }
                .padding(horizontal = 24.dp, vertical = 6.dp)
                .testTag("playing_next_footer"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = playingNext?.let { "Playing next: ${it.title}" }
                    ?: when (playerState.playbackMode) {
                        PlaybackMode.REPEAT_ONE -> "Repeat: Current track"
                        PlaybackMode.STOP_AT -> "Stop: ${playerState.stopAtOption.label}"
                        else -> "Playing next: End of queue"
                    },
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    if (showStopAtDialog) {
        StopPlayingAtDialog(
            selectedOption = playerState.stopAtOption,
            onSelectOption = viewModel.coordinator::setStopAtOption,
            onDismiss = { showStopAtDialog = false }
        )
    }

    if (showQueueSheet) {
        val trackMap = remember(allTracks) { allTracks.associateBy { it.id } }
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Up Next", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { viewModel.coordinator.cyclePlaybackMode() }) {
                        Text(playerState.playbackMode.label)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                if (queueItems.isEmpty()) {
                    Text(
                        text = "Queue is empty. Playback follows your active list order.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                    ) {
                        items(queueItems, key = { it.queueId }) { qItem ->
                            val qTrack = trackMap[qItem.trackId]
                            if (qTrack != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 56.dp)
                                        .clickable {
                                            viewModel.playTrack(qTrack)
                                            showQueueSheet = false
                                        }
                                        .padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TrackArtworkBox(
                                        uriString = qTrack.uriString,
                                        albumId = qTrack.albumId,
                                        lastModifiedMs = qTrack.lastModifiedMs,
                                        size = 40.dp
                                    )
                                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(
                                            text = qTrack.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = qTrack.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { viewModel.removeFromQueue(qItem.queueId) }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove from queue")
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddToPlaylistSheet && track != null) {
        AddToPlaylistSheet(
            track = track,
            isFavorite = isFavorite,
            playlists = playlistUiModels,
            onAddToFavorites = { viewModel.addTrackToFavorites(track.id) },
            onSelectPlaylist = { pl ->
                viewModel.addTrackToPlaylist(pl.playlist.playlistId, pl.playlist.name, track.id)
            },
            onCreateNewPlaylist = { name ->
                viewModel.createPlaylist(name, initialTrackId = track.id)
            },
            onDismiss = { showAddToPlaylistSheet = false }
        )
    }

    if (showExportNameDialog && track != null) {
        AlertDialog(
            onDismissRequest = { showExportNameDialog = false },
            title = { Text("Save Edited Track") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Renders Tempo ($formattedTempo), Pitch ($formattedPitch st), and Reverb offline into Music/MusicSpeedExports (.m4a).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = exportNameInput,
                        onValueChange = { exportNameInput = it },
                        singleLine = true,
                        label = { Text("Output file name") },
                        modifier = Modifier.fillMaxWidth().testTag("export_filename_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExportNameDialog = false
                        viewModel.exportCurrentTrack(exportNameInput)
                    },
                    modifier = Modifier.testTag("export_confirm_button")
                ) { Text("Export") }
            },
            dismissButton = {
                TextButton(onClick = { showExportNameDialog = false }) { Text("Cancel") }
            }
        )
    }

    exportState?.let { exp ->
        AlertDialog(
            onDismissRequest = {
                if (!exp.isExporting) viewModel.dismissExportDialog()
            },
            title = {
                Text(
                    when {
                        exp.isExporting -> "Exporting Track..."
                        exp.isCompleted -> "Export Complete"
                        else -> "Export Failed"
                    }
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("player_export_dialog")
                ) {
                    Text(
                        text = exp.trackTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (exp.isExporting) {
                        LinearProgressIndicator(
                            progress = { exp.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${(exp.progress * 100f).roundToInt()}% rendered",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (exp.isCompleted) {
                        Text(
                            text = "Saved as ${exp.outputFileName ?: "edited track"} in Music/MusicSpeedExports and added to your Library.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = exp.errorMessage ?: "Unable to export audio track.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                if (exp.isExporting) {
                    TextButton(
                        onClick = viewModel::cancelExport,
                        modifier = Modifier.testTag("export_cancel_button")
                    ) { Text("Cancel") }
                } else {
                    TextButton(
                        onClick = viewModel::dismissExportDialog,
                        modifier = Modifier.testTag("export_done_button")
                    ) { Text("Done") }
                }
            }
        )
    }
}

@Composable
private fun PlayerWaveformSection(
    viewModel: MainViewModel,
    waveformPeaks: FloatArray,
    durationMs: Long,
    modifier: Modifier = Modifier
) {
    val positionMs by viewModel.playerPositionMs.collectAsStateWithLifecycle()
    val safeDur = durationMs.coerceAtLeast(1L)
    val displayPosMs = positionMs.coerceIn(0L, safeDur)

    Box(
        modifier = modifier.padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        WaveformBarView(
            peaks = waveformPeaks,
            durationMs = durationMs,
            positionMs = displayPosMs,
            onSeekMs = viewModel.coordinator::seekToMs,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.68f)
        )
    }
}

@Composable
private fun PlayerSeekSliderRow(
    viewModel: MainViewModel,
    durationMs: Long
) {
    val positionMs by viewModel.playerPositionMs.collectAsStateWithLifecycle()
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableFloatStateOf(0f) }
    val safeDur = durationMs.coerceAtLeast(1L)
    val displayPosMs = if (isScrubbing) scrubMs.toLong() else positionMs.coerceIn(0L, safeDur)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = FormatUtils.formatTimeMs(displayPosMs),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.widthIn(min = 42.dp)
        )

        Slider(
            value = displayPosMs.toFloat(),
            onValueChange = {
                isScrubbing = true
                scrubMs = it
            },
            onValueChangeFinished = {
                viewModel.coordinator.seekToMs(scrubMs.toLong())
                isScrubbing = false
            },
            valueRange = 0f..safeDur.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
            ),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 6.dp)
                .testTag("player_seek_slider")
        )

        Text(
            text = FormatUtils.formatTimeMs(durationMs),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.widthIn(min = 42.dp)
        )
    }
}

private fun playbackModeIcon(mode: PlaybackMode) = when (mode) {
    PlaybackMode.PLAY_TO_END -> Icons.AutoMirrored.Rounded.PlaylistPlay
    PlaybackMode.REPEAT_ALL -> Icons.Rounded.Repeat
    PlaybackMode.REPEAT_ONE -> Icons.Rounded.RepeatOne
    PlaybackMode.STOP_AT -> Icons.Rounded.Timer
}
