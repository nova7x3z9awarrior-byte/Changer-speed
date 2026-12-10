package com.example.musicspeed.data.repository

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Lifecycle-aware debounced ContentObserver that automatically detects newly added,
 * edited, or deleted audio files on the device without polling or blocking the UI thread.
 */
class MediaStoreObserver(
    private val context: Context,
    private val scope: CoroutineScope,
    private val debounceMs: Long = 1500L,
    private val onMediaChanged: () -> Unit
) {
    private var registered = false
    private var debounceJob: Job? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scheduleSync()
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            scheduleSync()
        }
    }

    private fun scheduleSync() {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(debounceMs)
            onMediaChanged()
        }
    }

    fun register() {
        if (registered) return
        val contentUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        runCatching {
            context.contentResolver.registerContentObserver(contentUri, true, observer)
            registered = true
        }
    }

    fun unregister() {
        debounceJob?.cancel()
        debounceJob = null
        if (!registered) return
        runCatching {
            context.contentResolver.unregisterContentObserver(observer)
        }
        registered = false
    }
}
