package es.tarrasquero.iptvandroidtv.tv

import android.content.ContentValues
import android.content.Context
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import es.tarrasquero.iptvandroidtv.data.EpgProgramme
import es.tarrasquero.iptvandroidtv.data.TvChannel

object IptvEpgStore {
    private const val OWN_MARKER = "iptv-android-tv-xmltv"

    fun sync(context: Context, channels: List<TvChannel>, programmes: List<EpgProgramme>): Int {
        val manager = context.getSystemService(TvInputManager::class.java)
            ?: throw IllegalStateException("Android TV no ofrece TvInputManager")
        val input = manager.tvInputList.firstOrNull {
            it.serviceInfo.name == IptvTvInputService::class.java.name &&
                it.serviceInfo.packageName == context.packageName
        } ?: throw IllegalStateException("No se encuentra la entrada IPTV en Android TV")

        val resolver = context.contentResolver
        val channelRows = mutableMapOf<String, Long>()
        resolver.query(
            TvContract.buildChannelsUriForInput(input.id),
            arrayOf(TvContract.Channels._ID, TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA),
            null, null, null
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(TvContract.Channels._ID)
            val dataCol = cursor.getColumnIndexOrThrow(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_DATA)
            while (cursor.moveToNext()) {
                val url = cursor.getBlob(dataCol)?.toString(Charsets.UTF_8).orEmpty()
                if (url.isNotBlank()) channelRows[url] = cursor.getLong(idCol)
            }
        }

        var inserted = 0
        channels.forEach { channel ->
            val channelId = channelRows[channel.url] ?: return@forEach
            val xmltvId = channel.tvgId?.trim().orEmpty()
            if (xmltvId.isBlank()) return@forEach
            val matching = programmes.asSequence()
                .filter { it.channelId == xmltvId }
                .filter { it.endMillis > System.currentTimeMillis() }
                .sortedBy { it.startMillis }
                .take(500)
                .toList()

            val programsUri = TvContract.buildProgramsUriForChannel(channelId)
            val oldIds = mutableListOf<Long>()
            resolver.query(
                programsUri,
                arrayOf(TvContract.Programs._ID, TvContract.Programs.COLUMN_INTERNAL_PROVIDER_DATA),
                null, null, null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(TvContract.Programs._ID)
                val dataCol = cursor.getColumnIndexOrThrow(TvContract.Programs.COLUMN_INTERNAL_PROVIDER_DATA)
                while (cursor.moveToNext()) {
                    val marker = cursor.getBlob(dataCol)?.toString(Charsets.UTF_8).orEmpty()
                    if (marker.startsWith(OWN_MARKER)) oldIds += cursor.getLong(idCol)
                }
            }
            oldIds.forEach { resolver.delete(TvContract.buildProgramUri(it), null, null) }

            matching.forEach { programme ->
                val values = ContentValues().apply {
                    put(TvContract.Programs.COLUMN_CHANNEL_ID, channelId)
                    put(TvContract.Programs.COLUMN_TITLE, programme.title)
                    put(TvContract.Programs.COLUMN_SHORT_DESCRIPTION, programme.description.take(250))
                    put(TvContract.Programs.COLUMN_LONG_DESCRIPTION, programme.description)
                    put(TvContract.Programs.COLUMN_START_TIME_UTC_MILLIS, programme.startMillis)
                    put(TvContract.Programs.COLUMN_END_TIME_UTC_MILLIS, programme.endMillis)
                    put(TvContract.Programs.COLUMN_INTERNAL_PROVIDER_DATA,
                        "$OWN_MARKER|${programme.channelId}|${programme.startMillis}".toByteArray(Charsets.UTF_8))
                }
                if (resolver.insert(TvContract.Programs.CONTENT_URI, values) != null) inserted++
            }
        }
        return inserted
    }
}
