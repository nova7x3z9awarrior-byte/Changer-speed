package com.example.musicspeed.core.util

import java.util.Locale

object FormatUtils {
    fun formatTimeMs(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L)
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        val sb = StringBuilder(9)
        if (hrs > 0L) {
            sb.append(hrs).append(':')
        }
        if (mins < 10L) sb.append('0')
        sb.append(mins).append(':')
        if (secs < 10L) sb.append('0')
        sb.append(secs)
        return sb.toString()
    }

    fun formatTimePreciseMs(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSec = clamped / 1000L
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        val tenths = (clamped % 1000L) / 100L
        val sb = StringBuilder(8)
        if (mins < 10L) sb.append('0')
        sb.append(mins).append(':')
        if (secs < 10L) sb.append('0')
        sb.append(secs).append('.').append(tenths)
        return sb.toString()
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return if (mb >= 1.0) String.format(Locale.US, "%.1f MB", mb)
        else String.format(Locale.US, "%.0f KB", kb)
    }
}
