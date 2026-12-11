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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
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
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Scroll-state signal provided by LazyColumn containers so off-screen or mid-fling
 * rows avoid expensive MediaMetadataRetriever / Binder I/O until scrolling settles,
 * without triggering any recomposition inside list rows.
 */
private val IdleScrollSignal: StateFlow<Boolean> = MutableStateFlow(false)
val LocalArtworkScrollSignal = staticCompositionLocalOf<StateFlow<Boolean>> { IdleScrollSignal }

private val ShapeRadius4 = RoundedCornerShape(4.dp)
private val ShapeRadius6 = RoundedCornerShape(6.dp)
private val ShapeRadius10 = RoundedCornerShape(10.dp)
private val ShapeRadius12 = RoundedCornerShape(12.dp)

private fun cachedCornerShape(cornerRadius: Dp) = when (cornerRadius) {
    0.dp -> RectangleShape
    4.dp -> ShapeRadius4
    6.dp -> ShapeRadius6
    10.dp -> ShapeRadius10
    12.dp -> ShapeRadius12
    else -> RoundedCornerShape(cornerRadius)
}

/**
 * High-performance, scroll-aware, per-track album art loader & cache:
 * - Tier 1: Synchronous LruCache hit check inside composition (zero flicker even at 120 Hz fling)
 * - Tier 2: Persistent JPEG cache in context.cacheDir/thumb_cache/ keyed strictly per track URI + mtime
 *           so MediaStore folder-shared albumIds never leak one track's artwork onto unrelated tracks
 * - Tier 3: Embedded cover extraction first; MediaStore album fallback only when the track has a named album
 * - Persists known-missing artwork keys so tracks without covers never repeat MediaMetadataRetriever I/O
 */
object AlbumArtCache {
    private const val DEFAULT_CACHE_KB = 12 * 1024
    private const val DEFAULT_DISK_BYTES = 24L * 1024L * 1024L
    private const val MISSING_INDEX_FILE = "missing_art_v2.idx"
    private const val MAX_MISSING_KEYS = 4000

    @Volatile
    private var maxCacheKb: Int = DEFAULT_CACHE_KB

    @Volatile
    private var maxDiskCacheBytes: Long = DEFAULT_DISK_BYTES

    @OptIn(ExperimentalCoroutinesApi::class)
    @Volatile
    private var artDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(2)

    @Volatile
    private var thumbDirCache: File? = null

    private val legacyPurged = AtomicBoolean(false)
    private val missingIndexLoaded = AtomicBoolean(false)
    private val missingDirtyCount = AtomicInteger(0)

