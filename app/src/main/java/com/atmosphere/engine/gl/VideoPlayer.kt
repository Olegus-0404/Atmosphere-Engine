package com.atmosphere.engine.gl

import android.content.Context
import android.net.Uri
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

/**
 * Обёртка над Media3 ExoPlayer. Все вызовы только из главного потока.
 * Видео зациклено, звук по умолчанию выключен.
 */
class VideoPlayer(
    context: Context,
    private val listener: Listener
) {

    interface Listener {
        fun onVideoSize(width: Int, height: Int)
        fun onError()
    }

    private val player: ExoPlayer =
        ExoPlayer.Builder(context.applicationContext).build()

    init {
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val width = (videoSize.width * videoSize.pixelWidthHeightRatio)
                        .toInt()
                        .coerceAtLeast(1)
                    listener.onVideoSize(width, videoSize.height)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                listener.onError()
            }
        })
    }

    fun start(file: File, surface: Surface, soundOn: Boolean, playing: Boolean) {
        player.setVideoSurface(surface)
        setSound(soundOn)
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
        player.playWhenReady = playing
    }

    fun setPlaying(playing: Boolean) {
        player.playWhenReady = playing
    }

    fun setSound(soundOn: Boolean) {
        // При выключенном звуке аудиодорожка не декодируется вообще.
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !soundOn)
            .build()
        player.volume = if (soundOn) 1f else 0f
    }

    fun release() {
        player.release()
    }
}
