package com.example.musicspeed.feature.player

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicspeed.core.ui.CompactEffectSliderRow
import com.example.musicspeed.core.ui.StudioDropdownDivider
import com.example.musicspeed.core.ui.StudioDropdownMenu
import com.example.musicspeed.core.ui.StudioDropdownMenuItem
import com.example.musicspeed.core.ui.StudioDropdownSectionLabel
import com.example.musicspeed.core.ui.StudioSleekTrackSlider
import com.example.musicspeed.core.ui.StudioSquareSwitch
import com.example.musicspeed.core.ui.TrackArtworkBox
import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.domain.model.PlaybackMode
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.feature.library.AddToPlaylistSheet
import com.example.ui.theme.ChakraPetchFontFamily
import com.example.ui.theme.LocalStudioThemeExtras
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
    val favoriteTrackIds by viewModel.favoriteTrackIds.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val extras = LocalStudioThemeExtras.current

    var reverbExpanded by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showStopAtDialog by remember { mutableStateOf(false) }
    var showAddToPlaylistSheet by remember { mutableStateOf(false) }
    var showExportNameDialog by remember { mutableStateOf(false) }
    var exportNameInput by remember { mutableStateOf("") }
    var totalDragDownY by remember { mutableFloatStateOf(0f) }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importAudioFiles(uris, autoPlayFirst = true)
        }
    }

    val reverbArrowRotation by animateFloatAsState(
        targetValue = if (reverbExpanded) 180f else 0f,
        animationSpec = tween(
            durationMillis = if (extras.uiAnimationsEnabled) 220 else 0,
            easing = FastOutSlowInEasing
        ),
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
            .pointerInput(Unit) {
                // Capture and consume all unconsumed pointer events across the full overlay
                // (including open studio space, dividers, and padding) so touches never pass
                // through to LibraryScreen song rows or three-dot buttons underneath.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        event.changes.forEach { change ->
                            if (!change.isConsumed) {
                                change.consume()
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. Top Header Bar (Interactive downward drag minimizes cleanly to Mini-Player)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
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
                .padding(horizontal = 6.dp)
                .testTag("player_header_swipe_area"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onMinimizeToLibrary,
                modifier = Modifier.size(48.dp).testTag("player_minimize_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Back to Library",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            TrackArtworkBox(
                uriString = track?.uriString,
                albumId = track?.albumId ?: 0L,
                lastModifiedMs = track?.lastModifiedMs ?: 0L,
                albumName = track?.album ?: "",
                size = 40.dp,
                cornerRadius = 12.dp,
                isActive = true
            )

            Text(
                text = track?.title ?: "No track selected",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = (16f * extras.fontSizeScale).sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
            )

            IconButton(
                onClick = { showQueueSheet = true },
                modifier = Modifier.size(48.dp).testTag("player_queue_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = "Up Next Queue",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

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
                StudioDropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false }
                ) {
                    StudioDropdownMenuItem(
                        text = "Load MP3 / WAV",
                        leadingIcon = Icons.Rounded.AudioFile,
                        isSelected = true,
                        onClick = {
                            showOverflowMenu = false
                            audioPickerLauncher.launch(arrayOf("audio/*"))
                        },
                        modifier = Modifier.testTag("player_menu_load_audio")
                    )
                    StudioDropdownMenuItem(
                        text = "Save Edited Track",
                        leadingIcon = Icons.Rounded.SaveAlt,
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
                    StudioDropdownMenuItem(
                        text = "Add to Playlist",
                        leadingIcon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        enabled = track != null,
                        onClick = {
                            showOverflowMenu = false
                            if (track != null) showAddToPlaylistSheet = true
                        },
                        modifier = Modifier.testTag("player_menu_add_to_playlist")
                    )
                    StudioDropdownMenuItem(
                        text = if (isFavorite) "Remove from Favorites" else "Add to Favorites",
                        leadingIcon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        isSelected = isFavorite,
                        enabled = track != null,
                        onClick = {
                            showOverflowMenu = false
                            track?.let { viewModel.toggleFavorite(it.id) }
                        },
                        modifier = Modifier.testTag("player_menu_favorite")
                    )
                    StudioDropdownDivider()
                    StudioDropdownMenuItem(
                        text = "Reset Tempo, Pitch & Reverb",
                        leadingIcon = Icons.Rounded.Refresh,
                        isSelected = true,
                        onClick = {
                            showOverflowMenu = false
                            viewModel.resetAllEffects()
                        }
                    )
                    StudioDropdownMenuItem(
                        text = "Playback Mode: ${playerState.playbackMode.label}",
                        leadingIcon = playbackModeIcon(playerState.playbackMode),
                        onClick = {
                            showOverflowMenu = false
                            val next = viewModel.coordinator.cyclePlaybackMode()
                            if (next == PlaybackMode.STOP_AT) showStopAtDialog = true
                        }
                    )
                    StudioDropdownMenuItem(
                        text = "Stop playing at...",
                        leadingIcon = Icons.Rounded.Timer,
                        onClick = {
                            showOverflowMenu = false
                            showStopAtDialog = true
                        }
                    )
                    StudioDropdownDivider()
                    StudioDropdownSectionLabel("BAR THICKNESS")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(3f, 5f, 7f).forEach { thick ->
                            val selected = abs(extras.sliderBarThicknessDp - thick) < 0.6f
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) extras.accentTint else extras.iconTileBg,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        viewModel.setSliderBarThicknessDp(thick)
                                        showOverflowMenu = false
                                    }
                                    .padding(vertical = 1.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "${thick.toInt()}px",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // 2. Tempo Control Row (15%..500%, 100% center)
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

        // 3. Pitch Control Row (-24..+24 semitones, exact 0.10 steps)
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

        // 4. Reverb Header Row (Chakra Petch label + preset tag + square studio switch + reset)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 58.dp)
                .padding(start = 18.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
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
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = ChakraPetchFontFamily,
                        fontSize = (17f * extras.fontSizeScale).sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (dsp.reverbEnabled) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = dsp.reverbPresetName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (reverbExpanded) "Collapse reverb controls" else "Expand reverb controls",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer { rotationZ = reverbArrowRotation }
                )
            }

            Spacer(Modifier.weight(1f))

            StudioSquareSwitch(
                checked = dsp.reverbEnabled,
                onCheckedChange = viewModel::setReverbEnabled,
                modifier = Modifier.testTag("reverb_switch")
            )

            Spacer(Modifier.width(4.dp))

            IconButton(
                onClick = { viewModel.restoreDefaultReverb(disableReverb = true) },
                modifier = Modifier.size(48.dp).testTag("reverb_reset_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reset Reverb",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // 5. Open Flat Studio Space (strictly inert — zero seek/touch listeners; expands 6-param Reverb when opened)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("player_open_studio_space")
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = reverbExpanded,
                enter = if (extras.uiAnimationsEnabled) {
                    fadeIn(tween(200)) + expandVertically(
                        animationSpec = tween(250, easing = FastOutSlowInEasing),
                        expandFrom = Alignment.Top
                    )
                } else {
                    EnterTransition.None
                },
                exit = if (extras.uiAnimationsEnabled) {
                    fadeOut(tween(160)) + shrinkVertically(
                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                        shrinkTowards = Alignment.Top
                    )
                } else {
                    ExitTransition.None
                },
                modifier = Modifier.fillMaxSize()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    val customPresets by viewModel.customReverbPresets.collectAsStateWithLifecycle()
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

            if (playerState.isLoadingTrack) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = extras.iconTileBg.copy(alpha = 0.96f),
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

        // 6. Dark Bottom Playback & Transport Footer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(extras.barBg)
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            Spacer(Modifier.height(10.dp))

            PlayerSeekSliderRow(
                viewModel = viewModel,
                durationMs = playerState.durationMs
            )

            Spacer(Modifier.height(8.dp))

            // 7-Icon Transport Row with Rounded-Square Accent Play Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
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
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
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
                        .size(60.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(enabled = track != null && !playerState.isLoadingTrack) {
                            viewModel.coordinator.togglePlayPause()
                        }
                        .testTag("transport_play_pause_button")
                ) {
                    if (playerState.isLoadingTrack) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(32.dp)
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
                            MaterialTheme.colorScheme.onSurfaceVariant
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

            Spacer(Modifier.height(4.dp))

            // Footer "Next:" line
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 40.dp)
                    .clickable { showQueueSheet = true }
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .testTag("playing_next_footer"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = playingNext?.let { "Next: ${it.title}" }
                        ?: when (playerState.playbackMode) {
                            PlaybackMode.REPEAT_ONE -> "Repeat: Current track"
                            PlaybackMode.STOP_AT -> "Stop: ${playerState.stopAtOption.label}"
                            else -> "Next: End of queue"
                        },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = (12.5f * extras.fontSizeScale).sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(6.dp))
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
        val queueItems by viewModel.queueItems.collectAsStateWithLifecycle()
        val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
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
                                        albumName = qTrack.album,
                                        size = 40.dp,
                                        cornerRadius = 10.dp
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
        val playlistUiModels by viewModel.playlistUiModels.collectAsStateWithLifecycle()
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
private fun PlayerSeekSliderRow(
    viewModel: MainViewModel,
    durationMs: Long
) {
    val positionState = viewModel.playerPositionMs.collectAsStateWithLifecycle()
    val extras = LocalStudioThemeExtras.current
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFrac by remember { mutableFloatStateOf(0f) }
    val safeDur = durationMs.coerceAtLeast(1L)

    val displaySeconds by remember(safeDur) {
        derivedStateOf {
            val posMs = if (isScrubbing) (scrubFrac * safeDur).toLong() else positionState.value.coerceIn(0L, safeDur)
            posMs / 1000L
        }
    }
    val formattedCurrentTime = remember(displaySeconds) { FormatUtils.formatTimeMs(displaySeconds * 1000L) }
    val formattedDuration = remember(durationMs) { FormatUtils.formatTimeMs(durationMs) }

    val bodySmall = MaterialTheme.typography.bodySmall
    val timeStyle = remember(bodySmall, extras.fontSizeScale) {
        bodySmall.copy(
            fontFamily = ChakraPetchFontFamily,
            fontSize = (13.5f * extras.fontSizeScale).sp,
            fontFeatureSettings = "tnum"
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = formattedCurrentTime,
            style = timeStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 44.dp)
        )

        StudioSleekTrackSlider(
            fraction = 0f,
            fractionProvider = {
                if (isScrubbing) {
                    scrubFrac
                } else {
                    (positionState.value.coerceIn(0L, safeDur).toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
                }
            },
            onFractionChange = { frac ->
                isScrubbing = true
                scrubFrac = frac.coerceIn(0f, 1f)
            },
            onChangeFinished = {
                if (isScrubbing) {
                    viewModel.coordinator.seekToMs((scrubFrac * safeDur).toLong())
                    isScrubbing = false
                }
            },
            centerFraction = null,
            trackThicknessDp = 6f,
            accentColor = MaterialTheme.colorScheme.primary,
            accentHoverColor = extras.accentHover,
            trackColor = extras.trackBg,
            thumbRingColor = extras.barBg,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 6.dp)
                .testTag("player_seek_slider")
        )

        Text(
            text = formattedDuration,
            style = timeStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 44.dp)
        )
    }
}

private fun playbackModeIcon(mode: PlaybackMode) = when (mode) {
    PlaybackMode.PLAY_TO_END -> Icons.AutoMirrored.Rounded.PlaylistPlay
    PlaybackMode.REPEAT_ALL -> Icons.Rounded.Repeat
    PlaybackMode.REPEAT_ONE -> Icons.Rounded.RepeatOne
    PlaybackMode.STOP_AT -> Icons.Rounded.Timer
}
