package com.netradio.app.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.media3.ui.PlayerNotificationManager
import androidx.media3.ui.PlayerNotificationManager.MediaDescriptionAdapter
import androidx.media3.common.Player
import android.app.PendingIntent
import com.netradio.app.R
import com.netradio.app.player.PlayerManager

class PlaybackService : Service() {
    private var notificationManager: PlayerNotificationManager? = null
    private var player: Player? = null

    // Ends the foreground service once playback has stopped or failed, so the
    // notification and service do not outlive the stream.
    private val idleListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_IDLE) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(channelId: String): Notification {
        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.app_name))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        val channelId = "netradio_playback"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(channelId, "Playback", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(channel)
        val descriptionAdapter = object : MediaDescriptionAdapter {
            override fun getCurrentContentTitle(player: Player): CharSequence {
                return player.mediaMetadata.title ?: getString(R.string.app_name)
            }
            override fun createCurrentContentIntent(player: Player): PendingIntent? {
                val intent = Intent(this@PlaybackService, com.netradio.app.MainActivity::class.java)
                return PendingIntent.getActivity(this@PlaybackService, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            }
            override fun getCurrentContentText(player: Player): CharSequence? = player.mediaMetadata.artist?.toString()
            override fun getCurrentLargeIcon(player: Player, callback: PlayerNotificationManager.BitmapCallback) = null
        }
        val exoPlayer = PlayerManager.getOrCreatePlayer(this)
        player = exoPlayer
        exoPlayer.addListener(idleListener)
        notificationManager = PlayerNotificationManager.Builder(
            this,
            1001,
            channelId
        ).setChannelImportance(NotificationManager.IMPORTANCE_LOW)
            .setSmallIconResourceId(android.R.drawable.ic_media_play)
            .setMediaDescriptionAdapter(descriptionAdapter)
            .build().apply {
                setPlayer(exoPlayer)
                setUseStopAction(true)
                setUseNextAction(true)
                setUsePreviousAction(true)
            }
        startForeground(1001, buildNotification(channelId))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A sticky restart after the process was killed has nothing left to play.
        if (intent == null && player?.mediaItemCount == 0) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(1001, buildNotification("netradio_playback"))
        return START_STICKY
    }

    override fun onDestroy() {
        player?.removeListener(idleListener)
        player = null
        notificationManager?.setPlayer(null)
        super.onDestroy()
    }
}
