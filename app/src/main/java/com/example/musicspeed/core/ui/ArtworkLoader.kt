package com.example.musicspeed.core.ui

import android.content.ComponentCallbacks2
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Process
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
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.musicspeed.core.util.DevicePerformanceProfile
import com.example.musicspeed.core.util.HardwareTierSpec
import com.example.musicspeed.data.local.entity.TrackEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Adaptive two-tier (Memory LRU + Persistent Disk) album art loader & cache:
 * - Tier 1: Synchronous LruCache hit check inside composition avoids frame-1 fallback icon flash
 * - Tier 2: Persistent JPEG cache in context.cacheDir/thumb_cache/ avoids re-decoding across launches
 * - In-flight request coalescing shares one background decode across identical album/track keys and
 *   cancels pending work when all visible requesters scroll offscreen
 * - Hardware-adaptive cache caps, thumbnail pixel targets, and background thread priority for 2 GB - 6 GB+ devices
 */
object AlbumArtCache {
    private const val DEFAULT_CACHE_KB = 12 * 1024
    private const val DEFAULT_DISK_BYTES = 24L * 1024L * 1024L

    @Volatile
    private var maxCacheKb: Int = DEFAULT_CACHE_KB

    @Volatile
    private var maxDiskCacheBytes: Long = DEFAULT_DISK_BYTES

    @OptIn(ExperimentalCoroutinesApi::class)
    @Volatile
    private var artDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(2)

    @Volatile
    private var thumbDirCache: File? = null

