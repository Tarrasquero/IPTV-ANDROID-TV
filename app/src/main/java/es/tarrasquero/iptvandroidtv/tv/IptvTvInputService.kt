package es.tarrasquero.iptvandroidtv.tv

import android.media.tv.TvInputManager
import android.media.tv.TvInputService
import android.media.tv.TvTrackInfo
import android.net.Uri
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DefaultHttpDataSource
import es.tarrasquero.iptvandroidtv.PlaybackLog
import es.tarrasquero.iptvandroidtv.PlaybackSettings

@OptIn(UnstableApi::class)
class IptvTvInputService : TvInputService() {
    override fun onCreateSession(inputId: String): Session = IptvSession()

    private inner class IptvSession : Session(this@IptvTvInputService) {
        private val settings = PlaybackSettings.load(this@IptvTvInputService)
        private val loadControl = DefaultLoadControl.Builder().apply {
            when (settings.bufferProfile) {
                "low" -> setBufferDurationsMs(8000, 20000, 1000, 2500)
                "high" -> setBufferDurationsMs(30000, 60000, 2500, 6000)
                else -> setBufferDurationsMs(15000, 30000, 1500, 4000)
            }
        }.build()
        private val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(settings.userAgent.ifBlank { "IPTV-Android-TV/0.6" })
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(mapOf("Accept" to "*/*", "Connection" to "keep-alive"))
        private val mediaSourceFactory = DefaultMediaSourceFactory(httpFactory, DefaultExtractorsFactory())
        private val renderersFactory = DefaultRenderersFactory(this@IptvTvInputService)
            .setEnableDecoderFallback(settings.decoderFallback)
        private val player = ExoPlayer.Builder(this@IptvTvInputService, renderersFactory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()

        init {
            PlaybackLog.add(this@IptvTvInputService, "INFO", TAG,
                "Sesión creada; búfer=${settings.bufferProfile}, fallback=${settings.decoderFallback}")
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    val state = when (playbackState) {
                        Player.STATE_IDLE -> "IDLE"
                        Player.STATE_BUFFERING -> "BUFFERING"
                        Player.STATE_READY -> "READY"
                        Player.STATE_ENDED -> "ENDED"
                        else -> playbackState.toString()
                    }
                    PlaybackLog.add(this@IptvTvInputService, "INFO", TAG, "Estado: $state")
                    if (playbackState == Player.STATE_READY) notifyVideoAvailable()
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    val width = videoSize.width
                    val height = videoSize.height
                    if (width > 0 && height > 0) {
                        val trackId = "iptv-video-" + width + "x" + height
                        val videoTrack = TvTrackInfo.Builder(TvTrackInfo.TYPE_VIDEO, trackId)
                            .setVideoWidth(width)
                            .setVideoHeight(height)
                            .build()
                        // Publica la resolución real al anfitrión Android TV para que
                        // pueda consultarse desde la información/pistas del canal.
                        notifyTracksChanged(listOf(videoTrack))
                        notifyTrackSelected(TvTrackInfo.TYPE_VIDEO, trackId)
                        PlaybackLog.add(this@IptvTvInputService, "INFO", TAG,
                            "Resolución de vídeo real: " + width + "x" + height)
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    val detail = "Error ${error.errorCodeName} (${error.errorCode}): ${error.message}"
                    PlaybackLog.add(this@IptvTvInputService, "ERROR", TAG, detail)
                    android.util.Log.e(TAG, detail, error)
                    notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN)
                }
            })
        }

        override fun onTune(channelUri: Uri): Boolean {
            notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING)
            val channelId = channelUri.lastPathSegment?.toLongOrNull()
            if (channelId == null) {
                PlaybackLog.add(this@IptvTvInputService, "ERROR", TAG, "URI de canal no válida: $channelUri")
                return false
            }
            val streamUrl = IptvChannelStore.getStreamUrl(this@IptvTvInputService, channelId)
            if (streamUrl.isNullOrBlank()) {
                PlaybackLog.add(this@IptvTvInputService, "ERROR", TAG, "No se encontró URL para channelId=$channelId")
                return false
            }

            val cleanUrl = streamUrl.substringBefore('#')
            val lowerUrl = cleanUrl.substringBefore('?').lowercase()
            val mimeType = when {
                cleanUrl.startsWith("rtsp://", true) -> MimeTypes.APPLICATION_RTSP
                lowerUrl.endsWith(".m3u8") || lowerUrl.contains(".m3u8/") -> MimeTypes.APPLICATION_M3U8
                lowerUrl.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
                else -> null
            }
            val mimeLabel = mimeType ?: "automático"
            PlaybackLog.add(this@IptvTvInputService, "INFO", TAG,
                "Sintonizando canal=${channelId}, protocolo=${Uri.parse(cleanUrl).scheme}, mime=$mimeLabel")

            player.stop()
            player.clearMediaItems()
            val item = MediaItem.Builder().setUri(cleanUrl)
                .apply { if (mimeType != null) setMimeType(mimeType) }
                .build()

            val trackBuilder = player.trackSelectionParameters.buildUpon()
            val preferredVideoMime = when (settings.preferredVideo) {
                "h264" -> "video/avc"
                "hevc" -> "video/hevc"
                "vp9" -> "video/x-vnd.on2.vp9"
                "av1" -> "video/av01"
                "mpeg2" -> "video/mpeg2"
                "mpeg4" -> "video/mp4v-es"
                "h263" -> "video/3gpp"
                else -> ""
            }
            trackBuilder.setPreferredVideoMimeType(preferredVideoMime)
            when (settings.preferredAudio) {
                "aac" -> trackBuilder.setPreferredAudioMimeType(MimeTypes.AUDIO_AAC)
                "ac3" -> trackBuilder.setPreferredAudioMimeType(MimeTypes.AUDIO_AC3)
                else -> trackBuilder.setPreferredAudioMimeType("")
            }
            player.trackSelectionParameters = trackBuilder.build()
            player.setMediaItem(item)
            player.prepare()
            player.playWhenReady = true
            return true
        }

        override fun onSetSurface(surface: Surface?): Boolean {
            PlaybackLog.add(this@IptvTvInputService, "INFO", TAG,
                if (surface == null) "Superficie de vídeo retirada" else "Superficie de vídeo conectada")
            player.setVideoSurface(surface)
            return true
        }

        override fun onSetStreamVolume(volume: Float) { player.volume = volume.coerceIn(0f, 1f) }

        override fun onSetCaptionEnabled(enabled: Boolean) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !enabled).build()
        }

        override fun onRelease() {
            PlaybackLog.add(this@IptvTvInputService, "INFO", TAG, "Sesión liberada")
            player.release()
        }
    }

    private companion object { const val TAG = "IptvTvInputService" }
}
