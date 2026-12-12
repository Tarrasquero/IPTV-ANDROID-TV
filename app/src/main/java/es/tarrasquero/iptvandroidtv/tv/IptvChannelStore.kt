package es.tarrasquero.iptvandroidtv.tv

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import es.tarrasquero.iptvandroidtv.data.AceStreamUrl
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
        // Older versions encoded repeated URLs with a private marker. Collapse those
        // persisted rows by their real stream URL before synchronizing the new lineup.
        val existing = linkedMapOf<String, Long>()
        val duplicateChannelIds = mutableListOf<Long>()

        resolver.query(
            inputChannelsUri,
            arrayOf(TvContract.Channels._ID, TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA),
            null, null, null
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(TvContract.Channels._ID)
            val dataColumn = cursor.getColumnIndexOrThrow(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val storedValue = cursor.getBlob(dataColumn)?.toString(Charsets.UTF_8).orEmpty()
                val streamUrl = storedValue.substringBefore(DUPLICATE_MARKER).trim()
                if (streamUrl.isBlank()) continue
                // AceStream links with the same infohash are the same channel even
                // when the engine IP changes. Keep one provider row for that identity.
                val identity = AceStreamUrl.identityKey(streamUrl)
                if (existing.containsKey(identity)) {
                    duplicateChannelIds += id
                } else {
                    existing[identity] = id
                }
            }
        }

        // Remove legacy duplicates even during a partial refresh. The preservation
        // option protects old, distinct channels; it must never preserve duplicates.
        duplicateChannelIds.forEach { id ->
            if (id > 0L) resolver.delete(TvContract.buildChannelUri(id), null, null)
        }

        val uniqueChannels = channels.filter { it.url.isNotBlank() }
            .distinctBy { AceStreamUrl.identityKey(it.url.trim()) }
        val retained = mutableSetOf<String>()
        uniqueChannels.forEachIndexed { index, channel ->
            val streamUrl = channel.url.trim()
            val identity = AceStreamUrl.identityKey(streamUrl)
            retained.add(identity)
            val values = ContentValues().apply {
                put(TvContract.Channels.COLUMN_INPUT_ID, inputInfo.id)
                put(TvContract.Channels.COLUMN_DISPLAY_NAME, channel.name)
                put(TvContract.Channels.COLUMN_DISPLAY_NUMBER, (index + 1).toString())
                put(TvContract.Channels.COLUMN_SERVICE_TYPE, TvContract.Channels.SERVICE_TYPE_AUDIO_VIDEO)
                put(TvContract.Channels.COLUMN_TYPE, TvContract.Channels.TYPE_OTHER)
                // Store only the real URL; no synthetic duplicate suffix is needed.
                put(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA, streamUrl.toByteArray(Charsets.UTF_8))
            }
            val channelId = existing[identity] ?: run {
                val inserted = resolver.insert(TvContract.Channels.CONTENT_URI, values)
                    ?: throw IllegalStateException("Android TV no devolvió la URI del canal: ${channel.name}")
                inserted.lastPathSegment?.toLongOrNull()
                    ?: throw IllegalStateException("Android TV devolvió un identificador de canal no válido")
            }
            if (existing[identity] != null) {
                resolver.update(TvContract.buildChannelUri(channelId), values, null, null)
            } else {
                existing[identity] = channelId
            }
            channel.logo?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                ?.let { saveLogo(context, channelId, it) }
        }

        if (!preserveExistingChannels) {
            existing.forEach { (identity, id) ->
                if (identity !in retained && id > 0L) {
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
