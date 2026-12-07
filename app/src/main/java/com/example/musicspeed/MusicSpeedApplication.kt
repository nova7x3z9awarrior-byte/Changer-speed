package com.example.musicspeed

import android.app.Application
import android.content.ComponentCallbacks2
import com.example.musicspeed.core.ui.AlbumArtCache
import com.example.musicspeed.core.util.DevicePerformanceProfile
import com.example.musicspeed.data.datastore.SettingsRepository
import com.example.musicspeed.data.local.AppDatabase
import com.example.musicspeed.data.repository.MusicRepository
import com.example.musicspeed.playback.AudioRecorderManager
import com.example.musicspeed.playback.PlaybackCoordinator

class MusicSpeedApplication : Application() {
    val database by lazy { AppDatabase.getInstance(this) }
    val settingsRepository by lazy { SettingsRepository(this) }
    val musicRepository by lazy { MusicRepository(this, database) }
    val playbackCoordinator by lazy { PlaybackCoordinator(this, musicRepository, settingsRepository) }
    val audioRecorderManager by lazy { AudioRecorderManager(this) }

    override fun onCreate() {
        super.onCreate()
        val profile = DevicePerformanceProfile.resolve(this)
        AlbumArtCache.configure(profile)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        AlbumArtCache.onTrimMemory(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        AlbumArtCache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
    }
}
