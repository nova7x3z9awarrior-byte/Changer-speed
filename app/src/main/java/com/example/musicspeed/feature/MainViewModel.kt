package com.example.musicspeed.feature

import android.Manifest
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.musicspeed.MusicSpeedApplication
import com.example.musicspeed.core.ui.AlbumArtCache
import com.example.musicspeed.data.datastore.AppSettings
import com.example.musicspeed.data.local.entity.CustomReverbPresetEntity
import com.example.musicspeed.data.local.entity.PlaylistEntity
import com.example.musicspeed.data.local.entity.QueueItemEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.data.repository.MediaStoreObserver
import com.example.musicspeed.data.repository.TrackTechnicalDetails
import com.example.musicspeed.domain.model.AccentColorOption
import com.example.musicspeed.domain.model.AiProcessingMode
import com.example.musicspeed.domain.model.AppThemeMode
import com.example.musicspeed.domain.model.AudioBufferSize
import com.example.musicspeed.domain.model.AudioLatencyMode
import com.example.musicspeed.domain.model.AudioProcessingState
import com.example.musicspeed.domain.model.AudioQualityMode
import com.example.musicspeed.domain.model.BuiltInReverbPreset
import com.example.musicspeed.domain.model.FontSizeScale
import com.example.musicspeed.domain.model.PlaybackMode
import com.example.musicspeed.domain.model.ReverbParameters
import com.example.musicspeed.domain.model.SortOrder
import com.example.musicspeed.domain.model.StopPlayingAtOption
import com.example.musicspeed.playback.AudioExporter
import com.example.musicspeed.playback.MiniPlayerState
import com.example.musicspeed.playback.PlayerUiState
import com.example.musicspeed.playback.RecorderUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.round

