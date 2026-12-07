package com.example.musicspeed.data.repository

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import com.example.musicspeed.data.local.AppDatabase
import com.example.musicspeed.data.local.entity.CustomReverbPresetEntity
import com.example.musicspeed.data.local.entity.FavoriteEntity
import com.example.musicspeed.data.local.entity.HiddenTrackEntity
import com.example.musicspeed.data.local.entity.PlaybackHistoryEntity
import com.example.musicspeed.data.local.entity.PlaylistEntity
import com.example.musicspeed.data.local.entity.PlaylistTrackEntity
import com.example.musicspeed.data.local.entity.QueueItemEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.ReverbParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

data class TrackTechnicalDetails(
    val fileName: String,
    val fileLocation: String,
    val bitrateBps: Int,
    val sampleRateHz: Int
)

class MusicRepository(
    private val context: Context,
    db: AppDatabase
) {
    private val trackDao = db.trackDao()
    private val extrasDao = db.libraryExtrasDao()

    val allTracks: Flow<List<TrackEntity>> = trackDao.observeAllTracks()
    val queueItems: Flow<List<QueueItemEntity>> = extrasDao.observeQueue()
    val favoriteTrackIds: Flow<List<String>> = extrasDao.observeFavoriteTrackIds()
    val hiddenTrackIds: Flow<List<String>> = extrasDao.observeHiddenTrackIds()
    val playlists: Flow<List<PlaylistEntity>> = extrasDao.observePlaylists()
    val playlistTrackCrossRefs: Flow<List<PlaylistTrackEntity>> = extrasDao.observeAllPlaylistTracks()
    val customReverbPresets: Flow<List<CustomReverbPresetEntity>> = extrasDao.observeCustomReverbPresets()

    /**
     * Full-device incremental MediaStore audio scan covering all accessible storage volumes
     * and directories without bypassing scoped storage. Preserves playlists, favorites, and hidden state.
     */
    suspend fun scanDeviceMediaStoreIncremental(): Int = withContext(Dispatchers.IO) {
        val existingMap = trackDao.getAllTracksSnapshot().associateBy { it.uriString }
        val found = mutableListOf<TrackEntity>()
        val activeMediaStoreUris = HashSet<String>()

        val projList = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.IS_MUSIC,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projList += MediaStore.Audio.Media.RELATIVE_PATH
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            projList += MediaStore.Audio.Media.BITRATE
        }

        val volumeUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val selection = "${MediaStore.Audio.Media.DURATION} > 500 AND ${MediaStore.Audio.Media.SIZE} > 0"
        context.contentResolver.query(
            volumeUri,
            projList.toTypedArray(),
            selection,
            null,
            "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val isMusicCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.IS_MUSIC)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val displayCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
            val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            } else -1
            val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
            } else -1

            while (cursor.moveToNext()) {
                val mediaId = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
                val uriStr = uri.toString()
                if (!activeMediaStoreUris.add(uriStr)) continue

                val modMs = cursor.getLong(modCol) * 1000L
                val sizeBytesPre = cursor.getLong(sizeCol).coerceAtLeast(0L)
                val rawTitlePre = cursor.getString(titleCol)?.trim().orEmpty()
                val existing = existingMap[uriStr]
                if (existing != null &&
                    existing.lastModifiedMs == modMs &&
                    existing.sizeBytes == sizeBytesPre &&
                    existing.folderName.isNotBlank() &&
                    (rawTitlePre.isBlank() || existing.title == rawTitlePre)
                ) {
                    continue
                }

                val dataPath = if (dataCol >= 0) cursor.getString(dataCol)?.trim().orEmpty() else ""
                if (dataPath.isNotEmpty()) {
                    val fileObj = File(dataPath)
                    if (fileObj.exists() && fileObj.length() <= 0L) continue
                }

                val relPath = if (relCol >= 0) cursor.getString(relCol)?.trim().orEmpty() else ""
                val resolvedFolder = deriveFolderInfo(relPath, dataPath)

                val displayName = if (displayCol >= 0) cursor.getString(displayCol)?.trim().orEmpty() else ""
                val rawTitle = cursor.getString(titleCol)?.trim().orEmpty()
                val title = rawTitle.ifBlank { displayName.substringBeforeLast('.').ifBlank { "Unknown Track" } }

                val rawArtist = cursor.getString(artistCol)?.trim()
                val artist = if (rawArtist.isNullOrBlank() || rawArtist.equals("<unknown>", ignoreCase = true)) {
                    "<unknown artist>"
                } else {
                    rawArtist
                }
                val rawAlbum = cursor.getString(albumCol)?.trim()
                val album = if (rawAlbum.isNullOrBlank() || rawAlbum.equals("<unknown>", ignoreCase = true)) {
                    "<unknown album>"
                } else {
                    rawAlbum
                }

                val mime = cursor.getString(mimeCol) ?: "audio/*"
                val format = mime.substringAfter('/').uppercase()
                    .replace("MPEG", "MP3")
                    .replace("MP4", "M4A")
                    .replace("X-WAV", "WAV")
                val durationMs = cursor.getLong(durCol).coerceAtLeast(0L)
                val sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L)
                if (sizeBytes <= 0L) continue

                val isMusicFlag = cursor.getInt(isMusicCol) != 0 || durationMs >= 30_000L
                val albumId = if (albumIdCol >= 0) cursor.getLong(albumIdCol).coerceAtLeast(0L) else 0L
                val bitrate = if (bitrateCol >= 0) cursor.getInt(bitrateCol).coerceAtLeast(0) else 0

                found += TrackEntity(
                    id = existing?.id ?: "ms_$mediaId",
                    uriString = uriStr,
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = durationMs,
                    format = format,
                    sizeBytes = sizeBytes,
                    isMusic = isMusicFlag,
                    dateAddedMs = cursor.getLong(addedCol) * 1000L,
                    lastModifiedMs = modMs,
                    albumId = albumId,
                    folderPath = resolvedFolder.first,
                    folderName = resolvedFolder.second,
                    bitrateBps = bitrate,
                    sampleRateHz = existing?.sampleRateHz ?: 0
                )
            }
        }

        // Remove stale MediaStore entries whose files were deleted outside the app
        val staleIds = existingMap.values
            .filter { it.id.startsWith("ms_") && it.uriString !in activeMediaStoreUris }
            .map { it.id }
        if (staleIds.isNotEmpty()) {
            trackDao.deleteTracksByIds(staleIds)
        }

        if (found.isNotEmpty()) {
            trackDao.upsertTracks(found)
        }
        found.size
    }

    /**
     * Lightweight O(1) MediaStore version + audio count signature to skip redundant full scans
     * on cold launch when the external audio library has not changed.
     */
    suspend fun getMediaStoreVersionSignature(): String? = withContext(Dispatchers.IO) {
        runCatching {
            val msVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.getVersion(context, MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.getVersion(context)
            }
            val dbCount = trackDao.getAllTracksSnapshot().size
            if (dbCount == 0) return@withContext null
            "$msVersion:$dbCount"
        }.getOrNull()
    }

    fun getShareableUri(track: TrackEntity): Uri? {
        val parsed = runCatching { Uri.parse(track.uriString) }.getOrNull() ?: return null
        return if (parsed.scheme == "file" && parsed.path != null) {
            val file = File(parsed.path!!)
            if (!file.exists()) return null
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrNull()
        } else {
            parsed
        }
    }

    private fun deriveFolderInfo(relativePath: String, dataPath: String): Pair<String, String> {
        val cleanRel = relativePath.trim('/')
        if (cleanRel.isNotEmpty()) {
            val folderName = cleanRel.substringAfterLast('/').ifBlank { "Storage" }
            return cleanRel to folderName
        }
        if (dataPath.isNotEmpty()) {
            val parent = File(dataPath).parentFile
            if (parent != null) {
                return parent.absolutePath to parent.name.ifBlank { "Storage" }
            }
        }
        return "internal" to "Internal Audio"
    }

    suspend fun importAudioUri(
        uri: Uri,
        sharedRetriever: MediaMetadataRetriever? = null,
        folderPathOverride: String? = null,
        folderNameOverride: String? = null
    ): TrackEntity? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        var displayName = "Audio File"
        var size = 0L
        if (uri.scheme == "file") {
            val file = uri.path?.let { File(it) }
            if (file == null || !file.exists() || file.length() <= 0L) return@withContext null
            displayName = file.name
            size = file.length()
        } else {
            runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                        if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                    }
                }
            }.onFailure {
                Log.w("MusicRepository", "Failed querying display metadata: ${it.message}")
            }
        }

        val retriever = sharedRetriever ?: MediaMetadataRetriever()
        var title = displayName.substringBeforeLast('.').ifBlank { "Audio File" }
        var artist = "<unknown artist>"
        var album = "<unknown album>"
        var durationMs = 0L
        var bitrateBps = 0
        var sampleRateHz = 0
        try {
            if (uri.scheme == "file" && uri.path != null) {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(context, uri)
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }?.let { album = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.let { durationMs = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()?.let { bitrateBps = it }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                    ?.toIntOrNull()?.let { sampleRateHz = it }
            }
        } catch (e: Exception) {
            Log.w("MusicRepository", "Metadata extraction fallback for imported item: ${e.message}")
        } finally {
            if (sharedRetriever == null) {
                runCatching { retriever.release() }
            }
        }

        val ext = displayName.substringAfterLast('.', "AUDIO").uppercase()
        val now = System.currentTimeMillis()
        val resolvedFolderPath = folderPathOverride ?: when (uri.scheme) {
            "file" -> uri.path?.let { File(it).parentFile?.absolutePath } ?: "Recordings"
            else -> "Imported"
        }
        val resolvedFolderName = folderNameOverride ?: when (uri.scheme) {
            "file" -> uri.path?.let { File(it).parentFile?.name } ?: "Recordings"
            else -> "Imported"
        }

        val id = "saf_${uri.toString().hashCode().toUInt()}"
        val entity = TrackEntity(
            id = id,
            uriString = uri.toString(),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            format = ext,
            sizeBytes = size,
            isMusic = true,
            dateAddedMs = now,
            lastModifiedMs = now,
            albumId = 0L,
            folderPath = resolvedFolderPath,
            folderName = resolvedFolderName,
            bitrateBps = bitrateBps,
            sampleRateHz = sampleRateHz
        )
        trackDao.upsertTrack(entity)
        entity
    }

    suspend fun scanSafFolder(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        var count = 0
        val audioExts = setOf("mp3", "wav", "flac", "m4a", "aac", "ogg", "opus", "wma")
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootFolderName = rootDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Selected Folder" }
        val pendingDirs = ArrayDeque<Pair<String, String>>()
        pendingDirs.add(rootDocId to rootFolderName)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        val retriever = MediaMetadataRetriever()
        try {
            while (pendingDirs.isNotEmpty()) {
                val (dirId, dirName) = pendingDirs.removeFirst()
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (cursor.moveToNext()) {
                        val docId = cursor.getString(idCol) ?: continue
                        val name = cursor.getString(nameCol) ?: ""
                        val mime = cursor.getString(mimeCol) ?: ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            pendingDirs.add(docId to name.ifBlank { dirName })
                        } else {
                            val ext = name.substringAfterLast('.', "").lowercase()
                            if (ext in audioExts || mime.startsWith("audio/")) {
                                val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                importAudioUri(fileUri, retriever, docId, dirName)
                                count++
                            }
                        }
                    }
                }
            }
        } finally {
            runCatching { retriever.release() }
        }
        count
    }

    /**
     * Extracts full file location, filename, bitrate, and sample rate lazily for Track Details.
     */
    suspend fun inspectTrackTechnicalDetails(track: TrackEntity): TrackTechnicalDetails = withContext(Dispatchers.IO) {
        val uri = Uri.parse(track.uriString)
        var fileName = track.title
        var location = track.folderPath.ifBlank { track.uriString }
        var bitrate = track.bitrateBps
        var sampleRate = track.sampleRateHz

        if (uri.scheme == "file" && uri.path != null) {
            val f = File(uri.path!!)
            fileName = f.name
            location = f.absolutePath
        } else {
            runCatching {
                val cols = arrayOf(
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.DATA
                )
                context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val dIdx = c.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                        val pIdx = c.getColumnIndex(MediaStore.Audio.Media.DATA)
                        if (dIdx >= 0) fileName = c.getString(dIdx) ?: fileName
                        if (pIdx >= 0) c.getString(pIdx)?.takeIf { it.isNotBlank() }?.let { location = it }
                    }
                }
            }
        }

        if (bitrate <= 0 || sampleRate <= 0) {
            val retriever = MediaMetadataRetriever()
            try {
                if (uri.scheme == "file" && uri.path != null) retriever.setDataSource(uri.path)
                else retriever.setDataSource(context, uri)
                if (bitrate <= 0) {
                    bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
                }
                if (sampleRate <= 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    sampleRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
                }
            } catch (_: Exception) {
            } finally {
                runCatching { retriever.release() }
            }
        }

        if (sampleRate <= 0) {
            val extractor = MediaExtractor()
            try {
                if (uri.scheme == "file" && uri.path != null) extractor.setDataSource(uri.path!!)
                else extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("audio/") && fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        break
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { extractor.release() }
            }
        }

        TrackTechnicalDetails(
            fileName = fileName,
            fileLocation = location,
            bitrateBps = bitrate,
            sampleRateHz = sampleRate
        )
    }

    /**
     * Scoped-storage safe deletion:
     * Returns an OS [PendingIntent] when MediaStore permission dialog is required (Android 11+),
     * or null if direct deletion already succeeded or failed cleanly.
     */
    fun createPlatformDeleteRequest(track: TrackEntity): PendingIntent? {
        val uri = Uri.parse(track.uriString)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && uri.scheme == "content" && track.id.startsWith("ms_")) {
            MediaStore.createDeleteRequest(context.contentResolver, listOf(uri))
        } else null
    }

    suspend fun deleteLocalOrLegacyTrackFile(track: TrackEntity): Boolean = withContext(Dispatchers.IO) {
        val uri = Uri.parse(track.uriString)
        val deleted = when {
            uri.scheme == "file" && uri.path != null -> File(uri.path!!).delete()
            uri.scheme == "content" -> {
                runCatching {
                    if (DocumentsContract.isDocumentUri(context, uri)) {
                        DocumentsContract.deleteDocument(context.contentResolver, uri)
                    } else {
                        context.contentResolver.delete(uri, null, null) > 0
                    }
                }.getOrDefault(false)
            }
            else -> false
        }
        if (deleted) {
            purgeTrackFromDb(track.id)
        }
        deleted
    }

    suspend fun purgeTrackFromDb(trackId: String) = withContext(Dispatchers.IO) {
        trackDao.deleteTracksByIds(listOf(trackId))
        extrasDao.removeFavorite(trackId)
        extrasDao.unhideTrack(trackId)
        extrasDao.removeTrackFromQueue(trackId)
        extrasDao.removeTrackFromAllPlaylists(trackId)
    }

    // Favorites
    suspend fun toggleFavorite(trackId: String): Boolean = withContext(Dispatchers.IO) {
        val currentlyFav = extrasDao.isFavorite(trackId)
        if (currentlyFav) {
            extrasDao.removeFavorite(trackId)
            false
        } else {
            extrasDao.addFavorite(FavoriteEntity(trackId = trackId))
            true
        }
    }

    suspend fun addFavorite(trackId: String) = withContext(Dispatchers.IO) {
        extrasDao.addFavorite(FavoriteEntity(trackId = trackId))
    }

    // Hide / Unhide
    suspend fun hideTrack(trackId: String) = withContext(Dispatchers.IO) {
        extrasDao.hideTrack(HiddenTrackEntity(trackId = trackId))
    }

    suspend fun unhideTrack(trackId: String) = withContext(Dispatchers.IO) {
        extrasDao.unhideTrack(trackId)
    }

    // Playlists
    suspend fun createPlaylist(name: String): Long = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withContext -1L
        extrasDao.insertPlaylist(PlaylistEntity(name = trimmed))
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) = withContext(Dispatchers.IO) {
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) {
            extrasDao.renamePlaylist(playlistId, trimmed)
        }
    }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        extrasDao.clearPlaylistTracks(playlistId)
        extrasDao.deletePlaylist(playlistId)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, trackId: String) = withContext(Dispatchers.IO) {
        val pos = extrasDao.nextPlaylistPosition(playlistId)
        extrasDao.addTrackToPlaylist(PlaylistTrackEntity(playlistId = playlistId, trackId = trackId, position = pos))
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String) = withContext(Dispatchers.IO) {
        extrasDao.removeTrackFromPlaylist(playlistId, trackId)
    }

    // Custom Reverb Presets
    suspend fun saveCustomReverbPreset(name: String, params: ReverbParameters): CustomReverbPresetEntity = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifBlank { "Custom Reverb" }
        val entity = CustomReverbPresetEntity(
            presetId = "custom_${System.currentTimeMillis()}",
            name = cleanName,
            wet = params.wet,
            stereoWidth = params.stereoWidth,
            damping = params.damping,
            roomSize = params.roomSize,
            preDelayMs = params.preDelayMs,
            lowCutHz = params.lowCutHz
        )
        extrasDao.upsertCustomReverbPreset(entity)
        entity
    }

    suspend fun deleteCustomReverbPreset(presetId: String) = withContext(Dispatchers.IO) {
        extrasDao.deleteCustomReverbPreset(presetId)
    }

    suspend fun recordPlayback(trackId: String, positionMs: Long = 0L) = withContext(Dispatchers.IO) {
        extrasDao.upsertHistory(
            PlaybackHistoryEntity(
                trackId = trackId,
                playedAtMs = System.currentTimeMillis(),
                lastPositionMs = positionMs
            )
        )
    }

    suspend fun replaceQueue(trackIds: List<String>) = withContext(Dispatchers.IO) {
        extrasDao.clearQueue()
        extrasDao.insertQueueItems(trackIds.mapIndexed { index, id ->
            QueueItemEntity(trackId = id, position = index)
        })
    }

    suspend fun addToQueue(trackId: String, currentQueue: List<QueueItemEntity>) = withContext(Dispatchers.IO) {
        val nextPos = (currentQueue.maxOfOrNull { it.position } ?: -1) + 1
        extrasDao.insertQueueItems(listOf(QueueItemEntity(trackId = trackId, position = nextPos)))
    }

    suspend fun removeFromQueue(queueId: Long) = withContext(Dispatchers.IO) {
        extrasDao.removeQueueItem(queueId)
    }
}
