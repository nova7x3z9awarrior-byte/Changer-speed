package com.example.musicspeed.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import com.example.MainActivity
import com.example.R
import com.example.musicspeed.MusicSpeedApplication
import com.example.musicspeed.core.ui.AlbumArtCache
import com.example.musicspeed.data.local.entity.TrackEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MusicPlaybackService : Service() {

    companion object {
        const val CHANNEL_ID = "music_speed_playback_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_PLAY_PAUSE = "com.example.musicspeed.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.example.musicspeed.ACTION_NEXT"
        const val ACTION_PREV = "com.example.musicspeed.ACTION_PREV"
        const val ACTION_STOP = "com.example.musicspeed.ACTION_STOP"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var artworkJob: Job? = null

    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var wasPlayingBeforeTransientLoss = false
    private var wakeLock: PowerManager.WakeLock? = null

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                (application as? MusicSpeedApplication)?.playbackCoordinator?.pause()
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val coordinator = (application as? MusicSpeedApplication)?.playbackCoordinator ?: return@OnAudioFocusChangeListener
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                wasPlayingBeforeTransientLoss = false
                coordinator.pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                wasPlayingBeforeTransientLoss = coordinator.uiState.value.isPlaying
                coordinator.pause()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (wasPlayingBeforeTransientLoss) {
                    wasPlayingBeforeTransientLoss = false
                    coordinator.play()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MusicSpeed:PlaybackWakeLock")?.apply {
            setReferenceCounted(false)
        }

        mediaSession = MediaSessionCompat(this, "MusicSpeedSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    if (requestAudioFocus()) {
                        (application as? MusicSpeedApplication)?.playbackCoordinator?.play()
                    }
                }

                override fun onPause() {
                    (application as? MusicSpeedApplication)?.playbackCoordinator?.pause()
                }

                override fun onSkipToNext() {
                    (application as? MusicSpeedApplication)?.playbackCoordinator?.skipToNext()
                }

                override fun onSkipToPrevious() {
                    (application as? MusicSpeedApplication)?.playbackCoordinator?.skipToPrevious()
                }

                override fun onSeekTo(pos: Long) {
                    (application as? MusicSpeedApplication)?.playbackCoordinator?.seekToMs(pos)
                }

                override fun onStop() {
                    (application as? MusicSpeedApplication)?.playbackCoordinator?.stop()
                    abandonAudioFocus()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            })
            isActive = true
        }

        val noisyFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(noisyReceiver, noisyFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(noisyReceiver, noisyFilter)
        }

        val coordinator = (application as? MusicSpeedApplication)?.playbackCoordinator
        coordinator?.attachServiceCallback { track, isPlaying, positionMs, speed ->
            if (isPlaying) requestAudioFocus()
            updateMediaSessionAndNotification(track, isPlaying, positionMs, speed)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MediaButtonReceiver.handleIntent(mediaSession, intent)
        val coordinator = (application as? MusicSpeedApplication)?.playbackCoordinator

        when (intent?.action) {
            ACTION_PLAY_PAUSE -> coordinator?.togglePlayPause()
            ACTION_NEXT -> coordinator?.skipToNext()
            ACTION_PREV -> coordinator?.skipToPrevious()
            ACTION_STOP -> {
                coordinator?.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val state = coordinator?.uiState?.value
        val notif = buildNotification(
            track = state?.currentTrack,
            isPlaying = state?.isPlaying ?: false,
            artBitmap = if (state?.currentTrack?.id == lastArtTrackId) lastArtBitmap else null
        )
        startForeground(NOTIFICATION_ID, notif)
        return if (coordinator?.isBackgroundPlaybackEnabled() != false) START_STICKY else START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val coordinator = (application as? MusicSpeedApplication)?.playbackCoordinator
        if (coordinator?.isBackgroundPlaybackEnabled() == false) {
            coordinator.releaseForTaskRemoval()
            abandonAudioFocus()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        artworkJob?.cancel()
        serviceScope.cancel()
        updateWakeLock(false)
        runCatching { unregisterReceiver(noisyReceiver) }
        abandonAudioFocus()
        mediaSession.release()
        super.onDestroy()
    }

    private fun updateWakeLock(isPlaying: Boolean) {
        val wl = wakeLock ?: return
        runCatching {
            if (isPlaying) {
                if (!wl.isHeld) {
                    wl.acquire(10L * 60L * 1000L)
                }
            } else if (wl.isHeld) {
                wl.release()
            }
        }
    }

    private fun requestAudioFocus(): Boolean {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        focusRequest = req
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonAudioFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
    }

    private var lastNotifiedTrackId: String? = null
    private var lastNotifiedPlaying: Boolean? = null
    private var lastNotifUpdateMs: Long = 0L
    private var lastArtTrackId: String? = null
    private var lastArtBitmap: Bitmap? = null

    private fun updateMediaSessionAndNotification(
        track: TrackEntity?,
        isPlaying: Boolean,
        positionMs: Long,
        speed: Float
    ) {
        updateWakeLock(isPlaying)

        val pbState = PlaybackStateCompat.Builder()
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                    PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackStateCompat.ACTION_SEEK_TO or
                    PlaybackStateCompat.ACTION_STOP
            )
            .setState(
                if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                positionMs,
                if (isPlaying) speed else 0f
            )
            .build()
        mediaSession.setPlaybackState(pbState)

        val trackChanged = track?.id != lastNotifiedTrackId
        val playChanged = isPlaying != lastNotifiedPlaying

        if (trackChanged) {
            if (track == null) {
                lastArtTrackId = null
                lastArtBitmap = null
            } else {
                lastArtTrackId = track.id
                lastArtBitmap = null
                val meta = MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.title)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.artist)
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, track.album)
                    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, track.durationMs)
                    .build()
                mediaSession.setMetadata(meta)

                artworkJob?.cancel()
                artworkJob = serviceScope.launch {
                    val art = AlbumArtCache.loadRawBitmapForNotification(
                        this@MusicPlaybackService,
                        track.uriString,
                        track.albumId,
                        track.album
                    )
                    if (lastArtTrackId == track.id && art != null) {
                        lastArtBitmap = art
                        val metaWithArt = MediaMetadataCompat.Builder()
                            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.title)
                            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.artist)
                            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, track.album)
                            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, track.durationMs)
                            .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art)
                            .build()
                        mediaSession.setMetadata(metaWithArt)
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        val latestPlaying = (application as? MusicSpeedApplication)
                            ?.playbackCoordinator?.uiState?.value?.isPlaying ?: isPlaying
                        nm.notify(NOTIFICATION_ID, buildNotification(track, latestPlaying, art))
                    }
                }
            }
        }

        if (trackChanged || playChanged) {
            lastNotifiedTrackId = track?.id
            lastNotifiedPlaying = isPlaying
            lastNotifUpdateMs = android.os.SystemClock.elapsedRealtime()
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val art = if (track?.id == lastArtTrackId) lastArtBitmap else null
            nm.notify(NOTIFICATION_ID, buildNotification(track, isPlaying, art))
        }
    }

    private fun buildNotification(
        track: TrackEntity?,
        isPlaying: Boolean,
        artBitmap: Bitmap? = null
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevIntent = serviceActionIntent(ACTION_PREV, 1)
        val playPauseIntent = serviceActionIntent(ACTION_PLAY_PAUSE, 2)
        val nextIntent = serviceActionIntent(ACTION_NEXT, 3)
        val stopIntent = serviceActionIntent(ACTION_STOP, 4)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setLargeIcon(artBitmap)
            .setContentTitle(track?.title ?: getString(R.string.app_full_title))
            .setContentText(track?.artist ?: getString(R.string.notification_ready))
            .setContentIntent(openAppIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(isPlaying)
            .addAction(android.R.drawable.ic_media_previous, getString(R.string.action_previous), prevIntent)
            .addAction(
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (isPlaying) getString(R.string.action_pause) else getString(R.string.action_play),
                playPauseIntent
            )
            .addAction(android.R.drawable.ic_media_next, getString(R.string.action_next), nextIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.action_stop), stopIntent)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun serviceActionIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, MusicPlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_playback),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_playback_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }
}