enum class LibraryTab(val label: String) {
    SONGS("Songs"),
    PLAYLISTS("Playlists"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    OTHER_AUDIO("Other audio")
}

enum class DrawerSection {
    LIBRARY,
    FOLDERS,
    PLAYLISTS
}

@Immutable
data class MediaGroup(
    val name: String,
    val tracks: List<TrackEntity>
)

@Immutable
data class FolderGroup(
    val folderPath: String,
    val folderName: String,
    val tracks: List<TrackEntity>
)

@Immutable
data class PlaylistUiModel(
    val playlist: PlaylistEntity,
    val tracks: List<TrackEntity>
)

@Immutable
data class TrackDetailsUiState(
    val track: TrackEntity,
    val isLoading: Boolean = true,
    val details: TrackTechnicalDetails? = null
)

@Immutable
data class ExportUiState(
    val trackTitle: String,
    val progress: Float = 0f,
    val isExporting: Boolean = true,
    val isCompleted: Boolean = false,
    val outputFileName: String? = null,
    val errorMessage: String? = null
)

@Immutable
data class FolderFilterItem(
    val folderPath: String,
    val folderName: String,
    val trackCount: Int,
    val isIncluded: Boolean,
    val isExcluded: Boolean
)

@Immutable
data class DuplicateTrackGroup(
    val key: String,
    val displayTitle: String,
    val tracks: List<TrackEntity>
)

@Immutable
data class AiModelEntry(
    val name: String,
    val filePath: String,
    val sizeBytes: Long
)

@Immutable
data class StorageUsageBreakdown(
    val artworkCacheBytes: Long = 0L,
    val tempFilesBytes: Long = 0L
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MusicSpeedApplication
    private val repo = app.musicRepository
    private val settingsRepo = app.settingsRepository
    private val recorderManager = app.audioRecorderManager
    val coordinator = app.playbackCoordinator

    val playerState: StateFlow<PlayerUiState> = coordinator.uiState
    val miniPlayerState: StateFlow<MiniPlayerState> = coordinator.miniPlayerState
    val playerPositionMs: StateFlow<Long> = coordinator.positionMs
    val recorderState: StateFlow<RecorderUiState> = recorderManager.state

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _libraryTab = MutableStateFlow(LibraryTab.SONGS)
    val libraryTab: StateFlow<LibraryTab> = _libraryTab.asStateFlow()

    private val _drawerSection = MutableStateFlow(DrawerSection.LIBRARY)
    val drawerSection: StateFlow<DrawerSection> = _drawerSection.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _trackDetailsState = MutableStateFlow<TrackDetailsUiState?>(null)
    val trackDetailsState: StateFlow<TrackDetailsUiState?> = _trackDetailsState.asStateFlow()

    private val _exportState = MutableStateFlow<ExportUiState?>(null)
    val exportState: StateFlow<ExportUiState?> = _exportState.asStateFlow()
    private var exportJob: Job? = null

    private val _aiModels = MutableStateFlow<List<AiModelEntry>>(emptyList())
    val aiModels: StateFlow<List<AiModelEntry>> = _aiModels.asStateFlow()

    private val _storageUsage = MutableStateFlow(StorageUsageBreakdown())
    val storageUsage: StateFlow<StorageUsageBreakdown> = _storageUsage.asStateFlow()

    private val _hasInitialDbEmission = MutableStateFlow(false)
    val hasInitialDbEmission: StateFlow<Boolean> = _hasInitialDbEmission.asStateFlow()

    private val _isInitialAutoScanPending = MutableStateFlow(hasAudioPermission())

    val isNnapiSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    val allTracks: StateFlow<List<TrackEntity>> = repo.allTracks
        .onEach { _hasInitialDbEmission.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val isLibraryLoading: StateFlow<Boolean> = combine(
        allTracks,
        _hasInitialDbEmission,
        _isScanning,
        _isInitialAutoScanPending
    ) { tracks, dbReady, scanning, autoScanPending ->
        tracks.isEmpty() && (!dbReady || scanning || autoScanPending)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val queueItems: StateFlow<List<QueueItemEntity>> = repo.queueItems
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favoriteTrackIds: StateFlow<Set<String>> = repo.favoriteTrackIds
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val hiddenTrackIds: StateFlow<Set<String>> = repo.hiddenTrackIds
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val customReverbPresets: StateFlow<List<CustomReverbPresetEntity>> = repo.customReverbPresets
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val visibleTracks: StateFlow<List<TrackEntity>> = combine(
        allTracks,
        hiddenTrackIds,
        settings.map { it.includedFolderPaths to it.excludedFolderPaths }.distinctUntilChanged()
    ) { tracks, hidden, (included, excluded) ->
        val unhidden = if (hidden.isEmpty()) tracks else tracks.filterNot { it.id in hidden }
        filterTracksByFolders(unhidden, included, excluded)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val folderFilterOptions: StateFlow<List<FolderFilterItem>> = combine(
        allTracks,
        settings.map { it.includedFolderPaths to it.excludedFolderPaths }.distinctUntilChanged()
    ) { tracks, (included, excluded) ->
        val grouped = tracks.groupBy { folderKeyForTrack(it) }
        val allKeys = (grouped.keys + included + excluded).distinct()
        allKeys.map { key ->
            val list = grouped[key].orEmpty()
            val label = list.firstOrNull()?.folderName?.ifBlank { key }
                ?: key.substringAfterLast('/').ifBlank { key }
            FolderFilterItem(
                folderPath = key,
                folderName = label,
                trackCount = list.size,
                isIncluded = key in included,
                isExcluded = key in excluded
            )
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.folderName })
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val duplicateGroups: StateFlow<List<DuplicateTrackGroup>> = combine(
        allTracks,
        hiddenTrackIds
    ) { tracks, hidden ->
        val active = if (hidden.isEmpty()) tracks else tracks.filterNot { it.id in hidden }
        findDuplicateGroups(active)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val resolvedAutoQualityMode: StateFlow<AudioQualityMode> = settings
        .map { coordinator.resolveEffectiveQualityMode(it) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AudioQualityMode.BALANCED)

    val hiddenTracks: StateFlow<List<TrackEntity>> = combine(
        allTracks,
        hiddenTrackIds
    ) { tracks, hidden ->
        if (hidden.isEmpty()) emptyList() else tracks.filter { it.id in hidden }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favoriteTracks: StateFlow<List<TrackEntity>> = combine(
        visibleTracks,
        favoriteTrackIds
    ) { tracks, favIds ->
        if (favIds.isEmpty()) emptyList() else tracks.filter { it.id in favIds }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val filteredVisibleTracks: StateFlow<List<TrackEntity>> = combine(
        visibleTracks,
        searchQuery
    ) { tracks, query ->
        filterByQuery(tracks, query)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val sortedTracks: StateFlow<List<TrackEntity>> = combine(
        filteredVisibleTracks,
        settings.map { it.sortOrder }.distinctUntilChanged()
    ) { searched, sortOrder ->
        sortTracks(searched, sortOrder)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val songsTracks: StateFlow<List<TrackEntity>> = sortedTracks
        .map { list -> list.filter { it.isMusic } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val otherAudioTracks: StateFlow<List<TrackEntity>> = sortedTracks
        .map { list -> list.filter { !it.isMusic } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val albumGroups: StateFlow<List<MediaGroup>> = filteredVisibleTracks.map { tracks ->
        tracks.asSequence()
            .filter { it.isMusic }
            .groupBy { it.album }
            .entries
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
            .map { MediaGroup(name = it.key, tracks = it.value.sortedWith(TITLE_ASC_COMPARATOR)) }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val artistGroups: StateFlow<List<MediaGroup>> = filteredVisibleTracks.map { tracks ->
        tracks.asSequence()
            .filter { it.isMusic }
            .groupBy { it.artist }
            .entries
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
            .map { MediaGroup(name = it.key, tracks = it.value.sortedWith(TITLE_ASC_COMPARATOR)) }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folderGroups: StateFlow<List<FolderGroup>> = filteredVisibleTracks.map { tracks ->
        tracks.groupBy { it.folderPath.ifBlank { it.folderName.ifBlank { "Internal Audio" } } }
            .entries
            .map { entry ->
                val list = entry.value.sortedWith(TITLE_ASC_COMPARATOR)
                val label = list.firstOrNull()?.folderName?.ifBlank { entry.key } ?: "Storage"
                FolderGroup(
                    folderPath = entry.key,
                    folderName = label,
                    tracks = list
                )
            }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.folderName })
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playlistUiModels: StateFlow<List<PlaylistUiModel>> = combine(
        repo.playlists,
        repo.playlistTrackCrossRefs,
        visibleTracks
    ) { playlists, refs, tracks ->
        val trackMap = tracks.associateBy { it.id }
        val refsByPlaylist = refs.groupBy { it.playlistId }
        playlists.map { pl ->
            val plTracks = refsByPlaylist[pl.playlistId].orEmpty()
                .sortedBy { it.position }
                .mapNotNull { trackMap[it.trackId] }
            PlaylistUiModel(playlist = pl, tracks = plTracks)
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playingNextTrack: StateFlow<TrackEntity?> = combine(
        playerState
            .map { Triple(it.currentTrack?.id, it.shuffleEnabled, it.playbackMode) }
            .distinctUntilChanged(),
        queueItems,
        visibleTracks
    ) { (currentId, shuffleEnabled, playbackMode), queue, tracks ->
        val visibleIds = tracks.map { it.id }.toSet()
        val orderedIds = if (queue.isNotEmpty()) {
            queue.map { it.trackId }.filter { it in visibleIds }
        } else {
            tracks.map { it.id }
        }
        if (orderedIds.isEmpty()) return@combine null
        val nextId = if (shuffleEnabled && orderedIds.size > 1) {
            orderedIds.firstOrNull { it != currentId }
        } else {
            val idx = orderedIds.indexOf(currentId)
            when {
                idx < 0 -> orderedIds.firstOrNull()
                idx + 1 < orderedIds.size -> orderedIds[idx + 1]
                playbackMode == PlaybackMode.REPEAT_ALL -> orderedIds.firstOrNull()?.takeIf { it != currentId }
                else -> null
            }
        }
        tracks.find { it.id == nextId }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var didAutoScan = false
    private val mediaStoreObserver = MediaStoreObserver(
        context = app,
        scope = viewModelScope,
        debounceMs = 1500L,
        onMediaChanged = {
            if (hasAudioPermission() && settings.value.autoLibraryScanEnabled) {
                scanDeviceMusic(silentIfUpToDate = true, forceFullCheck = false)
            }
        }
    )

    init {
        autoScanIfPermissionGranted()
        viewModelScope.launch {
            delay(800L)
            withContext(Dispatchers.IO) {
                val waveformsDir = File(app.filesDir, "waveforms")
                if (waveformsDir.exists()) {
                    runCatching { waveformsDir.deleteRecursively() }
                }
            }
        }
    }

    override fun onCleared() {
        mediaStoreObserver.unregister()
        exportJob?.cancel()
        super.onCleared()
    }

    private fun hasAudioPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(app, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun autoScanIfPermissionGranted() {
        if (!hasAudioPermission()) {
            _isInitialAutoScanPending.value = false
            return
        }
        if (didAutoScan) return
        didAutoScan = true
        _isInitialAutoScanPending.value = true
        viewModelScope.launch {
            try {
                val currentSettings = settingsRepo.settingsFlow.first()
                if (!currentSettings.autoLibraryScanEnabled) {
                    mediaStoreObserver.unregister()
                    return@launch
                }
                mediaStoreObserver.register()
                // Brief yield so initial frame & skeleton settle smoothly before storage IO starts
                delay(120L)
                val currentSig = repo.getMediaStoreVersionSignature()
                val savedSig = settingsRepo.lastMediaStoreVersionFlow.first()
                if (currentSig != null && currentSig == savedSig) {
                    return@launch
                }
                scanDeviceMusicInternal(silentIfUpToDate = true, forceFullCheck = true)
            } finally {
                _isInitialAutoScanPending.value = false
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setLibraryTab(tab: LibraryTab) {
        _libraryTab.value = tab
        _drawerSection.value = DrawerSection.LIBRARY
    }

    fun selectDrawerSection(section: DrawerSection) {
        _drawerSection.value = section
        if (section == DrawerSection.PLAYLISTS) {
            _libraryTab.value = LibraryTab.PLAYLISTS
            _drawerSection.value = DrawerSection.LIBRARY
        }
    }

    fun setSortOrder(order: SortOrder) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(sortOrder = order) }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(themeMode = mode) }
        }
    }

    fun setAudioQualityMode(mode: AudioQualityMode) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(audioQualityMode = mode) }
        }
    }

    fun setSmoothTransitions(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(smoothTransitions = enabled) }
        }
    }

    fun setLimiterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(limiterEnabled = enabled) }
        }
    }

    fun setBackgroundPlaybackEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(backgroundPlaybackEnabled = enabled) }
        }
    }

    fun setLoudnessNormalizationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(loudnessNormalizationEnabled = enabled) }
        }
    }

    fun setAccentColor(option: AccentColorOption) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(accentColor = option) }
        }
    }

    fun setAmoledBlackMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(amoledBlackMode = enabled) }
        }
    }

    fun setFontSizeScale(scale: FontSizeScale) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(fontSizeScale = scale) }
        }
    }

    fun setUiAnimationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(uiAnimationsEnabled = enabled) }
        }
    }

    fun setSliderBarThicknessDp(thicknessDp: Float) {
        val clamped = when {
            thicknessDp <= 3.5f -> 3f
            thicknessDp >= 6.5f -> 7f
            else -> 5f
        }
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(sliderBarThicknessDp = clamped) }
        }
    }

    fun setAudioLatencyMode(mode: AudioLatencyMode) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(audioLatencyMode = mode) }
        }
    }

    fun setAudioBufferSize(size: AudioBufferSize) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(audioBufferSize = size) }
        }
    }

    fun setAutoAudioQuality(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(autoAudioQuality = enabled) }
        }
    }

    fun setAutoLibraryScanEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(autoLibraryScanEnabled = enabled) }
            if (enabled && hasAudioPermission()) {
                mediaStoreObserver.register()
            } else {
                mediaStoreObserver.unregister()
            }
        }
    }

    fun toggleIncludedFolder(folderPath: String) {
        viewModelScope.launch {
            settingsRepo.updateSettings { s ->
                val nextInc = if (folderPath in s.includedFolderPaths) {
                    s.includedFolderPaths - folderPath
                } else {
                    s.includedFolderPaths + folderPath
                }
                val nextExc = s.excludedFolderPaths - folderPath
                s.copy(includedFolderPaths = nextInc, excludedFolderPaths = nextExc)
            }
        }
    }

    fun toggleExcludedFolder(folderPath: String) {
        viewModelScope.launch {
            settingsRepo.updateSettings { s ->
                val nextExc = if (folderPath in s.excludedFolderPaths) {
                    s.excludedFolderPaths - folderPath
                } else {
                    s.excludedFolderPaths + folderPath
                }
                val nextInc = s.includedFolderPaths - folderPath
                s.copy(includedFolderPaths = nextInc, excludedFolderPaths = nextExc)
            }
        }
    }

    fun clearIncludedFolders() {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(includedFolderPaths = emptySet()) }
        }
    }

    fun clearExcludedFolders() {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(excludedFolderPaths = emptySet()) }
        }
    }

    fun setAiProcessingMode(mode: AiProcessingMode) {
        if (mode == AiProcessingMode.NNAPI && !isNnapiSupported) {
            _statusMessage.value = "NNAPI acceleration requires Android 9 (API 28) or higher"
            return
        }
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(aiProcessingMode = mode) }
        }
    }

    fun setAiLowMemoryMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(aiLowMemoryMode = enabled) }
        }
    }

    fun refreshAiModels() {
        viewModelScope.launch {
            val models = withContext(Dispatchers.IO) {
                val dir = File(app.filesDir, "ai_models")
                if (!dir.exists() || !dir.isDirectory) {
                    emptyList()
                } else {
                    dir.walkTopDown()
                        .filter { it.isFile && it.length() > 0L }
                        .map {
                            AiModelEntry(
                                name = it.name,
                                filePath = it.absolutePath,
                                sizeBytes = it.length()
                            )
                        }
                        .sortedBy { it.name.lowercase() }
                        .toList()
                }
            }
            _aiModels.value = models
        }
    }

    fun deleteAiModel(entry: AiModelEntry) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                val modelsRoot = File(app.filesDir, "ai_models").canonicalFile
                val target = File(entry.filePath).canonicalFile
                if (target.path.startsWith(modelsRoot.path) && target.exists()) {
                    target.delete()
                } else false
            }
            if (deleted) {
                _statusMessage.value = "Deleted AI model \"${entry.name}\""
            } else {
                _statusMessage.value = "Unable to delete AI model"
            }
            refreshAiModels()
            refreshStorageUsage()
        }
    }

    fun refreshStorageUsage() {
        viewModelScope.launch {
            _storageUsage.value = withContext(Dispatchers.IO) {
                computeStorageUsage(app)
            }
        }
    }

    fun clearArtworkCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                AlbumArtCache.clearCache(app)
            }
            _statusMessage.value = "Artwork cache cleared"
            refreshStorageUsage()
        }
    }


    fun clearTempFiles() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                deleteTempFilesOnly(app)
            }
            _statusMessage.value = "Temporary files cleared"
            refreshStorageUsage()
        }
    }

    fun exportSettingsToUri(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = settingsRepo.exportSettingsJson()
                    app.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("Unable to open backup destination")
                }
            }
            _statusMessage.value = res.fold(
                onSuccess = { "Settings backup exported" },
                onFailure = { "Export failed: ${it.message ?: "Unable to write file"}" }
            )
        }
    }

    fun importSettingsFromUri(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
                        val limited = input.readNBytes(2 * 1024 * 1024)
                        limited
                    } ?: error("Unable to open selected backup file")
                    val raw = bytes.toString(Charsets.UTF_8)
                    settingsRepo.importSettingsJson(raw).getOrThrow()
                }
            }
            res.onSuccess { restored ->
                if (restored.autoLibraryScanEnabled && hasAudioPermission()) {
                    mediaStoreObserver.register()
                } else {
                    mediaStoreObserver.unregister()
                }
                _statusMessage.value = "Settings restored"
            }.onFailure {
                _statusMessage.value = "Restore failed: ${it.message ?: "Invalid backup file"}"
            }
        }
    }

    fun buildShareIntent(track: TrackEntity): Intent? {
        val shareUri = repo.getShareableUri(track) ?: return null
        val mime = when (track.format.uppercase()) {
            "MP3", "MPEG" -> "audio/mpeg"
            "M4A", "MP4", "AAC" -> "audio/mp4"
            "WAV" -> "audio/wav"
            "FLAC" -> "audio/flac"
            "OGG", "OPUS" -> "audio/ogg"
            else -> "audio/*"
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, shareUri)
            putExtra(Intent.EXTRA_SUBJECT, track.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Share \"${track.title}\"")
    }

    fun exportCurrentTrack(customBaseName: String? = null) {
        val st = playerState.value
        val track = st.currentTrack ?: return
        if (exportJob?.isActive == true) return

        val suggested = customBaseName?.trim()?.takeIf { it.isNotBlank() }
            ?: "${track.title}_tempo${st.dspState.tempoPercent.toInt()}"

        exportJob = viewModelScope.launch {
            _exportState.value = ExportUiState(
                trackTitle = track.title,
                progress = 0f,
                isExporting = true
            )
            try {
                val curSettings = settings.value
                val result = AudioExporter.exportProcessedTrack(
                    context = app,
                    track = track,
                    dspState = st.dspState,
                    qualityMode = coordinator.resolveEffectiveQualityMode(curSettings),
                    limiterEnabled = curSettings.limiterEnabled,
                    normalizationEnabled = curSettings.loudnessNormalizationEnabled,
                    outputFileBaseName = suggested,
                    onProgress = { pct ->
                        _exportState.update { cur ->
                            cur?.copy(progress = pct)
                        }
                    }
                )
                repo.importAudioUri(
                    uri = result.outputUri,
                    folderPathOverride = "Music/MusicSpeedExports",
                    folderNameOverride = "MusicSpeedExports"
                )
                _exportState.value = ExportUiState(
                    trackTitle = track.title,
                    progress = 1f,
                    isExporting = false,
                    isCompleted = true,
                    outputFileName = result.displayName
                )
                _statusMessage.value = "Exported \"${result.displayName}\" to Music/MusicSpeedExports"
            } catch (_: CancellationException) {
                _exportState.value = null
                _statusMessage.value = "Export canceled"
            } catch (e: Exception) {
                _exportState.value = ExportUiState(
                    trackTitle = track.title,
                    progress = 0f,
                    isExporting = false,
                    isCompleted = false,
                    errorMessage = e.message ?: "Unable to export audio track"
                )
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        _exportState.value = null
    }

    fun dismissExportDialog() {
        if (exportJob?.isActive != true) {
            _exportState.value = null
        }
    }

    fun scanDeviceMusic(silentIfUpToDate: Boolean = false, forceFullCheck: Boolean = true) {
        viewModelScope.launch {
            scanDeviceMusicInternal(silentIfUpToDate = silentIfUpToDate, forceFullCheck = forceFullCheck)
        }
    }

    private suspend fun scanDeviceMusicInternal(
        silentIfUpToDate: Boolean = false,
        forceFullCheck: Boolean = true
    ) {
        if (!forceFullCheck) {
            val sig = repo.getMediaStoreVersionSignature()
            val prevSig = settingsRepo.lastMediaStoreVersionFlow.first()
            if (sig != null && sig == prevSig) {
                if (!silentIfUpToDate) {
                    _statusMessage.value = "Library is up to date"
                }
                return
            }
        }
        _isScanning.value = true
        try {
            val count = repo.scanDeviceMediaStoreIncremental()
            repo.getMediaStoreVersionSignature()?.let { sig ->
                settingsRepo.setLastMediaStoreVersion(sig)
            }
            if (!silentIfUpToDate || count > 0) {
                _statusMessage.value = if (count > 0) {
                    "Updated $count audio file(s)"
                } else {
                    "Library is up to date"
                }
            }
        } catch (e: Exception) {
            _statusMessage.value = "Scan error: ${e.message ?: "Unable to read media store"}"
        } finally {
            _isScanning.value = false
        }
    }

    fun importAudioFiles(uris: List<Uri>, autoPlayFirst: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isScanning.value = true
            var firstTrack: TrackEntity? = null
            var imported = 0
            for (uri in uris) {
                val t = repo.importAudioUri(uri)
                if (t != null) {
                    if (firstTrack == null) firstTrack = t
                    imported++
                }
            }
            _isScanning.value = false
            if (imported > 0) {
                _statusMessage.value = "Added $imported audio file(s)"
                if (firstTrack != null && (autoPlayFirst || playerState.value.currentTrack == null)) {
                    coordinator.loadAndPlayTrack(firstTrack, autoPlay = true)
                }
            } else {
                _statusMessage.value = "Could not import selected file"
            }
        }
    }

    fun importFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val count = repo.scanSafFolder(treeUri)
                _statusMessage.value = "Added $count track(s) from folder"
            } catch (e: Exception) {
                _statusMessage.value = "Folder import failed: ${e.message}"
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun playTrack(track: TrackEntity, contextTracks: List<TrackEntity>? = null) {
        coordinator.loadAndPlayTrack(
            track = track,
            autoPlay = true,
            contextTrackIds = contextTracks?.map { it.id }
        )
    }

    fun playTracksList(tracks: List<TrackEntity>) {
        val first = tracks.firstOrNull() ?: return
        coordinator.loadAndPlayTrack(
            track = first,
            autoPlay = true,
            contextTrackIds = tracks.map { it.id }
        )
    }

    fun playNextInQueue(trackId: String) {
        viewModelScope.launch {
            val currentId = playerState.value.currentTrack?.id
            val existing = queueItems.value.map { it.trackId }.toMutableList()
            existing.remove(trackId)
            val insertIdx = if (currentId != null) {
                val idx = existing.indexOf(currentId)
                if (idx >= 0) idx + 1 else 0
            } else 0
            existing.add(insertIdx, trackId)
            repo.replaceQueue(existing)
            _statusMessage.value = "Playing next"
        }
    }

    fun playNextTracks(tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            val idsToInsert = tracks.map { it.id }.distinct()
            val insertSet = idsToInsert.toHashSet()
            val currentId = playerState.value.currentTrack?.id
            val existing = queueItems.value.map { it.trackId }.filterNot { it in insertSet }.toMutableList()
            val insertIdx = if (currentId != null) {
                val idx = existing.indexOf(currentId)
                if (idx >= 0) idx + 1 else 0
            } else 0
            existing.addAll(insertIdx, idsToInsert)
            repo.replaceQueue(existing)
            _statusMessage.value = "Playing ${idsToInsert.size} song(s) next"
        }
    }

    fun addToQueue(trackId: String) {
        viewModelScope.launch {
            repo.addToQueue(trackId, queueItems.value)
            _statusMessage.value = "Added to queue"
        }
    }

    fun addTracksToQueue(tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            val existing = queueItems.value.map { it.trackId }.toMutableList()
            val existingSet = existing.toHashSet()
            var added = 0
            for (t in tracks) {
                if (existingSet.add(t.id)) {
                    existing.add(t.id)
                    added++
                }
            }
            if (added > 0) {
                repo.replaceQueue(existing)
                _statusMessage.value = "Added $added song(s) to queue"
            } else {
                _statusMessage.value = "Songs already in queue"
            }
        }
    }

    fun removeFromQueue(queueId: Long) {
        viewModelScope.launch { repo.removeFromQueue(queueId) }
    }

    // Song 3-dot Menu Actions: Favorites, Hide/Unhide, Playlists, Details, Delete

    fun toggleFavorite(trackId: String) {
        viewModelScope.launch {
            val added = repo.toggleFavorite(trackId)
            _statusMessage.value = if (added) "Added to Favorites" else "Removed from Favorites"
        }
    }

    fun addTrackToFavorites(trackId: String) {
        viewModelScope.launch {
            val already = trackId in favoriteTrackIds.value
            if (!already) {
                repo.addFavorite(trackId)
                _statusMessage.value = "Added to Favorites"
            } else {
                _statusMessage.value = "Already in Favorites"
            }
        }
    }

    fun hideTrack(track: TrackEntity) {
        viewModelScope.launch {
            repo.hideTrack(track.id)
            _statusMessage.value = "Hidden \"${track.title}\" (restore in Settings)"
        }
    }

    fun unhideTrack(track: TrackEntity) {
        viewModelScope.launch {
            repo.unhideTrack(track.id)
            _statusMessage.value = "Restored \"${track.title}\""
        }
    }

    fun openTrackDetails(track: TrackEntity) {
        _trackDetailsState.value = TrackDetailsUiState(track = track, isLoading = true)
        viewModelScope.launch {
            val details = repo.inspectTrackTechnicalDetails(track)
            _trackDetailsState.value = TrackDetailsUiState(
                track = track,
                isLoading = false,
                details = details
            )
        }
    }

    fun dismissTrackDetails() {
        _trackDetailsState.value = null
    }

    fun createPlaylist(name: String, initialTrackId: String? = null) {
        viewModelScope.launch {
            val id = repo.createPlaylist(name)
            if (id > 0L) {
                if (initialTrackId != null) {
                    repo.addTrackToPlaylist(id, initialTrackId)
                    _statusMessage.value = "Created \"$name\" and added song"
                } else {
                    _statusMessage.value = "Created playlist \"$name\""
                }
            } else {
                _statusMessage.value = "Please enter a valid playlist name"
            }
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch {
            repo.renamePlaylist(playlistId, newName)
            _statusMessage.value = "Renamed playlist"
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            repo.deletePlaylist(playlistId)
            _statusMessage.value = "Playlist deleted"
        }
    }

    fun addTrackToPlaylist(playlistId: Long, playlistName: String, trackId: String) {
        viewModelScope.launch {
            val models = playlistUiModels.first()
            val existing = models.find { it.playlist.playlistId == playlistId }
            val alreadyPresent = existing?.tracks?.any { it.id == trackId } == true
            if (alreadyPresent) {
                _statusMessage.value = "Already in \"$playlistName\""
            } else {
                repo.addTrackToPlaylist(playlistId, trackId)
                _statusMessage.value = "Added to \"$playlistName\""
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackId: String) {
        viewModelScope.launch {
            repo.removeTrackFromPlaylist(playlistId, trackId)
            _statusMessage.value = "Removed from playlist"
        }
    }

    fun deleteTrackFromDevice(
        track: TrackEntity,
        onRequireScopedStoragePermission: (PendingIntent) -> Unit
    ) {
        viewModelScope.launch {
            val pendingIntent = runCatching { repo.createPlatformDeleteRequest(track) }.getOrNull()
            if (pendingIntent != null) {
                onRequireScopedStoragePermission(pendingIntent)
                return@launch
            }
            val deleted = repo.deleteLocalOrLegacyTrackFile(track)
            if (deleted) {
                coordinator.onTrackDeleted(track.id)
                _statusMessage.value = "Deleted \"${track.title}\""
            } else {
                _statusMessage.value = "Unable to delete file from device storage"
            }
        }
    }

    fun onScopedDeleteApproved(track: TrackEntity) {
        viewModelScope.launch {
            repo.purgeTrackFromDb(track.id)
            coordinator.onTrackDeleted(track.id)
            _statusMessage.value = "Deleted \"${track.title}\""
        }
    }

    // Audio Recorder Controls

    fun startRecording() = recorderManager.startRecording()
    fun pauseRecording() = recorderManager.pauseRecording()
    fun resumeRecording() = recorderManager.resumeRecording()
    fun discardRecording() = recorderManager.discardRecording()
    fun clearRecorderError() = recorderManager.clearError()

    fun stopAndSaveRecording(openInPlayer: Boolean = false) {
        viewModelScope.launch {
            val uri = recorderManager.stopAndSaveRecording() ?: return@launch
            val imported = repo.importAudioUri(
                uri = uri,
                folderPathOverride = "Music/MusicSpeedRecordings",
                folderNameOverride = "MusicSpeedRecordings"
            )
            if (imported != null) {
                _statusMessage.value = "Saved recording: ${imported.title}"
                if (openInPlayer) {
                    coordinator.loadAndPlayTrack(imported, autoPlay = true)
                }
            } else {
                _statusMessage.value = "Recording saved to Music/MusicSpeedRecordings"
            }
        }
    }

    // Essential Audio Processing Controls: Tempo, Pitch (0.10 precision), 6-Parameter Reverb

    fun setTempoPercent(tempoPercent: Float) {
        val rounded = round(tempoPercent.coerceIn(15f, 500f))
        coordinator.applyDspState(playerState.value.dspState.copy(tempoPercent = rounded))
    }

    fun resetTempo() {
        setTempoPercent(100f)
    }

    fun setPitchSemitones(semitones: Float) {
        val clean = snapPitchToTenth(semitones)
        coordinator.applyDspState(playerState.value.dspState.copy(pitchSemitones = clean))
    }

    fun resetPitch() {
        setPitchSemitones(0f)
    }

    fun setReverbEnabled(enabled: Boolean) {
        coordinator.applyDspState(playerState.value.dspState.copy(reverbEnabled = enabled))
    }

    fun updateReverbParameters(transform: (ReverbParameters) -> ReverbParameters) {
        val cur = playerState.value.dspState
        val nextParams = transform(cur.reverbParams)
        coordinator.applyDspState(
            cur.copy(
                reverbPresetId = "custom_unsaved",
                reverbPresetName = "Custom",
                reverbParams = nextParams
            )
        )
    }

    fun selectBuiltInReverbPreset(preset: BuiltInReverbPreset) {
        coordinator.applyDspState(
            playerState.value.dspState.copy(
                reverbEnabled = true,
                reverbPresetId = preset.id,
                reverbPresetName = preset.displayName,
                reverbParams = preset.params
            )
        )
    }

    fun applyCustomReverbPreset(preset: CustomReverbPresetEntity) {
        coordinator.applyDspState(
            playerState.value.dspState.copy(
                reverbEnabled = true,
                reverbPresetId = preset.presetId,
                reverbPresetName = preset.name,
                reverbParams = ReverbParameters(
                    wet = preset.wet,
                    stereoWidth = preset.stereoWidth,
                    damping = preset.damping,
                    roomSize = preset.roomSize,
                    preDelayMs = preset.preDelayMs,
                    lowCutHz = preset.lowCutHz
                )
            )
        )
    }

    fun saveCustomReverbPreset(name: String) {
        viewModelScope.launch {
            val saved = repo.saveCustomReverbPreset(name, playerState.value.dspState.reverbParams)
            coordinator.applyDspState(
                playerState.value.dspState.copy(
                    reverbPresetId = saved.presetId,
                    reverbPresetName = saved.name
                )
            )
            _statusMessage.value = "Saved preset \"${saved.name}\""
        }
    }

    fun deleteCustomReverbPreset(presetId: String) {
        viewModelScope.launch {
            repo.deleteCustomReverbPreset(presetId)
            val cur = playerState.value.dspState
            if (cur.reverbPresetId == presetId) {
                coordinator.applyDspState(
                    cur.copy(
                        reverbPresetId = "custom_unsaved",
                        reverbPresetName = "Custom"
                    )
                )
            }
            _statusMessage.value = "Deleted custom preset"
        }
    }

    fun restoreDefaultReverb(disableReverb: Boolean = false) {
        val def = BuiltInReverbPreset.DEFAULT_NEUTRAL
        val cur = playerState.value.dspState
        coordinator.applyDspState(
            cur.copy(
                reverbEnabled = if (disableReverb) false else cur.reverbEnabled,
                reverbPresetId = def.id,
                reverbPresetName = def.displayName,
                reverbParams = def.params
            )
        )
    }

    fun resetAllEffects() {
        coordinator.applyDspState(AudioProcessingState())
    }

    companion object {
        private val TITLE_ASC_COMPARATOR = Comparator<TrackEntity> { a, b ->
            String.CASE_INSENSITIVE_ORDER.compare(a.title, b.title)
        }

        private val TITLE_DESC_COMPARATOR = Comparator<TrackEntity> { a, b ->
            String.CASE_INSENSITIVE_ORDER.compare(b.title, a.title)
        }

        fun snapPitchToTenth(semitones: Float): Float {
            val snapped = round(semitones.coerceIn(-24f, 24f) * 10f) / 10f
            return if (abs(snapped) < 0.001f) 0f else snapped
        }

        fun filterByQuery(tracks: List<TrackEntity>, query: String): List<TrackEntity> {
            val q = query.trim()
            if (q.isEmpty()) return tracks
            return tracks.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.artist.contains(q, ignoreCase = true) ||
                    it.album.contains(q, ignoreCase = true) ||
                    it.folderName.contains(q, ignoreCase = true)
            }
        }

        fun sortTracks(tracks: List<TrackEntity>, order: SortOrder): List<TrackEntity> = when (order) {
            SortOrder.TITLE_ASC -> tracks.sortedWith(TITLE_ASC_COMPARATOR)
            SortOrder.TITLE_DESC -> tracks.sortedWith(TITLE_DESC_COMPARATOR)
            SortOrder.MODIFIED_NEWEST -> tracks.sortedByDescending { it.lastModifiedMs }
            SortOrder.MODIFIED_OLDEST -> tracks.sortedBy { it.lastModifiedMs }
        }

        fun folderKeyForTrack(track: TrackEntity): String =
            track.folderPath.ifBlank { track.folderName.ifBlank { "Internal Audio" } }

        fun filterTracksByFolders(
            tracks: List<TrackEntity>,
            includedFolders: Set<String>,
            excludedFolders: Set<String>
        ): List<TrackEntity> {
            if (includedFolders.isEmpty() && excludedFolders.isEmpty()) return tracks
            return tracks.filter { track ->
                val key = folderKeyForTrack(track)
                if (includedFolders.isNotEmpty() && key !in includedFolders) return@filter false
                key !in excludedFolders
            }
        }

        private val NORM_TITLE_REGEX = Regex("\\s*(\\([0-9]+\\)|[-_ ]+copy)$", RegexOption.IGNORE_CASE)
        private val MULTI_SPACE_REGEX = Regex("\\s+")

        fun findDuplicateGroups(tracks: List<TrackEntity>): List<DuplicateTrackGroup> {
            if (tracks.size < 2) return emptyList()
            fun normalizeTitle(t: String): String =
                t.trim().lowercase()
                    .replace(NORM_TITLE_REGEX, "")
                    .replace(MULTI_SPACE_REGEX, " ")
                    .trim()
                    .ifBlank { t.trim().lowercase() }

            val buckets = LinkedHashMap<String, MutableList<TrackEntity>>()
            for (track in tracks) {
                val key = normalizeTitle(track.title)
                buckets.getOrPut(key) { mutableListOf() }.add(track)
            }

            val result = mutableListOf<DuplicateTrackGroup>()
            for ((normTitle, group) in buckets) {
                if (group.size < 2) continue
                val remaining = group.sortedBy { it.durationMs }.toMutableList()
                var clusterIdx = 0
                while (remaining.isNotEmpty()) {
                    val anchor = remaining.removeAt(0)
                    val cluster = mutableListOf(anchor)
                    val it = remaining.iterator()
                    while (it.hasNext()) {
                        val candidate = it.next()
                        val durDiff = abs(candidate.durationMs - anchor.durationMs)
                        val sameBytes = anchor.sizeBytes > 0L && candidate.sizeBytes == anchor.sizeBytes
                        if (durDiff <= 1500L || (sameBytes && durDiff <= 3000L)) {
                            cluster.add(candidate)
                            it.remove()
                        }
                    }
                    if (cluster.size > 1) {
                        result.add(
                            DuplicateTrackGroup(
                                key = "${normTitle}_$clusterIdx",
                                displayTitle = anchor.title,
                                tracks = cluster
                            )
                        )
                        clusterIdx++
                    }
                }
            }
            return result.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayTitle })
        }

        internal fun computeStorageUsage(context: Application): StorageUsageBreakdown {
            val thumbDir = File(context.cacheDir, "thumb_cache")
            val artBytes = dirBytes(thumbDir)

            var tempBytes = 0L
            context.cacheDir.listFiles()?.forEach { child ->
                if (child.name != "thumb_cache") {
                    tempBytes += fileOrDirBytes(child)
                }
            }
            context.filesDir.listFiles()?.forEach { child ->
                if (isTempStorageFile(child)) {
                    tempBytes += fileOrDirBytes(child)
                }
            }
            return StorageUsageBreakdown(
                artworkCacheBytes = artBytes,
                tempFilesBytes = tempBytes
            )
        }

        internal fun deleteTempFilesOnly(context: Application) {
            context.cacheDir.listFiles()?.forEach { child ->
                if (child.name != "thumb_cache") {
                    child.deleteRecursively()
                }
            }
            context.filesDir.listFiles()?.forEach { child ->
                if (isTempStorageFile(child)) {
                    child.deleteRecursively()
                }
            }
        }

        private fun isTempStorageFile(file: File): Boolean {
            val n = file.name.lowercase()
            return n.endsWith(".tmp") || n.startsWith("tmp_") || n.startsWith("export_tmp") || n == "temp"
        }

        private fun dirBytes(dir: File): Long {
            if (!dir.exists()) return 0L
            return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }

        private fun fileOrDirBytes(file: File): Long {
            if (!file.exists()) return 0L
            return if (file.isDirectory) dirBytes(file) else file.length()
        }
    }
}
