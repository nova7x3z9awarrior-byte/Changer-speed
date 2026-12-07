package com.example.musicspeed.core.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Runtime hardware tier profile for adapting caches, decode concurrency, thumbnail resolution,
 * and decode lookahead depth to 2 GB - 6 GB+ Android devices without degrading audio DSP quality.
 */
data class HardwareTierSpec(
    val isLowRamDevice: Boolean,
    val memoryClassMb: Int,
    val cpuCores: Int,
    val artMemoryCacheKb: Int,
    val artDiskCacheBytes: Long,
    val artDecodeParallelism: Int,
    val listThumbPx: Int,
    val largeArtworkPx: Int,
    val decodeLookaheadMaxMs: Double
)

object DevicePerformanceProfile {
    @Volatile
    private var cachedSpec: HardwareTierSpec? = null

    fun resolve(context: Context): HardwareTierSpec {
        cachedSpec?.let { return it }
        val appContext = context.applicationContext ?: context
        val am = runCatching {
            appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        }.getOrNull()

        val isLowRam = am?.isLowRamDevice ?: false
        val memoryClassMb = am?.memoryClass ?: 128
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val computed = computeSpec(
            isLowRamDevice = isLowRam,
            memoryClassMb = memoryClassMb,
            cpuCores = cpuCores
        )
        cachedSpec = computed
        return computed
    }

    internal fun computeSpec(
        isLowRamDevice: Boolean,
        memoryClassMb: Int,
        cpuCores: Int
    ): HardwareTierSpec {
        val isEntryTier = isLowRamDevice || memoryClassMb <= 128 || cpuCores <= 4
        val isMidTier = !isEntryTier && (memoryClassMb <= 256 || cpuCores <= 6 || Build.VERSION.SDK_INT < Build.VERSION_CODES.R)

        return when {
            isEntryTier -> HardwareTierSpec(
                isLowRamDevice = true,
                memoryClassMb = memoryClassMb,
                cpuCores = cpuCores,
                artMemoryCacheKb = 8 * 1024,
                artDiskCacheBytes = 20L * 1024L * 1024L,
                artDecodeParallelism = 2,
                listThumbPx = 96,
                largeArtworkPx = 384,
                decodeLookaheadMaxMs = 15_000.0
            )
            isMidTier -> HardwareTierSpec(
                isLowRamDevice = false,
                memoryClassMb = memoryClassMb,
                cpuCores = cpuCores,
                artMemoryCacheKb = 14 * 1024,
                artDiskCacheBytes = 30L * 1024L * 1024L,
                artDecodeParallelism = 2,
                listThumbPx = 128,
                largeArtworkPx = 448,
                decodeLookaheadMaxMs = 18_000.0
            )
            else -> HardwareTierSpec(
                isLowRamDevice = false,
                memoryClassMb = memoryClassMb,
                cpuCores = cpuCores,
                artMemoryCacheKb = 22 * 1024,
                artDiskCacheBytes = 40L * 1024L * 1024L,
                artDecodeParallelism = 3,
                listThumbPx = 144,
                largeArtworkPx = 512,
                decodeLookaheadMaxMs = 21_000.0
            )
        }
    }
}
