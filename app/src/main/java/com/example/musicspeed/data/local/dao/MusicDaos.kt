package com.example.musicspeed.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.musicspeed.data.local.entity.CustomReverbPresetEntity
import com.example.musicspeed.data.local.entity.FavoriteEntity
import com.example.musicspeed.data.local.entity.HiddenTrackEntity
import com.example.musicspeed.data.local.entity.PlaybackHistoryEntity
import com.example.musicspeed.data.local.entity.PlaylistEntity
import com.example.musicspeed.data.local.entity.PlaylistTrackEntity
import com.example.musicspeed.data.local.entity.QueueItemEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY lastModifiedMs DESC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: String): TrackEntity?

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracksSnapshot(): List<TrackEntity>

    @Query("SELECT COUNT(*) FROM tracks")
    suspend fun getTrackCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: TrackEntity)

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteTracksByIds(ids: List<String>)
}

@Dao
interface LibraryExtrasDao {
    @Query("SELECT * FROM playback_history ORDER BY playedAtMs DESC LIMIT 50")
    fun observeHistory(): Flow<List<PlaybackHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(entry: PlaybackHistoryEntity)

    @Query("SELECT * FROM playback_queue ORDER BY position ASC")
    fun observeQueue(): Flow<List<QueueItemEntity>>

    @Query("DELETE FROM playback_queue")
    suspend fun clearQueue()

    @Insert
    suspend fun insertQueueItems(items: List<QueueItemEntity>)

    @Query("DELETE FROM playback_queue WHERE queueId = :queueId")
    suspend fun removeQueueItem(queueId: Long)

    @Query("DELETE FROM playback_queue WHERE trackId = :trackId")
    suspend fun removeTrackFromQueue(trackId: String)

    // Favorites
    @Query("SELECT trackId FROM favorites ORDER BY addedAtMs DESC")
    fun observeFavoriteTrackIds(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addFavorite(item: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE trackId = :trackId")
    suspend fun removeFavorite(trackId: String)

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE trackId = :trackId)")
    suspend fun isFavorite(trackId: String): Boolean

    // Hidden Tracks
    @Query("SELECT trackId FROM hidden_tracks ORDER BY hiddenAtMs DESC")
    fun observeHiddenTrackIds(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun hideTrack(item: HiddenTrackEntity)

    @Query("DELETE FROM hidden_tracks WHERE trackId = :trackId")
    suspend fun unhideTrack(trackId: String)

    // Playlists
    @Query("SELECT * FROM playlists ORDER BY createdAtMs DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE playlistId = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String)

    @Query("DELETE FROM playlists WHERE playlistId = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("SELECT * FROM playlist_tracks ORDER BY position ASC")
    fun observeAllPlaylistTracks(): Flow<List<PlaylistTrackEntity>>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun nextPlaylistPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTrackToPlaylist(item: PlaylistTrackEntity)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Query("DELETE FROM playlist_tracks WHERE trackId = :trackId")
    suspend fun removeTrackFromAllPlaylists(trackId: String)

    // Custom Reverb Presets
    @Query("SELECT * FROM custom_reverb_presets ORDER BY createdAtMs DESC")
    fun observeCustomReverbPresets(): Flow<List<CustomReverbPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomReverbPreset(preset: CustomReverbPresetEntity)

    @Query("DELETE FROM custom_reverb_presets WHERE presetId = :presetId")
    suspend fun deleteCustomReverbPreset(presetId: String)
}
