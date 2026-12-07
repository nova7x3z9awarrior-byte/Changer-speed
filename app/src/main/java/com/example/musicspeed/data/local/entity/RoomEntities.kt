package com.example.musicspeed.data.local.entity

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Immutable
@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["lastModifiedMs"]),
        Index(value = ["isMusic", "lastModifiedMs"])
    ]
)
data class TrackEntity(
    @PrimaryKey val id: String,
    val uriString: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val format: String,
    val sizeBytes: Long,
    val isMusic: Boolean = true,
    val dateAddedMs: Long = System.currentTimeMillis(),
    val lastModifiedMs: Long = System.currentTimeMillis(),
    val albumId: Long = 0L,
    val folderPath: String = "",
    val folderName: String = "Internal Audio",
    val bitrateBps: Int = 0,
    val sampleRateHz: Int = 0
)

@Immutable
@Entity(tableName = "playback_history")
data class PlaybackHistoryEntity(
    @PrimaryKey val trackId: String,
    val playedAtMs: Long = System.currentTimeMillis(),
    val lastPositionMs: Long = 0L
)

@Immutable
@Entity(
    tableName = "playback_queue",
    indices = [Index(value = ["position"]), Index(value = ["trackId"])]
)
data class QueueItemEntity(
    @PrimaryKey(autoGenerate = true) val queueId: Long = 0L,
    val trackId: String,
    val position: Int
)

@Immutable
@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val trackId: String,
    val addedAtMs: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "hidden_tracks")
data class HiddenTrackEntity(
    @PrimaryKey val trackId: String,
    val hiddenAtMs: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val playlistId: Long = 0L,
    val name: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    indices = [Index(value = ["trackId"])]
)
data class PlaylistTrackEntity(
    val playlistId: Long,
    val trackId: String,
    val position: Int
)

@Immutable
@Entity(tableName = "custom_reverb_presets")
data class CustomReverbPresetEntity(
    @PrimaryKey val presetId: String,
    val name: String,
    val wet: Float,
    val stereoWidth: Float,
    val damping: Float,
    val roomSize: Float,
    val preDelayMs: Float,
    val lowCutHz: Float,
    val createdAtMs: Long = System.currentTimeMillis()
)
