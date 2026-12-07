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
import java.io.FileOutputStream
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * Two-tier (Memory LRU + Persistent Disk) zero-flicker album art loader & cache:
 * - Tier 1: Synchronous LruCache hit check inside composition avoids frame-1 fallback icon flash
 * - Tier 2: Persistent JPEG cache in context.cacheDir/thumb_cache/ avoids re-decoding across launches
 * - Bounded IO parallelism (3 threads) keeps scrolling & fast-scroll preview at smooth 60fps
 * - Negative-lookup cache prevents re-querying tracks with no embedded artwork
 */
object AlbumArtCache {
    private const val LIST_CACHE_KB = 22 * 1024 // 22 MB RAM cache for thumbnails & header artwork
    private const val MAX_DISK_CACHE_BYTES = 40L * 1024L * 1024L // 40 MB disk thumbnail cap

    private val memoryCache = object : LruCache<String, ImageBitmap>(LIST_CACHE_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            return (value.width * value.height * 4) / 1024
        }
    }

    private val missingKeys: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val diskWriteCounter = AtomicInteger(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val artDispatcher = Dispatchers.IO.limitedParallelism(3)

    private fun cacheKey(
        uriString: String,
        albumId: Long,
        targetPx: Int,
        lastModifiedMs: Long = 0L
    ): String {
        val bucket = if (targetPx <= 192) "thumb" else "large"
        return if (albumId > 0L) {
            "alb_${albumId}_$bucket"
        } else {
            val h = uriString.hashCode().toUInt().toString(16)
            "uri_${h}_${lastModifiedMs}_$bucket"
        }
    }

    private fun diskFileForKey(context: Context, key: String): File {
        val dir = File(context.cacheDir, "thumb_cache")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$key.jpg")
    }

    private fun readFromDisk(context: Context, key: String): ImageBitmap? {
        val file = File(File(context.cacheDir, "thumb_cache"), "$key.jpg")
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
            BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
        }.getOrNull()
    }

    private fun writeToDisk(context: Context, key: String, bitmap: Bitmap) {
        runCatching {
            val file = diskFileForKey(context, key)
            val tmp = File(file.parentFile, "$key.tmp")
            FileOutputStream(tmp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
            }
            if (tmp.exists() && tmp.length() > 0L) {
                tmp.renameTo(file)
            } else {
                tmp.delete()
            }
            if (diskWriteCounter.incrementAndGet() % 30 == 0) {
                pruneDiskCacheIfNeeded(File(context.cacheDir, "thumb_cache"))
            }
        }
    }

    private fun pruneDiskCacheIfNeeded(dir: File) {
        if (!dir.exists()) return
        val files = dir.listFiles() ?: return
        var total = 0L
        for (f in files) total += f.length()
        if (total <= MAX_DISK_CACHE_BYTES) return

        val sorted = files.sortedBy { it.lastModified() }
        for (f in sorted) {
            if (total <= (MAX_DISK_CACHE_BYTES * 3L) / 4L) break
            val len = f.length()
            if (f.delete()) {
                total -= len
            }
        }
    }

    fun getCachedThumbnail(
        uriString: String?,
        albumId: Long,
        targetPx: Int = 144,
        lastModifiedMs: Long = 0L
    ): ImageBitmap? {
        if (uriString.isNullOrBlank()) return null
        return memoryCache.get(cacheKey(uriString, albumId, targetPx, lastModifiedMs))
    }

    fun isKnownMissing(
        uriString: String?,
        albumId: Long,
        targetPx: Int = 144,
        lastModifiedMs: Long = 0L
    ): Boolean {
        if (uriString.isNullOrBlank()) return true
        return missingKeys.contains(cacheKey(uriString, albumId, targetPx, lastModifiedMs))
    }

    suspend fun loadThumbnailBitmap(
        context: Context,
        uriString: String,
        albumId: Long,
        targetPx: Int = 144,
        lastModifiedMs: Long = 0L
    ): ImageBitmap? {
        val key = cacheKey(uriString, albumId, targetPx, lastModifiedMs)
        memoryCache.get(key)?.let { return it }
        if (missingKeys.contains(key)) return null

        val decoded: ImageBitmap? = withContext(artDispatcher) {
            memoryCache.get(key)?.let { return@withContext it }

            // Tier 2: Check persistent JPEG disk cache before touching MediaMetadataRetriever
            readFromDisk(context, key)?.let { diskImg ->
                memoryCache.put(key, diskImg)
                return@withContext diskImg
            }

            val bmp = decodeBestBitmap(context, uriString, albumId, targetPx)
            bmp?.let { raw ->
                writeToDisk(context, key, raw)
                raw.asImageBitmap().also { img ->
                    memoryCache.put(key, img)
                }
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

        // 1. On Android Q+, MediaStore.loadThumbnail uses OS-cached thumbnails and avoids slow file parsing per row
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            runCatching {
                context.contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), null)
            }.getOrNull()?.let { return it }
        }

        // 2. Embedded artwork from audio file header
        val embedded = extractEmbeddedBytes(context, uri)
        if (embedded != null && embedded.isNotEmpty()) {
            decodeSampledBytes(embedded, targetPx)?.let { return it }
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
            inPreferredConfig = if (reqSize > 256) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }
}

