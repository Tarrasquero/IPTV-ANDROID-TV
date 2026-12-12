package es.tarrasquero.iptvandroidtv.data

import android.content.Context
import android.net.Uri
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.io.PushbackInputStream
import java.io.FilterInputStream
import java.io.InputStream
import android.provider.OpenableColumns
import java.text.ParsePosition
import java.util.zip.GZIPInputStream
import java.util.UUID

data class EpgSource(
    val id: String,
    val name: String,
    val location: String,
    val isLocal: Boolean
)

data class EpgProgramme(
    val channelId: String,
    val title: String,
    val description: String,
    val startMillis: Long,
    val endMillis: Long,
    val channelNames: List<String> = emptyList()
)

data class ChannelOverride(val name: String, val tvgId: String)

object EpgRepository {
    private const val PREFS = "iptv_epg_store"
    private const val SOURCES_KEY = "sources"
    private const val OVERRIDES_KEY = "channel_overrides"
    private const val DEFAULT_EPG_URL = "https://raw.githubusercontent.com/davidmuma/EPG_dobleM/master/guiatv.xml"

    /** Añade Doble M solo en la primera ejecución; respeta si el usuario vacía sus fuentes. */
    fun ensureDefaultSource(context: Context): List<EpgSource> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(SOURCES_KEY)) return loadSources(context)
        val defaults = listOf(createUrlSource("Doble M EPG", DEFAULT_EPG_URL))
        saveSources(context, defaults)
        return defaults
    }
    private val dateFormats = ThreadLocal.withInitial {
        listOf("yyyyMMddHHmmss Z", "yyyyMMddHHmm Z", "yyyyMMddHHmmss").map { pattern ->
            SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
        }
    }

    fun loadSources(context: Context): List<EpgSource> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(SOURCES_KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                EpgSource(
                    item.optString("id"),
                    item.optString("name"),
                    item.optString("location"),
                    item.optBoolean("local")
                ).takeIf { it.id.isNotBlank() && it.location.isNotBlank() }
            }
        } catch (_: Exception) { emptyList() }
    }

    fun saveSources(context: Context, sources: List<EpgSource>) {
        val array = JSONArray()
        sources.forEach { source ->
            array.put(JSONObject().apply {
                put("id", source.id)
                put("name", source.name)
                put("location", source.location)
                put("local", source.isLocal)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(SOURCES_KEY, array.toString()).apply()
    }

    fun createUrlSource(name: String, url: String) = EpgSource(
        UUID.randomUUID().toString(), name.ifBlank { "EPG por URL" }, url.trim(), false
    )

    fun createLocalSource(context: Context, uri: Uri, displayName: String): EpgSource {
        context.contentResolver.takePersistableUriPermission(
            uri,
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
        return EpgSource(UUID.randomUUID().toString(), displayName, uri.toString(), true)
    }

    fun loadOverrides(context: Context): Map<String, ChannelOverride> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(OVERRIDES_KEY, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            buildMap {
                json.keys().forEach { key ->
                    val item = json.optJSONObject(key) ?: return@forEach
                    put(key, ChannelOverride(item.optString("name"), item.optString("tvgId")))
                }
            }
        } catch (_: Exception) { emptyMap() }
    }

    fun saveOverride(context: Context, url: String, override: ChannelOverride) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val json = try { JSONObject(prefs.getString(OVERRIDES_KEY, "{}")) } catch (_: Exception) { JSONObject() }
        val value = JSONObject().apply {
            put("name", override.name)
            put("tvgId", override.tvgId)
        }
        json.put(url, value)
        json.put(AceStreamUrl.identityKey(url), value)
        prefs.edit().putString(OVERRIDES_KEY, json.toString()).apply()
    }

    fun migrateOverride(context: Context, oldUrl: String, newUrl: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val json = try { JSONObject(prefs.getString(OVERRIDES_KEY, "{}")) } catch (_: Exception) { JSONObject() }
        val oldIdentity = AceStreamUrl.identityKey(oldUrl)
        val override = json.optJSONObject(oldUrl) ?: json.optJSONObject(oldIdentity)
            ?: json.keys().asSequence().mapNotNull { key ->
                if (AceStreamUrl.identityKey(key) == oldIdentity) json.optJSONObject(key) else null
            }.firstOrNull()
        if (override != null) {
            json.put(newUrl, override)
            json.put(AceStreamUrl.identityKey(newUrl), override)
            prefs.edit().putString(OVERRIDES_KEY, json.toString()).apply()
        }
    }

    fun applyOverrides(context: Context, channels: List<TvChannel>): List<TvChannel> {
        val overrides = loadOverrides(context)
        return channels.map { channel ->
            val identity = AceStreamUrl.identityKey(channel.url)
            val custom = overrides[channel.url] ?: overrides[identity]
                ?: overrides.entries.firstOrNull { AceStreamUrl.identityKey(it.key) == identity }?.value
                ?: return@map channel
            channel.copy(
                name = custom.name.ifBlank { channel.name },
                tvgId = custom.tvgId.ifBlank { channel.tvgId }
            )
        }
    }

    @Throws(Exception::class)
    fun readProgrammes(context: Context, sources: List<EpgSource>, onProgress: (String, Int) -> Unit = { _, _ -> }): List<EpgProgramme> {
        val all = mutableListOf<EpgProgramme>()
        val errors = mutableListOf<String>()
        sources.forEachIndexed { sourceIndex, source ->
            try {
                onProgress("Preparando " + source.name, (sourceIndex * 100) / sources.size.coerceAtLeast(1))
                val programmes = if (source.isLocal) {
                    val uri = Uri.parse(source.location)
                    val totalBytes = querySize(context, uri)
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        parseXmltv(stream, totalBytes) { percent ->
                            if (percent < 0) onProgress("Leyendo XMLTV de " + source.name, -1)
                            else {
                                val overall = ((sourceIndex + percent / 100.0) * 100 / sources.size).toInt().coerceIn(0, 99)
                                onProgress("Leyendo " + source.name, overall)
                            }
                        }
                    } ?: throw IllegalStateException("No se pudo abrir el archivo")
                } else {
                    val connection = (URL(source.location).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000
                        readTimeout = 25000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "IPTV-Android-TV/0.5")
                    }
                    try {
                        if (connection.responseCode !in 200..299) {
                            throw IllegalStateException("HTTP ${connection.responseCode}")
                        }
                        val totalBytes = connection.contentLength.toLong()
                        connection.inputStream.use { stream ->
                            parseXmltv(stream, totalBytes) { percent ->
                                if (percent < 0) onProgress("Leyendo XMLTV de " + source.name, -1)
                                else {
                                    val overall = ((sourceIndex + percent / 100.0) * 100 / sources.size).toInt().coerceIn(0, 99)
                                    onProgress("Descargando y leyendo " + source.name, overall)
                                }
                            }
                        }
                    } finally { connection.disconnect() }
                }
                all += programmes
                onProgress("Fuente " + (sourceIndex + 1) + " de " + sources.size + " procesada", (((sourceIndex + 1) * 100) / sources.size).coerceIn(0, 100))
            } catch (e: Exception) {
                errors += "${source.name}: ${e.message ?: "error leyendo EPG"}"
            }
        }
        if (all.isEmpty() && errors.isNotEmpty()) throw IllegalStateException(errors.joinToString(" | "))
        return all.distinctBy { "${it.channelId}|${it.startMillis}|${it.title}" }
    }

    private fun querySize(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0).takeIf { it > 0L } ?: -1L else -1L
            } ?: -1L
        } catch (_: Exception) { -1L }
    }

    private class ProgressInputStream(
        input: InputStream,
        private val totalBytes: Long,
        private val onProgress: (Int) -> Unit
    ) : FilterInputStream(input) {
        private var bytesRead = 0L
        private var lastReported = -1
        override fun read(): Int {
            val value = super.read()
            if (value >= 0) report(1)
            return value
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = super.read(buffer, offset, length)
            if (count > 0) report(count)
            return count
        }
        private fun report(count: Int) {
            bytesRead += count
            if (totalBytes > 0L) {
                val percent = ((bytesRead * 100L) / totalBytes).toInt().coerceIn(0, 99)
                if (percent != lastReported) { lastReported = percent; onProgress(percent) }
            }
        }
    }

    private fun parseXmltv(input: InputStream, totalBytes: Long = -1L, onProgress: (Int) -> Unit = {}): List<EpgProgramme> {
        val progressInput = ProgressInputStream(input, totalBytes, onProgress)
        val probe = PushbackInputStream(progressInput, 2)
        val signature = ByteArray(2)
        val read = probe.read(signature)
        if (read > 0) probe.unread(signature, 0, read)
        val xmlStream = if (read == 2 && signature[0] == 0x1f.toByte() && signature[1] == 0x8b.toByte()) {
            GZIPInputStream(probe)
        } else probe
        val parser = Xml.newPullParser()
        parser.setInput(xmlStream, "UTF-8")
        val result = mutableListOf<EpgProgramme>()
        var event = parser.eventType
        var channel = ""
        var xmltvChannel = ""
        val xmltvNames = mutableListOf<String>()
        val channelNamesById = mutableMapOf<String, List<String>>()
        var start = 0L
        var end = 0L
        var title = ""
        var desc = ""
        var lastProgressCount = 0
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "channel" -> {
                        xmltvChannel = parser.getAttributeValue(null, "id").orEmpty()
                        xmltvNames.clear()
                    }
                    "display-name" -> if (xmltvChannel.isNotBlank()) {
                        val displayName = parser.nextText().trim()
                        if (displayName.isNotBlank()) xmltvNames += displayName
                    }
                    "programme" -> {
                        channel = parser.getAttributeValue(null, "channel").orEmpty()
                        start = parseXmltvDate(parser.getAttributeValue(null, "start"))
                        end = parseXmltvDate(parser.getAttributeValue(null, "stop"))
                        title = ""
                        desc = ""
                    }
                    "title" -> if (channel.isNotBlank()) title = parser.nextText().trim()
                    "desc" -> if (channel.isNotBlank()) desc = parser.nextText().trim()
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "channel" -> {
                        if (xmltvChannel.isNotBlank()) channelNamesById[xmltvChannel] = xmltvNames.toList()
                        xmltvChannel = ""
                    }
                    "programme" -> {
                        if (channel.isNotBlank() && title.isNotBlank() && start > 0L && end > start) {
                            result += EpgProgramme(channel, title, desc, start, end, channelNamesById[channel].orEmpty())
                        }
                        channel = ""
                        if (totalBytes <= 0L && result.size >= lastProgressCount + 500) {
                            lastProgressCount = result.size
                            onProgress(-1)
                        }
                        if (result.size >= 30000) return result
                    }
                }
            }
            event = parser.next()
        }
        return result
    }

    private fun parseXmltvDate(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        val trimmed = value.trim()
        val position = ParsePosition(0)
        for (formatter in dateFormats.get()) {
            position.index = 0
            position.errorIndex = -1
            val parsed = formatter.parse(trimmed, position)
            if (parsed != null && position.index == trimmed.length) return parsed.time
        }
        return 0L
    }
}
