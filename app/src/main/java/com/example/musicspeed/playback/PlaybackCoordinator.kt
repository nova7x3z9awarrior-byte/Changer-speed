package com.example.musicspeed.playback

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Immutable
import com.example.musicspeed.core.util.DevicePerformanceProfile
import com.example.musicspeed.data.datastore.AppSettings
import com.example.musicspeed.data.datastore.SettingsRepository
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.data.repository.MusicRepository
import com.example.musicspeed.domain.model.AudioProcessingState
import com.example.musicspeed.domain.model.AudioQualityMode
import com.example.musicspeed.domain.model.PlaybackMode
import com.example.musicspeed.domain.model.StopPlayingAtOption
import com.example.musicspeed.dsp.NativeAudioEngine
import com.example.musicspeed.service.MusicPlaybackService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicLong

@Immutable
data class MiniPlayerState(
    val currentTrack: TrackEntity? = null,
    val isLoadingTrack: Boolean = false,
    val isPlaying: Boolean = false,
    val loadError: String? = null
)

@Immutable
data class PlayerUiState(
    val currentTrack: TrackEntity? = null,
    val isLoadingTrack: Boolean = false,
    val loadError: String? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val playbackMode: PlaybackMode = PlaybackMode.PLAY_TO_END,
    val stopAtOption: StopPlayingAtOption = StopPlayingAtOption.AFTER_CURRENT_TRACK,
    val stopAtRemainingMs: Long? = null,
    val dspState: AudioProcessingState = AudioProcessingState(),
    val waveformPeaks: FloatArray = FloatArray(0)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PlayerUiState) return false
        return currentTrack == other.currentTrack &&
            isLoadingTrack == other.isLoadingTrack &&
            loadError == other.loadError &&
            isPlaying == other.isPlaying &&
            durationMs == other.durationMs &&
            shuffleEnabled == other.shuffleEnabled &&
            playbackMode == other.playbackMode &&
            stopAtOption == other.stopAtOption &&
            stopAtRemainingMs == other.stopAtRemainingMs &&
            dspState == other.dspState &&
            waveformPeaks.contentEquals(other.waveformPeaks)
    }

    override fun hashCode(): Int {
        var result = currentTrack?.hashCode() ?: 0
        result = 31 * result + isLoadingTrack.hashCode()
        result = 31 * result + (loadError?.hashCode() ?: 0)
        result = 31 * result + isPlaying.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + shuffleEnabled.hashCode()
        result = 31 * result + playbackMode.hashCode()
        result = 31 * result + stopAtOption.hashCode()
        result = 31 * result + (stopAtRemainingMs?.hashCode() ?: 0)
        result = 31 * result + dspState.hashCode()
        result = 31 * result + waveformPeaks.contentHashCode()
        return result
    }
}

