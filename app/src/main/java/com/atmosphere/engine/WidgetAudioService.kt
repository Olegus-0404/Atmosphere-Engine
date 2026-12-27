package com.atmosphere.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import com.atmosphere.engine.core.WidgetMediaStore

class WidgetAudioService : Service() {
    private var player: MediaPlayer? = null
    private var session: MediaSession? = null
    private var activeWidgetId = -1
    private var activeFilePath: String? = null
    private var activeTitle = "Atmosfiks"
    private var preparing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getIntExtra(EXTRA_WIDGET_ID, -1) ?: -1
        when (intent?.action) {
            ACTION_TOGGLE -> if (id >= 0) toggle(id)
            ACTION_PLAY -> resumePlayback()
            ACTION_PAUSE -> pausePlayback()
            ACTION_BACK -> seekBy(-10000)
            ACTION_FORWARD -> seekBy(10000)
            ACTION_STOP -> stopPlayback()
        }
        return START_NOT_STICKY
    }

    private fun toggle(id: Int) {
        val audio = WidgetMediaStore.getForWidget(this, id) ?: return
        val file = WidgetMediaStore.fileFor(this, audio.fileName) ?: return
        val path = file.absolutePath

        if (activeWidgetId == id && activeFilePath == path && player != null) {
            if (player?.isPlaying == true) pausePlayback() else resumePlayback()
            return
        }
        startTrack(id, path, audio.title)
    }

    private fun startTrack(id: Int, path: String, title: String) {
        val previous = activeWidgetId
        releasePlayer()
        if (previous >= 0) {
            WidgetMediaStore.setPlaying(this, previous, false)
            BaseAtmosfiksWidgetProvider().refresh(this, previous)
        }

        activeWidgetId = id
        activeFilePath = path
        activeTitle = title
        preparing = true
        createSession()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        try {
            val next = MediaPlayer()
            player = next
            next.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            next.setOnPreparedListener { ready ->
                if (player === ready) {
                    preparing = false
                    ready.start()
                    WidgetMediaStore.setPlaying(this, id, true)
                    updateState()
                    updateNotification()
                    BaseAtmosfiksWidgetProvider().refresh(this, id)
                }
            }
            next.setOnCompletionListener { stopPlayback() }
            next.setOnErrorListener { _, _, _ ->
                stopPlayback()
                true
            }
            next.setDataSource(path)
            next.prepareAsync()
            updateState()
        } catch (_: Exception) {
            stopPlayback()
        }
    }

    private fun createSession() {
        session?.release()
        session = MediaSession(this, "AtmosfiksAudio").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resumePlayback()
                override fun onPause() = pausePlayback()
                override fun onStop() = stopPlayback()
                override fun onSeekTo(pos: Long) {
                    try { player?.seekTo(pos.toInt()) } catch (_: Exception) {}
                }
            })
            setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, activeTitle)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Atmosfiks")
                    .build()
            )
            isActive = true
        }
    }

    private fun resumePlayback() {
        val p = player ?: return
        if (preparing) return
        try {
            p.start()
            if (activeWidgetId >= 0) WidgetMediaStore.setPlaying(this, activeWidgetId, true)
            updateState()
            updateNotification()
            if (activeWidgetId >= 0) BaseAtmosfiksWidgetProvider().refresh(this, activeWidgetId)
        } catch (_: Exception) {}
    }

    private fun pausePlayback() {
        val p = player ?: return
        try {
            if (p.isPlaying) p.pause()
            if (activeWidgetId >= 0) WidgetMediaStore.setPlaying(this, activeWidgetId, false)
            updateState()
            updateNotification()
            if (activeWidgetId >= 0) BaseAtmosfiksWidgetProvider().refresh(this, activeWidgetId)
        } catch (_: Exception) {}
    }

    private fun seekBy(delta: Int) {
        val p = player ?: return
        try {
            val target = (p.currentPosition + delta).coerceIn(0, p.duration)
            p.seekTo(target)
            updateState()
        } catch (_: Exception) {}
    }

    private fun updateState() {
        val p = player
        val playing = p?.isPlaying == true
        val state = when {
            preparing -> PlaybackState.STATE_BUFFERING
            playing -> PlaybackState.STATE_PLAYING
            p != null -> PlaybackState.STATE_PAUSED
            else -> PlaybackState.STATE_STOPPED
        }
        val position = try { p?.currentPosition?.toLong() ?: 0L } catch (_: Exception) { 0L }
        session?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                    PlaybackState.ACTION_SEEK_TO
                )
                .setState(state, position, if (playing) 1f else 0f)
                .build()
        )
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "Воспроизведение виджетов",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun serviceAction(action: String, request: Int): PendingIntent {
        val intent = Intent(this, WidgetAudioService::class.java).apply {
            this.action = action
            putExtra(EXTRA_WIDGET_ID, activeWidgetId)
        }
        return PendingIntent.getForegroundService(
            this, request, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNotification(): Notification {
        val playing = player?.isPlaying == true
        val playPause = if (playing) {
            Notification.Action.Builder(
                android.R.drawable.ic_media_pause,
                "Пауза",
                serviceAction(ACTION_PAUSE, 2)
            ).build()
        } else {
            Notification.Action.Builder(
                android.R.drawable.ic_media_play,
                "Воспроизвести",
                serviceAction(ACTION_PLAY, 2)
            ).build()
        }

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(activeTitle)
            .setContentText(if (preparing) "Подготовка аудио…" else "Atmosfiks")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_rew,
                    "Назад 10 сек.",
                    serviceAction(ACTION_BACK, 3)
                ).build()
            )
            .addAction(playPause)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_ff,
                    "Вперёд 10 сек.",
                    serviceAction(ACTION_FORWARD, 4)
                ).build()
            )

        session?.sessionToken?.let {
            builder.setStyle(Notification.MediaStyle().setMediaSession(it).setShowActionsInCompactView(0, 1, 2))
        }
        return builder.build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification())
    }

    private fun stopPlayback() {
        val previous = activeWidgetId
        releasePlayer()
        if (previous >= 0) {
            WidgetMediaStore.setPlaying(this, previous, false)
            BaseAtmosfiksWidgetProvider().refresh(this, previous)
        }
        activeWidgetId = -1
        activeFilePath = null
        session?.isActive = false
        session?.release()
        session = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releasePlayer() {
        preparing = false
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    override fun onDestroy() {
        releasePlayer()
        session?.release()
        session = null
        if (activeWidgetId >= 0) WidgetMediaStore.setPlaying(this, activeWidgetId, false)
        super.onDestroy()
    }

    companion object {
        const val ACTION_TOGGLE = "com.atmosphere.engine.widget.TOGGLE_AUDIO"
        const val ACTION_STOP = "com.atmosphere.engine.widget.STOP_AUDIO"
        const val ACTION_PLAY = "com.atmosphere.engine.widget.PLAY_AUDIO"
        const val ACTION_PAUSE = "com.atmosphere.engine.widget.PAUSE_AUDIO"
        const val ACTION_BACK = "com.atmosphere.engine.widget.BACK_AUDIO"
        const val ACTION_FORWARD = "com.atmosphere.engine.widget.FORWARD_AUDIO"
        const val EXTRA_WIDGET_ID = "widget_id"
        private const val CHANNEL_ID = "atmosfiks_widget_audio"
        private const val NOTIFICATION_ID = 28061
    }
}
