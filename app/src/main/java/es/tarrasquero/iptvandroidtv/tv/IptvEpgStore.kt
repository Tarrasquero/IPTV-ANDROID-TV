package es.tarrasquero.iptvandroidtv.tv

import android.content.ContentValues
import android.content.Context
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import es.tarrasquero.iptvandroidtv.data.EpgProgramme
import es.tarrasquero.iptvandroidtv.data.TvChannel

data class EpgSyncResult(
    val insertedProgrammes: Int,
    val matchedChannels: Int,
    val unmatchedChannels: Int
)

object IptvEpgStore {
    private const val OWN_MARKER = "iptv-android-tv-xmltv"

    fun sync(context: Context, channels: List<TvChannel>, programmes: List<EpgProgramme>): EpgSyncResult {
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
                val url = cursor.getBlob(dataCol)?.toString(Charsets.UTF_8)?.trim().orEmpty()
                if (url.isNotBlank()) channelRows[url] = cursor.getLong(idCol)
            }
        }

        val now = System.currentTimeMillis()
        var inserted = 0
        var matchedChannels = 0
        var unmatchedChannels = 0

        channels.forEach { channel ->
            val channelId = channelRows[channel.url.trim()] ?: return@forEach
            val programsUri = TvContract.buildProgramsUriForChannel(channelId)

            // Borra únicamente programas importados por esta aplicación,
            // incluso si el usuario ha quitado o cambiado el tvg-id del canal.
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

            val xmltvId = normalize(channel.tvgId.orEmpty())
            val channelNames = listOf(channel.name, channel.tvgName.orEmpty())
                .map { normalize(it) }.filter { it.isNotBlank() }.toSet()
            val matching = programmes.asSequence()
                .filter { programme ->
                    val idMatches = xmltvId.isNotBlank() && normalize(programme.channelId) == xmltvId
                    val names = programme.channelNames.map { normalize(it) }.filter { it.isNotBlank() }.toSet()
                    idMatches || (channelNames.isNotEmpty() && names.any { it in channelNames })
                }
                .filter { it.endMillis > now }
                .sortedBy { it.startMillis }
                .take(500)
                .toList()

            if (matching.isEmpty()) {
                unmatchedChannels++
                return@forEach
            }
            matchedChannels++

            matching.forEach { programme ->
                val values = ContentValues().apply {
                    put(TvContract.Programs.COLUMN_CHANNEL_ID, channelId)
                    put(TvContract.Programs.COLUMN_TITLE, programme.title)
                    put(TvContract.Programs.COLUMN_SHORT_DESCRIPTION, programme.description.take(250))
                    put(TvContract.Programs.COLUMN_LONG_DESCRIPTION, programme.description)
                    put(TvContract.Programs.COLUMN_START_TIME_UTC_MILLIS, programme.startMillis)
                    put(TvContract.Programs.COLUMN_END_TIME_UTC_MILLIS, programme.endMillis)
                    put(
                        TvContract.Programs.COLUMN_INTERNAL_PROVIDER_DATA,
                        "$OWN_MARKER|${programme.channelId}|${programme.startMillis}".toByteArray(Charsets.UTF_8)
                    )
                }
                if (resolver.insert(TvContract.Programs.CONTENT_URI, values) != null) inserted++
            }
        }
        return EpgSyncResult(inserted, matchedChannels, unmatchedChannels)
    }

    private fun normalize(value: String): String {
        val noMarks = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return noMarks.lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
    }
}
