package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.musicspeed.core.ui.CompactEffectSliderRow
import com.example.musicspeed.data.local.AppDatabase
import com.example.musicspeed.data.local.entity.CustomReverbPresetEntity
import com.example.musicspeed.data.local.entity.FavoriteEntity
import com.example.musicspeed.data.local.entity.HiddenTrackEntity
import com.example.musicspeed.data.local.entity.PlaylistEntity
import com.example.musicspeed.data.local.entity.PlaylistTrackEntity
import com.example.musicspeed.data.local.entity.QueueItemEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.BuiltInReverbPreset
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.feature.player.ReverbExpandedPanel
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
    fun `reverb expanded panel displays all 6 controls and switches built-in presets`() {
        var params by mutableStateOf(BuiltInReverbPreset.DEFAULT_NEUTRAL.params)
        var activeId by mutableStateOf(BuiltInReverbPreset.DEFAULT_NEUTRAL.id)

        composeRule.setContent {
            MusicSpeedTheme {
                ReverbExpandedPanel(
                    params = params,
                    activePresetId = activeId,
                    customPresets = emptyList(),
                    onUpdateParams = { transform -> params = transform(params) },
                    onSelectBuiltInPreset = { preset ->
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

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reverb_slider_wet").assertExists()
        composeRule.onNodeWithTag("reverb_slider_width").assertExists()
        composeRule.onNodeWithTag("reverb_slider_damping").assertExists()
        composeRule.onNodeWithTag("reverb_slider_room").assertExists()
        composeRule.onNodeWithTag("reverb_slider_predelay").assertExists()
        composeRule.onNodeWithTag("reverb_slider_lowcut").assertExists()

        composeRule.onNodeWithTag("reverb_preset_${BuiltInReverbPreset.HALL.id}").performClick()
        composeRule.waitForIdle()
        assertEquals(BuiltInReverbPreset.HALL.id, activeId)
        assertEquals(BuiltInReverbPreset.HALL.params.roomSize, params.roomSize, 0.001f)

        composeRule.onNodeWithTag("reverb_restore_default_button").performClick()
        composeRule.waitForIdle()
        assertEquals(BuiltInReverbPreset.DEFAULT_NEUTRAL.id, activeId)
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
}
