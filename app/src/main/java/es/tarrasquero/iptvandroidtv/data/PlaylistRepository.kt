package es.tarrasquero.iptvandroidtv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

object PlaylistRepository {
    private const val PREFS = "iptv_playlist_store"
    private const val SOURCES_KEY = "sources"
    private const val MAX_PLAYLIST_BYTES = 12 * 1024 * 1024

    fun loadSources(context: Context): List<PlaylistSource> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(SOURCES_KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                PlaylistSource(
                    id = item.optString("id"),
                    name = item.optString("name"),
                    url = item.optString("url"),
                    enabled = item.optBoolean("enabled", true)
                ).takeIf { it.id.isNotBlank() && it.url.isNotBlank() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveSources(context: Context, sources: List<PlaylistSource>) {
        val array = JSONArray()
        sources.forEach { source ->
            array.put(JSONObject().apply {
                put("id", source.id)
                put("name", source.name)
                put("url", source.url)
                put("enabled", source.enabled)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(SOURCES_KEY, array.toString())
            .apply()
    }

    fun createSource(name: String, url: String): PlaylistSource =
        PlaylistSource(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "Lista IPTV" },
            url = url.trim(),
            enabled = true
        )

    @Throws(Exception::class)
    fun downloadChannels(source: PlaylistSource, settings: es.tarrasquero.iptvandroidtv.PlaybackSettings = es.tarrasquero.iptvandroidtv.PlaybackSettings()): List<TvChannel> {
        val parsedUrl = URL(source.url)
        require(parsedUrl.protocol == "http" || parsedUrl.protocol == "https") {
            "La dirección debe comenzar por http:// o https://"
        }

        val connection = (parsedUrl.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "IPTV-Android-TV/0.1")
            instanceFollowRedirects = true
        }

        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("El servidor respondió con HTTP $code")
            }

            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val output = StringBuilder()
                var total = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    total += line.length
                    if (total > MAX_PLAYLIST_BYTES) {
                        throw IllegalStateException("La lista supera el límite de tamaño permitido")
                    }
                    output.append(line).append('\n')
                }
                output.toString().removePrefix("\uFEFF")
            }

            return parsePlaylistText(text, settings)
        } finally {
            connection.disconnect()
        }
    }

    fun parsePlaylistText(text: String, settings: es.tarrasquero.iptvandroidtv.PlaybackSettings = es.tarrasquero.iptvandroidtv.PlaybackSettings()): List<TvChannel> {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_PLAYLIST_BYTES) {
            "La lista supera el límite de tamaño permitido"
        }
        require(text.contains("#EXTM3U", ignoreCase = true)) {
            "La dirección no parece contener una lista M3U válida"
        }
        return M3uParser.parse(text.removePrefix("\uFEFF")).map { channel ->
            channel.copy(url = AceStreamUrl.resolve(channel.url, settings))
        }
    }

    // A stream URL identifies a channel entry across merged playlists. Keep the first
    // occurrence and preserve its metadata; same-name channels with different URLs remain.
    fun mergeChannels(channelGroups: List<List<TvChannel>>): List<TvChannel> {
        val seenUrls = mutableSetOf<String>()
        return channelGroups.flatten().filter { channel ->
            val key = channel.url.trim()
            key.isNotBlank() && seenUrls.add(key)
        }
    }
}