@Composable
fun TrackArtworkBox(
    uriString: String?,
    albumId: Long = 0L,
    lastModifiedMs: Long = 0L,
    size: Dp = 50.dp,
    cornerRadius: Dp = 4.dp,
    isActive: Boolean = false,
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
    contentDescription: String? = null,
    targetPxOverride: Int? = null,
    fillContainer: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val targetPx = targetPxOverride ?: if (size >= 100.dp || fillContainer) 512 else 144

    // Read memory cache synchronously first so already-decoded covers render immediately with zero flicker
    val cachedSync = remember(uriString, albumId, targetPx, lastModifiedMs) {
        AlbumArtCache.getCachedThumbnail(uriString, albumId, targetPx, lastModifiedMs)
    }
    var asyncBitmap by remember(uriString, albumId, targetPx, lastModifiedMs) {
        mutableStateOf<ImageBitmap?>(null)
    }

    LaunchedEffect(uriString, albumId, targetPx, lastModifiedMs, cachedSync) {
        if (cachedSync == null && !uriString.isNullOrBlank() &&
            !AlbumArtCache.isKnownMissing(uriString, albumId, targetPx, lastModifiedMs)
        ) {
            asyncBitmap = AlbumArtCache.loadThumbnailBitmap(
                context = context,
                uriString = uriString,
                albumId = albumId,
                targetPx = targetPx,
                lastModifiedMs = lastModifiedMs
            )
        }
    }

    val img = cachedSync ?: asyncBitmap
    val baseModifier = if (fillContainer) modifier.fillMaxSize() else modifier.size(size)

    Box(
        contentAlignment = Alignment.Center,
        modifier = baseModifier
            .then(if (cornerRadius > 0.dp) Modifier.clip(RoundedCornerShape(cornerRadius)) else Modifier)
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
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
                modifier = Modifier.size(if (fillContainer) 64.dp else size * 0.54f)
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
            lastModifiedMs = first.lastModifiedMs,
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
            TrackArtworkBox(previewTracks[0].uriString, previewTracks[0].albumId, previewTracks[0].lastModifiedMs, size = half, cornerRadius = 0.dp)
            TrackArtworkBox(previewTracks[1].uriString, previewTracks[1].albumId, previewTracks[1].lastModifiedMs, size = half, cornerRadius = 0.dp)
        }
        Row(modifier = Modifier.weight(1f)) {
            TrackArtworkBox(previewTracks[2].uriString, previewTracks[2].albumId, previewTracks[2].lastModifiedMs, size = half, cornerRadius = 0.dp)
            TrackArtworkBox(previewTracks[3].uriString, previewTracks[3].albumId, previewTracks[3].lastModifiedMs, size = half, cornerRadius = 0.dp)
        }
    }
}
