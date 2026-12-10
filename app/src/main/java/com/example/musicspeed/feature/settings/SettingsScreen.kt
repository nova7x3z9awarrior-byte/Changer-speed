package com.example.musicspeed.feature.settings

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicspeed.core.ui.StudioSquareSwitch
import com.example.musicspeed.core.ui.TrackArtworkBox
import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.*
import com.example.musicspeed.feature.AiModelEntry
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.feature.StorageUsageBreakdown
import com.example.ui.theme.ChakraPetchFontFamily
import com.example.ui.theme.LocalStudioThemeExtras
import kotlin.math.abs

private enum class StorageClearTarget(val title: String, val message: String) {
    ARTWORK(
        "Clear Artwork Cache?",
        "Cached album thumbnails will be removed and regenerated automatically when needed."
    ),
    WAVEFORM(
        "Clear Waveform Cache?",
        "Saved waveform peak files will be removed to free internal storage."
    ),
    TEMP(
        "Clear Temporary Files?",
        "Temporary export and cache files will be deleted. Your songs, playlists, and settings stay intact."
    )
}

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
    val resolvedAutoQuality by viewModel.resolvedAutoQualityMode.collectAsStateWithLifecycle()
    val folderOptions by viewModel.folderFilterOptions.collectAsStateWithLifecycle()
    val duplicateGroups by viewModel.duplicateGroups.collectAsStateWithLifecycle()
    val aiModels by viewModel.aiModels.collectAsStateWithLifecycle()
    val storageUsage by viewModel.storageUsage.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshAiModels()
        viewModel.refreshStorageUsage()
    }

    var showSelectFoldersDialog by remember { mutableStateOf(false) }
    var showExcludeFoldersDialog by remember { mutableStateOf(false) }
    var showDuplicatesDialog by remember { mutableStateOf(false) }
    var pendingScopedDeleteTrack by remember { mutableStateOf<TrackEntity?>(null) }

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

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        treeUri?.let { viewModel.importFolder(it) }
    }

    val scopedDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val track = pendingScopedDeleteTrack
        pendingScopedDeleteTrack = null
        if (result.resultCode == Activity.RESULT_OK && track != null) {
            viewModel.onScopedDeleteApproved(track)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { viewModel.exportSettingsToUri(it) }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importSettingsFromUri(it) }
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
        accentColor = settings.accentColor,
        amoledBlackMode = settings.amoledBlackMode,
        fontSizeScale = settings.fontSizeScale,
        uiAnimationsEnabled = settings.uiAnimationsEnabled,
        sliderBarThicknessDp = settings.sliderBarThicknessDp,
        onSelectAccentColor = viewModel::setAccentColor,
        onToggleAmoledBlackMode = viewModel::setAmoledBlackMode,
        onSelectFontSizeScale = viewModel::setFontSizeScale,
        onToggleUiAnimations = viewModel::setUiAnimationsEnabled,
        onSelectSliderBarThicknessDp = viewModel::setSliderBarThicknessDp,
        audioLatencyMode = settings.audioLatencyMode,
        audioBufferSize = settings.audioBufferSize,
        autoAudioQuality = settings.autoAudioQuality,
        resolvedAutoQualityMode = resolvedAutoQuality,
        onSelectAudioLatencyMode = viewModel::setAudioLatencyMode,
        onSelectAudioBufferSize = viewModel::setAudioBufferSize,
        onToggleAutoAudioQuality = viewModel::setAutoAudioQuality,
        autoLibraryScanEnabled = settings.autoLibraryScanEnabled,
        includedFolderCount = settings.includedFolderPaths.size,
        excludedFolderCount = settings.excludedFolderPaths.size,
        duplicateGroupCount = duplicateGroups.size,
        onToggleAutoLibraryScan = viewModel::setAutoLibraryScanEnabled,
        onOpenSelectFoldersDialog = { showSelectFoldersDialog = true },
        onOpenExcludeFoldersDialog = { showExcludeFoldersDialog = true },
        onOpenDuplicatesDialog = { showDuplicatesDialog = true },
        aiProcessingMode = settings.aiProcessingMode,
        isNnapiSupported = viewModel.isNnapiSupported,
        aiModels = aiModels,
        aiLowMemoryMode = settings.aiLowMemoryMode,
        onSelectAiProcessingMode = viewModel::setAiProcessingMode,
        onDeleteAiModel = viewModel::deleteAiModel,
        onToggleAiLowMemoryMode = viewModel::setAiLowMemoryMode,
        storageUsage = storageUsage,
        onClearArtworkCache = viewModel::clearArtworkCache,
        onClearWaveformCache = viewModel::clearWaveformCache,
        onClearTempFiles = viewModel::clearTempFiles,
        onExportBackup = { exportBackupLauncher.launch("music_speed_settings_backup.json") },
        onImportBackup = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
        modifier = modifier
    )

    if (showSelectFoldersDialog) {
        FolderFilterDialog(
            title = "Select Folders to Scan",
            subtitle = "Leave all unchecked to show music from every indexed folder.",
            isExcludeMode = false,
            folders = folderOptions,
            onToggleFolder = viewModel::toggleIncludedFolder,
            onClearAll = viewModel::clearIncludedFolders,
            onAddSafFolder = { folderPickerLauncher.launch(null) },
            onDismiss = { showSelectFoldersDialog = false }
        )
    }

    if (showExcludeFoldersDialog) {
        FolderFilterDialog(
            title = "Exclude Specific Folders",
            subtitle = "Checked folders are hidden from your library and queue navigation.",
            isExcludeMode = true,
            folders = folderOptions,
            onToggleFolder = viewModel::toggleExcludedFolder,
            onClearAll = viewModel::clearExcludedFolders,
            onDismiss = { showExcludeFoldersDialog = false }
        )
    }

    if (showDuplicatesDialog) {
        DuplicateTracksDialog(
            groups = duplicateGroups,
            onHideTrack = viewModel::hideTrack,
            onDeleteTrack = { target ->
                viewModel.deleteTrackFromDevice(target) { pendingIntent ->
                    pendingScopedDeleteTrack = target
                    scopedDeleteLauncher.launch(
                        IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                    )
                }
            },
            onDismiss = { showDuplicatesDialog = false }
        )
    }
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
    onToggleBackgroundPlayback: (Boolean) -> Unit = {},
    accentColor: AccentColorOption = AccentColorOption.VOLT_LIME,
    amoledBlackMode: Boolean = false,
    fontSizeScale: FontSizeScale = FontSizeScale.MEDIUM,
    uiAnimationsEnabled: Boolean = true,
    sliderBarThicknessDp: Float = 5f,
    onSelectAccentColor: (AccentColorOption) -> Unit = {},
    onToggleAmoledBlackMode: (Boolean) -> Unit = {},
    onSelectFontSizeScale: (FontSizeScale) -> Unit = {},
    onToggleUiAnimations: (Boolean) -> Unit = {},
    onSelectSliderBarThicknessDp: (Float) -> Unit = {},
    audioLatencyMode: AudioLatencyMode = AudioLatencyMode.BALANCED,
    audioBufferSize: AudioBufferSize = AudioBufferSize.AUTO,
    autoAudioQuality: Boolean = false,
    resolvedAutoQualityMode: AudioQualityMode = audioQualityMode,
    onSelectAudioLatencyMode: (AudioLatencyMode) -> Unit = {},
    onSelectAudioBufferSize: (AudioBufferSize) -> Unit = {},
    onToggleAutoAudioQuality: (Boolean) -> Unit = {},
    autoLibraryScanEnabled: Boolean = true,
    includedFolderCount: Int = 0,
    excludedFolderCount: Int = 0,
    duplicateGroupCount: Int = 0,
    onToggleAutoLibraryScan: (Boolean) -> Unit = {},
    onOpenSelectFoldersDialog: () -> Unit = {},
    onOpenExcludeFoldersDialog: () -> Unit = {},
    onOpenDuplicatesDialog: () -> Unit = {},
    aiProcessingMode: AiProcessingMode = AiProcessingMode.AUTOMATIC,
    isNnapiSupported: Boolean = true,
    aiModels: List<AiModelEntry> = emptyList(),
    aiLowMemoryMode: Boolean = false,
    onSelectAiProcessingMode: (AiProcessingMode) -> Unit = {},
    onDeleteAiModel: (AiModelEntry) -> Unit = {},
    onToggleAiLowMemoryMode: (Boolean) -> Unit = {},
    storageUsage: StorageUsageBreakdown = StorageUsageBreakdown(),
    onClearArtworkCache: () -> Unit = {},
    onClearWaveformCache: () -> Unit = {},
    onClearTempFiles: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {}
) {
    val extras = LocalStudioThemeExtras.current
    var pendingClearTarget by remember { mutableStateOf<StorageClearTarget?>(null) }
    var pendingDeleteModel by remember { mutableStateOf<AiModelEntry?>(null) }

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
                .height(58.dp)
                .background(extras.barBg)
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
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = ChakraPetchFontFamily,
                    fontSize = (20f * extras.fontSizeScale).sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 6.dp)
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
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. Audio Engine
            SettingsSectionCard(
                title = "Audio Engine",
                icon = Icons.Rounded.GraphicEq
            ) {
                Text(
                    text = "Audio Latency",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = audioLatencyMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioLatencyMode.entries.forEach { mode ->
                        SettingsPillOption(
                            label = mode.displayName,
                            selected = audioLatencyMode == mode,
                            onClick = { onSelectAudioLatencyMode(mode) },
                            testTag = "settings_latency_${mode.name.lowercase()}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                SettingsSectionDivider()

                Text(
                    text = "Audio Buffer Size",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Configure native Oboe stream buffer frames",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AudioBufferSize.entries.forEach { size ->
                        val shortLabel = when (size) {
                            AudioBufferSize.AUTO -> "Auto"
                            AudioBufferSize.FRAMES_1024 -> "1024"
                            AudioBufferSize.FRAMES_2048 -> "2048"
                            AudioBufferSize.FRAMES_4096 -> "4096"
                        }
                        SettingsPillOption(
                            label = shortLabel,
                            selected = audioBufferSize == size,
                            onClick = { onSelectAudioBufferSize(size) },
                            testTag = "settings_buffer_${size.name.lowercase()}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                SettingsSectionDivider()

                SettingsSwitchRow(
                    title = "Automatic Audio Quality",
                    subtitle = if (autoAudioQuality) {
                        "Auto-selected tier: ${resolvedAutoQualityMode.displayName}"
                    } else {
                        "Automatically match Signalsmith quality to your device hardware"
                    },
                    checked = autoAudioQuality,
                    onCheckedChange = onToggleAutoAudioQuality,
                    testTag = "settings_auto_quality_switch"
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    text = "Signalsmith Stretch Processing Mode",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                val activeDisplayMode = if (autoAudioQuality) resolvedAutoQualityMode else audioQualityMode
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioQualityMode.entries.forEach { mode ->
                        val selected = activeDisplayMode == mode
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) extras.accentTint else extras.iconTileBg,
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (autoAudioQuality) onToggleAutoAudioQuality(false)
                                    onSelectQualityMode(mode)
                                }
                                .testTag("settings_quality_${mode.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 54.dp)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = {
                                        if (autoAudioQuality) onToggleAutoAudioQuality(false)
                                        onSelectQualityMode(mode)
                                    }
                                )
                                Column(
                                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = mode.displayName,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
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

                SettingsSectionDivider()

                SettingsSwitchRow(
                    title = "Smooth Parameter Transitions",
                    subtitle = "Glide Tempo & Pitch changes smoothly to prevent zipper artifacts",
                    checked = smoothTransitions,
                    onCheckedChange = onToggleSmoothTransitions,
                    testTag = "settings_smooth_transitions_switch"
                )
                SettingsSubDivider()
                SettingsSwitchRow(
                    title = "Peak Limiter Protection",
                    subtitle = "Transparent stereo-linked ceiling (-0.15 dBFS) prevents clipping",
                    checked = limiterEnabled,
                    onCheckedChange = onToggleLimiter,
                    testTag = "settings_limiter_switch"
                )
                SettingsSubDivider()
                SettingsSwitchRow(
                    title = "Loudness Normalization",
                    subtitle = "Gently balances quiet and loud tracks without pumping",
                    checked = loudnessNormalizationEnabled,
                    onCheckedChange = onToggleLoudnessNormalization,
                    testTag = "settings_normalization_switch"
                )
                SettingsSubDivider()
                SettingsSwitchRow(
                    title = "Background Playback",
                    subtitle = "Keep audio & notification running after swiping the app away",
                    checked = backgroundPlaybackEnabled,
                    onCheckedChange = onToggleBackgroundPlayback,
                    testTag = "settings_background_playback_switch"
                )
            }

            // 2. Appearance
            SettingsSectionCard(
                title = "Appearance",
                icon = Icons.Rounded.Palette
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Accent Color",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = accentColor.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    AccentColorOption.entries.forEach { option ->
                        val selected = accentColor == option
                        val swatchColor = Color(option.accentHex)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { onSelectAccentColor(option) }
                                .testTag("settings_accent_${option.name.lowercase()}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .then(
                                        if (selected) {
                                            Modifier.border(2.5.dp, MaterialTheme.colorScheme.onBackground, CircleShape)
                                        } else {
                                            Modifier.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                        }
                                    )
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = option.displayName,
                                        tint = Color(option.onAccentHex),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsSectionDivider()

                SettingsSwitchRow(
                    title = "AMOLED Black Mode",
                    subtitle = "True #000000 black surfaces to save battery on OLED displays",
                    checked = amoledBlackMode,
                    onCheckedChange = onToggleAmoledBlackMode,
                    testTag = "settings_amoled_switch"
                )

                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Base Theme",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        val selected = currentTheme == mode
                        SettingsPillOption(
                            label = mode.displayName,
                            selected = selected,
                            onClick = { onSelectTheme(mode) },
                            testTag = "settings_theme_${mode.name.lowercase()}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                SettingsSectionDivider()

                Text(
                    text = "Font Size",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FontSizeScale.entries.forEach { scale ->
                        SettingsPillOption(
                            label = scale.displayName,
                            selected = fontSizeScale == scale,
                            onClick = { onSelectFontSizeScale(scale) },
                            testTag = "settings_font_size_${scale.name.lowercase()}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                SettingsSectionDivider()

                SettingsSwitchRow(
                    title = "UI Animations",
                    subtitle = "Smooth transitions for player expansion, drawer, and tabs",
                    checked = uiAnimationsEnabled,
                    onCheckedChange = onToggleUiAnimations,
                    testTag = "settings_ui_animations_switch"
                )

                SettingsSectionDivider()

                Text(
                    text = "Slider Bar Thickness",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(3f to "3px", 5f to "5px", 7f to "7px").forEach { (thick, label) ->
                        SettingsPillOption(
                            label = label,
                            selected = abs(sliderBarThicknessDp - thick) < 0.6f,
                            onClick = { onSelectSliderBarThicknessDp(thick) },
                            testTag = "settings_slider_thickness_${thick.toInt()}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3. Music Library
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

                SettingsSectionDivider()

                SettingsSwitchRow(
                    title = "Automatic Library Scanning",
                    subtitle = "Detect new or updated device audio files automatically",
                    checked = autoLibraryScanEnabled,
                    onCheckedChange = onToggleAutoLibraryScan,
                    testTag = "settings_auto_scan_switch"
                )

                SettingsSubDivider()

                SettingsActionRow(
                    title = "Select Folders to Scan",
                    subtitle = if (includedFolderCount == 0) {
                        "Showing all indexed folders"
                    } else {
                        "$includedFolderCount folder(s) selected"
                    },
                    icon = Icons.Rounded.FolderOpen,
                    onClick = onOpenSelectFoldersDialog,
                    testTag = "settings_select_folders_row"
                )

                SettingsSubDivider()

                SettingsActionRow(
                    title = "Exclude Specific Folders",
                    subtitle = if (excludedFolderCount == 0) {
                        "No excluded folders"
                    } else {
                        "$excludedFolderCount folder(s) excluded"
                    },
                    icon = Icons.Rounded.FolderOff,
                    onClick = onOpenExcludeFoldersDialog,
                    testTag = "settings_exclude_folders_row"
                )

                SettingsSubDivider()

                SettingsActionRow(
                    title = "Duplicate Audio Detection",
                    subtitle = if (duplicateGroupCount == 0) {
                        "No potential duplicates detected"
                    } else {
                        "$duplicateGroupCount potential duplicate group(s) found"
                    },
                    icon = Icons.Rounded.FindReplace,
                    onClick = onOpenDuplicatesDialog,
                    testTag = "settings_duplicates_row"
                )

                SettingsSectionDivider()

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
                                TrackArtworkBox(track.uriString, track.albumId, size = 40.dp, cornerRadius = 10.dp)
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

            // 4. AI Studio
            SettingsSectionCard(
                title = "AI Studio",
                icon = Icons.Rounded.AutoAwesome
            ) {
                Text(
                    text = "AI Processing Mode",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiProcessingMode.entries.forEach { mode ->
                        val unsupported = mode == AiProcessingMode.NNAPI && !isNnapiSupported
                        val selected = aiProcessingMode == mode
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) extras.accentTint else extras.iconTileBg,
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (unsupported) 0.5f else 1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !unsupported) { onSelectAiProcessingMode(mode) }
                                .testTag("settings_ai_mode_${mode.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 52.dp)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    enabled = !unsupported,
                                    onClick = { onSelectAiProcessingMode(mode) }
                                )
                                Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                                    Text(
                                        text = if (unsupported) "${mode.displayName} (Requires Android 9+)" else mode.displayName,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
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

                SettingsSectionDivider()

                SettingsSwitchRow(
                    title = "Low Memory Mode",
                    subtitle = "Use compact buffers during offline AI processing on budget RAM devices",
                    checked = aiLowMemoryMode,
                    onCheckedChange = onToggleAiLowMemoryMode,
                    testTag = "settings_ai_low_memory_switch"
                )

                SettingsSectionDivider()

                Text(
                    text = "AI Model Management (${aiModels.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                if (aiModels.isEmpty()) {
                    Text(
                        text = "No offline AI models installed in local model storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("settings_ai_models_empty")
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        aiModels.forEachIndexed { idx, model ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(extras.iconTileBg)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = model.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = FormatUtils.formatFileSize(model.sizeBytes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { pendingDeleteModel = model },
                                    modifier = Modifier.size(44.dp).testTag("settings_delete_ai_model_$idx")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete AI model",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. Storage
            SettingsSectionCard(
                title = "Storage",
                icon = Icons.Rounded.Storage
            ) {
                StorageCacheRow(
                    title = "Artwork Cache",
                    bytes = storageUsage.artworkCacheBytes,
                    onClearClick = { pendingClearTarget = StorageClearTarget.ARTWORK },
                    testTag = "settings_clear_artwork_cache"
                )
                SettingsSubDivider()
                StorageCacheRow(
                    title = "Waveform Cache",
                    bytes = storageUsage.waveformCacheBytes,
                    onClearClick = { pendingClearTarget = StorageClearTarget.WAVEFORM },
                    testTag = "settings_clear_waveform_cache"
                )
                SettingsSubDivider()
                StorageCacheRow(
                    title = "Temporary Files",
                    bytes = storageUsage.tempFilesBytes,
                    onClearClick = { pendingClearTarget = StorageClearTarget.TEMP },
                    testTag = "settings_clear_temp_files"
                )
            }

            // 6. Backup & Restore
            SettingsSectionCard(
                title = "Backup & Restore",
                icon = Icons.Rounded.Backup
            ) {
                Text(
                    text = "Export your offline preferences, theme, audio engine configuration, and folder filters to a JSON file, or restore from an existing backup.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onExportBackup,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("settings_export_backup_button")
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export JSON")
                    }
                    Button(
                        onClick = onImportBackup,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("settings_import_backup_button")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Restore JSON")
                    }
                }
            }

            // 7. Engine Details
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

    pendingClearTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingClearTarget = null },
            title = {
                Text(
                    text = target.title,
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = ChakraPetchFontFamily)
                )
            },
            text = {
                Text(
                    text = target.message,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("confirm_clear_cache_dialog")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        when (target) {
                            StorageClearTarget.ARTWORK -> onClearArtworkCache()
                            StorageClearTarget.WAVEFORM -> onClearWaveformCache()
                            StorageClearTarget.TEMP -> onClearTempFiles()
                        }
                        pendingClearTarget = null
                    },
                    modifier = Modifier.testTag("confirm_clear_cache_button")
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingClearTarget = null }) { Text("Cancel") }
            }
        )
    }

    pendingDeleteModel?.let { model ->
        AlertDialog(
            onDismissRequest = { pendingDeleteModel = null },
            title = {
                Text(
                    text = "Delete AI Model?",
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = ChakraPetchFontFamily)
                )
            },
            text = {
                Text(
                    text = "Delete \"${model.name}\" (${FormatUtils.formatFileSize(model.sizeBytes)}) from offline storage?",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteAiModel(model)
                        pendingDeleteModel = null
                    },
                    modifier = Modifier.testTag("confirm_delete_ai_model")
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteModel = null }) { Text("Cancel") }
            }
        )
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
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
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
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = ChakraPetchFontFamily,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingsPillOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val extras = LocalStudioThemeExtras.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) extras.accentTint else extras.iconTileBg,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        modifier = modifier
            .defaultMinSize(minHeight = 46.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
        StudioSquareSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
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
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StorageCacheRow(
    title: String,
    bytes: Long,
    onClearClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 50.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = FormatUtils.formatFileSize(bytes),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = ChakraPetchFontFamily,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.primary
            )
        }
        OutlinedButton(
            onClick = onClearClick,
            enabled = bytes > 0L,
            modifier = Modifier.defaultMinSize(minHeight = 42.dp).testTag(testTag)
        ) {
            Text("Clear")
        }
    }
}

@Composable
private fun SettingsSectionDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
        modifier = Modifier.padding(vertical = 12.dp)
    )
}

@Composable
private fun SettingsSubDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
        modifier = Modifier.padding(vertical = 8.dp)
    )
}
