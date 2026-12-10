package com.example.musicspeed.data.datastore

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.musicspeed.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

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
    val loudnessNormalizationEnabled: Boolean = true,
    // Appearance
    val accentColor: AccentColorOption = AccentColorOption.VOLT_LIME,
    val amoledBlackMode: Boolean = false,
    val fontSizeScale: FontSizeScale = FontSizeScale.MEDIUM,
    val uiAnimationsEnabled: Boolean = true,
    val sliderBarThicknessDp: Float = 5f,
    // Audio Engine
    val audioLatencyMode: AudioLatencyMode = AudioLatencyMode.BALANCED,
    val audioBufferSize: AudioBufferSize = AudioBufferSize.AUTO,
    val autoAudioQuality: Boolean = false,
    // Music Library
    val includedFolderPaths: Set<String> = emptySet(),
    val excludedFolderPaths: Set<String> = emptySet(),
    val autoLibraryScanEnabled: Boolean = true,
    // AI Studio
    val aiProcessingMode: AiProcessingMode = AiProcessingMode.AUTOMATIC,
    val aiLowMemoryMode: Boolean = false
)

@Serializable
data class SettingsBackupPayload(
    val backupVersion: Int = 1,
    val appId: String = "com.example.musicspeed",
    val settings: AppSettings
)

class SettingsRepository(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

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

    suspend fun exportSettingsJson(): String {
        val current = settingsFlow.first()
        return encodeBackupJson(current)
    }

    suspend fun importSettingsJson(rawJson: String): Result<AppSettings> {
        val decoded = decodeBackupJson(rawJson)
        decoded.onSuccess { restored ->
            updateSettings { restored }
        }
        return decoded
    }

    fun encodeBackupJson(settings: AppSettings): String {
        return json.encodeToString(SettingsBackupPayload(settings = settings))
    }

    fun decodeBackupJson(rawJson: String): Result<AppSettings> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.isNotEmpty()) { "Backup file is empty" }
        val element = json.parseToJsonElement(trimmed)
        require(element is JsonObject) { "Invalid backup format" }
        val sanitized = if (element.containsKey("settings") && element["settings"] is JsonObject) {
            val payload = json.decodeFromString<SettingsBackupPayload>(trimmed)
            sanitizeSettings(payload.settings)
        } else {
            val direct = json.decodeFromString<AppSettings>(trimmed)
            sanitizeSettings(direct)
        }
        sanitized
    }

    private fun sanitizeSettings(s: AppSettings): AppSettings = s.copy(
        tempoPercent = s.tempoPercent.coerceIn(15f, 500f),
        pitchSemitones = s.pitchSemitones.coerceIn(-24f, 24f),
        sliderBarThicknessDp = when {
            s.sliderBarThicknessDp <= 3.5f -> 3f
            s.sliderBarThicknessDp >= 6.5f -> 7f
            else -> 5f
        },
        reverbParams = s.reverbParams.copy(
            wet = s.reverbParams.wet.coerceIn(0f, 1f),
            stereoWidth = s.reverbParams.stereoWidth.coerceIn(0f, 1f),
            damping = s.reverbParams.damping.coerceIn(0f, 1f),
            roomSize = s.reverbParams.roomSize.coerceIn(0f, 1f),
            preDelayMs = s.reverbParams.preDelayMs.coerceIn(0f, 150f),
            lowCutHz = s.reverbParams.lowCutHz.coerceIn(20f, 600f)
        )
    )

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
