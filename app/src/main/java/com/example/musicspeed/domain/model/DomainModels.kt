package com.example.musicspeed.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
enum class SortOrder(val label: String) {
    TITLE_ASC("Title (A to Z)"),
    TITLE_DESC("Title (Z to A)"),
    MODIFIED_NEWEST("Modified (newest first)"),
    MODIFIED_OLDEST("Modified (oldest first)")
}

@Serializable
enum class PlaybackMode(val label: String) {
    PLAY_TO_END("Play through queue until end"),
    REPEAT_ALL("Repeat all"),
    REPEAT_ONE("Repeat current track"),
    STOP_AT("Stop playing at")
}

@Serializable
enum class StopPlayingAtOption(val label: String, val minutes: Int) {
    AFTER_CURRENT_TRACK("After current track", 0),
    MIN_5("In 5 minutes", 5),
    MIN_10("In 10 minutes", 10),
    MIN_15("In 15 minutes", 15),
    MIN_30("In 30 minutes", 30),
    MIN_45("In 45 minutes", 45),
    MIN_60("In 60 minutes", 60)
}

@Serializable
enum class AppThemeMode(val displayName: String) {
    BLACK("Pure Black"),
    DARK_BLUE("Dark Blue")
}

@Serializable
enum class AccentColorOption(
    val displayName: String,
    val accentHex: Long,
    val accentHoverHex: Long,
    val onAccentHex: Long
) {
    VOLT_LIME("Volt Lime", 0xFFC6F600L, 0xFFD4FF1AL, 0xFF0B0E11L),
    ELECTRIC_BLUE("Electric Blue", 0xFF60A5FAL, 0xFF93C5FDL, 0xFF04142BL),
    CYAN("Cyan", 0xFF22D3EEL, 0xFF67E8F9L, 0xFF041C24L),
    EMERALD("Emerald", 0xFF34D399L, 0xFF6EE7B7L, 0xFF052014L),
    CORAL("Coral", 0xFFFB7185L, 0xFFFDA4AFL, 0xFF28070EL),
    AMBER("Amber", 0xFFFBBF24L, 0xFFFCD34DL, 0xFF261702L)
}

@Serializable
enum class FontSizeScale(
    val displayName: String,
    val multiplier: Float
) {
    SMALL("Small", 0.90f),
    MEDIUM("Medium", 1.00f),
    LARGE("Large", 1.14f)
}

@Serializable
enum class AudioLatencyMode(
    val nativeMode: Int,
    val displayName: String,
    val description: String
) {
    LOW(0, "Low", "Smallest Oboe burst targets for snappy slider and seek response"),
    BALANCED(1, "Balanced", "Standard Oboe burst buffering for steady everyday playback"),
    STABLE(2, "Stable", "Extra buffer headroom to keep background playback glitch-free")
}

@Serializable
enum class AudioBufferSize(
    val frames: Int,
    val displayName: String
) {
    AUTO(0, "Automatic"),
    FRAMES_1024(1024, "1024 frames"),
    FRAMES_2048(2048, "2048 frames"),
    FRAMES_4096(4096, "4096 frames")
}

@Serializable
enum class AiProcessingMode(
    val displayName: String,
    val description: String
) {
    AUTOMATIC("Automatic", "Automatically select the best supported execution backend"),
    CPU("CPU", "Offline multi-core CPU inference supported across all devices"),
    NNAPI("NNAPI", "Android Neural Networks API acceleration (Android 9 / API 28+)")
}

@Serializable
enum class AudioQualityMode(
    val nativeMode: Int,
    val displayName: String,
    val description: String
) {
    POWER_SAVING(0, "Battery Saver", "Lighter CPU load & cooler operation during long sessions"),
    BALANCED(1, "Balanced", "Split-block Signalsmith STFT for smooth high clarity"),
    HIGH_FIDELITY(2, "Studio Quality", "Full-block Signalsmith STFT for maximum transient detail")
}

@Immutable
@Serializable
data class ReverbParameters(
    val wet: Float = 0.14f,          // 0..1
    val stereoWidth: Float = 0.65f,  // 0..1
    val damping: Float = 0.55f,      // 0..1 (High Frequency Damping)
    val roomSize: Float = 0.40f,     // 0..1
    val preDelayMs: Float = 12f,     // 0..150 ms
    val lowCutHz: Float = 180f       // 20..600 Hz
)

@Immutable
@Serializable
enum class BuiltInReverbPreset(
    val id: String,
    val displayName: String,
    val params: ReverbParameters
) {
    DEFAULT_NEUTRAL(
        "builtin_default",
        "Default / Neutral",
        ReverbParameters(wet = 0.14f, stereoWidth = 0.65f, damping = 0.55f, roomSize = 0.40f, preDelayMs = 12f, lowCutHz = 180f)
    ),
    SMALL_ROOM(
        "builtin_small_room",
        "Small Room",
        ReverbParameters(wet = 0.16f, stereoWidth = 0.55f, damping = 0.60f, roomSize = 0.30f, preDelayMs = 8f, lowCutHz = 220f)
    ),
    LARGE_ROOM(
        "builtin_large_room",
        "Large Room",
        ReverbParameters(wet = 0.24f, stereoWidth = 0.78f, damping = 0.45f, roomSize = 0.66f, preDelayMs = 24f, lowCutHz = 160f)
    ),
    STUDIO(
        "builtin_studio",
        "Studio",
        ReverbParameters(wet = 0.20f, stereoWidth = 0.72f, damping = 0.50f, roomSize = 0.48f, preDelayMs = 16f, lowCutHz = 200f)
    ),
    HALL(
        "builtin_hall",
        "Hall",
        ReverbParameters(wet = 0.30f, stereoWidth = 0.85f, damping = 0.38f, roomSize = 0.80f, preDelayMs = 35f, lowCutHz = 150f)
    ),
    WIDE(
        "builtin_wide",
        "Wide",
        ReverbParameters(wet = 0.26f, stereoWidth = 1.00f, damping = 0.42f, roomSize = 0.58f, preDelayMs = 28f, lowCutHz = 240f)
    )
}

@Immutable
@Serializable
data class AudioProcessingState(
    val tempoPercent: Float = 100f,
    val pitchSemitones: Float = 0f,
    val reverbEnabled: Boolean = false,
    val reverbPresetId: String = BuiltInReverbPreset.DEFAULT_NEUTRAL.id,
    val reverbPresetName: String = BuiltInReverbPreset.DEFAULT_NEUTRAL.displayName,
    val reverbParams: ReverbParameters = BuiltInReverbPreset.DEFAULT_NEUTRAL.params
)
