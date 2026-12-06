package com.example.musicspeed.playback

import android.content.ContentValues
import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class RecorderStatus {
    IDLE,
    RECORDING,
    PAUSED
}

data class RecorderUiState(
    val status: RecorderStatus = RecorderStatus.IDLE,
    val elapsedMs: Long = 0L,
    val amplitudeNormalized: Float = 0f,
    val destinationLabel: String = "Music / MusicSpeedRecordings",
    val lastSavedUri: Uri? = null,
    val lastSavedName: String? = null,
    val errorMessage: String? = null
)

class AudioRecorderManager(private val context: Context) {
    companion object {
        private const val TAG = "AudioRecorderManager"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(RecorderUiState())
    val state: StateFlow<RecorderUiState> = _state.asStateFlow()

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var outputDisplayName: String = ""
    private var timerJob: Job? = null
    private var accumulatedMs: Long = 0L
    private var segmentStartMs: Long = 0L

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun startRecording() {
        if (_state.value.status != RecorderStatus.IDLE) return

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "Recording_$stamp.m4a"
        val destDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir, "Recordings")
        destDir.mkdirs()
        val tempFile = File(destDir, fileName)

        try {
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(48000)
                setAudioEncodingBitRate(192_000)
                setAudioChannels(1)
                setOutputFile(tempFile.absolutePath)
                prepare()
                start()
            }
            recorder = mr
            outputFile = tempFile
            outputDisplayName = fileName
            accumulatedMs = 0L
            segmentStartMs = SystemClock.elapsedRealtime()
            _state.update {
                it.copy(
                    status = RecorderStatus.RECORDING,
                    elapsedMs = 0L,
                    amplitudeNormalized = 0f,
                    errorMessage = null,
                    destinationLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        "Music/MusicSpeedRecordings"
                    } else {
                        destDir.absolutePath
                    }
                )
            }
            startTimerLoop()
        } catch (e: Exception) {
            Log.e(TAG, "Failed starting recorder: ${e.message}")
            cleanupRecorder()
            runCatching { tempFile.delete() }
            _state.update {
                it.copy(
                    status = RecorderStatus.IDLE,
                    errorMessage = "Unable to start recording: ${e.message ?: "Microphone unavailable"}"
                )
            }
        }
    }

    fun pauseRecording() {
        val mr = recorder ?: return
        if (_state.value.status != RecorderStatus.RECORDING) return
        try {
            mr.pause()
            accumulatedMs += (SystemClock.elapsedRealtime() - segmentStartMs)
            stopTimerLoop()
            _state.update {
                it.copy(
                    status = RecorderStatus.PAUSED,
                    elapsedMs = accumulatedMs,
                    amplitudeNormalized = 0f
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed pausing recorder: ${e.message}")
            _state.update { it.copy(errorMessage = "Pause failed: ${e.message}") }
        }
    }

    fun resumeRecording() {
        val mr = recorder ?: return
        if (_state.value.status != RecorderStatus.PAUSED) return
        try {
            mr.resume()
            segmentStartMs = SystemClock.elapsedRealtime()
            _state.update { it.copy(status = RecorderStatus.RECORDING, errorMessage = null) }
            startTimerLoop()
        } catch (e: Exception) {
            Log.e(TAG, "Failed resuming recorder: ${e.message}")
            _state.update { it.copy(errorMessage = "Resume failed: ${e.message}") }
        }
    }

    suspend fun stopAndSaveRecording(): Uri? {
        val mr = recorder ?: return null
        val file = outputFile
        val name = outputDisplayName
        stopTimerLoop()

        val stopOk = withContext(Dispatchers.IO) {
            try {
                mr.stop()
                true
            } catch (e: Exception) {
                Log.w(TAG, "Stop recorder failed (too short?): ${e.message}")
                false
            } finally {
                cleanupRecorder()
            }
        }

        _state.update {
            it.copy(
                status = RecorderStatus.IDLE,
                amplitudeNormalized = 0f
            )
        }

        if (!stopOk || file == null || !file.exists() || file.length() <= 0L) {
            runCatching { file?.delete() }
            _state.update { it.copy(errorMessage = "Recording too short or empty") }
            return null
        }

        val savedUri = publishRecordingToMediaStoreOrKeep(file, name)
        _state.update {
            it.copy(
                lastSavedUri = savedUri,
                lastSavedName = name,
                errorMessage = null
            )
        }
        return savedUri
    }

    fun discardRecording() {
        stopTimerLoop()
        runCatching { recorder?.stop() }
        cleanupRecorder()
        runCatching { outputFile?.delete() }
        outputFile = null
        _state.update {
            it.copy(
                status = RecorderStatus.IDLE,
                elapsedMs = 0L,
                amplitudeNormalized = 0f
            )
        }
    }

    private suspend fun publishRecordingToMediaStoreOrKeep(tempFile: File, displayName: String): Uri =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/MusicSpeedRecordings")
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = runCatching {
                    resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                }.getOrNull()

                if (itemUri != null) {
                    val copied = runCatching {
                        resolver.openOutputStream(itemUri)?.use { out ->
                            tempFile.inputStream().use { inp -> inp.copyTo(out) }
                        }
                        values.clear()
                        values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                        resolver.update(itemUri, values, null, null)
                        true
                    }.getOrDefault(false)

                    if (copied) {
                        runCatching { tempFile.delete() }
                        return@withContext itemUri
                    } else {
                        runCatching { resolver.delete(itemUri, null, null) }
                    }
                }
            }
            Uri.fromFile(tempFile)
        }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive && _state.value.status == RecorderStatus.RECORDING) {
                val total = accumulatedMs + (SystemClock.elapsedRealtime() - segmentStartMs)
                val rawAmp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                val normAmp = (rawAmp / 32767f).coerceIn(0f, 1f)
                _state.update {
                    it.copy(elapsedMs = total, amplitudeNormalized = normAmp)
                }
                delay(80L)
            }
        }
    }

    private fun stopTimerLoop() {
        timerJob?.cancel()
        timerJob = null
    }

    private fun cleanupRecorder() {
        runCatching { recorder?.release() }
        recorder = null
    }
}
