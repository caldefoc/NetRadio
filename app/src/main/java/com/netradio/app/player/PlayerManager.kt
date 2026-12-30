package com.netradio.app.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import com.netradio.app.data.Station
import com.netradio.app.playback.PlaybackService
import com.netradio.app.store.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object PlayerManager {
    private var exoPlayer: ExoPlayer? = null
    private var appContext: Context? = null
    private val _currentStation = MutableStateFlow<Station?>(null)
    val currentStation: StateFlow<Station?> = _currentStation.asStateFlow()
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()
    private val _nowPlaying = MutableStateFlow<String?>(null)
    val nowPlaying: StateFlow<String?> = _nowPlaying.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private fun ensurePlayer(context: Context): ExoPlayer {
        if (exoPlayer == null) {
            appContext = context.applicationContext
            exoPlayer = ExoPlayer.Builder(context.applicationContext)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                        .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                        .build(),
                    true
                )
                .build().also { player ->
                    player.addListener(object : androidx.media3.common.Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            _isPlaying.value = isPlaying
                        }
                        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                            _nowPlaying.value = mediaMetadata.title?.toString()
                        }
                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            _error.value = "Stream unavailable"
                        }
                    })
                }
        }
        return exoPlayer!!
    }

    fun getOrCreatePlayer(context: Context): ExoPlayer = ensurePlayer(context)

    fun playQueue(context: Context, stations: List<Station>, startIndex: Int = 0) {
        try {
            val player = ensurePlayer(context)
            val filtered = stations.filter { !it.urlResolved.isNullOrBlank() || !it.url.isNullOrBlank() }
            val startStation = stations.getOrNull(startIndex)
            if (filtered.isEmpty() || startStation == null) {
                _error.value = "Stream unavailable"
                return
            }
            val targetId = startStation.id ?: startStation.urlResolved ?: startStation.url ?: startStation.name
            val startFiltered = filtered.indexOfFirst { (it.id ?: it.urlResolved ?: it.url ?: it.name) == targetId }
            if (startFiltered < 0) {
                _error.value = "Stream unavailable"
                return
            }
            val items = filtered.map { s ->
                val url = s.urlResolved ?: s.url ?: ""
                val metadata = MediaMetadata.Builder()
                    .setTitle(s.name ?: "Radio")
                    .setArtworkUri(s.favicon?.let { runCatching { Uri.parse(it) }.getOrNull() })
                    .build()
                MediaItem.Builder()
                    .setUri(url)
                    .setMediaId(s.id ?: (s.name ?: url))
                    .setMediaMetadata(metadata)
                    .build()
            }
            player.setMediaItems(items)
            player.prepare()
            player.seekTo(startFiltered, 0L)
            player.playWhenReady = true
            player.play()
            val current = filtered.getOrNull(startFiltered)
            _currentStation.value = current
            _nowPlaying.value = null
            _error.value = null
            startService(context)
            if (current != null) {
                CoroutineScope(Dispatchers.IO).launch {
                    SettingsStore.addRecent(context, current)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            _error.value = "Playback error: ${e.message}"
        }
    }

    fun play(context: Context, station: Station) {
        val player = ensurePlayer(context)
        if (!setStationItem(player, station)) {
            _error.value = "Stream unavailable"
            return
        }
        player.prepare()
        player.playWhenReady = true
        player.play()
        _currentStation.value = station
        _nowPlaying.value = null
        _error.value = null
        startService(context)
        CoroutineScope(Dispatchers.IO).launch {
            SettingsStore.addRecent(context, station)
        }
    }

    private fun setStationItem(player: ExoPlayer, station: Station): Boolean {
        val url = station.urlResolved ?: station.url
        if (url.isNullOrBlank()) return false
        val metadata = MediaMetadata.Builder()
            .setTitle(station.name ?: "Radio")
            .setArtworkUri(station.favicon?.let { runCatching { Uri.parse(it) }.getOrNull() })
            .build()
        val item = MediaItem.Builder()
            .setUri(url)
            .setMediaId(station.id ?: (station.name ?: url))
            .setMediaMetadata(metadata)
            .build()
        player.setMediaItem(item)
        return true
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) {
            player.pause()
            return
        }
        // After Stop or a stream error the player is idle and must be prepared before play().
        // The notification's Stop action also clears the queue, so reload the current station.
        if (player.playbackState == androidx.media3.common.Player.STATE_IDLE) {
            if (player.mediaItemCount == 0) {
                val station = _currentStation.value ?: return
                if (!setStationItem(player, station)) return
            }
            player.prepare()
            appContext?.let { startService(it) }
        }
        player.play()
    }

    private fun startService(context: Context) {
        try {
            context.startForegroundService(Intent(context, PlaybackService::class.java))
        } catch (_: Exception) {
        }
    }

    fun stop(context: Context) {
        exoPlayer?.let { p ->
            p.stop()
            p.playWhenReady = false
        }
        _nowPlaying.value = null
        _isPlaying.value = false
        try {
            context.stopService(Intent(context, PlaybackService::class.java))
        } catch (_: Exception) {
        }
    }
}
