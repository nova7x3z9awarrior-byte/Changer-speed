package com.example.musicspeed.playback

import android.content.ContentValues
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.AudioProcessingState
import com.example.musicspeed.domain.model.AudioQualityMode
import com.example.musicspeed.dsp.NativeAudioEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

data class ExportResult(
    val outputUri: Uri,
    val displayName: String,
    val fileSizeBytes: Long
)

object AudioExporter {
    private const val TAG = "AudioExporter"
    private const val OUTPUT_SAMPLE_RATE = 48_000
    private const val OUTPUT_CHANNELS = 2
    private const val OUTPUT_BITRATE = 256_000
    private const val DECODED_BATCH_FRAMES = 2_048

    suspend fun exportProcessedTrack(
        context: Context,
        track: TrackEntity,
        dspState: AudioProcessingState,
        qualityMode: AudioQualityMode,
        limiterEnabled: Boolean,
        normalizationEnabled: Boolean,
        outputFileBaseName: String,
        onProgress: (Float) -> Unit
    ): ExportResult = withContext(Dispatchers.IO) {
        require(NativeAudioEngine.isLoaded) { "Audio DSP engine is not loaded" }

        val cleanName = outputFileBaseName
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "${track.title}_edited" }
        val finalDisplayName = if (cleanName.endsWith(".m4a", ignoreCase = true)) cleanName else "$cleanName.m4a"

        var outputUri: Uri? = null
        var legacyFile: File? = null
        var outPfd: ParcelFileDescriptor? = null
        var muxer: MediaMuxer? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var extractor: MediaExtractor? = null
        var inPfd: ParcelFileDescriptor? = null
        var offlineHandle = 0L
        var muxerStarted = false

