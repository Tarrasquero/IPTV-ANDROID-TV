package es.tarrasquero.iptvandroidtv.tv

import android.media.tv.TvInputManager
import android.media.tv.TvInputService
import android.net.Uri
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

class IptvTvInputService : TvInputService() {
    override fun onCreateSession(inputId: String): Session = IptvSession()

    private inner class IptvSession : Session(this@IptvTvInputService) {
        private val player = ExoPlayer.Builder(this@IptvTvInputService).build()

        init {
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) notifyVideoAvailable()
                }
                override fun onPlayerError(error: PlaybackException) {
                    notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN)
                }
            })
        }

        override fun onTune(channelUri: Uri): Boolean {
            notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING)
            val channelId = channelUri.lastPathSegment?.toLongOrNull() ?: return false
            val streamUrl = IptvChannelStore.getStreamUrl(this@IptvTvInputService, channelId)
                ?: return false
            player.stop()
            player.clearMediaItems()
            player.setMediaItem(MediaItem.fromUri(streamUrl))
            player.prepare()
            player.playWhenReady = true
            return true
        }

        override fun onSetSurface(surface: Surface?): Boolean {
            player.setVideoSurface(surface)
            return true
        }

        override fun onSetStreamVolume(volume: Float) {
            player.volume = volume.coerceIn(0f, 1f)
        }

        override fun onSetCaptionEnabled(enabled: Boolean) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, !enabled)
                .build()
        }

        override fun onRelease() {
            player.release()
        }
    }
}
