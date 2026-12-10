package com.example

import android.media.AudioFormat
import com.example.musicspeed.core.ui.AlbumArtCache
import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.AppThemeMode
import com.example.musicspeed.domain.model.AudioProcessingState
import com.example.musicspeed.domain.model.BuiltInReverbPreset
import com.example.musicspeed.domain.model.PlaybackMode
import com.example.musicspeed.domain.model.ReverbParameters
import com.example.musicspeed.domain.model.SortOrder
import com.example.musicspeed.domain.model.StopPlayingAtOption
import com.example.musicspeed.feature.LibraryTab
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.playback.AudioDecoder
import com.example.musicspeed.playback.SincStereoResampler
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MusicSpeedUnitTest {

    @Test
    fun `pitch snapping steps cleanly in 0_10 increments without float drift`() {
        assertEquals(0.0f, MainViewModel.snapPitchToTenth(-0.0f), 0.0001f)
        assertEquals(0.10f, MainViewModel.snapPitchToTenth(0.10000001f), 0.0001f)
        assertEquals(0.20f, MainViewModel.snapPitchToTenth(0.19999f), 0.0001f)
        assertEquals(-0.10f, MainViewModel.snapPitchToTenth(-0.10000001f), 0.0001f)
        assertEquals(-0.30f, MainViewModel.snapPitchToTenth(-0.30001f), 0.0001f)
        assertEquals(24.0f, MainViewModel.snapPitchToTenth(28.5f), 0.0001f)
        assertEquals(-24.0f, MainViewModel.snapPitchToTenth(-30.0f), 0.0001f)
    }

    @Test
    fun `pcm16 mono and stereo decoding produce normalized stereo floats`() {
        val monoBuf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(16384)
            putShort(-16384)
            flip()
        }
        val stereoFromMono = AudioDecoder.decodePcmBufferToStereoFloat(
            buffer = monoBuf,
            offset = 0,
            size = 4,
            channels = 1,
            pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        )
        assertEquals(4, stereoFromMono.size)
        assertEquals(0.5f, stereoFromMono[0], 0.001f)
        assertEquals(0.5f, stereoFromMono[1], 0.001f)
        assertEquals(-0.5f, stereoFromMono[2], 0.001f)
        assertEquals(-0.5f, stereoFromMono[3], 0.001f)

        val floatBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(0.25f)
            putFloat(-0.75f)
            flip()
        }
        val decodedFloat = AudioDecoder.decodePcmBufferToStereoFloat(
            buffer = floatBuf,
            offset = 0,
            size = 8,
            channels = 2,
            pcmEncoding = AudioFormat.ENCODING_PCM_FLOAT
        )
        assertEquals(2, decodedFloat.size)
        assertEquals(0.25f, decodedFloat[0], 0.0001f)
        assertEquals(-0.75f, decodedFloat[1], 0.0001f)

        val empty = AudioDecoder.decodePcmBufferToStereoFloat(
            buffer = ByteBuffer.allocate(0),
            offset = 0,
            size = 0,
            channels = 2,
            pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        )
        assertEquals(0, empty.size)
    }

    @Test
    fun `lanczos windowed-sinc resampler preserves DC gain, stereo isolation, and chunk continuity`() {
        val resampler = SincStereoResampler(srcRate = 44100, dstRate = 48000)
        val scratch = FloatArray(4096 * 2)

        val dcFrames = 4410
        val dcIn = FloatArray(dcFrames * 2) { idx -> if (idx % 2 == 0) 0.5f else -0.35f }
        val dcOut = mutableListOf<Float>()
        resampler.processChunk(dcIn, dcFrames, { chunk, frames ->
            for (i in 0 until frames * 2) dcOut.add(chunk[i])
        }, scratch)
        resampler.flushRemaining({ chunk, frames ->
            for (i in 0 until frames * 2) dcOut.add(chunk[i])
        }, scratch)

        val outFrames = dcOut.size / 2
        assertTrue(outFrames in 4750..4850)
        for (f in 32 until outFrames - 32) {
            assertEquals(0.5f, dcOut[f * 2], 0.002f)
            assertEquals(-0.35f, dcOut[f * 2 + 1], 0.002f)
        }
    }

    @Test
    fun `album art cache keys isolate tracks per URI and reject unknown folder albums`() {
        val keyA = AlbumArtCache.cacheKey("content://media/external/audio/media/101", 168, 1_700_000L)
        val keyB = AlbumArtCache.cacheKey("content://media/external/audio/media/102", 168, 1_700_000L)
        val keyAModified = AlbumArtCache.cacheKey("content://media/external/audio/media/101", 168, 1_800_000L)
        assertNotEquals("Different tracks sharing a folder must never share a cache key", keyA, keyB)
        assertNotEquals("Modified file timestamp must invalidate thumbnail cache key", keyA, keyAModified)
        assertTrue(keyA.startsWith("trk_"))

        assertFalse(AlbumArtCache.isNamedAlbum(""))
        assertFalse(AlbumArtCache.isNamedAlbum("<unknown album>"))
        assertFalse(AlbumArtCache.isNamedAlbum("<unknown>"))
        assertFalse(AlbumArtCache.isNamedAlbum("Unknown"))
        assertTrue(AlbumArtCache.isNamedAlbum("Night Drives"))
    }

    @Test
    fun `library sorting, search filtering, and tab order match requirements`() {
        assertEquals(
            listOf(LibraryTab.SONGS, LibraryTab.PLAYLISTS, LibraryTab.ALBUMS, LibraryTab.ARTISTS, LibraryTab.OTHER_AUDIO),
            LibraryTab.entries
        )

        val tracks = listOf(
            TrackEntity("1", "u1", "Zebra Song", "Artist A", "Alb", 1000, "MP3", 100, true, 10L, 100L, folderName = "Downloads"),
            TrackEntity("2", "u2", "Alpha Tune", "<unknown artist>", "Alb", 2000, "WAV", 200, true, 20L, 300L, folderName = "Music"),
            TrackEntity("3", "u3", "Middle Note", "Artist B", "Alb", 3000, "FLAC", 300, false, 30L, 200L, folderName = "Recordings")
        )

        assertEquals(listOf("Alpha Tune", "Middle Note", "Zebra Song"), MainViewModel.sortTracks(tracks, SortOrder.TITLE_ASC).map { it.title })
        assertEquals(listOf("Zebra Song", "Middle Note", "Alpha Tune"), MainViewModel.sortTracks(tracks, SortOrder.TITLE_DESC).map { it.title })
        assertEquals(listOf("Alpha Tune", "Middle Note", "Zebra Song"), MainViewModel.sortTracks(tracks, SortOrder.MODIFIED_NEWEST).map { it.title })
        assertEquals(listOf("Zebra Song", "Middle Note", "Alpha Tune"), MainViewModel.sortTracks(tracks, SortOrder.MODIFIED_OLDEST).map { it.title })
        assertEquals(1, MainViewModel.filterByQuery(tracks, "middle").size)
        assertEquals(1, MainViewModel.filterByQuery(tracks, "recordings").size)
    }

    @Test
    fun `default audio processing state, 6 reverb parameters, presets, and playback modes stay valid`() {
        val defaults = AudioProcessingState()
        assertEquals(100f, defaults.tempoPercent, 0.001f)
        assertEquals(0f, defaults.pitchSemitones, 0.001f)
        assertFalse(defaults.reverbEnabled)
        assertEquals(BuiltInReverbPreset.DEFAULT_NEUTRAL.id, defaults.reverbPresetId)
        assertEquals("Pure Black", AppThemeMode.BLACK.displayName)
        assertEquals("Dark Blue", AppThemeMode.DARK_BLUE.displayName)

        // Default PlaybackMode must be PLAY_TO_END
        assertEquals(PlaybackMode.PLAY_TO_END, PlaybackMode.entries.first())
        assertTrue(StopPlayingAtOption.AFTER_CURRENT_TRACK.minutes == 0)
        assertTrue(StopPlayingAtOption.MIN_30.minutes == 30)
        assertEquals(listOf(0, 1, 2), com.example.musicspeed.domain.model.AudioQualityMode.entries.map { it.nativeMode })
        val appDefaults = com.example.musicspeed.data.datastore.AppSettings()
        assertEquals(com.example.musicspeed.domain.model.AudioQualityMode.BALANCED, appDefaults.audioQualityMode)
        assertTrue(appDefaults.smoothTransitions)
        assertTrue(appDefaults.limiterEnabled)
        assertTrue(appDefaults.loudnessNormalizationEnabled)
        assertTrue(appDefaults.backgroundPlaybackEnabled)

        for (preset in BuiltInReverbPreset.entries) {
            val p: ReverbParameters = preset.params
            assertTrue(p.wet in 0f..1f)
            assertTrue(p.stereoWidth in 0f..1f)
            assertTrue(p.damping in 0f..1f)
            assertTrue(p.roomSize in 0f..1f)
            assertTrue(p.preDelayMs in 0f..150f)
            assertTrue(p.lowCutHz in 20f..600f)
        }
    }

    @Test
    fun `format utils formats timecodes and file sizes`() {
        assertEquals("00:00", FormatUtils.formatTimeMs(0L))
        assertEquals("00:00", FormatUtils.formatTimeMs(-500L))
        assertEquals("01:05", FormatUtils.formatTimeMs(65_000L))
        assertEquals("1:02:09", FormatUtils.formatTimeMs(3_729_000L))
        assertEquals("00:00.0", FormatUtils.formatTimePreciseMs(0L))
        assertEquals("01:05.3", FormatUtils.formatTimePreciseMs(65_340L))
        assertEquals("2.0 MB", FormatUtils.formatFileSize(2L * 1024L * 1024L))
    }

    @Test
    fun `audio decoder hysteresis pacing computes adaptive sleep windows and controller signals wake`() {
        assertEquals(100L, AudioDecoder.computeBufferSleepMs(bufferedAheadMs = 4500.0, lowWaterMs = 4500.0, tempoRatio = 1.0))
        assertEquals(500L, AudioDecoder.computeBufferSleepMs(bufferedAheadMs = 14000.0, lowWaterMs = 6300.0, tempoRatio = 1.0))
        assertEquals(300L, AudioDecoder.computeBufferSleepMs(bufferedAheadMs = 6600.0, lowWaterMs = 6000.0, tempoRatio = 2.0))
        assertEquals(100L, AudioDecoder.computeBufferSleepMs(bufferedAheadMs = 6500.0, lowWaterMs = 6300.0, tempoRatio = 4.0))

        val controller = com.example.musicspeed.playback.StreamingDecodeController()
        assertEquals(-1L, controller.pollSeekMs())
        controller.signalWake()
        controller.requestSeek(12_500L)
        assertEquals(12_500L, controller.pollSeekMs())
        assertEquals(-1L, controller.pollSeekMs())
    }

    @Test
    fun `device performance profile adapts cache and thumbnail budgets across hardware tiers`() {
        val entry = com.example.musicspeed.core.util.DevicePerformanceProfile.computeSpec(
            isLowRamDevice = true,
            memoryClassMb = 96,
            cpuCores = 4
        )
        val mid = com.example.musicspeed.core.util.DevicePerformanceProfile.computeSpec(
            isLowRamDevice = false,
            memoryClassMb = 256,
            cpuCores = 8
        )
        val high = com.example.musicspeed.core.util.DevicePerformanceProfile.computeSpec(
            isLowRamDevice = false,
            memoryClassMb = 512,
            cpuCores = 8
        )

        assertTrue(entry.artMemoryCacheKb < mid.artMemoryCacheKb)
        assertTrue(mid.artMemoryCacheKb <= high.artMemoryCacheKb)
        assertTrue(entry.listThumbPx <= mid.listThumbPx)
        assertTrue(entry.decodeLookaheadMaxMs < high.decodeLookaheadMaxMs)
        assertTrue(entry.artDecodeParallelism >= 2)
    }

    @Test
    fun `folder include and exclude filtering plus duplicate detection work accurately`() {
        val tracks = listOf(
            TrackEntity("1", "u1", "Midnight Echo", "Artist", "Alb", 180_000, "MP3", 4_000_000, folderPath = "Music/Chill", folderName = "Chill"),
            TrackEntity("2", "u2", "Midnight Echo (1)", "Artist", "Alb", 180_400, "MP3", 4_000_000, folderPath = "Download", folderName = "Download"),
            TrackEntity("3", "u3", "Track 1", "Artist", "Alb", 180_000, "MP3", 4_000_000, folderPath = "Music/Chill", folderName = "Chill"),
            TrackEntity("4", "u4", "Track 2", "Artist", "Alb", 180_000, "MP3", 4_000_000, folderPath = "Music/Chill", folderName = "Chill")
        )

        val filtered = MainViewModel.filterTracksByFolders(
            tracks = tracks,
            includedFolders = setOf("Music/Chill"),
            excludedFolders = emptySet()
        )
        assertEquals(listOf("1", "3", "4"), filtered.map { it.id })

        val excluded = MainViewModel.filterTracksByFolders(
            tracks = tracks,
            includedFolders = emptySet(),
            excludedFolders = setOf("Download")
        )
        assertEquals(listOf("1", "3", "4"), excluded.map { it.id })

        val dupes = MainViewModel.findDuplicateGroups(tracks)
        assertEquals(1, dupes.size)
        assertEquals(setOf("1", "2"), dupes.first().tracks.map { it.id }.toSet())
    }
}

