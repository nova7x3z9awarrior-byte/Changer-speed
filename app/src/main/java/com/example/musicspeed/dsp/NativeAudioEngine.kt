package com.example.musicspeed.dsp

import android.util.Log

object NativeAudioEngine {
    private const val TAG = "NativeAudioEngine"

    @Volatile
    var isLoaded: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("musicspeed_dsp")
            isLoaded = true
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "Native library not loaded (expected in JVM unit tests): ${e.message}")
            isLoaded = false
        }
    }

    fun init(sampleRate: Int = 0, framesPerBurst: Int = 0): Boolean {
        if (!isLoaded) return false
        return nativeInit(sampleRate, framesPerBurst)
    }

    fun close() {
        if (isLoaded) nativeClose()
    }

    fun getStreamSampleRate(): Int {
        if (!isLoaded) return 48000
        return nativeGetStreamSampleRate().coerceIn(8000, 192000)
    }

    fun getCallbackCount(): Long = if (isLoaded) nativeGetCallbackCount() else 0L

    fun beginStreamingTrack(sampleRate: Int, estimatedTotalFrames: Long) {
        if (isLoaded) nativeBeginStreamingTrack(sampleRate, estimatedTotalFrames)
    }

    fun pushStreamPcm(pcmStereo: FloatArray, numFrames: Int) {
        if (isLoaded && numFrames > 0) nativePushStreamPcm(pcmStereo, numFrames)
    }

    fun markStreamEof() {
        if (isLoaded) nativeMarkStreamEof()
    }

    fun resetForSeek(targetFrame: Long) {
        if (isLoaded) nativeResetForSeek(targetFrame)
    }

    fun seekInBufferIfAvailable(positionMs: Double): Boolean {
        return isLoaded && nativeSeekInBufferIfAvailable(positionMs)
    }

    fun getBufferedAheadMs(): Double {
        return if (isLoaded) nativeGetBufferedAheadMs() else 0.0
    }

    fun clearTrack() {
        if (isLoaded) nativeClearTrack()
    }

    fun play(allowWithoutOboe: Boolean = false): Boolean {
        return isLoaded && nativePlay(allowWithoutOboe)
    }

    fun pause() {
        if (isLoaded) nativePause()
    }

    fun stop() {
        if (isLoaded) nativeStop()
    }

    fun isPlaying(): Boolean = isLoaded && nativeIsPlaying()

    fun getPositionMs(): Double = if (isLoaded) nativeGetPositionMs() else 0.0

    fun getDurationMs(): Double = if (isLoaded) nativeGetDurationMs() else 0.0

    fun consumeTrackFinished(): Boolean = isLoaded && nativeConsumeTrackFinished()

    fun setTimePitchParams(tempoPercent: Float, pitchSemitones: Float) {
        if (isLoaded) nativeSetTimePitchParams(tempoPercent, pitchSemitones)
    }

    fun setReverbParams(
        enabled: Boolean,
        wet: Float,
        stereoWidth: Float,
        damping: Float,
        roomSize: Float,
        preDelayMs: Float,
        lowCutHz: Float
    ) {
        if (isLoaded) {
            nativeSetReverbParams(enabled, wet, stereoWidth, damping, roomSize, preDelayMs, lowCutHz)
        }
    }

    fun setEngineQualitySettings(
        qualityMode: Int,
        smoothTransitions: Boolean,
        limiterEnabled: Boolean,
        normalizationEnabled: Boolean = true
    ) {
        if (isLoaded) {
            nativeSetEngineQualitySettings(
                qualityMode,
                smoothTransitions,
                limiterEnabled,
                normalizationEnabled
            )
        }
    }

    fun setAudioBufferConfig(latencyMode: Int, bufferSizeFrames: Int) {
        if (isLoaded) {
            nativeSetAudioBufferConfig(latencyMode, bufferSizeFrames)
        }
    }

    fun createOfflineSession(
        sampleRate: Int,
        tempoPercent: Float,
        pitchSemitones: Float,
        reverbEnabled: Boolean,
        wet: Float,
        stereoWidth: Float,
        damping: Float,
        roomSize: Float,
        preDelayMs: Float,
        lowCutHz: Float,
        qualityMode: Int,
        limiterEnabled: Boolean,
        normalizationEnabled: Boolean
    ): Long {
        if (!isLoaded) return 0L
        return nativeCreateOfflineSession(
            sampleRate,
            tempoPercent,
            pitchSemitones,
            reverbEnabled,
            wet,
            stereoWidth,
            damping,
            roomSize,
            preDelayMs,
            lowCutHz,
            qualityMode,
            limiterEnabled,
            normalizationEnabled
        )
    }

    fun processOfflineBlock(
        handle: Long,
        inStereo: FloatArray,
        inFrames: Int,
        outStereo: FloatArray
    ): Int {
        if (!isLoaded || handle == 0L || inFrames <= 0) return 0
        return nativeProcessOfflineBlock(handle, inStereo, inFrames, outStereo)
    }

    fun flushOfflineSession(handle: Long, outStereo: FloatArray): Int {
        if (!isLoaded || handle == 0L) return 0
        return nativeFlushOfflineSession(handle, outStereo)
    }

    fun destroyOfflineSession(handle: Long) {
        if (isLoaded && handle != 0L) {
            nativeDestroyOfflineSession(handle)
        }
    }

    fun renderAudioBlock(outStereo: FloatArray, numFrames: Int): Int {
        if (!isLoaded || numFrames <= 0) return 0
        return nativeRenderAudioBlock(outStereo, numFrames)
    }

    fun getOutputLatencyMs(): Double = if (isLoaded) nativeGetOutputLatencyMs() else 0.0

    fun getUnderrunCount(): Long = if (isLoaded) nativeGetUnderrunCount() else 0L

    fun consumeStreamDisconnected(): Boolean = isLoaded && nativeConsumeStreamDisconnected()

    private external fun nativeInit(sampleRate: Int, framesPerBurst: Int): Boolean
    private external fun nativeClose()
    private external fun nativeGetStreamSampleRate(): Int
    private external fun nativeGetCallbackCount(): Long
    private external fun nativeBeginStreamingTrack(sampleRate: Int, estimatedTotalFrames: Long)
    private external fun nativePushStreamPcm(pcmStereo: FloatArray, numFrames: Int)
    private external fun nativeMarkStreamEof()
    private external fun nativeResetForSeek(targetFrame: Long)
    private external fun nativeSeekInBufferIfAvailable(positionMs: Double): Boolean
    private external fun nativeGetBufferedAheadMs(): Double
    private external fun nativeClearTrack()
    private external fun nativePlay(allowWithoutOboe: Boolean): Boolean
    private external fun nativePause()
    private external fun nativeStop()
    private external fun nativeIsPlaying(): Boolean
    private external fun nativeGetPositionMs(): Double
    private external fun nativeGetDurationMs(): Double
    private external fun nativeConsumeTrackFinished(): Boolean
    private external fun nativeSetTimePitchParams(tempoPercent: Float, pitchSemitones: Float)
    private external fun nativeSetReverbParams(
        enabled: Boolean,
        wet: Float,
        stereoWidth: Float,
        damping: Float,
        roomSize: Float,
        preDelayMs: Float,
        lowCutHz: Float
    )
    private external fun nativeSetEngineQualitySettings(
        qualityMode: Int,
        smoothTransitions: Boolean,
        limiterEnabled: Boolean,
        normalizationEnabled: Boolean
    )
    private external fun nativeSetAudioBufferConfig(latencyMode: Int, bufferSizeFrames: Int)
    private external fun nativeCreateOfflineSession(
        sampleRate: Int,
        tempoPercent: Float,
        pitchSemitones: Float,
        reverbEnabled: Boolean,
        wet: Float,
        stereoWidth: Float,
        damping: Float,
        roomSize: Float,
        preDelayMs: Float,
        lowCutHz: Float,
        qualityMode: Int,
        limiterEnabled: Boolean,
        normalizationEnabled: Boolean
    ): Long
    private external fun nativeProcessOfflineBlock(
        handle: Long,
        inStereo: FloatArray,
        inFrames: Int,
        outStereo: FloatArray
    ): Int
    private external fun nativeFlushOfflineSession(handle: Long, outStereo: FloatArray): Int
    private external fun nativeDestroyOfflineSession(handle: Long)
    private external fun nativeRenderAudioBlock(outStereo: FloatArray, numFrames: Int): Int
    private external fun nativeGetOutputLatencyMs(): Double
    private external fun nativeGetUnderrunCount(): Long
    private external fun nativeConsumeStreamDisconnected(): Boolean
}
