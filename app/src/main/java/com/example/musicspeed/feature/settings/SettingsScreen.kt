package com.example.musicspeed.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicspeed.core.ui.TrackArtworkBox
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.AppThemeMode
import com.example.musicspeed.domain.model.AudioQualityMode
import com.example.musicspeed.feature.MainViewModel

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hiddenTracks by viewModel.hiddenTracks.collectAsStateWithLifecycle()
    val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val audioPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }
    val scanPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.scanDeviceMusic()
    }

    fun triggerScan() {
        val granted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        if (granted) viewModel.scanDeviceMusic() else scanPermissionLauncher.launch(audioPermission)
    }

    SettingsScreenContent(
        currentTheme = settings.themeMode,
        audioQualityMode = settings.audioQualityMode,
        smoothTransitions = settings.smoothTransitions,
        limiterEnabled = settings.limiterEnabled,
        loudnessNormalizationEnabled = settings.loudnessNormalizationEnabled,
        backgroundPlaybackEnabled = settings.backgroundPlaybackEnabled,
        totalTrackCount = allTracks.size,
        isScanning = isScanning,
        hiddenTracks = hiddenTracks,
        onBack = onBack,
        onSelectTheme = viewModel::setThemeMode,
        onSelectQualityMode = viewModel::setAudioQualityMode,
        onToggleSmoothTransitions = viewModel::setSmoothTransitions,
        onToggleLimiter = viewModel::setLimiterEnabled,
        onToggleLoudnessNormalization = viewModel::setLoudnessNormalizationEnabled,
        onToggleBackgroundPlayback = viewModel::setBackgroundPlaybackEnabled,
        onScanLibrary = ::triggerScan,
        onUnhideTrack = viewModel::unhideTrack,
        modifier = modifier
    )
}

@Composable
fun SettingsScreenContent(
    currentTheme: AppThemeMode,
    audioQualityMode: AudioQualityMode,
    smoothTransitions: Boolean,
    limiterEnabled: Boolean,
    totalTrackCount: Int,
    isScanning: Boolean,
    hiddenTracks: List<TrackEntity>,
    onBack: () -> Unit,
    onSelectTheme: (AppThemeMode) -> Unit,
    onSelectQualityMode: (AudioQualityMode) -> Unit,
    onToggleSmoothTransitions: (Boolean) -> Unit,
    onToggleLimiter: (Boolean) -> Unit,
    onScanLibrary: () -> Unit,
    onUnhideTrack: (TrackEntity) -> Unit,
    modifier: Modifier = Modifier,
    loudnessNormalizationEnabled: Boolean = true,
    backgroundPlaybackEnabled: Boolean = true,
    onToggleLoudnessNormalization: (Boolean) -> Unit = {},
    onToggleBackgroundPlayback: (Boolean) -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("settings_screen")
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp).testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Text(
                text = "Settings",
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 8.dp)
            )
        }

        if (isScanning) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // 1. Audio Processing & Quality Section
            SettingsSectionCard(
                title = "Audio Engine & Quality",
                icon = Icons.Rounded.GraphicEq
            ) {
                Text(
                    text = "Signalsmith Stretch Processing Mode",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioQualityMode.entries.forEach { mode ->
                        val selected = audioQualityMode == mode
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectQualityMode(mode) }
                                .testTag("settings_quality_${mode.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 56.dp)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { onSelectQualityMode(mode) }
                                )
                                Column(
                                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = mode.displayName,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = mode.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                    modifier = Modifier.padding(vertical = 12.dp)
                )

                SettingsSwitchRow(
                    title = "Smooth Parameter Transitions",
                    subtitle = "Glide Tempo & Pitch changes smoothly to prevent zipper artifacts",
                    checked = smoothTransitions,
                    onCheckedChange = onToggleSmoothTransitions,
                    testTag = "settings_smooth_transitions_switch"
                )

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    modifier = Modifier.padding(vertical = 8.dp)
                )

                SettingsSwitchRow(
                    title = "Peak Limiter Protection",
                    subtitle = "Transparent stereo-linked ceiling (-0.15 dBFS) prevents clipping",
                    checked = limiterEnabled,
                    onCheckedChange = onToggleLimiter,
                    testTag = "settings_limiter_switch"
                )

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    modifier = Modifier.padding(vertical = 8.dp)
                )

                SettingsSwitchRow(
                    title = "Loudness Normalization",
                    subtitle = "Gently balances quiet and loud tracks without pumping",
                    checked = loudnessNormalizationEnabled,
                    onCheckedChange = onToggleLoudnessNormalization,
                    testTag = "settings_normalization_switch"
                )

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    modifier = Modifier.padding(vertical = 8.dp)
                )

                SettingsSwitchRow(
                    title = "Background Playback",
                    subtitle = "Keep audio & notification running after swiping the app away; turn off to stop immediately on swipe-close",
                    checked = backgroundPlaybackEnabled,
                    onCheckedChange = onToggleBackgroundPlayback,
                    testTag = "settings_background_playback_switch"
                )
            }

            // 2. Appearance Section
            SettingsSectionCard(
                title = "Appearance",
                icon = Icons.Rounded.Palette
            ) {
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
            }

            // 3. Music Library & Hidden Songs
            SettingsSectionCard(
                title = "Music Library",
                icon = Icons.Rounded.LibraryMusic
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Device Library",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "$totalTrackCount total indexed track(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = onScanLibrary,
                        enabled = !isScanning,
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp).testTag("settings_scan_library_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isScanning) "Scanning..." else "Rescan")
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                    modifier = Modifier.padding(vertical = 12.dp)
                )

                Text(
                    text = "Hidden Songs (${hiddenTracks.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                if (hiddenTracks.isEmpty()) {
                    Text(
                        text = "No hidden songs. Use a song's three-dot menu to hide tracks without deleting files.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        hiddenTracks.forEach { track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TrackArtworkBox(track.uriString, track.albumId, size = 40.dp)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 10.dp)
                                ) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artist.ifBlank { "<unknown artist>" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = { onUnhideTrack(track) },
                                    modifier = Modifier.testTag("settings_restore_track_${track.id}")
                                ) {
                                    Text("Restore")
                                }
                            }
                        }
                    }
                }
            }

            // 4. Engine Details
            SettingsSectionCard(
                title = "Engine Details",
                icon = Icons.Rounded.Memory
            ) {
                Text(
                    text = "100% offline 32-bit float DSP powered by Signalsmith Stretch, Oboe/AudioTrack, Lanczos-8 resampling, and Freeverb + M/S width reverb.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
