package es.tarrasquero.iptvandroidtv.tv

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import es.tarrasquero.iptvandroidtv.data.TvChannel
import java.net.HttpURLConnection
import java.net.URL

object IptvChannelStore {
    private const val DUPLICATE_MARKER = "\n#iptv-entry="

    fun sync(context: Context, channels: List<TvChannel>, preserveExistingChannels: Boolean = false): Int {
        val inputManager = context.getSystemService(TvInputManager::class.java)
            ?: throw IllegalStateException("Android TV no ofrece TvInputManager")
        val inputInfo = inputManager.tvInputList.firstOrNull {
            it.serviceInfo.name == IptvTvInputService::class.java.name &&
                it.serviceInfo.packageName == context.packageName
        } ?: throw IllegalStateException("Android TV todavía no ha registrado la entrada IPTV")

        val resolver = context.contentResolver
        val inputChannelsUri = TvContract.buildChannelsUriForInput(inputInfo.id)
        val existing = linkedMapOf<String, Long>()

        resolver.query(
            inputChannelsUri,
            arrayOf(TvContract.Channels._ID, TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA),
            null, null, null
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(TvContract.Channels._ID)
            val dataColumn = cursor.getColumnIndexOrThrow(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA)
            while (cursor.moveToNext()) {
                val url = cursor.getBlob(dataColumn)?.toString(Charsets.UTF_8).orEmpty()
                if (url.isNotBlank()) existing[url] = cursor.getLong(idColumn)
            }
        }

        val retained = mutableSetOf<String>()
        val occurrences = mutableMapOf<String, Int>()
        channels.forEachIndexed { index, channel ->
            val streamUrl = channel.url.trim()
            if (streamUrl.isBlank()) return@forEachIndexed
            val occurrence = (occurrences[streamUrl] ?: 0) + 1
            occurrences[streamUrl] = occurrence
            // Store a unique private provider key per occurrence while keeping the
            // actual playback URL recoverable and unchanged.
            val url = if (occurrence == 1) streamUrl else streamUrl + DUPLICATE_MARKER + occurrence
            retained.add(url)
            val values = ContentValues().apply {
                put(TvContract.Channels.COLUMN_INPUT_ID, inputInfo.id)
                put(TvContract.Channels.COLUMN_DISPLAY_NAME, channel.name)
                put(TvContract.Channels.COLUMN_DISPLAY_NUMBER, (index + 1).toString())
                put(TvContract.Channels.COLUMN_SERVICE_TYPE, TvContract.Channels.SERVICE_TYPE_AUDIO_VIDEO)
                put(TvContract.Channels.COLUMN_TYPE, TvContract.Channels.TYPE_OTHER)
                put(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA, url.toByteArray(Charsets.UTF_8))
            }
            val channelId = existing[url] ?: run {
                val inserted = resolver.insert(TvContract.Channels.CONTENT_URI, values)
                    ?: throw IllegalStateException("Android TV no devolvió la URI del canal: ${channel.name}")
                inserted.lastPathSegment?.toLongOrNull()
                    ?: throw IllegalStateException("Android TV devolvió un identificador de canal no válido")
            }
            if (existing[url] != null) {
                resolver.update(TvContract.buildChannelUri(channelId), values, null, null)
            } else {
                existing[url] = channelId
            }
            channel.logo?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                ?.let { saveLogo(context, channelId, it) }
        }

        if (!preserveExistingChannels) {
            existing.forEach { (url, id) ->
                if (url !in retained && id > 0L) {
                    resolver.delete(TvContract.buildChannelUri(id), null, null)
                }
            }
        }
        return retained.size
    }

    private fun saveLogo(context: Context, channelId: Long, logoUrl: String) {
        try {
            val connection = (URL(logoUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 10000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "IPTV-Android-TV/0.5")
            }
            try {
                if (connection.responseCode !in 200..299) return
                val bitmap = connection.inputStream.use { BitmapFactory.decodeStream(it) } ?: return
                try {
                    context.contentResolver.openOutputStream(TvContract.buildChannelLogoUri(channelId), "w")
                        ?.use { output -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, output) }
                } finally {
                    bitmap.recycle()
                }
            } finally {
                connection.disconnect()
            }
        } catch (_: Exception) {
            // Un logo inaccesible no debe impedir publicar ni reproducir el canal.
        }
    }

    fun getStreamUrl(context: Context, channelId: Long): String? =
        context.contentResolver.query(
            TvContract.buildChannelUri(channelId),
            arrayOf(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA),
            null, null, null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) null
            else cursor.getBlob(0)?.toString(Charsets.UTF_8)
                ?.substringBefore(DUPLICATE_MARKER)
        }
}
