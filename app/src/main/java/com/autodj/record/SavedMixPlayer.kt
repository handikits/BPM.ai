package com.autodj.record

import android.app.PendingIntent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.autodj.dj.EqualizerLink
import com.autodj.openAppIntent
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Plays saved mixes, with the screen off too, from the notification and the lock screen. It takes the
 * phone's sound like any player, which pauses a live set; starting a set pauses it.
 */
@UnstableApi
class SavedMixPlayer : MediaSessionService() {
    private var session: MediaSession? = null
    private var equalizers: EqualizerLink? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val link = EqualizerLink(this).also { equalizers = it }
        if (link.session > 0) player.audioSessionId = link.session
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) link.open()
            }
        })
        // Its own id and notification: the live set's session has the default ones.
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).setNotificationId(NOTIFICATION_ID).build())
        session = MediaSession.Builder(this, player).setId("saved-mixes")
            .setCallback(PlayByAddress)
            .setSessionActivity(PendingIntent.getActivity(this, 0, openAppIntent(), PendingIntent.FLAG_IMMUTABLE)).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        equalizers?.close()
        super.onDestroy()
    }

    /** A controller's items arrive without their address; the item's id is it. */
    private object PlayByAddress : MediaSession.Callback {
        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map { it.buildUpon().setUri(it.mediaId).build() }.toMutableList())
    }

    private companion object {
        const val NOTIFICATION_ID = 44
    }
}