class PlaybackCoordinator(
    private val context: Context,
    private val repository: MusicRepository,
    private val settingsRepo: SettingsRepository
) {
    companion object {
        private const val TAG = "PlaybackCoordinator"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    // Isolated high-frequency playback position stream so LibraryScreen & static player panels never recompose at 13Hz
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    val miniPlayerState: StateFlow<MiniPlayerState> = _uiState
        .map {
            MiniPlayerState(
                currentTrack = it.currentTrack,
                isLoadingTrack = it.isLoadingTrack,
                isPlaying = it.isPlaying,
                loadError = it.loadError
            )
        }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, MiniPlayerState())

    private val loadGeneration = AtomicLong(0L)
    private val loadMutex = Mutex()
    private var activeLoadJob: Job? = null
    private var activeStreamJob: Job? = null
    private var activeWaveformJob: Job? = null
    private var activeDecodeController: StreamingDecodeController? = null
    private var positionTickerJob: Job? = null
    private var stopAtTimerJob: Job? = null
    private var activeContextTrackIds: List<String> = emptyList()

    private var usingAudioTrackFallback = false
    private var fallbackAudioTrackJob: Job? = null
    private var currentSettings = AppSettings()
    private val hardwareSpec by lazy { DevicePerformanceProfile.resolve(context) }
    private var isNativeSessionInitialized = false
    private var persistDspJob: Job? = null
    private var lastDspNotifMs = 0L

    private var onServiceMetadataChanged: ((TrackEntity?, Boolean, Long, Float) -> Unit)? = null

    init {
        scope.launch {
            val initial = settingsRepo.settingsFlow.first()
            currentSettings = initial
            val restoredDsp = AudioProcessingState(
                tempoPercent = initial.tempoPercent,
                pitchSemitones = initial.pitchSemitones,
                reverbEnabled = initial.reverbEnabled,
                reverbPresetId = initial.reverbPresetId,
                reverbPresetName = initial.reverbPresetName,
                reverbParams = initial.reverbParams
            )
            _uiState.update {
                it.copy(
                    dspState = restoredDsp,
                    shuffleEnabled = initial.shuffleEnabled,
                    playbackMode = initial.playbackMode,
                    stopAtOption = initial.stopAtOption
                )
            }
            if (initial.playbackMode == PlaybackMode.STOP_AT && initial.stopAtOption.minutes > 0) {
                armStopAtTimer(initial.stopAtOption)
            }

            settingsRepo.settingsFlow.drop(1).collect { s ->
                val engineChanged =
                    s.audioQualityMode != currentSettings.audioQualityMode ||
                    s.autoAudioQuality != currentSettings.autoAudioQuality ||
                    s.smoothTransitions != currentSettings.smoothTransitions ||
                    s.limiterEnabled != currentSettings.limiterEnabled ||
                    s.loudnessNormalizationEnabled != currentSettings.loudnessNormalizationEnabled
                val bufferChanged =
                    s.audioLatencyMode != currentSettings.audioLatencyMode ||
                    s.audioBufferSize != currentSettings.audioBufferSize
                currentSettings = s
                if (isNativeSessionInitialized) {
                    if (engineChanged) {
                        pushEngineQualityToNative(s)
                    }
                    if (bufferChanged) {
                        NativeAudioEngine.setAudioBufferConfig(
                            s.audioLatencyMode.nativeMode,
                            s.audioBufferSize.frames
                        )
                        if (!usingAudioTrackFallback && _uiState.value.currentTrack != null) {
                            val wasPlaying = _uiState.value.isPlaying
                            val reopened = withContext(Dispatchers.IO) {
                                NativeAudioEngine.init(NativeAudioEngine.getStreamSampleRate(), 0)
                            }
                            if (reopened && wasPlaying) {
                                NativeAudioEngine.play(allowWithoutOboe = false)
                            }
                        }
                    }
                }
            }
        }
    }

    fun resolveEffectiveQualityMode(s: AppSettings = currentSettings): AudioQualityMode {
        if (!s.autoAudioQuality) return s.audioQualityMode
        return when {
            hardwareSpec.isLowRamDevice -> AudioQualityMode.POWER_SAVING
            hardwareSpec.cpuCores >= 6 && hardwareSpec.memoryClassMb >= 256 -> AudioQualityMode.HIGH_FIDELITY
            else -> AudioQualityMode.BALANCED
        }
    }

    fun attachServiceCallback(callback: (TrackEntity?, Boolean, Long, Float) -> Unit) {
        onServiceMetadataChanged = callback
    }

    fun isBackgroundPlaybackEnabled(): Boolean = currentSettings.backgroundPlaybackEnabled

    fun releaseForTaskRemoval() {
        loadGeneration.incrementAndGet()
        activeLoadJob?.cancel()
        activeStreamJob?.cancel()
        activeWaveformJob?.cancel()
        persistDspJob?.cancel()
        cancelStopAtTimer()
        stopPositionTicker()
        stopFallbackAudioTrack()
        if (isNativeSessionInitialized) {
            NativeAudioEngine.stop()
            NativeAudioEngine.clearTrack()
            NativeAudioEngine.close()
            isNativeSessionInitialized = false
        }
        _positionMs.value = 0L
        _uiState.update { it.copy(isLoadingTrack = false, isPlaying = false) }
    }

    private fun ensureServiceStarted() {
        val intent = Intent(context, MusicPlaybackService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.startForegroundService(intent) }
                .onFailure { Log.w(TAG, "Unable to start foreground service: ${it.message}") }
        } else {
            runCatching { context.startService(intent) }
                .onFailure { Log.w(TAG, "Unable to start service: ${it.message}") }
        }
    }

    private fun notifyService() {
        val st = _uiState.value
        val speed = st.dspState.tempoPercent / 100f
        onServiceMetadataChanged?.invoke(st.currentTrack, st.isPlaying, _positionMs.value, speed)
    }

    /**
     * Runs only while playback is active to prevent idle CPU/battery wakeups.
     */
    private fun startPositionTickerIfNeeded() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            var stalledCheckTicks = 0
            var lastCallbackCount = NativeAudioEngine.getCallbackCount()

            while (isActive) {
                val st = _uiState.value
                val nativePlaying = NativeAudioEngine.isPlaying()
                if (!st.isPlaying && !nativePlaying) {
                    break
                }

                // Recover cleanly if Oboe stream disconnected (e.g., audio route / BT change)
                if (!usingAudioTrackFallback && NativeAudioEngine.consumeStreamDisconnected()) {
                    Log.i(TAG, "Oboe stream disconnected; reopening audio output")
                    val reopened = withContext(Dispatchers.IO) {
                        NativeAudioEngine.init(NativeAudioEngine.getStreamSampleRate(), 0)
                    }
                    if (!reopened) {
                        switchToAudioTrackFallback()
                    } else {
                        NativeAudioEngine.play(allowWithoutOboe = false)
                    }
                }

                val posMs = NativeAudioEngine.getPositionMs().toLong()
                    .coerceIn(0L, st.durationMs.coerceAtLeast(1L))
                val finished = NativeAudioEngine.consumeTrackFinished()
                val stillPlaying = NativeAudioEngine.isPlaying() && !finished

                _positionMs.value = posMs
                if (st.isPlaying != stillPlaying) {
                    _uiState.update { it.copy(isPlaying = stillPlaying) }
                }

                // Watchdog: if Oboe claimed Started but callback never fired after ~600ms,
                // engage standard Android AudioTrack PCM output seamlessly.
                if (!usingAudioTrackFallback && stillPlaying) {
                    val currentCb = NativeAudioEngine.getCallbackCount()
                    if (currentCb == lastCallbackCount) {
                        stalledCheckTicks++
                        if (stalledCheckTicks >= 8) {
                            Log.w(TAG, "Oboe callback did not fire; switching to AudioTrack fallback")
                            switchToAudioTrackFallback()
                            stalledCheckTicks = 0
                        }
                    } else {
                        stalledCheckTicks = 0
                        lastCallbackCount = currentCb
                    }
                }

                if (finished) {
                    stopFallbackAudioTrack()
                    stopPositionTicker()
                    handleTrackFinished()
                    break
                }
                delay(75L)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    fun clearLoadError() {
        _uiState.update { it.copy(loadError = null) }
    }

    fun loadAndPlayTrack(
        track: TrackEntity,
        autoPlay: Boolean = true,
        contextTrackIds: List<String>? = null
    ) {
        if (contextTrackIds != null) {
            activeContextTrackIds = contextTrackIds
        }
        val startElapsedMs = SystemClock.elapsedRealtime()
        val myGen = loadGeneration.incrementAndGet()
        activeLoadJob?.cancel()
        activeStreamJob?.cancel()
        activeWaveformJob?.cancel()
        stopPositionTicker()
        stopFallbackAudioTrack()
        NativeAudioEngine.pause()

        activeLoadJob = scope.launch {
            loadMutex.withLock {
                if (loadGeneration.get() != myGen) return@withLock

                _positionMs.value = 0L
                _uiState.update {
                    it.copy(
                        currentTrack = track,
                        isLoadingTrack = true,
                        loadError = null,
                        isPlaying = false,
                        durationMs = track.durationMs.coerceAtLeast(0L),
                        waveformPeaks = FloatArray(0)
                    )
                }

                try {
                    // 1. Validate URI permission, file readability, non-empty size & audio stream
                    val meta = withContext(Dispatchers.IO) {
                        AudioDecoder.validateAndInspect(context, track.uriString)
                    }
                    ensureActive()
                    if (loadGeneration.get() != myGen) return@withLock

                    // 2. Push latency/buffer config and initialize Oboe stream (preferring native device sample rate)
                    val oboeReady = withContext(Dispatchers.IO) {
                        NativeAudioEngine.setAudioBufferConfig(
                            currentSettings.audioLatencyMode.nativeMode,
                            currentSettings.audioBufferSize.frames
                        )
                        NativeAudioEngine.init(0, 0)
                    }
                    isNativeSessionInitialized = true
                    val targetSampleRate = if (oboeReady) {
                        NativeAudioEngine.getStreamSampleRate()
                    } else {
                        48000
                    }

                    val effectiveDurationMs = if (meta.durationMs > 0L) meta.durationMs else track.durationMs
                    val estFrames = ((effectiveDurationMs / 1000.0) * targetSampleRate).toLong().coerceAtLeast(0L)
                    NativeAudioEngine.beginStreamingTrack(targetSampleRate, estFrames)
                    pushEngineQualityToNative(currentSettings)
                    pushDspToNative(_uiState.value.dspState)

                    val controller = StreamingDecodeController()
                    activeDecodeController = controller
                    val initialReadyDeferred = CompletableDeferred<Unit>()

                    // 3. Start streaming decoder coroutine (feeds C++ ring buffer progressively)
                    activeStreamJob = scope.launch(Dispatchers.IO) {
                        try {
                            AudioDecoder.streamDecodeToEngine(
                                context = context,
                                uriString = track.uriString,
                                targetSampleRate = targetSampleRate,
                                controller = controller,
                                shouldPauseProduction = {
                                    val tempoRatio = (_uiState.value.dspState.tempoPercent / 100.0).coerceAtLeast(1.0)
                                    val baseLookahead = if (hardwareSpec.isLowRamDevice) 10_000.0 else 14_000.0
                                    val highWaterMs = (baseLookahead * tempoRatio).coerceAtMost(hardwareSpec.decodeLookaheadMaxMs)
                                    NativeAudioEngine.getBufferedAheadMs() > highWaterMs
                                },
                                onMetadata = { durMs, _ ->
                                    if (loadGeneration.get() == myGen && durMs > 0L) {
                                        _uiState.update { it.copy(durationMs = durMs) }
                                    }
                                },
                                onPushChunk = { pcm, frames ->
                                    if (loadGeneration.get() == myGen) {
                                        NativeAudioEngine.pushStreamPcm(pcm, frames)
                                    }
                                },
                                onInitialReady = {
                                    initialReadyDeferred.complete(Unit)
                                },
                                onSeekReset = { actualFrame ->
                                    if (loadGeneration.get() == myGen) {
                                        NativeAudioEngine.resetForSeek(actualFrame)
                                    }
                                },
                                onEofReached = {
                                    if (loadGeneration.get() == myGen) {
                                        NativeAudioEngine.markStreamEof()
                                        val actualDur = NativeAudioEngine.getDurationMs().toLong()
                                        if (actualDur > 0L) {
                                            _uiState.update { it.copy(durationMs = actualDur) }
                                        }
                                    }
                                }
                            )
                        } catch (ce: CancellationException) {
                            initialReadyDeferred.cancel(ce)
                            throw ce
                        } catch (t: Throwable) {
                            Log.e(TAG, "Stream decoder failure: ${t.message}")
                            if (!initialReadyDeferred.isCompleted) {
                                initialReadyDeferred.completeExceptionally(t)
                            } else if (loadGeneration.get() == myGen) {
                                stopPositionTicker()
                                _uiState.update {
                                    it.copy(
                                        isLoadingTrack = false,
                                        isPlaying = false,
                                        loadError = t.message ?: "Audio decoding error"
                                    )
                                }
                            }
                        }
                    }

                    // 4. Wait with hard timeout for initial playable frames (never hang forever)
                    withTimeout(12_000L) {
                        initialReadyDeferred.await()
                    }
                    ensureActive()
                    if (loadGeneration.get() != myGen) return@withLock

                    // 5. Loading succeeded: clear loading indicator & start verified playback
                    _uiState.update {
                        it.copy(
                            isLoadingTrack = false,
                            loadError = null,
                            durationMs = it.durationMs.coerceAtLeast(NativeAudioEngine.getDurationMs().toLong())
                        )
                    }

                    val startupMs = SystemClock.elapsedRealtime() - startElapsedMs
                    Log.i(
                        TAG,
                        "Track ready in ${startupMs}ms (src=${meta.sampleRate}Hz/${meta.channels}ch -> out=${targetSampleRate}Hz, oboe=$oboeReady)"
                    )

                    settingsRepo.setLastTrackId(track.id)
                    repository.recordPlayback(track.id, 0L)

                    if (autoPlay) {
                        startPlaybackVerified(oboePreferred = oboeReady)
                    } else {
                        notifyService()
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.e(TAG, "Track load failed: ${t.message}")
                    activeStreamJob?.cancel()
                    NativeAudioEngine.clearTrack()
                    stopPositionTicker()
                    if (loadGeneration.get() == myGen) {
                        _uiState.update {
                            it.copy(
                                isLoadingTrack = false,
                                isPlaying = false,
                                loadError = t.message ?: "Unable to play audio file"
                            )
                        }
                        notifyService()
                    }
                } finally {
                    if (loadGeneration.get() == myGen && _uiState.value.isLoadingTrack) {
                        _uiState.update { it.copy(isLoadingTrack = false) }
                    }
                }
            }
        }
    }

    private fun launchWaveformLoad(track: TrackEntity, gen: Long) {
        activeWaveformJob?.cancel()
        activeWaveformJob = scope.launch(Dispatchers.IO) {
            val waveformDir = File(context.filesDir, "waveforms").apply { mkdirs() }
            val peaksFile = File(waveformDir, "${track.id.hashCode()}_${track.lastModifiedMs}.peaks")
            val cached = AudioDecoder.loadPeaksFromFile(peaksFile)
            val peaks = cached ?: AudioDecoder.extractFastWaveformPeaks(context, track.uriString, 96).also {
                AudioDecoder.savePeaksToFile(peaksFile, it)
            }
            if (loadGeneration.get() == gen && isActive) {
                _uiState.update { it.copy(waveformPeaks = peaks) }
            }
        }
    }

    private fun startPlaybackVerified(oboePreferred: Boolean) {
        ensureServiceStarted()
        if (oboePreferred) {
            usingAudioTrackFallback = false
            val started = NativeAudioEngine.play(allowWithoutOboe = false)
            if (started && NativeAudioEngine.isPlaying()) {
                _uiState.update { it.copy(isPlaying = true, loadError = null) }
                startPositionTickerIfNeeded()
                notifyService()
                return
            }
        }
        switchToAudioTrackFallback()
    }

    private fun switchToAudioTrackFallback() {
        if (fallbackAudioTrackJob?.isActive == true) return
        usingAudioTrackFallback = true
        val started = NativeAudioEngine.play(allowWithoutOboe = true)
        if (!started) {
            stopPositionTicker()
            _uiState.update {
                it.copy(isPlaying = false, loadError = "Audio output engine unavailable")
            }
            return
        }
        _uiState.update { it.copy(isPlaying = true, loadError = null) }
        startPositionTickerIfNeeded()
        notifyService()

        val sampleRate = NativeAudioEngine.getStreamSampleRate()
        fallbackAudioTrackJob = scope.launch(Dispatchers.IO) {
            val minBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_FLOAT
            ).coerceAtLeast(4096)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBytes * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull()

            if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track?.release() }
                NativeAudioEngine.pause()
                stopPositionTicker()
                _uiState.update {
                    it.copy(isPlaying = false, loadError = "Unable to open device audio output")
                }
                return@launch
            }

            val blockFrames = 1024
            val buf = FloatArray(blockFrames * 2)
            try {
                track.play()
                while (isActive && NativeAudioEngine.isPlaying()) {
                    val produced = NativeAudioEngine.renderAudioBlock(buf, blockFrames)
                    if (produced > 0) {
                        track.write(buf, 0, produced * 2, AudioTrack.WRITE_BLOCKING)
                    } else {
                        delay(15L)
                    }
                }
            } finally {
                runCatching { track.pause() }
                runCatching { track.flush() }
                runCatching { track.release() }
            }
        }
    }

    private fun stopFallbackAudioTrack() {
        fallbackAudioTrackJob?.cancel()
        fallbackAudioTrackJob = null
        usingAudioTrackFallback = false
    }

    fun play() {
        val st = _uiState.value
        if (st.currentTrack == null || st.isLoadingTrack) return
        startPlaybackVerified(oboePreferred = !usingAudioTrackFallback)
    }

    fun pause() {
        NativeAudioEngine.pause()
        stopPositionTicker()
        stopFallbackAudioTrack()
        val pos = NativeAudioEngine.getPositionMs().toLong()
        _positionMs.value = pos
        _uiState.update { it.copy(isPlaying = false) }
        _uiState.value.currentTrack?.let { t ->
            scope.launch { repository.recordPlayback(t.id, pos) }
        }
        notifyService()
    }

    fun togglePlayPause() {
        if (_uiState.value.isLoadingTrack) return
        if (_uiState.value.isPlaying) pause() else play()
    }

    fun stop() {
        NativeAudioEngine.stop()
        stopPositionTicker()
        stopFallbackAudioTrack()
        _positionMs.value = 0L
        _uiState.update { it.copy(isPlaying = false) }
        notifyService()
    }

    fun onTrackDeleted(trackId: String) {
        if (_uiState.value.currentTrack?.id == trackId) {
            loadGeneration.incrementAndGet()
            activeLoadJob?.cancel()
            activeStreamJob?.cancel()
            activeWaveformJob?.cancel()
            stopPositionTicker()
            stopFallbackAudioTrack()
            NativeAudioEngine.clearTrack()
            _positionMs.value = 0L
            _uiState.update {
                it.copy(
                    currentTrack = null,
                    isLoadingTrack = false,
                    isPlaying = false,
                    durationMs = 0L,
                    waveformPeaks = FloatArray(0)
                )
            }
            notifyService()
        }
    }

    fun seekToMs(ms: Long) {
        val dur = _uiState.value.durationMs.coerceAtLeast(0L)
        val clamped = ms.coerceIn(0L, dur)
        val hitBuffered = NativeAudioEngine.seekInBufferIfAvailable(clamped.toDouble())
        if (!hitBuffered) {
            activeDecodeController?.requestSeek(clamped)
        }
        _positionMs.value = clamped
        notifyService()
    }

    fun seekRelativeSeconds(deltaSec: Int) {
        seekToMs(_positionMs.value + deltaSec * 1000L)
    }

    fun toggleShuffle() {
        val next = !_uiState.value.shuffleEnabled
        _uiState.update { it.copy(shuffleEnabled = next) }
        scope.launch { settingsRepo.updateSettings { it.copy(shuffleEnabled = next) } }
    }

    fun cyclePlaybackMode(): PlaybackMode {
        val next = when (_uiState.value.playbackMode) {
            PlaybackMode.PLAY_TO_END -> PlaybackMode.REPEAT_ALL
            PlaybackMode.REPEAT_ALL -> PlaybackMode.REPEAT_ONE
            PlaybackMode.REPEAT_ONE -> PlaybackMode.STOP_AT
            PlaybackMode.STOP_AT -> PlaybackMode.PLAY_TO_END
        }
        setPlaybackMode(next)
        return next
    }

    fun setPlaybackMode(mode: PlaybackMode) {
        _uiState.update { it.copy(playbackMode = mode) }
        if (mode == PlaybackMode.STOP_AT) {
            armStopAtTimer(_uiState.value.stopAtOption)
        } else {
            cancelStopAtTimer()
        }
        scope.launch { settingsRepo.updateSettings { it.copy(playbackMode = mode) } }
    }

    fun setStopAtOption(option: StopPlayingAtOption) {
        _uiState.update {
            it.copy(
                playbackMode = PlaybackMode.STOP_AT,
                stopAtOption = option
            )
        }
        armStopAtTimer(option)
        scope.launch {
            settingsRepo.updateSettings {
                it.copy(
                    playbackMode = PlaybackMode.STOP_AT,
                    stopAtOption = option
                )
            }
        }
    }

    private fun armStopAtTimer(option: StopPlayingAtOption) {
        stopAtTimerJob?.cancel()
        if (option.minutes <= 0) {
            _uiState.update { it.copy(stopAtRemainingMs = null) }
            return
        }
        val totalMs = option.minutes * 60_000L
        _uiState.update { it.copy(stopAtRemainingMs = totalMs) }
        stopAtTimerJob = scope.launch {
            var remaining = totalMs
            while (remaining > 0L && isActive && _uiState.value.playbackMode == PlaybackMode.STOP_AT) {
                delay(1000L)
                if (_uiState.value.isPlaying) {
                    remaining = (remaining - 1000L).coerceAtLeast(0L)
                    _uiState.update { it.copy(stopAtRemainingMs = remaining) }
                }
            }
            if (isActive && _uiState.value.playbackMode == PlaybackMode.STOP_AT && remaining <= 0L) {
                pause()
                _uiState.update { it.copy(stopAtRemainingMs = null) }
            }
        }
    }

    private fun cancelStopAtTimer() {
        stopAtTimerJob?.cancel()
        stopAtTimerJob = null
        _uiState.update { it.copy(stopAtRemainingMs = null) }
    }

    private fun handleTrackFinished() {
        scope.launch {
            val st = _uiState.value
            when (st.playbackMode) {
                PlaybackMode.REPEAT_ONE -> {
                    if (st.currentTrack != null) {
                        seekToMs(0L)
                        play()
                    }
                }
                PlaybackMode.STOP_AT -> {
                    if (st.stopAtOption == StopPlayingAtOption.AFTER_CURRENT_TRACK) {
                        NativeAudioEngine.pause()
                        _positionMs.value = 0L
                        _uiState.update { it.copy(isPlaying = false) }
                        notifyService()
                    } else {
                        skipToNext(fromAutoFinish = true)
                    }
                }
                PlaybackMode.PLAY_TO_END,
                PlaybackMode.REPEAT_ALL -> {
                    skipToNext(fromAutoFinish = true)
                }
            }
        }
    }

    private fun filterAllowedTracks(tracks: List<TrackEntity>, hiddenIds: Set<String>): List<TrackEntity> {
        val inc = currentSettings.includedFolderPaths
        val exc = currentSettings.excludedFolderPaths
        return tracks.filter { track ->
            if (track.id in hiddenIds) return@filter false
            val key = track.folderPath.ifBlank { track.folderName.ifBlank { "Internal Audio" } }
            if (inc.isNotEmpty() && key !in inc) return@filter false
            key !in exc
        }
    }

    fun skipToNext(fromAutoFinish: Boolean = false) {
        scope.launch {
            val queue = repository.queueItems.first()
            val allTracks = repository.allTracks.first()
            val hiddenIds = repository.hiddenTrackIds.first().toSet()
            val visibleTracks = filterAllowedTracks(allTracks, hiddenIds)
            val visibleIds = visibleTracks.map { it.id }.toSet()

            val orderedIds = when {
                queue.isNotEmpty() -> queue.map { it.trackId }.filter { it in visibleIds }
                activeContextTrackIds.isNotEmpty() -> activeContextTrackIds.filter { it in visibleIds }
                else -> visibleTracks.map { it.id }
            }
            if (orderedIds.isEmpty()) return@launch

            val currentId = _uiState.value.currentTrack?.id
            val st = _uiState.value
            val nextId = if (st.shuffleEnabled && orderedIds.size > 1) {
                orderedIds.filter { it != currentId }.random()
            } else {
                val idx = orderedIds.indexOf(currentId)
                when {
                    idx < 0 -> orderedIds.first()
                    idx + 1 < orderedIds.size -> orderedIds[idx + 1]
                    st.playbackMode == PlaybackMode.REPEAT_ALL || !fromAutoFinish -> orderedIds.first()
                    else -> {
                        // PLAY_TO_END / timed STOP_AT reached end of queue: stop cleanly without restarting
                        NativeAudioEngine.pause()
                        _positionMs.value = 0L
                        _uiState.update { it.copy(isPlaying = false) }
                        notifyService()
                        return@launch
                    }
                }
            }
            visibleTracks.find { it.id == nextId }?.let { loadAndPlayTrack(it, autoPlay = true) }
        }
    }

    fun skipToPrevious() {
        if (_positionMs.value > 4000L) {
            seekToMs(0L)
            return
        }
        scope.launch {
            val queue = repository.queueItems.first()
            val allTracks = repository.allTracks.first()
            val hiddenIds = repository.hiddenTrackIds.first().toSet()
            val visibleTracks = filterAllowedTracks(allTracks, hiddenIds)
            val visibleIds = visibleTracks.map { it.id }.toSet()

            val orderedIds = when {
                queue.isNotEmpty() -> queue.map { it.trackId }.filter { it in visibleIds }
                activeContextTrackIds.isNotEmpty() -> activeContextTrackIds.filter { it in visibleIds }
                else -> visibleTracks.map { it.id }
            }
            if (orderedIds.isEmpty()) return@launch
            val idx = orderedIds.indexOf(_uiState.value.currentTrack?.id)
            val prevIdx = if (idx <= 0) orderedIds.lastIndex else idx - 1
            visibleTracks.find { it.id == orderedIds[prevIdx] }?.let { loadAndPlayTrack(it, autoPlay = true) }
        }
    }

    fun applyDspState(newState: AudioProcessingState) {
        val rp = newState.reverbParams.copy(
            wet = newState.reverbParams.wet.coerceIn(0f, 1f),
            stereoWidth = newState.reverbParams.stereoWidth.coerceIn(0f, 1f),
            damping = newState.reverbParams.damping.coerceIn(0f, 1f),
            roomSize = newState.reverbParams.roomSize.coerceIn(0f, 1f),
            preDelayMs = newState.reverbParams.preDelayMs.coerceIn(0f, 150f),
            lowCutHz = newState.reverbParams.lowCutHz.coerceIn(20f, 600f)
        )
        val clamped = newState.copy(
            tempoPercent = newState.tempoPercent.coerceIn(15f, 500f),
            pitchSemitones = newState.pitchSemitones.coerceIn(-24f, 24f),
            reverbParams = rp
        )
        _uiState.update { it.copy(dspState = clamped) }
        if (isNativeSessionInitialized) {
            pushDspToNative(clamped)
        }

        // Debounce DataStore disk persistence so 60fps slider drags never stall IO
        persistDspJob?.cancel()
        persistDspJob = scope.launch {
            delay(250L)
            settingsRepo.updateSettings {
                it.copy(
                    tempoPercent = clamped.tempoPercent,
                    pitchSemitones = clamped.pitchSemitones,
                    reverbEnabled = clamped.reverbEnabled,
                    reverbPresetId = clamped.reverbPresetId,
                    reverbPresetName = clamped.reverbPresetName,
                    reverbParams = clamped.reverbParams
                )
            }
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastDspNotifMs >= 220L) {
            lastDspNotifMs = now
            notifyService()
        }
    }

    private fun pushDspToNative(s: AudioProcessingState) {
        NativeAudioEngine.setTimePitchParams(s.tempoPercent, s.pitchSemitones)
        val rp = s.reverbParams
        NativeAudioEngine.setReverbParams(
            enabled = s.reverbEnabled,
            wet = rp.wet,
            stereoWidth = rp.stereoWidth,
            damping = rp.damping,
            roomSize = rp.roomSize,
            preDelayMs = rp.preDelayMs,
            lowCutHz = rp.lowCutHz
        )
    }

    private fun pushEngineQualityToNative(s: AppSettings) {
        NativeAudioEngine.setEngineQualitySettings(
            qualityMode = resolveEffectiveQualityMode(s).nativeMode,
            smoothTransitions = s.smoothTransitions,
            limiterEnabled = s.limiterEnabled,
            normalizationEnabled = s.loudnessNormalizationEnabled
        )
    }
}