        try {
            // 1. Open source audio
            val srcUri = Uri.parse(track.uriString)
            extractor = MediaExtractor()
            if (srcUri.scheme == "file" && srcUri.path != null) {
                val f = File(srcUri.path!!)
                require(f.exists() && f.length() > 0L) { "Source file missing or empty" }
                extractor.setDataSource(f.absolutePath)
            } else {
                inPfd = context.contentResolver.openFileDescriptor(srcUri, "r")
                if (inPfd != null) {
                    extractor.setDataSource(inPfd.fileDescriptor)
                } else {
                    extractor.setDataSource(context, srcUri, null)
                }
            }

            var audioTrackIdx = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    inputFormat = fmt
                    break
                }
            }
            require(audioTrackIdx >= 0 && inputFormat != null) { "No valid audio stream found" }
            extractor.selectTrack(audioTrackIdx)

            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Missing audio MIME type")
            val totalDurationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(track.durationMs * 1000L)
            } else {
                track.durationMs * 1000L
            }.coerceAtLeast(1L)

            var srcRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 192000)
            } else OUTPUT_SAMPLE_RATE
            var srcChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else 2
            var pcmEnc = if (inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT

            // 2. Create output target in Music/MusicSpeedExports via MediaStore (Q+) or File (<Q)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, finalDisplayName)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                    put(MediaStore.Audio.Media.TITLE, cleanName.removeSuffix(".m4a"))
                    put(MediaStore.Audio.Media.ARTIST, track.artist)
                    put(MediaStore.Audio.Media.ALBUM, track.album)
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(
                        MediaStore.Audio.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_MUSIC}/MusicSpeedExports"
                    )
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                outputUri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Unable to create export destination file")
                outPfd = context.contentResolver.openFileDescriptor(outputUri, "rw")
                    ?: throw IllegalStateException("Unable to open export file descriptor")
                muxer = MediaMuxer(outPfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                    "MusicSpeedExports"
                ).apply { mkdirs() }
                val dest = File(dir, finalDisplayName)
                legacyFile = dest
                outputUri = Uri.fromFile(dest)
                muxer = MediaMuxer(dest.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            }

            // 3. Configure decoder, AAC encoder, and native Signalsmith OfflineDspSession
            decoder = MediaCodec.createDecoderByType(inputMime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            val encodeFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                OUTPUT_SAMPLE_RATE,
                OUTPUT_CHANNELS
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, OUTPUT_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(encodeFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            val rp = dspState.reverbParams
            offlineHandle = NativeAudioEngine.createOfflineSession(
                sampleRate = OUTPUT_SAMPLE_RATE,
                tempoPercent = dspState.tempoPercent,
                pitchSemitones = dspState.pitchSemitones,
                reverbEnabled = dspState.reverbEnabled,
                wet = rp.wet,
                stereoWidth = rp.stereoWidth,
                damping = rp.damping,
                roomSize = rp.roomSize,
                preDelayMs = rp.preDelayMs,
                lowCutHz = rp.lowCutHz,
                qualityMode = qualityMode.nativeMode,
                limiterEnabled = limiterEnabled,
                normalizationEnabled = normalizationEnabled
            )
            require(offlineHandle != 0L) { "Unable to initialize offline audio DSP session" }

            var resampler: SincStereoResampler? =
                if (srcRate != OUTPUT_SAMPLE_RATE) SincStereoResampler(srcRate, OUTPUT_SAMPLE_RATE) else null
            val resamplerScratch = FloatArray(DECODED_BATCH_FRAMES * 2)
            var decodeScratch = FloatArray(DECODED_BATCH_FRAMES * 4)
            val dspOutScratch = FloatArray(4096 * 2)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var encTrackIndex = -1
            var encPtsUs = 0L
            var decoderInputDone = false
            var decoderOutputDone = false
            var encoderInputDone = false
            var encoderOutputDone = false
            val pcmByteBuf = ByteArray(4096 * 4)

            fun drainEncoder(endOfStream: Boolean) {
                while (!encoderOutputDone) {
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(!muxerStarted) { "Encoder output format changed twice" }
                            encTrackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val encodedBuf = encoder.getOutputBuffer(outIdx)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                                encInfo.size > 0 &&
                                encodedBuf != null &&
                                muxerStarted &&
                                encTrackIndex >= 0
                            ) {
                                encodedBuf.position(encInfo.offset)
                                encodedBuf.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(encTrackIndex, encodedBuf, encInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderOutputDone = true
                                break
                            }
                        }
                    }
                }
            }

            fun feedFloatStereoToEncoder(floatStereo: FloatArray, numFrames: Int) {
                var offsetFrame = 0
                while (offsetFrame < numFrames) {
                    val encInIdx = encoder.dequeueInputBuffer(10_000L)
                    if (encInIdx >= 0) {
                        val encInBuf = encoder.getInputBuffer(encInIdx)
                        if (encInBuf != null) {
                            encInBuf.clear()
                            val capFrames = encInBuf.remaining() / (OUTPUT_CHANNELS * 2)
                            val chunkFrames = min(min(capFrames, pcmByteBuf.size / 4), numFrames - offsetFrame)
                            var bIdx = 0
                            for (i in 0 until chunkFrames) {
                                val l = (floatStereo[(offsetFrame + i) * 2].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                                val r = (floatStereo[(offsetFrame + i) * 2 + 1].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                                pcmByteBuf[bIdx++] = (l.toInt() and 0xFF).toByte()
                                pcmByteBuf[bIdx++] = ((l.toInt() shr 8) and 0xFF).toByte()
                                pcmByteBuf[bIdx++] = (r.toInt() and 0xFF).toByte()
                                pcmByteBuf[bIdx++] = ((r.toInt() shr 8) and 0xFF).toByte()
                            }
                            encInBuf.put(pcmByteBuf, 0, bIdx)
                            val pts = encPtsUs
                            encPtsUs += (chunkFrames * 1_000_000L) / OUTPUT_SAMPLE_RATE
                            encoder.queueInputBuffer(encInIdx, 0, bIdx, pts, 0)
                            offsetFrame += chunkFrames
                        }
                    }
                    drainEncoder(endOfStream = false)
                }
            }

            fun pushResampledToDsp(pcm48k: FloatArray, numFrames: Int) {
                var offset = 0
                while (offset < numFrames) {
                    val step = min(DECODED_BATCH_FRAMES, numFrames - offset)
                    val slice = if (offset == 0) pcm48k else pcm48k.copyOfRange(offset * 2, (offset + step) * 2)
                    val outFrames = NativeAudioEngine.processOfflineBlock(offlineHandle, slice, step, dspOutScratch)
                    if (outFrames > 0) {
                        feedFloatStereoToEncoder(dspOutScratch, outFrames)
                    }
                    offset += step
                }
            }

            onProgress(0.02f)

            while (!decoderOutputDone) {
                currentCoroutineContext().ensureActive()

                if (!decoderInputDone) {
                    val inIdx = decoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sz = extractor.readSampleData(inBuf, 0)
                            if (sz < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                decoderInputDone = true
                            } else {
                                val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                                decoder.queueInputBuffer(inIdx, 0, sz, ptsUs, 0)
                                extractor.advance()
                                val pct = (ptsUs.toFloat() / totalDurationUs.toFloat()).coerceIn(0.02f, 0.90f)
                                onProgress(pct)
                            }
                        }
                    }
                }

                val decOutIdx = decoder.dequeueOutputBuffer(decInfo, 10_000L)
                when {
                    decOutIdx >= 0 -> {
                        val outBuf = decoder.getOutputBuffer(decOutIdx)
                        if (outBuf != null && decInfo.size > 0) {
                            val maxFrames = decInfo.size / (srcChannels * 2).coerceAtLeast(1) + 64
                            if (decodeScratch.size < maxFrames * 2) {
                                decodeScratch = FloatArray(maxFrames * 2)
                            }
                            val decodedFrames = AudioDecoder.decodePcmBufferToStereoFloatInto(
                                buffer = outBuf,
                                offset = decInfo.offset,
                                size = decInfo.size,
                                channels = srcChannels,
                                pcmEncoding = pcmEnc,
                                outStereo = decodeScratch
                            )
                            if (decodedFrames > 0) {
                                val activeResampler = resampler
                                if (activeResampler == null) {
                                    pushResampledToDsp(decodeScratch, decodedFrames)
                                } else {
                                    activeResampler.processChunk(
                                        decodeScratch,
                                        decodedFrames,
                                        ::pushResampledToDsp,
                                        resamplerScratch
                                    )
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(decOutIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decoderOutputDone = true
                        }
                    }
                    decOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val nf = decoder.outputFormat
                        if (nf.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcRate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 192000)
                        }
                        if (nf.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcChannels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        }
                        if (nf.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEnc = nf.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        resampler = if (srcRate != OUTPUT_SAMPLE_RATE) SincStereoResampler(srcRate, OUTPUT_SAMPLE_RATE) else null
                    }
                }
            }

            currentCoroutineContext().ensureActive()
            onProgress(0.92f)

            // Flush resampler + Signalsmith DSP tail cleanly
            resampler?.flushRemaining(::pushResampledToDsp, resamplerScratch)
            for (pass in 0 until 64) {
                currentCoroutineContext().ensureActive()
                val tailFrames = NativeAudioEngine.flushOfflineSession(offlineHandle, dspOutScratch)
                if (tailFrames <= 0) break
                feedFloatStereoToEncoder(dspOutScratch, tailFrames)
            }

            // Signal EOS to AAC encoder & drain remaining packets
            while (!encoderInputDone) {
                val encInIdx = encoder.dequeueInputBuffer(10_000L)
                if (encInIdx >= 0) {
                    encoder.queueInputBuffer(encInIdx, 0, 0, encPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    encoderInputDone = true
                } else {
                    drainEncoder(endOfStream = false)
                }
            }
            var drainTries = 0
            while (!encoderOutputDone && drainTries < 120) {
                drainEncoder(endOfStream = true)
                drainTries++
            }

            onProgress(0.98f)
            if (muxerStarted) {
                runCatching { muxer.stop() }
                muxerStarted = false
            }

            // Publish MediaStore entry & verify integrity
            var finalSizeBytes = 0L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && outputUri != null) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                context.contentResolver.update(outputUri, doneValues, null, null)
                runCatching {
                    context.contentResolver.openFileDescriptor(outputUri, "r")?.use { checkPfd ->
                        finalSizeBytes = checkPfd.statSize
                    }
                }
            } else if (legacyFile != null) {
                finalSizeBytes = legacyFile.length()
            }

            require(outputUri != null && finalSizeBytes > 0L) {
                "Exported file integrity check failed (empty output)"
            }

            onProgress(1.0f)
            ExportResult(
                outputUri = outputUri,
                displayName = finalDisplayName,
                fileSizeBytes = finalSizeBytes
            )
        } catch (t: Throwable) {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            // Remove incomplete output on cancel or failure
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && outputUri != null) {
                runCatching { context.contentResolver.delete(outputUri, null, null) }
            }
            runCatching { legacyFile?.delete() }
            if (t is CancellationException) throw t
            Log.e(TAG, "Audio export failed: ${t.message}", t)
            throw t
        } finally {
            if (offlineHandle != 0L) {
                NativeAudioEngine.destroyOfflineSession(offlineHandle)
            }
            runCatching { muxer?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor?.release() }
            runCatching { outPfd?.close() }
            runCatching { inPfd?.close() }
        }
    }
}
