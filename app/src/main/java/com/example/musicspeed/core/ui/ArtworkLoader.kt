package com.example.musicspeed.core.ui

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.musicspeed.data.local.entity.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/**
 * Memory-efficient, thread-safe album art loader & cache:
 * - Bounded IO parallelism (3 threads) so scrolling never saturates MediaMetadataRetriever
 * - Negative-lookup cache so tracks without embedded art never re-query storage during scroll
 * - LruCache stores exact downsampled thumbnails (list = 144px, detail/player = 512px)
 */
object AlbumArtCache {
    private const val LIST_CACHE_KB = 16 * 1024 // 16 MB for list thumbnails

    private val memoryCache = object : LruCache<String, ImageBitmap>(LIST_CACHE_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            return (value.width * value.height * 4) / 1024
        }
    }

    private val missingKeys: MutableSet<String> = Collections.synchronizedSet(HashSet())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val artDispatcher = Dispatchers.IO.limitedParallelism(3)

    private fun cacheKey(uriString: String, albumId: Long, targetPx: Int): String {
        val bucket = if (targetPx <= 192) "thumb" else "large"
        return if (albumId > 0L) "alb_${albumId}_$bucket" else "uri_${uriString.hashCode()}_$bucket"
    }

    suspend fun loadThumbnailBitmap(
        context: Context,
        uriString: String,
        albumId: Long,
        targetPx: Int = 144
    ): ImageBitmap? {
        val key = cacheKey(uriString, albumId, targetPx)
        memoryCache.get(key)?.let { return it }
        if (missingKeys.contains(key)) return null

        val decoded: ImageBitmap? = withContext(artDispatcher) {
            memoryCache.get(key)?.let { return@withContext it }
            val bmp = decodeBestBitmap(context, uriString, albumId, targetPx)
            bmp?.asImageBitmap()?.also { img ->
                memoryCache.put(key, img)
            }
        }

        if (decoded == null) {
            missingKeys.add(key)
        }
        return decoded
    }

    suspend fun loadRawBitmapForNotification(
        context: Context,
        uriString: String,
        albumId: Long
    ): Bitmap? = withContext(artDispatcher) {
        decodeBestBitmap(context, uriString, albumId, 320)
    }

    private fun decodeBestBitmap(
        context: Context,
        uriString: String,
        albumId: Long,
        targetPx: Int
    ): Bitmap? {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null

        // 1. Embedded artwork from audio file header (highest track-level accuracy)
        val embedded = extractEmbeddedBytes(context, uri)
        if (embedded != null && embedded.isNotEmpty()) {
            decodeSampledBytes(embedded, targetPx)?.let { return it }
        }

        // 2. Android Q+ MediaStore thumbnail loader
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            runCatching {
                context.contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), null)
            }.getOrNull()?.let { return it }
        }

        // 3. MediaStore album art fallback URI
        if (albumId > 0L) {
            val albumArtUri = ContentUris.withAppendedId(
                Uri.parse("content://media/external/audio/albumart"),
                albumId
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    context.contentResolver.loadThumbnail(albumArtUri, Size(targetPx, targetPx), null)
                }.getOrNull()?.let { return it }
            } else {
                runCatching {
                    context.contentResolver.openInputStream(albumArtUri)?.use { stream ->
                        stream.readBytes()
                    }
                }.getOrNull()?.let { bytes ->
                    decodeSampledBytes(bytes, targetPx)?.let { return it }
                }
            }
        }
        return null
    }

    private fun extractEmbeddedBytes(context: Context, uri: Uri): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            if (uri.scheme == "file" && uri.path != null) {
                val f = File(uri.path!!)
                if (!f.exists()) return null
                retriever.setDataSource(f.absolutePath)
            } else {
                retriever.setDataSource(context, uri)
            }
            retriever.embeddedPicture
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeSampledBytes(bytes: ByteArray, reqSize: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        var sampleSize = 1
        while ((opts.outWidth / sampleSize) > reqSize * 2 && (opts.outHeight / sampleSize) > reqSize * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }
}

@Composable
fun TrackArtworkBox(
    uriString: String?,
    albumId: Long = 0L,
    size: Dp = 50.dp,
    cornerRadius: Dp = 4.dp,
    isActive: Boolean = false,
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
    contentDescription: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val targetPx = if (size >= 100.dp) 384 else 144

    val artBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = uriString,
        key2 = albumId
    ) {
        value = if (uriString.isNullOrBlank()) null
        else AlbumArtCache.loadThumbnailBitmap(context, uriString, albumId, targetPx)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        val img = artBitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = contentDescription,
                tint = if (isActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onBackground.copy(alpha = 0.68f)
                },
                modifier = Modifier.size(size * 0.54f)
            )
        }
    }
}

@Composable
fun PlaylistCollageArtwork(
    tracks: List<TrackEntity>,
    size: Dp = 52.dp,
    cornerRadius: Dp = 6.dp,
    fallbackIcon: ImageVector = Icons.AutoMirrored.Rounded.QueueMusic
) {
    val previewTracks = remember(tracks) { tracks.take(4) }
    if (previewTracks.isEmpty()) {
        TrackArtworkBox(
            uriString = null,
            size = size,
            cornerRadius = cornerRadius,
            fallbackIcon = fallbackIcon
        )
        return
    }
    if (previewTracks.size < 4) {
        val first = previewTracks.first()
        TrackArtworkBox(
            uriString = first.uriString,
            albumId = first.albumId,
            size = size,
            cornerRadius = cornerRadius,
            fallbackIcon = Icons.Rounded.Album
        )
        return
    }

    val half = size / 2
    Column(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(modifier = Modifier.weight(1f)) {
            TrackArtworkBox(previewTracks[0].uriString, previewTracks[0].albumId, size = half, cornerRadius = 0.dp)
            TrackArtworkBox(previewTracks[1].uriString, previewTracks[1].albumId, size = half, cornerRadius = 0.dp)
        }
        Row(modifier = Modifier.weight(1f)) {
            TrackArtworkBox(previewTracks[2].uriString, previewTracks[2].albumId, size = half, cornerRadius = 0.dp)
            TrackArtworkBox(previewTracks[3].uriString, previewTracks[3].albumId, size = half, cornerRadius = 0.dp)
        }
    }
}
