package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.musicspeed.core.ui.ArtRevisionRegistry
import com.example.musicspeed.core.ui.CompactEffectSliderRow
import com.example.musicspeed.data.local.AppDatabase
import com.example.musicspeed.data.local.entity.CustomReverbPresetEntity
import com.example.musicspeed.data.local.entity.FavoriteEntity
import com.example.musicspeed.data.local.entity.HiddenTrackEntity
import com.example.musicspeed.data.local.entity.PlaylistEntity
import com.example.musicspeed.data.local.entity.PlaylistTrackEntity
import com.example.musicspeed.data.local.entity.QueueItemEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.data.datastore.AppSettings
import com.example.musicspeed.data.datastore.SettingsRepository
import com.example.musicspeed.domain.model.AccentColorOption
import com.example.musicspeed.domain.model.AiProcessingMode
import com.example.musicspeed.domain.model.AppThemeMode
import com.example.musicspeed.domain.model.AudioBufferSize
import com.example.musicspeed.domain.model.AudioLatencyMode
import com.example.musicspeed.domain.model.AudioQualityMode
import com.example.musicspeed.domain.model.BuiltInReverbPreset
import com.example.musicspeed.domain.model.FontSizeScale
import com.example.musicspeed.MusicSpeedApplication
import com.example.musicspeed.feature.AiModelEntry
import com.example.musicspeed.feature.DrawerSection
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.feature.MediaGroup
import com.example.musicspeed.feature.StorageUsageBreakdown
import com.example.musicspeed.feature.library.DrawerMotionState
import com.example.musicspeed.feature.library.GroupListBody
import com.example.musicspeed.feature.library.HalfScreenNavigationOverlay
import com.example.musicspeed.feature.library.LibraryScreen
import com.example.musicspeed.feature.library.TrackListBody
import com.example.musicspeed.feature.library.TrackRowItem
import com.example.musicspeed.feature.player.PlayerScreen
import com.example.musicspeed.feature.player.ReverbExpandedPanel
import com.example.musicspeed.feature.settings.SettingsScreenContent
import com.example.musicspeed.playback.MiniPlayerState
import com.example.ui.theme.MusicSpeedTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MusicSpeedRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `pitch row steps by exact 0_10 semitones on plus and minus`() {
        var pitch by mutableFloatStateOf(0f)

        composeRule.setContent {
            MusicSpeedTheme {
                CompactEffectSliderRow(
                    label = "Pitch",
                    value = pitch,
                    minValue = -24f,
                    maxValue = 24f,
                    defaultValue = 0f,
                    centerValue = 0f,
                    step = 0.10f,
                    formattedValue = String.format(Locale.US, "%+.2f", pitch),
                    onValueChange = { pitch = MainViewModel.snapPitchToTenth(it) },
                    testTagPrefix = "pitch",
                    unitSuffix = "st",
                    decimals = 2
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pitch_value_button").assertTextContains("+0.00")

        composeRule.onNodeWithTag("pitch_plus_button").performClick()
        composeRule.waitForIdle()
        assertEquals(0.10f, pitch, 0.001f)
        composeRule.onNodeWithTag("pitch_value_button").assertTextContains("+0.10")

        composeRule.onNodeWithTag("pitch_plus_button").performClick()
        composeRule.waitForIdle()
        assertEquals(0.20f, pitch, 0.001f)
        composeRule.onNodeWithTag("pitch_value_button").assertTextContains("+0.20")

        composeRule.onNodeWithTag("pitch_reset_button").performClick()
        composeRule.waitForIdle()
        assertEquals(0.0f, pitch, 0.001f)

        composeRule.onNodeWithTag("pitch_minus_button").performClick()
        composeRule.waitForIdle()
        assertEquals(-0.10f, pitch, 0.001f)
        composeRule.onNodeWithTag("pitch_value_button").assertTextContains("-0.10")
    }

    @Test
    fun `reverb expanded panel displays all 6 controls with plus-minus buttons and switches built-in presets`() {
        var params by mutableStateOf(BuiltInReverbPreset.DEFAULT_NEUTRAL.params)
        var activeId by mutableStateOf(BuiltInReverbPreset.DEFAULT_NEUTRAL.id)
        var reverbEnabled by mutableStateOf(false)

        composeRule.setContent {
            MusicSpeedTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ReverbExpandedPanel(
                        reverbEnabled = reverbEnabled,
                        params = params,
                        activePresetId = activeId,
                        customPresets = emptyList(),
                        onUpdateParams = { transform -> params = transform(params) },
                        onSelectBuiltInPreset = { preset ->
                            reverbEnabled = true
                            activeId = preset.id
                            params = preset.params
                        },
                        onSelectCustomPreset = {},
                        onSaveCustomPreset = {},
                        onDeleteCustomPreset = {},
                        onRestoreDefault = {
                            activeId = BuiltInReverbPreset.DEFAULT_NEUTRAL.id
                            params = BuiltInReverbPreset.DEFAULT_NEUTRAL.params
                        }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reverb_slider_wet").assertExists()
        composeRule.onNodeWithTag("reverb_slider_width").assertExists()
        composeRule.onNodeWithTag("reverb_slider_damping").assertExists()
        composeRule.onNodeWithTag("reverb_slider_room").assertExists()
        composeRule.onNodeWithTag("reverb_slider_predelay").assertExists()
        composeRule.onNodeWithTag("reverb_slider_lowcut").assertExists()
        composeRule.onNodeWithTag("reverb_wet_plus_button").assertExists()
        composeRule.onNodeWithTag("reverb_lowcut_minus_button").assertExists()

        val initialWet = params.wet
        composeRule.onNodeWithTag("reverb_wet_plus_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(initialWet + 0.01f, params.wet, 0.002f)

        composeRule.onNodeWithTag("reverb_preset_dropdown").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reverb_dropdown_item_${BuiltInReverbPreset.STUDIO.id}").performClick()
        composeRule.waitForIdle()
        assertTrue(reverbEnabled)
        assertEquals(BuiltInReverbPreset.STUDIO.id, activeId)

        composeRule.onNodeWithTag("reverb_restore_default_button").performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reverb_preset_${BuiltInReverbPreset.HALL.id}").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(reverbEnabled)
        assertEquals(BuiltInReverbPreset.HALL.id, activeId)
        assertEquals(BuiltInReverbPreset.HALL.params.roomSize, params.roomSize, 0.001f)

        composeRule.onNodeWithTag("reverb_restore_default_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(BuiltInReverbPreset.DEFAULT_NEUTRAL.id, activeId)
    }

    @Test
    fun `left drawer renders shaded now playing header and routes to settings`() {
        val sampleTrack = TrackEntity(
            id = "t1",
            uriString = "file:///music/demo.mp3",
            title = "Midnight Echo",
            artist = "Aurora Synth",
            album = "Night Drives",
            durationMs = 210_000L,
            format = "MP3",
            sizeBytes = 5_000_000L
        )
        var settingsClicked = false

        composeRule.setContent {
            MusicSpeedTheme {
                HalfScreenNavigationOverlay(
                    visible = true,
                    selectedSection = DrawerSection.LIBRARY,
                    miniPlayer = MiniPlayerState(currentTrack = sampleTrack, isPlaying = true),
                    onDismiss = {},
                    onSelectSection = {},
                    onOpenRecorder = {},
                    onOpenAudioPicker = {},
                    onScanDevice = {},
                    onAddFolder = {},
                    onOpenSettings = { settingsClicked = true },
                    onOpenPlayer = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("half_screen_drawer").assertExists()
        composeRule.onNodeWithTag("drawer_now_playing_header").assertExists()
        composeRule.onNodeWithTag("drawer_header_title", useUnmergedTree = true).assertTextEquals("Midnight Echo")
        composeRule.onNodeWithTag("drawer_header_artist", useUnmergedTree = true).assertTextEquals("Aurora Synth")
        composeRule.onNodeWithTag("drawer_item_library").assertExists()
        composeRule.onNodeWithTag("drawer_item_settings").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(settingsClicked)
    }

    @Test
    fun `track row menu triggers share and favorites callbacks`() {
        val sampleTrack = TrackEntity(
            id = "track_share_1",
            uriString = "file:///music/demo.mp3",
            title = "City Lights",
            artist = "Neon Pulse",
            album = "Afterhours",
            durationMs = 195_000L,
            format = "MP3",
            sizeBytes = 4_800_000L
        )
        var sharedTrackId: String? = null
        var favoritedTrackId: String? = null

        composeRule.setContent {
            MusicSpeedTheme {
                TrackRowItem(
                    track = sampleTrack,
                    isActive = false,
                    isFavorite = false,
                    onClick = {},
                    onAddToPlaylist = {},
                    onToggleFavorite = { favoritedTrackId = it.id },
                    onShareTrack = { sharedTrackId = it.id },
                    onShowDetails = {},
                    onHideTrack = {},
                    onDeleteTrack = {},
                    onPlayNext = {},
                    onAddToQueue = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("track_menu_${sampleTrack.id}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("menu_share_${sampleTrack.id}").performClick()
        composeRule.waitForIdle()
        assertEquals(sampleTrack.id, sharedTrackId)

        composeRule.onNodeWithTag("track_menu_${sampleTrack.id}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("menu_favorite_${sampleTrack.id}").performClick()
        composeRule.waitForIdle()
        assertEquals(sampleTrack.id, favoritedTrackId)
    }

    @Test
    fun `dedicated settings screen updates audio quality mode, DSP switches, background playback, and theme`() {
        var quality by mutableStateOf(AudioQualityMode.BALANCED)
        var smooth by mutableStateOf(true)
        var limiter by mutableStateOf(true)
        var normalization by mutableStateOf(true)
        var backgroundPlayback by mutableStateOf(true)
        var theme by mutableStateOf(AppThemeMode.BLACK)

        composeRule.setContent {
            MusicSpeedTheme(themeMode = theme) {
                SettingsScreenContent(
                    currentTheme = theme,
                    audioQualityMode = quality,
                    smoothTransitions = smooth,
                    limiterEnabled = limiter,
                    loudnessNormalizationEnabled = normalization,
                    backgroundPlaybackEnabled = backgroundPlayback,
                    totalTrackCount = 12,
                    isScanning = false,
                    hiddenTracks = emptyList(),
                    onBack = {},
                    onSelectTheme = { theme = it },
                    onSelectQualityMode = { quality = it },
                    onToggleSmoothTransitions = { smooth = it },
                    onToggleLimiter = { limiter = it },
                    onToggleLoudnessNormalization = { normalization = it },
                    onToggleBackgroundPlayback = { backgroundPlayback = it },
                    onScanLibrary = {},
                    onUnhideTrack = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").assertExists()
        composeRule.onNodeWithTag("settings_quality_high_fidelity").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(AudioQualityMode.HIGH_FIDELITY, quality)

        composeRule.onNodeWithTag("settings_limiter_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(limiter)

        composeRule.onNodeWithTag("settings_normalization_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(normalization)

        composeRule.onNodeWithTag("settings_background_playback_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(backgroundPlayback)

        composeRule.onNodeWithTag("settings_theme_dark_blue").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(AppThemeMode.DARK_BLUE, theme)
    }

    @Test
    fun `room database persists tracks, favorites, hidden songs, playlists without duplicates, and custom reverb presets`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val track = TrackEntity(
                id = "t1",
                uriString = "file:///music/test.mp3",
                title = "Studio Test",
                artist = "<unknown artist>",
                album = "<unknown album>",
                durationMs = 180_000L,
                format = "MP3",
                sizeBytes = 4_200_000L,
                isMusic = true,
                albumId = 42L,
                folderPath = "Music/Favorites",
                folderName = "Favorites"
            )
            db.trackDao().upsertTrack(track)
            val dao = db.libraryExtrasDao()

            // Favorites
            dao.addFavorite(FavoriteEntity("t1"))
            assertEquals(listOf("t1"), dao.observeFavoriteTrackIds().first())

            // Hidden songs
            dao.hideTrack(HiddenTrackEntity("t1"))
            assertEquals(listOf("t1"), dao.observeHiddenTrackIds().first())
            dao.unhideTrack("t1")
            assertTrue(dao.observeHiddenTrackIds().first().isEmpty())

            // Playlists + duplicate entry prevention via composite primary key
            val plId = dao.insertPlaylist(PlaylistEntity(name = "Workout"))
            dao.addTrackToPlaylist(PlaylistTrackEntity(plId, "t1", 0))
            dao.addTrackToPlaylist(PlaylistTrackEntity(plId, "t1", 1))
            val refs = dao.observeAllPlaylistTracks().first()
            assertEquals(1, refs.size)

            // Custom Reverb preset persistence
            dao.upsertCustomReverbPreset(
                CustomReverbPresetEntity("custom_1", "Warm Hall", 0.25f, 0.8f, 0.45f, 0.7f, 22f, 160f)
            )
            assertEquals(1, dao.observeCustomReverbPresets().first().size)

            // Queue
            dao.insertQueueItems(listOf(QueueItemEntity(trackId = "t1", position = 0)))
            assertEquals(1, dao.observeQueue().first().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `fast scroll displays thumb without title or thumbnail preview popup`() {
        val sampleTracks = (1..25).map { idx ->
            TrackEntity(
                id = "t_$idx",
                uriString = "file:///music/song_$idx.mp3",
                title = "Track $idx",
                artist = "Artist $idx",
                album = "Album",
                durationMs = 180_000L,
                format = "MP3",
                sizeBytes = 3_000_000L
            )
        }

        composeRule.setContent {
            MusicSpeedTheme {
                TrackListBody(
                    tracks = sampleTracks,
                    currentTrackId = null,
                    favoriteIds = emptySet(),
                    emptyTitle = "Empty",
                    emptySubtitle = "None",
                    onPlayTrack = {},
                    onAddToPlaylist = {},
                    onToggleFavorite = {},
                    onShareTrack = {},
                    onShowDetails = {},
                    onHideTrack = {},
                    onDeleteTrack = {},
                    onPlayNext = {},
                    onAddToQueue = {},
                    onScan = {},
                    onImport = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fast_scroll_thumb").assertExists()
        composeRule.onNodeWithTag("fast_scroll_thumb").performTouchInput {
            swipeDown()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fast_scroll_preview").assertDoesNotExist()
    }

    @Test
    fun `drawer motion state updates progress synchronously without blocking and overlay obeys progressProvider`() {
        val motion = DrawerMotionState(initialOpen = false)
        assertFalse(motion.isVisible)
        assertEquals(0f, motion.currentProgress(), 0.001f)

        motion.drawerWidthPx = 600f
        motion.setDragAccumulated(150f)
        assertTrue(motion.isVisible)
        assertEquals(0.25f, motion.currentProgress(), 0.001f)

        var dismissed = false
        composeRule.setContent {
            MusicSpeedTheme {
                HalfScreenNavigationOverlay(
                    visible = motion.isVisible,
                    progressProvider = motion::currentProgress,
                    selectedSection = DrawerSection.LIBRARY,
                    miniPlayer = MiniPlayerState(),
                    onDismiss = { dismissed = true },
                    onSelectSection = {},
                    onOpenRecorder = {},
                    onOpenAudioPicker = {},
                    onScanDevice = {},
                    onAddFolder = {},
                    onOpenSettings = {},
                    onOpenPlayer = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("half_screen_drawer").assertExists()
        composeRule.onNodeWithTag("drawer_scrim").performClick()
        composeRule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun `settings backup JSON roundtrips new settings and clamps legacy or out-of-range inputs`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)

        val custom = AppSettings(
            themeMode = AppThemeMode.BLACK,
            accentColor = AccentColorOption.CYAN,
            amoledBlackMode = true,
            fontSizeScale = FontSizeScale.LARGE,
            uiAnimationsEnabled = false,
            sliderBarThicknessDp = 7f,
            audioLatencyMode = AudioLatencyMode.STABLE,
            audioBufferSize = AudioBufferSize.FRAMES_2048,
            autoAudioQuality = true,
            includedFolderPaths = setOf("Music/Practice"),
            excludedFolderPaths = setOf("Notifications"),
            autoLibraryScanEnabled = false,
            aiProcessingMode = AiProcessingMode.CPU,
            aiLowMemoryMode = true
        )
        val encoded = repo.encodeBackupJson(custom)
        val decoded = repo.decodeBackupJson(encoded).getOrThrow()
        assertEquals(custom, decoded)

        val legacyJson = """{"tempoPercent":999.0,"pitchSemitones":-99.0,"sliderBarThicknessDp":12.0}"""
        val sanitized = repo.decodeBackupJson(legacyJson).getOrThrow()
        assertEquals(500f, sanitized.tempoPercent, 0.001f)
        assertEquals(-24f, sanitized.pitchSemitones, 0.001f)
        assertEquals(7f, sanitized.sliderBarThicknessDp, 0.001f)
    }

    @Test
    fun `new settings controls, AI models, storage confirmation dialog, and backup triggers behave correctly`() {
        var accent by mutableStateOf(AccentColorOption.VOLT_LIME)
        var amoled by mutableStateOf(false)
        var fontSize by mutableStateOf(FontSizeScale.MEDIUM)
        var uiAnimations by mutableStateOf(true)
        var latency by mutableStateOf(AudioLatencyMode.BALANCED)
        var bufferSize by mutableStateOf(AudioBufferSize.AUTO)
        var autoQuality by mutableStateOf(false)
        var aiMode by mutableStateOf(AiProcessingMode.AUTOMATIC)
        var clearedArtwork = false
        var exportedBackup = false
        var restoredBackup = false

        composeRule.setContent {
            MusicSpeedTheme(
                accentColor = accent,
                amoledBlackMode = amoled,
                fontSizeScale = fontSize,
                uiAnimationsEnabled = uiAnimations
            ) {
                SettingsScreenContent(
                    currentTheme = AppThemeMode.BLACK,
                    audioQualityMode = AudioQualityMode.BALANCED,
                    smoothTransitions = true,
                    limiterEnabled = true,
                    totalTrackCount = 8,
                    isScanning = false,
                    hiddenTracks = emptyList(),
                    onBack = {},
                    onSelectTheme = {},
                    onSelectQualityMode = {},
                    onToggleSmoothTransitions = {},
                    onToggleLimiter = {},
                    onScanLibrary = {},
                    onUnhideTrack = {},
                    accentColor = accent,
                    amoledBlackMode = amoled,
                    fontSizeScale = fontSize,
                    uiAnimationsEnabled = uiAnimations,
                    onSelectAccentColor = { accent = it },
                    onToggleAmoledBlackMode = { amoled = it },
                    onSelectFontSizeScale = { fontSize = it },
                    onToggleUiAnimations = { uiAnimations = it },
                    audioLatencyMode = latency,
                    audioBufferSize = bufferSize,
                    autoAudioQuality = autoQuality,
                    onSelectAudioLatencyMode = { latency = it },
                    onSelectAudioBufferSize = { bufferSize = it },
                    onToggleAutoAudioQuality = { autoQuality = it },
                    aiProcessingMode = aiMode,
                    isNnapiSupported = true,
                    aiModels = listOf(AiModelEntry("demucs_v4.onnx", "/tmp/demucs_v4.onnx", 1024L * 1024L)),
                    onSelectAiProcessingMode = { aiMode = it },
                    storageUsage = StorageUsageBreakdown(artworkCacheBytes = 4096L, tempFilesBytes = 1024L),
                    onClearArtworkCache = { clearedArtwork = true },
                    onExportBackup = { exportedBackup = true },
                    onImportBackup = { restoredBackup = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_latency_stable").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(AudioLatencyMode.STABLE, latency)

        composeRule.onNodeWithTag("settings_buffer_frames_2048").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(AudioBufferSize.FRAMES_2048, bufferSize)

        composeRule.onNodeWithTag("settings_auto_quality_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(autoQuality)

        composeRule.onNodeWithTag("settings_accent_cyan").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(AccentColorOption.CYAN, accent)

        composeRule.onNodeWithTag("settings_amoled_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(amoled)

        composeRule.onNodeWithTag("settings_font_size_large").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(FontSizeScale.LARGE, fontSize)

        composeRule.onNodeWithTag("settings_ui_animations_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(uiAnimations)

        composeRule.onNodeWithTag("settings_ai_mode_cpu").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(AiProcessingMode.CPU, aiMode)

        composeRule.onNodeWithTag("settings_clear_artwork_cache").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_clear_cache_dialog").assertExists()
        composeRule.onNodeWithTag("confirm_clear_cache_button").performClick()
        composeRule.waitForIdle()
        assertTrue(clearedArtwork)

        composeRule.onNodeWithTag("settings_export_backup_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_import_backup_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(exportedBackup)
        assertTrue(restoredBackup)
    }

    @Test
    fun `track row three-dot button opens menu without colliding with fast scroll bar`() {
        val sampleTracks = (1..25).map { idx ->
            TrackEntity(
                id = "track_$idx",
                uriString = "file:///music/song_$idx.mp3",
                title = "Track $idx",
                artist = "Artist $idx",
                album = "Album $idx",
                durationMs = 180_000L,
                format = "MP3",
                sizeBytes = 3_000_000L
            )
        }
        var sharedId: String? = null

        composeRule.setContent {
            MusicSpeedTheme {
                TrackListBody(
                    tracks = sampleTracks,
                    currentTrackId = null,
                    favoriteIds = emptySet(),
                    emptyTitle = "Empty",
                    emptySubtitle = "None",
                    onPlayTrack = {},
                    onAddToPlaylist = {},
                    onToggleFavorite = {},
                    onShareTrack = { sharedId = it.id },
                    onShowDetails = {},
                    onHideTrack = {},
                    onDeleteTrack = {},
                    onPlayNext = {},
                    onAddToQueue = {},
                    onScan = {},
                    onImport = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fast_scroll_thumb").assertExists()
        composeRule.onNodeWithTag("track_menu_track_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("menu_share_track_1").assertExists().performClick()
        composeRule.waitForIdle()
        assertEquals("track_1", sharedId)
    }

    @Test
    fun `library menu button and short left-edge flick open half-screen drawer`() {
        val app = ApplicationProvider.getApplicationContext<MusicSpeedApplication>()
        val viewModel = MainViewModel(app)

        composeRule.setContent {
            MusicSpeedTheme {
                LibraryScreen(
                    viewModel = viewModel,
                    onOpenPlayer = {},
                    onOpenSettings = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("half_screen_drawer").assertDoesNotExist()
        composeRule.onNodeWithTag("library_menu_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("half_screen_drawer").assertExists()

        // Close drawer via scrim click, then test short rightward edge flick
        composeRule.onNodeWithTag("drawer_scrim").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("half_screen_drawer").assertDoesNotExist()

        composeRule.onNodeWithTag("drawer_left_edge_swipe_zone").performTouchInput {
            swipe(
                start = androidx.compose.ui.geometry.Offset(left + 4f, centerY),
                end = androidx.compose.ui.geometry.Offset(right - 4f, centerY),
                durationMillis = 60L
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("half_screen_drawer").assertExists()
    }

    @Test
    fun `player open studio space has no waveform and does not seek on touch or drag`() {
        val app = ApplicationProvider.getApplicationContext<MusicSpeedApplication>()
        val viewModel = MainViewModel(app)

        composeRule.setContent {
            MusicSpeedTheme {
                PlayerScreen(
                    viewModel = viewModel,
                    onMinimizeToLibrary = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("waveform_bar_view").assertDoesNotExist()
        composeRule.onNodeWithTag("player_open_studio_space").assertExists()
        composeRule.onNodeWithTag("player_open_studio_space").performTouchInput {
            click()
            swipeLeft()
            swipeRight()
        }
        composeRule.waitForIdle()
        assertEquals(0L, viewModel.playerPositionMs.value)
    }

    @Test
    fun `player overlay blocks taps and drags from clicking underlying library rows or three-dot buttons`() {
        val app = ApplicationProvider.getApplicationContext<MusicSpeedApplication>()
        val viewModel = MainViewModel(app)
        val sampleTracks = (1..12).map { idx ->
            TrackEntity(
                id = "bg_track_$idx",
                uriString = "file:///music/bg_song_$idx.mp3",
                title = "Background Song $idx",
                artist = "Artist $idx",
                album = "Album $idx",
                durationMs = 180_000L,
                format = "MP3",
                sizeBytes = 3_000_000L
            )
        }
        var playedTrackId: String? = null
        var sharedTrackId: String? = null
        var minimizedCount = 0

        composeRule.setContent {
            MusicSpeedTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    TrackListBody(
                        tracks = sampleTracks,
                        currentTrackId = null,
                        favoriteIds = emptySet(),
                        emptyTitle = "Empty",
                        emptySubtitle = "None",
                        onPlayTrack = { playedTrackId = it.id },
                        onAddToPlaylist = {},
                        onToggleFavorite = {},
                        onShareTrack = { sharedTrackId = it.id },
                        onShowDetails = {},
                        onHideTrack = {},
                        onDeleteTrack = {},
                        onPlayNext = {},
                        onAddToQueue = {},
                        onScan = {},
                        onImport = {}
                    )
                    PlayerScreen(
                        viewModel = viewModel,
                        onMinimizeToLibrary = { minimizedCount++ }
                    )
                }
            }
        }

        composeRule.waitForIdle()

        // Capture exact screen coordinates of an underlying song row & 3-dot button behind PlayerScreen
        val targetMenuBounds = composeRule.onNodeWithTag("track_menu_bg_track_6", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val targetRowBounds = composeRule.onNodeWithTag("track_row_bg_track_5", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot

        // Tap PlayerScreen directly over the underlying three-dot button and underlying song row
        composeRule.onRoot().performTouchInput {
            click(Offset(targetMenuBounds.center.x - rootBounds.left, targetMenuBounds.center.y - rootBounds.top))
            click(Offset(targetRowBounds.center.x - rootBounds.left, targetRowBounds.center.y - rootBounds.top))
        }
        composeRule.waitForIdle()

        // Also tap across the open studio space directly
        composeRule.onNodeWithTag("player_open_studio_space").performTouchInput {
            click(center)
            click(Offset(right - 36f, centerY))
        }
        composeRule.waitForIdle()

        assertNull(playedTrackId)
        assertNull(sharedTrackId)
        composeRule.onNodeWithTag("menu_share_bg_track_6").assertDoesNotExist()

        // Verify PlayerScreen header swipe and minimize button still function normally
        composeRule.onNodeWithTag("player_header_swipe_area").performTouchInput {
            swipeDown(startY = centerY, endY = bottom + 220f, durationMillis = 120L)
        }
        composeRule.waitForIdle()
        assertTrue(minimizedCount >= 1)
    }

    @Test
    fun `art revision registry isolates per-key state increments`() {
        val registry = ArtRevisionRegistry()
        val stateA = registry.stateFor("key_a")
        val stateB = registry.stateFor("key_b")
        assertEquals(0, stateA.intValue)
        assertEquals(0, stateB.intValue)

        registry.bump("key_a")
        assertEquals(1, stateA.intValue)
        assertEquals(0, stateB.intValue)
        assertSame(stateA, registry.stateFor("key_a"))
    }

    @Test
    fun `track list shows skeleton loading instead of no music found while loading`() {
        composeRule.setContent {
            MusicSpeedTheme(uiAnimationsEnabled = false) {
                TrackListBody(
                    tracks = emptyList(),
                    currentTrackId = null,
                    favoriteIds = emptySet(),
                    emptyTitle = "No music found",
                    emptySubtitle = "Scan your device or open audio files.",
                    onPlayTrack = {},
                    onAddToPlaylist = {},
                    onToggleFavorite = {},
                    onShareTrack = {},
                    onShowDetails = {},
                    onHideTrack = {},
                    onDeleteTrack = {},
                    onPlayNext = {},
                    onAddToQueue = {},
                    onScan = {},
                    onImport = {},
                    isLoading = true
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_skeleton_loading").assertExists()
        composeRule.onNodeWithText("No music found").assertDoesNotExist()
        composeRule.onNodeWithTag("empty_scan_button").assertDoesNotExist()
    }

    @Test
    fun `group list three-dot menu opens and triggers play all callback`() {
        val track = TrackEntity(
            id = "alb_t1",
            uriString = "file:///music/alb_1.mp3",
            title = "Opening Track",
            artist = "Synth Lab",
            album = "Midnight Drive",
            durationMs = 200_000L,
            format = "MP3",
            sizeBytes = 4_000_000L
        )
        val group = MediaGroup(name = "Midnight Drive", tracks = listOf(track))
        var playedAllGroup: MediaGroup? = null

        composeRule.setContent {
            MusicSpeedTheme {
                GroupListBody(
                    groups = listOf(group),
                    isAlbum = true,
                    emptyMessage = "No albums available yet.",
                    onSelectGroup = {},
                    onScan = {},
                    onImport = {},
                    onPlayAllGroup = { playedAllGroup = it }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("group_menu_Midnight Drive").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("group_menu_play_all_Midnight Drive").performClick()
        composeRule.waitForIdle()
        assertEquals("Midnight Drive", playedAllGroup?.name)
    }

    @Test
    fun `single left-edge swipe opens 3-bar drawer menu cleanly without getting stuck`() {
        val app = ApplicationProvider.getApplicationContext<MusicSpeedApplication>()
        val viewModel = MainViewModel(app)

        composeRule.setContent {
            MusicSpeedTheme(uiAnimationsEnabled = false) {
                LibraryScreen(
                    viewModel = viewModel,
                    onOpenPlayer = {},
                    onOpenSettings = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("half_screen_drawer").assertDoesNotExist()
        composeRule.onNodeWithTag("drawer_left_edge_swipe_zone").performTouchInput {
            swipeRight(startX = 8f, endX = 110f, durationMillis = 90L)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("half_screen_drawer").assertExists()
    }
}