    private val memoryCache = object : LruCache<String, ImageBitmap>(DEFAULT_CACHE_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            val bytesPerPixel = if (value.config == ImageBitmapConfig.Rgb565) 2 else 4
            return ((value.width * value.height * bytesPerPixel) / 1024).coerceAtLeast(1)
        }
    }

    private class CachedShaderEntry(
        val bitmap: ImageBitmap,
        val brush: ShaderBrush
    )

    // Bounded LruCache of pre-scaled BitmapShader brushes keyed by "<cacheKey>_<w>x<h>" so
    // fast-scrolling LazyColumn rows reuse exact ShaderBrush objects without allocating Matrix/BitmapShader.
    private val shaderCache = object : LruCache<String, CachedShaderEntry>(256) {}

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
                shaderCache.evictAll()
                memoryCache.evictAll()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                shaderCache.trimToSize(64)
                memoryCache.trimToSize(maxCacheKb / 4)
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                shaderCache.evictAll()
                memoryCache.trimToSize(maxCacheKb / 4)
                if (missingKeys.size > 1500) missingKeys.clear()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                shaderCache.trimToSize(128)
                memoryCache.trimToSize(maxCacheKb / 2)
            }
            else -> {
                memoryCache.trimToSize((maxCacheKb * 3) / 4)
            }
        }
    }

    internal fun isNamedAlbum(albumName: String): Boolean {
        val trimmed = albumName.trim()
        return trimmed.isNotEmpty() &&
            !trimmed.equals("<unknown album>", ignoreCase = true) &&
            !trimmed.equals("<unknown>", ignoreCase = true) &&
            !trimmed.equals("unknown", ignoreCase = true)
    }

    internal fun cacheKey(
        uriString: String,
        targetPx: Int,
        lastModifiedMs: Long = 0L
    ): String {
        val bucket = if (targetPx <= 192) "t" else "l"
        val h = uriString.hashCode().toUInt().toString(16)
        return "trk_${h}_${lastModifiedMs}_$bucket"
    }

    private fun getThumbDir(context: Context): File {
        thumbDirCache?.let { cached ->
            if (cached.exists()) return cached
        }
        val appContext = context.applicationContext ?: context
        val dir = File(appContext.cacheDir, "thumb_cache")
        if (!dir.exists()) dir.mkdirs()
        if (legacyPurged.compareAndSet(false, true)) {
            // Clean up legacy alb_*.jpg / uri_*.jpg entries so shared folder covers never persist
            dir.listFiles()?.forEach { f ->
                val n = f.name
                if (n.startsWith("alb_") || n.startsWith("uri_")) {
                    f.delete()
                }
            }
        }
        thumbDirCache = dir
        return dir
    }

    private fun ensureMissingIndexLoaded(context: Context) {
        if (!missingIndexLoaded.compareAndSet(false, true)) return
        runCatching {
            val idxFile = File(getThumbDir(context), MISSING_INDEX_FILE)
            if (idxFile.exists() && idxFile.length() in 1L..262_144L) {
                idxFile.forEachLine { line ->
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty() && missingKeys.size < MAX_MISSING_KEYS) {
                        missingKeys.add(trimmed)
                    }
                }
            }
        }
    }

    private fun persistMissingIndex(context: Context) {
        runCatching {
            val idxFile = File(getThumbDir(context), MISSING_INDEX_FILE)
            val snapshot = synchronized(missingKeys) { missingKeys.take(MAX_MISSING_KEYS) }
            idxFile.writeText(snapshot.joinToString("\n"))
        }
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

    private fun writeToDisk(context: Context, key: String, bitmap: Bitmap, deferPrune: Boolean = false) {
        runCatching {
            val dir = getThumbDir(context)
            val file = File(dir, "$key.jpg")
            val tmp = File(dir, "$key.tmp")
            FileOutputStream(tmp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            if (tmp.exists() && tmp.length() > 0L) {
                tmp.renameTo(file)
            } else {
                tmp.delete()
            }
            if (!deferPrune && diskWriteCounter.incrementAndGet() % 30 == 0) {
                pruneDiskCacheIfNeeded(dir)
            }
        }
    }

    private fun pruneDiskCacheIfNeeded(dir: File) {
        if (!dir.exists()) return
        val files = dir.listFiles()?.filter { it.name.endsWith(".jpg") } ?: return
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
        shaderCache.evictAll()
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

    fun getCachedByKey(key: String?): ImageBitmap? {
        if (key.isNullOrBlank()) return null
        return memoryCache.get(key)
    }

    fun getOrCreateShaderBrush(
        key: String,
        img: ImageBitmap,
        dstWidthPx: Int,
        dstHeightPx: Int
    ): ShaderBrush {
        val shaderKey = "${key}_${dstWidthPx}x${dstHeightPx}"
        val existing = shaderCache.get(shaderKey)
        if (existing != null && existing.bitmap === img) {
            return existing.brush
        }
        val iw = img.width.toFloat()
        val ih = img.height.toFloat()
        val dstW = dstWidthPx.toFloat().coerceAtLeast(1f)
        val dstH = dstHeightPx.toFloat().coerceAtLeast(1f)
        val scale = max(dstW / iw, dstH / ih)
        val dx = (dstW - iw * scale) * 0.5f
        val dy = (dstH - ih * scale) * 0.5f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        val bitmapShader = BitmapShader(
            img.asAndroidBitmap(),
            Shader.TileMode.CLAMP,
            Shader.TileMode.CLAMP
        ).apply {
            setLocalMatrix(matrix)
        }
        val brush = ShaderBrush(bitmapShader)
        shaderCache.put(shaderKey, CachedShaderEntry(img, brush))
        return brush
    }

    fun getCachedThumbnail(
        uriString: String?,
        @Suppress("UNUSED_PARAMETER") albumId: Long = 0L,
        targetPx: Int = 128,
        lastModifiedMs: Long = 0L
    ): ImageBitmap? {
        if (uriString.isNullOrBlank()) return null
        return memoryCache.get(cacheKey(uriString, targetPx, lastModifiedMs))
    }

    fun isKnownMissing(
        uriString: String?,
        @Suppress("UNUSED_PARAMETER") albumId: Long = 0L,
        targetPx: Int = 128,
        lastModifiedMs: Long = 0L
    ): Boolean {
        if (uriString.isNullOrBlank()) return true
        return missingKeys.contains(cacheKey(uriString, targetPx, lastModifiedMs))
    }

    suspend fun loadThumbnailBitmap(
        context: Context,
        uriString: String,
        albumId: Long = 0L,
        targetPx: Int = 128,
        lastModifiedMs: Long = 0L,
        albumName: String = "",
        scrollSignal: StateFlow<Boolean>? = null
    ): ImageBitmap? {
        val appContext = context.applicationContext ?: context
        val key = cacheKey(uriString, targetPx, lastModifiedMs)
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
                        decodeAndCache(
                            appContext = appContext,
                            key = key,
                            uriString = uriString,
                            albumId = albumId,
                            albumName = albumName,
                            targetPx = targetPx,
                            scrollSignal = scrollSignal
                        )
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

    private suspend fun decodeAndCache(
        appContext: Context,
        key: String,
        uriString: String,
        albumId: Long,
        albumName: String,
        targetPx: Int,
        scrollSignal: StateFlow<Boolean>?
    ): ImageBitmap? {
        memoryCache.get(key)?.let { return it }
        ensureMissingIndexLoaded(appContext)
        if (missingKeys.contains(key)) return null

        // Fast Tier 2 check: disk-cached JPEG thumbnail (does not invoke MediaMetadataRetriever)
        val diskImg = readFromDisk(appContext, key, targetPx)
        if (diskImg != null) {
            memoryCache.put(key, diskImg)
            return diskImg
        }

        // Wait until list scrolling settles before running heavy MediaMetadataRetriever / Binder I/O
        if (scrollSignal != null && scrollSignal.value) {
            scrollSignal.first { !it }
        }

        val prevPriority = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
        return try {
            val bmp = decodeBestBitmap(appContext, uriString, albumId, albumName, targetPx)
            if (bmp != null) {
                val isScrollingNow = scrollSignal?.value == true
                writeToDisk(appContext, key, bmp, deferPrune = isScrollingNow)
                bmp.asImageBitmap().also { img ->
                    memoryCache.put(key, img)
                }
            } else {
                if (missingKeys.size >= MAX_MISSING_KEYS) missingKeys.clear()
                missingKeys.add(key)
                if (scrollSignal?.value != true && missingDirtyCount.incrementAndGet() % 20 == 0) {
                    persistMissingIndex(appContext)
                }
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
        albumId: Long,
        albumName: String = ""
    ): Bitmap? = withContext(artDispatcher) {
        val prevPriority = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
        try {
            decodeBestBitmap(context.applicationContext ?: context, uriString, albumId, albumName, 320)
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
        albumName: String,
        targetPx: Int
    ): Bitmap? {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null

        // 1. Always inspect the audio file's true embedded cover first so unrelated tracks in the
        //    same folder never display another track's artwork.
        val embedded = extractEmbeddedBytes(context, uri)
        if (embedded != null && embedded.isNotEmpty()) {
            decodeSampledBytes(embedded, targetPx)?.let { return normalizeBitmap(it, targetPx) }
        }

        // 2. Only fall back to MediaStore album artwork when the track actually belongs to a named
        //    album (skip <unknown album>, which Android groups by directory and shares across songs).
        if (!isNamedAlbum(albumName)) {
            return null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            runCatching {
                context.contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), null)
            }.getOrNull()?.let { return normalizeBitmap(it, targetPx) }
        }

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
        val needsResize = maxSide > desiredMax && desiredMax > 0
        val wantRgb565 = targetPx <= 192

        // Fast single-allocation path for list thumbnails: scale + convert directly into RGB_565
        if (wantRgb565 && (needsResize || bitmap.config != Bitmap.Config.RGB_565)) {
            val dstW: Int
            val dstH: Int
            if (needsResize) {
                val scale = targetPx.toFloat() / maxSide.toFloat()
                dstW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
                dstH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            } else {
                dstW = bitmap.width.coerceAtLeast(1)
                dstH = bitmap.height.coerceAtLeast(1)
            }
            val singleOut = runCatching {
                Bitmap.createBitmap(dstW, dstH, Bitmap.Config.RGB_565).also { target ->
                    val canvas = android.graphics.Canvas(target)
                    val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                    canvas.drawBitmap(
                        bitmap,
                        null,
                        android.graphics.Rect(0, 0, dstW, dstH),
                        paint
                    )
                }
            }.getOrNull()
            if (singleOut != null) {
                bitmap.recycle()
                return singleOut
            }
        }

        var current = bitmap
        if (needsResize) {
            val scale = targetPx.toFloat() / maxSide.toFloat()
            val newW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val newH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bitmap, newW, newH, true)
            if (scaled !== bitmap) {
                bitmap.recycle()
                current = scaled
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
    albumName: String = "",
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
    val scrollSignal = LocalArtworkScrollSignal.current
    val hardwareSpec = remember(context) { DevicePerformanceProfile.resolve(context) }
    val targetPx = targetPxOverride ?: if (size >= 100.dp || fillContainer) {
        hardwareSpec.largeArtworkPx
    } else {
        hardwareSpec.listThumbPx
    }

    // Read memory cache synchronously first; for large artwork containers, also fall back
    // to any already-decoded list thumbnail immediately so drawer/player opens with zero icon flash.
    val cachedSync = remember(uriString, targetPx, lastModifiedMs) {
        AlbumArtCache.getCachedThumbnail(uriString, albumId, targetPx, lastModifiedMs)
    }
    val fallbackThumbSync = remember(uriString, targetPx, lastModifiedMs, cachedSync) {
        if (cachedSync == null && targetPx > 192 && !uriString.isNullOrBlank()) {
            AlbumArtCache.getCachedThumbnail(uriString, albumId, 128, lastModifiedMs)
        } else null
    }
    var asyncBitmap by remember(uriString, targetPx, lastModifiedMs) {
        mutableStateOf<ImageBitmap?>(null)
    }

    LaunchedEffect(uriString, targetPx, lastModifiedMs, cachedSync) {
        if (cachedSync == null && !uriString.isNullOrBlank() &&
            !AlbumArtCache.isKnownMissing(uriString, albumId, targetPx, lastModifiedMs)
        ) {
            // Tiny debounce cancels work immediately on rows flung rapidly off-screen
            if (scrollSignal.value) {
                delay(45L)
            }
            asyncBitmap = AlbumArtCache.loadThumbnailBitmap(
                context = context,
                uriString = uriString,
                albumId = albumId,
                targetPx = targetPx,
                lastModifiedMs = lastModifiedMs,
                albumName = albumName,
                scrollSignal = scrollSignal
            )
        }
    }

    val img = cachedSync ?: asyncBitmap ?: fallbackThumbSync
    val extras = com.example.ui.theme.LocalStudioThemeExtras.current
    val shape = remember(cornerRadius) { cachedCornerShape(cornerRadius) }
    val baseModifier = if (fillContainer) modifier.fillMaxSize() else modifier.size(size)

    Box(
        contentAlignment = Alignment.Center,
        modifier = baseModifier
            .then(if (cornerRadius > 0.dp) Modifier.clip(shape) else Modifier)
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

/**
 * Per-key snapshot state registry so updating artwork for one list item invalidates
 * ONLY that item's draw scope rather than all visible rows sharing a SnapshotStateMap.
 */
@Stable
class ArtRevisionRegistry {
    private val states = HashMap<String, MutableIntState>()

    fun stateFor(key: String): MutableIntState {
        return states.getOrPut(key) { mutableIntStateOf(0) }
    }

    fun bump(key: String) {
        val st = stateFor(key)
        st.intValue = st.intValue + 1
    }
}

/**
 * Centralized idle-only artwork loader for LazyColumn lists.
 * Zero disk/MMR work occurs while [listState.isScrollInProgress] is true or during rapid
 * up/down direction reversals (< 130ms settle window). Only newly decoded item keys update
 * [artRevisionRegistry], invalidating solely the affected row's Draw phase without recomposing rows.
 */
@Composable
fun <T> ViewportArtworkEffect(
    listState: LazyListState,
    items: List<T>,
    targetPx: Int,
    artRevisionRegistry: ArtRevisionRegistry,
    uriProvider: (T) -> String?,
    albumIdProvider: (T) -> Long,
    lastModifiedProvider: (T) -> Long,
    albumNameProvider: (T) -> String
) {
    val context = LocalContext.current
    val hardwareSpec = remember(context) { DevicePerformanceProfile.resolve(context) }

    LaunchedEffect(listState, items, targetPx) {
        if (items.isEmpty()) return@LaunchedEffect
        val gate = Semaphore(hardwareSpec.artDecodeParallelism.coerceIn(1, 3))

        snapshotFlow {
            if (listState.isScrollInProgress) {
                null
            } else {
                val visible = listState.layoutInfo.visibleItemsInfo
                if (visible.isEmpty()) 0L
                else {
                    val first = visible.first().index
                    val last = visible.last().index
                    (first.toLong() shl 32) or (last.toLong() and 0xFFFF_FFFFL)
                }
            }
        }.collectLatest { rangePacked ->
            if (rangePacked == null) return@collectLatest
            // Debounce past rapid touch-and-fling reversals
            delay(130L)

            val visible = listState.layoutInfo.visibleItemsInfo
            val startIdx = (visible.firstOrNull()?.index ?: 0).coerceIn(0, items.lastIndex)
            val endIdx = ((visible.lastOrNull()?.index ?: 12) + 2).coerceIn(startIdx, items.lastIndex)

            val candidates = ArrayList<T>((endIdx - startIdx + 1).coerceAtLeast(0))
            for (idx in startIdx..endIdx) {
                val item = items[idx]
                val uri = uriProvider(item)
                if (!uri.isNullOrBlank()) {
                    val albumId = albumIdProvider(item)
                    val mtime = lastModifiedProvider(item)
                    if (AlbumArtCache.getCachedThumbnail(uri, albumId, targetPx, mtime) == null &&
                        !AlbumArtCache.isKnownMissing(uri, albumId, targetPx, mtime)
                    ) {
                        candidates.add(item)
                    }
                }
            }
            if (candidates.isEmpty()) return@collectLatest

            coroutineScope {
                candidates.map { item ->
                    async {
                        val uri = uriProvider(item) ?: return@async
                        val albumId = albumIdProvider(item)
                        val mtime = lastModifiedProvider(item)
                        val key = AlbumArtCache.cacheKey(uri, targetPx, mtime)
                        val decoded = gate.withPermit {
                            AlbumArtCache.loadThumbnailBitmap(
                                context = context,
                                uriString = uri,
                                albumId = albumId,
                                targetPx = targetPx,
                                lastModifiedMs = mtime,
                                albumName = albumNameProvider(item),
                                scrollSignal = null
                            )
                        }
                        if (decoded != null) {
                            artRevisionRegistry.bump(key)
                        }
                    }
                }.awaitAll()
            }
        }
    }
}

/**
 * Single-leaf-node hardware-friendly artwork renderer for dense LazyColumn rows.
 * Eliminates child Box/Image/Icon subtrees, Modifier.clip GPU layers, stencil clipPath(),
 * and per-row coroutines by rendering cached thumbnails in a single drawRoundRect(ShaderBrush).
 */
@Composable
fun TrackRowArtworkLeaf(
    uriString: String?,
    albumId: Long = 0L,
    lastModifiedMs: Long = 0L,
    targetPx: Int,
    size: Dp,
    cornerRadius: Dp,
    tileBgColor: Color,
    iconTintColor: Color,
    fallbackPainter: VectorPainter,
    artRevisionRegistry: ArtRevisionRegistry? = null,
    modifier: Modifier = Modifier
) {
    val cacheKey = remember(uriString, targetPx, lastModifiedMs) {
        if (uriString.isNullOrBlank()) null else AlbumArtCache.cacheKey(uriString, targetPx, lastModifiedMs)
    }
    val revisionState = remember(cacheKey, artRevisionRegistry) {
        if (cacheKey != null && artRevisionRegistry != null) {
            artRevisionRegistry.stateFor(cacheKey)
        } else null
    }

    Spacer(
        modifier = modifier
            .size(size)
            .drawWithCache {
                // Reading only this cell's MutableIntState inside drawWithCache rebuilds the cached
                // ShaderBrush on decode completion without recomposing or relayouting the row.
                val rev = revisionState?.intValue ?: 0
                val radiusPx = cornerRadius.toPx()
                val cornerRadiusObj = CornerRadius(radiusPx, radiusPx)
                val iconSidePx = this.size.width * 0.48f
                val iconOffset = (this.size.width - iconSidePx) * 0.5f
                val iconColorFilter = ColorFilter.tint(iconTintColor)

                val img = AlbumArtCache.getCachedByKey(cacheKey)
                val dstW = this.size.width.roundToInt().coerceAtLeast(1)
                val dstH = this.size.height.roundToInt().coerceAtLeast(1)
                val shaderBrush = if (cacheKey != null && img != null && img.width > 0 && img.height > 0) {
                    AlbumArtCache.getOrCreateShaderBrush(cacheKey, img, dstW, dstH)
                } else null

                onDrawBehind {
                    if (rev >= 0 && shaderBrush != null) {
                        if (radiusPx > 0f) {
                            drawRoundRect(
                                brush = shaderBrush,
                                cornerRadius = cornerRadiusObj
                            )
                        } else {
                            drawRect(brush = shaderBrush)
                        }
                    } else {
                        if (radiusPx > 0f) {
                            drawRoundRect(
                                color = tileBgColor,
                                cornerRadius = cornerRadiusObj
                            )
                        } else {
                            drawRect(color = tileBgColor)
                        }
                        translate(left = iconOffset, top = iconOffset) {
                            with(fallbackPainter) {
                                draw(
                                    size = ComposeSize(iconSidePx, iconSidePx),
                                    colorFilter = iconColorFilter
                                )
                            }
                        }
                    }
                }
            }
    )
}

@Composable
fun PlaylistCollageArtwork(
    tracks: List<TrackEntity>,
    size: Dp = 52.dp,
    cornerRadius: Dp = 6.dp,
    fallbackIcon: ImageVector = Icons.AutoMirrored.Rounded.QueueMusic,
    artRevisionRegistry: ArtRevisionRegistry? = null
) {
    val context = LocalContext.current
    val extras = com.example.ui.theme.LocalStudioThemeExtras.current
    val hardwareSpec = remember(context) { DevicePerformanceProfile.resolve(context) }
    val targetPx = hardwareSpec.listThumbPx
    val previewTracks = remember(tracks) { tracks.take(4) }

    if (previewTracks.size < 4) {
        val first = previewTracks.firstOrNull()
        val painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(
            if (first == null) fallbackIcon else Icons.Rounded.Album
        )
        TrackRowArtworkLeaf(
            uriString = first?.uriString,
            albumId = first?.albumId ?: 0L,
            lastModifiedMs = first?.lastModifiedMs ?: 0L,
            targetPx = targetPx,
            size = size,
            cornerRadius = cornerRadius,
            tileBgColor = extras.iconTileBg,
            iconTintColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            fallbackPainter = painter,
            artRevisionRegistry = artRevisionRegistry
        )
        return
    }

    val scrollSignal = LocalArtworkScrollSignal.current
    val keys = remember(previewTracks, targetPx) {
        previewTracks.map { AlbumArtCache.cacheKey(it.uriString, targetPx, it.lastModifiedMs) }
    }
    val localRevision = remember(keys) { mutableIntStateOf(0) }

    LaunchedEffect(keys) {
        val missingIndices = keys.indices.filter { idx ->
            val t = previewTracks[idx]
            AlbumArtCache.getCachedByKey(keys[idx]) == null &&
                !AlbumArtCache.isKnownMissing(t.uriString, t.albumId, targetPx, t.lastModifiedMs)
        }
        if (missingIndices.isEmpty()) return@LaunchedEffect
        for (idx in missingIndices) {
            val t = previewTracks[idx]
            val bmp = AlbumArtCache.loadThumbnailBitmap(
                context = context,
                uriString = t.uriString,
                albumId = t.albumId,
                targetPx = targetPx,
                lastModifiedMs = t.lastModifiedMs,
                albumName = t.album,
                scrollSignal = scrollSignal
            )
            if (bmp != null) {
                localRevision.intValue = localRevision.intValue + 1
            }
        }
    }

    val tileBgColor = extras.iconTileBg
    val fallbackPainter = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Rounded.MusicNote)
    val iconTintColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)

    Spacer(
        modifier = Modifier
            .size(size)
            .drawWithCache {
                val rev = localRevision.intValue
                val radiusPx = cornerRadius.toPx()
                val totalW = this.size.width.roundToInt().coerceAtLeast(2)
                val totalH = this.size.height.roundToInt().coerceAtLeast(2)
                val halfW = totalW / 2
                val halfH = totalH / 2
                val clipPath = if (radiusPx > 0f) {
                    Path().apply {
                        addRoundRect(
                            androidx.compose.ui.geometry.RoundRect(
                                left = 0f,
                                top = 0f,
                                right = this@drawWithCache.size.width,
                                bottom = this@drawWithCache.size.height,
                                cornerRadius = CornerRadius(radiusPx, radiusPx)
                            )
                        )
                    }
                } else null
                val bitmaps = Array(4) { i -> AlbumArtCache.getCachedByKey(keys[i]) }
                val iconFilter = ColorFilter.tint(iconTintColor)
                val qIconPx = (halfW * 0.48f).coerceAtLeast(8f)

                onDrawBehind {
                    val drawQuadrants: () -> Unit = {
                        drawRect(color = tileBgColor)
                        for (i in 0 until 4) {
                            val col = i and 1
                            val row = i ushr 1
                            val dstX = if (col == 0) 0 else halfW
                            val dstY = if (row == 0) 0 else halfH
                            val dstW = if (col == 0) halfW else (totalW - halfW)
                            val dstH = if (row == 0) halfH else (totalH - halfH)
                            val bmp = if (rev >= 0) bitmaps[i] else null
                            if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                                val side = minOf(bmp.width, bmp.height)
                                val srcX = (bmp.width - side) / 2
                                val srcY = (bmp.height - side) / 2
                                drawImage(
                                    image = bmp,
                                    srcOffset = IntOffset(srcX, srcY),
                                    srcSize = IntSize(side, side),
                                    dstOffset = IntOffset(dstX, dstY),
                                    dstSize = IntSize(dstW, dstH)
                                )
                            } else {
                                val offX = dstX + (dstW - qIconPx) * 0.5f
                                val offY = dstY + (dstH - qIconPx) * 0.5f
                                translate(left = offX, top = offY) {
                                    with(fallbackPainter) {
                                        draw(
                                            size = ComposeSize(qIconPx, qIconPx),
                                            colorFilter = iconFilter
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (clipPath != null) {
                        clipPath(clipPath) { drawQuadrants() }
                    } else {
                        drawQuadrants()
                    }
                }
            }
    )
}
