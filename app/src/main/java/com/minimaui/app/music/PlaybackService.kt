package com.minimaui.app.music

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Plays in the background (with the system's media notification), so music keeps going after leaving the app. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var shared: String? = null

    override fun onCreate() {
        super.onCreate()
        val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(attributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        // Tapping the media notification opens the player (not the launcher, which is this package's main activity).
        val open = android.app.PendingIntent.getActivity(
            this, 0, Intent(this, MusicActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
        // The launcher's status pill shows the song while it plays (between songs and while buffering it stays).
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onEvents(p: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) {
                val playing = p.playWhenReady && (p.playbackState == androidx.media3.common.Player.STATE_READY ||
                    p.playbackState == androidx.media3.common.Player.STATE_BUFFERING)
                val title = if (playing) p.currentMediaItem?.mediaMetadata?.title?.toString() else null
                if (title != shared) {
                    shared = title
                    NowPlayingShare.publish(this@PlaybackService, title)
                }
            }
        })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        NowPlayingShare.publish(this, null)
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
