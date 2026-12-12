package es.tarrasquero.iptvandroidtv.tv

import android.content.ContentValues
import android.content.Context
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import es.tarrasquero.iptvandroidtv.data.EpgProgramme
import es.tarrasquero.iptvandroidtv.data.TvChannel
import java.text.Normalizer
import java.util.Locale

data class EpgSyncResult(
    val insertedProgrammes: Int,
    val matchedChannels: Int,
    val unmatchedChannels: Int
)

object IptvEpgStore {
    private const val OWN_MARKER = "iptv-android-tv-xmltv"
    private val NON_ALPHANUMERIC = Regex("[^a-z0-9]")

    fun sync(context: Context, channels: List<TvChannel>, programmes: List<EpgProgramme>, onProgress: (Int, Int) -> Unit = { _, _ -> }): EpgSyncResult {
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

        // Indexa la guía una sola vez; evita recorrer todos los programas por cada canal.
        val programmesById = HashMap<String, MutableList<EpgProgramme>>()
        val programmesByName = HashMap<String, MutableList<EpgProgramme>>()
        programmes.forEach { programme ->
            val id = normalize(programme.channelId)
            if (id.isNotBlank()) programmesById.getOrPut(id) { mutableListOf() }.add(programme)
            programme.channelNames.asSequence()
                .map(::normalize)
                .filter { it.isNotBlank() }
                .distinct()
                .forEach { name -> programmesByName.getOrPut(name) { mutableListOf() }.add(programme) }
        }

        val now = System.currentTimeMillis()
        var inserted = 0
        var matchedChannels = 0
        var unmatchedChannels = 0

        channels.forEachIndexed { index, channel ->
            val channelId = channelRows[channel.url.trim()] ?: run {
                onProgress(index + 1, channels.size)
                return@forEachIndexed
            }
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
            val xmltvId = normalize(channel.tvgId.orEmpty())
            val channelNames = listOf(channel.name, channel.tvgName.orEmpty())
                .asSequence().map(::normalize).filter { it.isNotBlank() }.toSet()

            val candidates = LinkedHashMap<String, EpgProgramme>()
            programmesById[xmltvId]?.forEach { programme ->
                candidates[programmeKey(programme)] = programme
            }
            channelNames.forEach { name ->
                programmesByName[name]?.forEach { programme ->
                    candidates[programmeKey(programme)] = programme
                }
            }

            val matching = candidates.values.asSequence()
                .filter { it.endMillis > now }
                .sortedBy { it.startMillis }
                .take(500)
                .toList()

            if (matching.isEmpty()) {
                unmatchedChannels++
                onProgress(index + 1, channels.size)
                return@forEachIndexed
            }
            matchedChannels++

            // Solo sustituye la guía anterior cuando esta fuente sí aporta programación
            // coincidente; así un XMLTV parcial o sin coincidencias no vacía la guía válida.
            oldIds.forEach { resolver.delete(TvContract.buildProgramUri(it), null, null) }

            val values = matching.map { programme ->
                ContentValues().apply {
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
            }.toTypedArray()
            inserted += resolver.bulkInsert(TvContract.Programs.CONTENT_URI, values)
            onProgress(index + 1, channels.size)
        }
        return EpgSyncResult(inserted, matchedChannels, unmatchedChannels)
    }

    private fun programmeKey(programme: EpgProgramme): String =
        programme.channelId + "|" + programme.startMillis + "|" + programme.title

    private fun normalize(value: String): String {
        val noMarks = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return noMarks.lowercase(Locale.ROOT).replace(NON_ALPHANUMERIC, "")
    }
}
