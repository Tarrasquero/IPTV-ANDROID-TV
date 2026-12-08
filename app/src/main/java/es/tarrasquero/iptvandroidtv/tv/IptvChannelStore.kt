package es.tarrasquero.iptvandroidtv.tv

import android.content.ContentValues
import android.content.Context
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import es.tarrasquero.iptvandroidtv.data.TvChannel

object IptvChannelStore {
    fun sync(context: Context, channels: List<TvChannel>): Int {
        if (channels.isEmpty()) return 0
        val inputManager = context.getSystemService(TvInputManager::class.java)
            ?: throw IllegalStateException("Android TV no ofrece TvInputManager")
        val inputInfo = inputManager.tvInputList.firstOrNull {
            it.serviceInfo.name == IptvTvInputService::class.java.name &&
                it.serviceInfo.packageName == context.packageName
        } ?: throw IllegalStateException("Android TV todavía no ha registrado la entrada IPTV")

        val resolver = context.contentResolver
        val existing = linkedMapOf<String, Long>()
        resolver.query(
            TvContract.Channels.CONTENT_URI,
            arrayOf(TvContract.Channels._ID, TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA),
            "${TvContract.Channels.COLUMN_INPUT_ID}=?",
            arrayOf(inputInfo.id),
            null
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(TvContract.Channels._ID)
            val dataColumn = cursor.getColumnIndexOrThrow(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA)
            while (cursor.moveToNext()) {
                val url = cursor.getBlob(dataColumn)?.toString(Charsets.UTF_8).orEmpty()
                if (url.isNotBlank()) existing[url] = cursor.getLong(idColumn)
            }
        }

        val retained = mutableSetOf<String>()
        channels.forEachIndexed { index, channel ->
            val url = channel.url.trim()
            if (url.isBlank() || !retained.add(url)) return@forEachIndexed
            val values = ContentValues().apply {
                put(TvContract.Channels.COLUMN_INPUT_ID, inputInfo.id)
                put(TvContract.Channels.COLUMN_DISPLAY_NAME, channel.name)
                put(TvContract.Channels.COLUMN_DISPLAY_NUMBER, (index + 1).toString())
                put(TvContract.Channels.COLUMN_SERVICE_TYPE, TvContract.Channels.SERVICE_TYPE_AUDIO_VIDEO)
                put(TvContract.Channels.COLUMN_TYPE, TvContract.Channels.TYPE_OTHER)
                put(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA, url.toByteArray(Charsets.UTF_8))
            }
            val oldId = existing[url]
            if (oldId != null) {
                resolver.update(TvContract.buildChannelUri(oldId), values, null, null)
            } else {
                resolver.insert(TvContract.Channels.CONTENT_URI, values)
            }
        }

        existing.forEach { (url, id) ->
            if (url !in retained) resolver.delete(TvContract.buildChannelUri(id), null, null)
        }
        return retained.size
    }

    fun getStreamUrl(context: Context, channelId: Long): String? =
        context.contentResolver.query(
            TvContract.buildChannelUri(channelId),
            arrayOf(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA),
            null, null, null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) null
            else cursor.getBlob(0)?.toString(Charsets.UTF_8)
        }
}
