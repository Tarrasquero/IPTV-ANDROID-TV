package es.tarrasquero.iptvandroidtv.tv

import android.media.tv.TvInputManager
import android.media.tv.TvInputService
import android.net.Uri
import android.util.Log
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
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
                    Log.e(TAG, "Error reproduciendo IPTV: ${error.errorCodeName}", error)
                    notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN)
                }
            })
        }

        override fun onTune(channelUri: Uri): Boolean {
            notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING)
            val channelId = channelUri.lastPathSegment?.toLongOrNull() ?: return false
            val streamUrl = IptvChannelStore.getStreamUrl(this@IptvTvInputService, channelId)
                ?: return false

            val lowerUrl = streamUrl.substringBefore('?').lowercase()
            val mimeType = when {
                streamUrl.startsWith("rtsp://", ignoreCase = true) -> MimeTypes.APPLICATION_RTSP
                lowerUrl.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
                lowerUrl.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
                else -> null // TS, MP4 y otros formatos progresivos: detección automática.
            }

            player.stop()
            player.clearMediaItems()
            val item = MediaItem.Builder()
                .setUri(streamUrl)
                .apply { if (mimeType != null) setMimeType(mimeType) }
                .build()
            player.setMediaItem(item)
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

    private companion object {
        const val TAG = "IptvTvInputService"
    }
}
