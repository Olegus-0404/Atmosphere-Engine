package com.atmosphere.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.IBinder
import com.atmosphere.engine.core.WidgetMediaStore

class WidgetAudioService : Service() {
    private var player: MediaPlayer? = null
    private var activeWidgetId = -1
    private var activeFilePath: String? = null
    private var preparing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getIntExtra(EXTRA_WIDGET_ID, -1) ?: -1
        when (intent?.action) {
            ACTION_TOGGLE -> if (id >= 0) toggle(id)
            ACTION_STOP -> stopPlayback()
        }
        return START_NOT_STICKY
    }

    private fun toggle(id: Int) {
        val audio = WidgetMediaStore.getForWidget(this, id) ?: run {
            stopSelf()
            return
        }
        val file = WidgetMediaStore.fileFor(this, audio.fileName) ?: run {
            stopSelf()
            return
        }
        val path = file.absolutePath

        if (activeWidgetId == id && activeFilePath == path && player != null) {
            if (preparing) return
            val current = player ?: return
            if (current.isPlaying) {
                current.pause()
                WidgetMediaStore.setPlaying(this, id, false)
                updateNotification(audio.title, getString(R.string.widget_audio_paused))
            } else {
                current.start()
                WidgetMediaStore.setPlaying(this, id, true)
                updateNotification(audio.title, getString(R.string.widget_audio_playing))
            }
            BaseAtmosfiksWidgetProvider().refresh(this, id)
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
        preparing = true
        createNotificationChannel()
        startForeground(
            NOTIFICATION_ID,
            notification(title, getString(R.string.widget_audio_loading))
        )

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
                    updateNotification(title, getString(R.string.widget_audio_playing))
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
        } catch (_: Exception) {
            stopPlayback()
        }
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
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releasePlayer() {
        preparing = false
        try { player?.release() } catch (_: Exception) { }
        player = null
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.widget_audio_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun notification(title: String, status: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(status)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun updateNotification(title: String, status: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification(title, status))
    }

    override fun onDestroy() {
        val previous = activeWidgetId
        releasePlayer()
        if (previous >= 0) WidgetMediaStore.setPlaying(this, previous, false)
        super.onDestroy()
    }

    companion object {
        const val ACTION_TOGGLE = "com.atmosphere.engine.widget.TOGGLE_AUDIO"
        const val ACTION_STOP = "com.atmosphere.engine.widget.STOP_AUDIO"
        const val EXTRA_WIDGET_ID = "widget_id"
        private const val CHANNEL_ID = "atmosfiks_widget_audio"
        private const val NOTIFICATION_ID = 28061
    }
}
