package com.example.musicspeed.data.datastore

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.musicspeed.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "music_speed_settings")

@Immutable
@Serializable
data class AppSettings(
    val themeMode: AppThemeMode = AppThemeMode.BLACK,
    val sortOrder: SortOrder = SortOrder.MODIFIED_NEWEST,
    val tempoPercent: Float = 100f,
    val pitchSemitones: Float = 0f,
    val reverbEnabled: Boolean = false,
    val reverbPresetId: String = BuiltInReverbPreset.DEFAULT_NEUTRAL.id,
    val reverbPresetName: String = BuiltInReverbPreset.DEFAULT_NEUTRAL.displayName,
    val reverbParams: ReverbParameters = BuiltInReverbPreset.DEFAULT_NEUTRAL.params,
    val shuffleEnabled: Boolean = false,
    val playbackMode: PlaybackMode = PlaybackMode.PLAY_TO_END,
    val stopAtOption: StopPlayingAtOption = StopPlayingAtOption.AFTER_CURRENT_TRACK,
    val audioQualityMode: AudioQualityMode = AudioQualityMode.BALANCED,
    val smoothTransitions: Boolean = true,
    val limiterEnabled: Boolean = true,
    val backgroundPlaybackEnabled: Boolean = true,
    val loudnessNormalizationEnabled: Boolean = true
)

class SettingsRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private object Keys {
        val SETTINGS_JSON = stringPreferencesKey("app_settings_json")
        val LAST_TRACK_ID = stringPreferencesKey("last_track_id")
        val LAST_MEDIASTORE_VERSION = stringPreferencesKey("last_mediastore_version")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
            val raw = prefs[Keys.SETTINGS_JSON]
            if (raw.isNullOrBlank()) {
                AppSettings()
            } else {
                runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
            }
        }

    val lastTrackIdFlow: Flow<String?> = context.settingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { it[Keys.LAST_TRACK_ID] }

    val lastMediaStoreVersionFlow: Flow<String?> = context.settingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { it[Keys.LAST_MEDIASTORE_VERSION] }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.SETTINGS_JSON]?.let {
                runCatching { json.decodeFromString<AppSettings>(it) }.getOrNull()
            } ?: AppSettings()
            val updated = transform(current)
            prefs[Keys.SETTINGS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun setLastTrackId(trackId: String?) {
        context.settingsDataStore.edit { prefs ->
            if (trackId == null) prefs.remove(Keys.LAST_TRACK_ID)
            else prefs[Keys.LAST_TRACK_ID] = trackId
        }
    }

    suspend fun setLastMediaStoreVersion(versionSignature: String?) {
        context.settingsDataStore.edit { prefs ->
            if (versionSignature == null) prefs.remove(Keys.LAST_MEDIASTORE_VERSION)
            else prefs[Keys.LAST_MEDIASTORE_VERSION] = versionSignature
        }
    }
}