    private val memoryCache = object : LruCache<String, ImageBitmap>(DEFAULT_CACHE_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            val bytesPerPixel = if (value.config == ImageBitmapConfig.Rgb565) 2 else 4
            return ((value.width * value.height * bytesPerPixel) / 1024).coerceAtLeast(1)
        }
    }

    private val missingKeys: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val diskWriteCounter = AtomicInteger(0)

    private class InFlightEntry(
        val deferred: Deferred<ImageBitmap?>,
        var refs: Int = 1
    )

    private val inFlightLock = Any()
    private val inFlightMap = HashMap<String, InFlightEntry>()
    private val decodeScope = CoroutineScope(SupervisorJob())

    @OptIn(ExperimentalCoroutinesApi::class)
    fun configure(spec: HardwareTierSpec) {
        maxCacheKb = spec.artMemoryCacheKb
        maxDiskCacheBytes = spec.artDiskCacheBytes
        artDispatcher = Dispatchers.IO.limitedParallelism(spec.artDecodeParallelism)
        memoryCache.resize(spec.artMemoryCacheKb)
    }

    fun onTrimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> {
                memoryCache.evictAll()
                missingKeys.clear()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                memoryCache.trimToSize(maxCacheKb / 4)
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                memoryCache.trimToSize(maxCacheKb / 4)
                if (missingKeys.size > 512) missingKeys.clear()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                memoryCache.trimToSize(maxCacheKb / 2)
            }
            else -> {
                memoryCache.trimToSize((maxCacheKb * 3) / 4)
            }
        }
    }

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

    private fun getThumbDir(context: Context): File {
        thumbDirCache?.let { cached ->
            if (cached.exists()) return cached
        }
        val appContext = context.applicationContext ?: context
        val dir = File(appContext.cacheDir, "thumb_cache")
        if (!dir.exists()) dir.mkdirs()
        thumbDirCache = dir
        return dir
    }

    private fun diskFileForKey(context: Context, key: String): File {
        return File(getThumbDir(context), "$key.jpg")
    }

    private fun readFromDisk(context: Context, key: String, targetPx: Int): ImageBitmap? {
        val file = File(getThumbDir(context), "$key.jpg")
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = if (targetPx <= 192) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
        }.getOrNull()
    }

    private fun writeToDisk(context: Context, key: String, bitmap: Bitmap) {
        runCatching {
            val dir = getThumbDir(context)
            val file = File(dir, "$key.jpg")
            val tmp = File(dir, "$key.tmp")
            FileOutputStream(tmp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 84, out)
            }
            if (tmp.exists() && tmp.length() > 0L) {
                tmp.renameTo(file)
            } else {
                tmp.delete()
            }
            if (diskWriteCounter.incrementAndGet() % 30 == 0) {
                pruneDiskCacheIfNeeded(dir)
            }
        }
    }

    private fun pruneDiskCacheIfNeeded(dir: File) {
        if (!dir.exists()) return
        val files = dir.listFiles() ?: return
        var total = 0L
        for (f in files) total += f.length()
        val limit = maxDiskCacheBytes
        if (total <= limit) return

        val sorted = files.sortedBy { it.lastModified() }
        val targetLimit = (limit * 3L) / 4L
        for (f in sorted) {
            if (total <= targetLimit) break
            val len = f.length()
            if (f.delete()) {
                total -= len
            }
        }
    }

    fun getDiskCacheSizeBytes(context: Context): Long {
        val appContext = context.applicationContext ?: context
        val dir = File(appContext.cacheDir, "thumb_cache")
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun clearCache(context: Context): Long {
        memoryCache.evictAll()
        missingKeys.clear()
        val appContext = context.applicationContext ?: context
        val dir = File(appContext.cacheDir, "thumb_cache")
        if (!dir.exists()) return 0L
        var cleared = 0L
        dir.listFiles()?.forEach { f ->
            val len = f.length()
            if (f.deleteRecursively()) {
                cleared += len
            }
        }
        return cleared
    }

    fun getCachedThumbnail(
        uriString: String?,
        albumId: Long,
        targetPx: Int = 128,
        lastModifiedMs: Long = 0L
    ): ImageBitmap? {
        if (uriString.isNullOrBlank()) return null
        return memoryCache.get(cacheKey(uriString, albumId, targetPx, lastModifiedMs))
    }

    fun isKnownMissing(
        uriString: String?,
        albumId: Long,
        targetPx: Int = 128,
        lastModifiedMs: Long = 0L
    ): Boolean {
        if (uriString.isNullOrBlank()) return true
        return missingKeys.contains(cacheKey(uriString, albumId, targetPx, lastModifiedMs))
    }

    suspend fun loadThumbnailBitmap(
        context: Context,
        uriString: String,
        albumId: Long,
        targetPx: Int = 128,
        lastModifiedMs: Long = 0L
    ): ImageBitmap? {
        val appContext = context.applicationContext ?: context
        val key = cacheKey(uriString, albumId, targetPx, lastModifiedMs)
        memoryCache.get(key)?.let { return it }
        if (missingKeys.contains(key)) return null

        val dispatcher = artDispatcher
        val entry = synchronized(inFlightLock) {
            val existing = inFlightMap[key]?.takeIf { !it.deferred.isCancelled }
            if (existing != null) {
                existing.refs += 1
                existing
            } else {
                val created = InFlightEntry(
                    deferred = decodeScope.async(dispatcher) {
                        decodeAndCache(appContext, key, uriString, albumId, targetPx)
                    }
                )
                created.deferred.invokeOnCompletion {
                    synchronized(inFlightLock) {
                        if (inFlightMap[key] === created) {
                            inFlightMap.remove(key)
                        }
                    }
                }
                inFlightMap[key] = created
                created
            }
        }

        return try {
            entry.deferred.await()
        } catch (ce: CancellationException) {
            synchronized(inFlightLock) {
                entry.refs -= 1
                if (entry.refs <= 0 && !entry.deferred.isCompleted) {
                    if (inFlightMap[key] === entry) {
                        inFlightMap.remove(key)
                    }
                    entry.deferred.cancel()
                }
            }
            throw ce
        }
    }

    private fun decodeAndCache(
        appContext: Context,
        key: String,
        uriString: String,
        albumId: Long,
        targetPx: Int
    ): ImageBitmap? {
        memoryCache.get(key)?.let { return it }

        val prevPriority = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
        return try {
            readFromDisk(appContext, key, targetPx)?.let { diskImg ->
                memoryCache.put(key, diskImg)
                return diskImg
            }

            val bmp = decodeBestBitmap(appContext, uriString, albumId, targetPx)
            if (bmp != null) {
                writeToDisk(appContext, key, bmp)
                bmp.asImageBitmap().also { img ->
                    memoryCache.put(key, img)
                }
            } else {
                if (missingKeys.size > 2000) missingKeys.clear()
                missingKeys.add(key)
                null
            }
        } finally {
            if (prevPriority != null) {
                runCatching { Process.setThreadPriority(prevPriority) }
            }
        }
    }

    suspend fun loadRawBitmapForNotification(
        context: Context,
        uriString: String,
        albumId: Long
    ): Bitmap? = withContext(artDispatcher) {
        val prevPriority = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
        try {
            decodeBestBitmap(context.applicationContext ?: context, uriString, albumId, 320)
        } finally {
            if (prevPriority != null) {
                runCatching { Process.setThreadPriority(prevPriority) }
            }
        }
    }

    private fun decodeBestBitmap(
        context: Context,
        uriString: String,
        albumId: Long,
        targetPx: Int
    ): Bitmap? {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null

        // 1. On Android Q+, MediaStore.loadThumbnail uses OS-cached thumbnails
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            runCatching {
                context.contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), null)
            }.getOrNull()?.let { return normalizeBitmap(it, targetPx) }
        }

        // 2. Embedded artwork from audio file header
        val embedded = extractEmbeddedBytes(context, uri)
        if (embedded != null && embedded.isNotEmpty()) {
            decodeSampledBytes(embedded, targetPx)?.let { return normalizeBitmap(it, targetPx) }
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
                }.getOrNull()?.let { return normalizeBitmap(it, targetPx) }
            } else {
                runCatching {
                    context.contentResolver.openInputStream(albumArtUri)?.use { stream ->
                        stream.readBytes()
                    }
                }.getOrNull()?.let { bytes ->
                    decodeSampledBytes(bytes, targetPx)?.let { return normalizeBitmap(it, targetPx) }
                }
            }
        }
        return null
    }

    private fun normalizeBitmap(bitmap: Bitmap, targetPx: Int): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        val desiredMax = if (targetPx <= 192) (targetPx * 3) / 2 else targetPx * 2
        var current = bitmap
        if (maxSide > desiredMax && desiredMax > 0) {
            val scale = targetPx.toFloat() / maxSide.toFloat()
            val newW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val newH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bitmap, newW, newH, true)
            if (scaled !== bitmap) {
                bitmap.recycle()
                current = scaled
            }
        }
        if (targetPx <= 192 && current.config != Bitmap.Config.RGB_565) {
            val converted = current.copy(Bitmap.Config.RGB_565, false)
            if (converted != null) {
                current.recycle()
                current = converted
            }
        }
        return current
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
            inPreferredConfig = if (reqSize > 192) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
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
    val hardwareSpec = remember(context) { DevicePerformanceProfile.resolve(context) }
    val targetPx = targetPxOverride ?: if (size >= 100.dp || fillContainer) {
        hardwareSpec.largeArtworkPx
    } else {
        hardwareSpec.listThumbPx
    }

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
    val extras = com.example.ui.theme.LocalStudioThemeExtras.current
    val baseModifier = if (fillContainer) modifier.fillMaxSize() else modifier.size(size)

    Box(
        contentAlignment = Alignment.Center,
        modifier = baseModifier
            .then(if (cornerRadius > 0.dp) Modifier.clip(RoundedCornerShape(cornerRadius)) else Modifier)
            .background(extras.iconTileBg)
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
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                },
                modifier = Modifier.size(if (fillContainer) 64.dp else size * 0.48f)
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
