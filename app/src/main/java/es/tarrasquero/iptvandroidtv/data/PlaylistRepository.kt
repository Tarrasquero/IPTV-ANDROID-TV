package es.tarrasquero.iptvandroidtv.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

object PlaylistRepository {
    private const val PREFS = "iptv_playlist_store"
    private const val SOURCES_KEY = "sources"
    private const val MAX_PLAYLIST_BYTES = 12 * 1024 * 1024
    private const val MAX_CRAWL_PAGES = 80
    private const val MAX_CRAWL_DEPTH = 5
    private const val DEFAULT_SOURCE_URL = "http://100.100.122.18:8090/"
    private val playlistExtensions = setOf("m3u", "m3u8", "pls", "xspf", "asx", "wpl", "txt", "json")

    fun ensureDefaultSource(context: Context): List<PlaylistSource> {
        val current = loadSources(context).toMutableList()
        val base = URL(DEFAULT_SOURCE_URL)
        val matching = current.indexOfFirst { item ->
            runCatching {
                val url = URL(item.url)
                url.host.equals(base.host, true) && url.port == base.port
            }.getOrDefault(false)
        }
        if (matching >= 0) {
            val existing = current[matching]
            if (existing.url != DEFAULT_SOURCE_URL) {
                current[matching] = existing.copy(url = DEFAULT_SOURCE_URL,
                    name = existing.name.ifBlank { "Servidor IPTV (búsqueda automática)" })
                saveSources(context, current)
            }
            return current
        }
        current.add(0, createSource("Servidor IPTV (búsqueda automática)", DEFAULT_SOURCE_URL))
        saveSources(context, current)
        return current
    }

    fun loadSources(context: Context): List<PlaylistSource> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(SOURCES_KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                PlaylistSource(item.optString("id"), item.optString("name"), item.optString("url"),
                    item.optBoolean("enabled", true)).takeIf { it.id.isNotBlank() && it.url.isNotBlank() }
            }
        } catch (_: Exception) { emptyList() }
    }

    fun saveSources(context: Context, sources: List<PlaylistSource>) {
        val array = JSONArray()
        sources.forEach { source ->
            array.put(JSONObject().apply {
                put("id", source.id); put("name", source.name); put("url", source.url); put("enabled", source.enabled)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(SOURCES_KEY, array.toString()).apply()
    }

    fun createSource(name: String, url: String) = PlaylistSource(
        UUID.randomUUID().toString(), name.trim().ifBlank { "Lista IPTV" }, url.trim(), true
    )

    @Throws(Exception::class)
    fun downloadChannels(
        source: PlaylistSource,
        settings: es.tarrasquero.iptvandroidtv.PlaybackSettings = es.tarrasquero.iptvandroidtv.PlaybackSettings(),
        context: Context? = null
    ): List<TvChannel> {
        val root = URL(source.url)
        require(root.protocol == "http" || root.protocol == "https") { "La dirección debe comenzar por http:// o https://" }
        val rootPath = root.path.ifBlank { "/" }.let { if (it.endsWith("/")) it else it.substringBeforeLast("/", "") + "/" }
        val queue = ArrayDeque<Pair<URL, Int>>()
        val visited = linkedSetOf<String>()
        val channels = mutableListOf<TvChannel>()
        queue.add(root to 0)

        while (queue.isNotEmpty() && visited.size < MAX_CRAWL_PAGES) {
            val (candidate, depth) = queue.removeFirst()
            val normalized = candidate.toExternalForm().substringBefore("#")
            if (!visited.add(normalized)) continue
            val body = try {
                fetchText(candidate)
            } catch (error: Exception) {
                if (depth == 0) throw error
                continue
            }
            val parsed = parseAnyPlaylist(body, candidate, settings)
            if (parsed.isNotEmpty()) {
                channels.addAll(parsed)
                continue
            }
            if (depth >= MAX_CRAWL_DEPTH) continue
            extractLinks(body).forEach { href ->
                val child = runCatching { URL(candidate, href) }.getOrNull() ?: return@forEach
                val rootPort = if (root.port >= 0) root.port else if (root.protocol == "https") 443 else 80
                val childPort = if (child.port >= 0) child.port else if (child.protocol == "https") 443 else 80
                if (child.protocol != root.protocol || !child.host.equals(root.host, true) ||
                    childPort != rootPort || !child.path.startsWith(rootPath)) return@forEach
                val extension = child.path.substringAfterLast('.', "").lowercase()
                if (extension in playlistExtensions || child.path.endsWith("/")) queue.add(child to depth + 1)
            }
        }
        if (channels.isEmpty()) throw IllegalStateException(
            "No se encontraron listas compatibles. Se revisaron ${visited.size} páginas del servidor."
        )
        return mergeChannels(listOf(resolveContentIds(channels, settings, context)))
    }

    /**
     * El endpoint antiguo usa id (Content ID). Preguntamos al motor por el infohash
     * real y solo entonces lo convertimos al formato getstream?infohash=...
     */
    private fun resolveContentIds(
        channels: List<TvChannel>,
        settings: es.tarrasquero.iptvandroidtv.PlaybackSettings,
        context: Context?
    ): List<TvChannel> {
        val cache = mutableMapOf<String, String?>()
        return channels.map { channel ->
            val uri = runCatching { Uri.parse(channel.url) }.getOrNull()
            val isAceEndpoint = uri?.path?.contains("/ace/getstream", ignoreCase = true) == true ||
                uri?.scheme?.lowercase()?.let { it in setOf("acestream", "ace", "infohash") } == true
            val contentId = if (isAceEndpoint) uri?.getQueryParameter("id") else null
            if (contentId.isNullOrBlank() || !Regex("^[a-fA-F0-9]{40}$").matches(contentId)) {
                channel
            } else {
                val hash = cache.getOrPut(contentId) { lookupInfoHash(contentId, settings.aceStreamProxy) }
                if (hash.isNullOrBlank()) channel else {
                    val builder = Uri.parse(settings.aceStreamProxy.trimEnd('/') + "/ace/getstream")
                        .buildUpon().appendQueryParameter("infohash", hash)
                    uri?.getQueryParameter("pid")?.takeIf { it.isNotBlank() }?.let {
                        builder.appendQueryParameter("pid", it)
                    }
                    val newUrl = builder.build().toString()
                    if (context != null) EpgRepository.migrateOverride(context, channel.url, newUrl)
                    channel.copy(url = newUrl)
                }
            }
        }
    }

    private fun lookupInfoHash(
        contentId: String,
        engineBase: String
    ): String? {
        val api = Uri.parse(engineBase.trimEnd('/') + "/server/api").buildUpon()
            .appendQueryParameter("api_version", "3")
            .appendQueryParameter("method", "get_media_files")
            .appendQueryParameter("content_id", contentId)
            .appendQueryParameter("mode", "brief")
            .build().toString()
        val connection = runCatching { URL(api).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            connection.connectTimeout = 2000
            connection.readTimeout = 3000
            connection.setRequestProperty("User-Agent", "IPTV-Android-TV/0.11")
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(body).optJSONObject("result")?.optString("infohash")
                ?.takeIf { Regex("^[a-fA-F0-9]{40}$").matches(it) }?.lowercase()
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun fetchText(url: URL): String {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000; readTimeout = 18000; requestMethod = "GET"; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "IPTV-Android-TV/0.11")
            setRequestProperty("Accept", "text/*,application/xml,application/json,*/*")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code al consultar el servidor")
            val output = StringBuilder()
            var total = 0
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    total += line.toByteArray(Charsets.UTF_8).size + 1
                    if (total > MAX_PLAYLIST_BYTES) throw IllegalStateException("Un archivo supera el límite de 12 MB")
                    output.append(line).append('\n')
                }
            }
            return output.toString().removePrefix("\uFEFF")
        } finally { connection.disconnect() }
    }

    private fun parseAnyPlaylist(text: String, sourceUrl: URL, settings: es.tarrasquero.iptvandroidtv.PlaybackSettings): List<TvChannel> {
        val content = text.removePrefix("\uFEFF").trim()
        val ext = sourceUrl.path.substringAfterLast('.', "").lowercase()
        val parsed = when {
            content.startsWith("#EXTM3U", true) -> M3uParser.parse(content)
            ext == "pls" || content.contains("[playlist]", true) -> parsePls(content)
            ext == "xspf" || (content.contains("<playlist", true) && content.contains("<track", true)) -> parseXspf(content)
            ext == "asx" || ext == "wpl" -> parseAsx(content)
            ext == "json" -> parseJson(content)
            ext == "txt" || (content.lines().any { it.trim().startsWith("http", true) } && !content.contains("<html", true)) -> parseTextUrls(content)
            else -> emptyList()
        }
        return parsed.map { channel ->
            val absolute = if (channel.url.startsWith("acestream:", true) || channel.url.startsWith("ace:", true) ||
                channel.url.startsWith("http://", true) || channel.url.startsWith("https://", true)) channel.url
            else runCatching { URL(sourceUrl, channel.url).toString() }.getOrDefault(channel.url)
            channel.copy(url = AceStreamUrl.resolve(absolute, settings))
        }.filter { it.url.isNotBlank() }
    }

    fun parsePlaylistText(text: String, settings: es.tarrasquero.iptvandroidtv.PlaybackSettings = es.tarrasquero.iptvandroidtv.PlaybackSettings()): List<TvChannel> {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_PLAYLIST_BYTES) { "La lista supera el límite de tamaño permitido" }
        val result = parseAnyPlaylist(text, URL("http://localhost/playlist.m3u"), settings)
        require(result.isNotEmpty()) { "El contenido no parece una lista IPTV compatible" }
        return result
    }

    private fun parsePls(text: String): List<TvChannel> {
        val titles = Regex("(?im)^Title(\\d+)\\s*=\\s*(.+)$").findAll(text).associate { it.groupValues[1] to it.groupValues[2].trim() }
        return Regex("(?im)^File(\\d+)\\s*=\\s*(.+)$").findAll(text).map { match ->
            val index = match.groupValues[1]
            TvChannel(titles[index]?.takeIf { it.isNotBlank() } ?: "Canal $index", match.groupValues[2].trim())
        }.toList()
    }

    private fun parseXspf(text: String): List<TvChannel> =
        Regex("(?is)<track\\b[^>]*>(.*?)</track>").findAll(text).mapIndexedNotNull { index, match ->
            val block = match.groupValues[1]
            val location = Regex("(?is)<location[^>]*>(.*?)</location>").find(block)?.groupValues?.get(1)
                ?.replace("&amp;", "&")?.replace("&quot;", "\"")?.trim() ?: return@mapIndexedNotNull null
            val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(block)?.groupValues?.get(1)
                ?.replace("&amp;", "&")?.trim().orEmpty().ifBlank { "Canal ${index + 1}" }
            TvChannel(title, location)
        }.toList()

    private fun parseAsx(text: String): List<TvChannel> {
        val refs = Regex("""(?is)<ref\b[^>]*href\s*=\s*["']([^"']+)["']""").findAll(text).map { it.groupValues[1] }
        val media = Regex("""(?is)<media\b[^>]*src\s*=\s*["']([^"']+)["']""").findAll(text).map { it.groupValues[1] }
        return (refs + media).distinct().mapIndexed { index, url -> TvChannel("Canal " + (index + 1), url) }.toList()
    }

    private fun parseTextUrls(text: String): List<TvChannel> =
        text.lineSequence().map { it.trim() }
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .mapIndexed { index, url -> TvChannel("Canal ${index + 1}", url) }.toList()

    private fun parseJson(text: String): List<TvChannel> {
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            when (val item = array.opt(i)) {
                is String -> TvChannel("Canal ${i + 1}", item)
                is JSONObject -> {
                    val url = item.optString("url").ifBlank { item.optString("stream") }
                    if (url.isBlank()) null else TvChannel(item.optString("name").ifBlank { "Canal ${i + 1}" }, url,
                        item.optString("tvg-id").takeIf { it.isNotBlank() }, logo = item.optString("logo").takeIf { it.isNotBlank() })
                }
                else -> null
            }
        }
    }

    private fun extractLinks(html: String): List<String> {
        val doubleQuoted = Regex("(?is)href\\s*=\\s*\"([^\"]+)\"").findAll(html).map { it.groupValues[1] }
        val singleQuoted = Regex("(?is)href\\s*=\\s*'([^']+)'").findAll(html).map { it.groupValues[1] }
        return (doubleQuoted + singleQuoted).map { it.trim().replace("&amp;", "&") }
            .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("javascript:", true) }.toList()
    }

    fun mergeChannels(channelGroups: List<List<TvChannel>>): List<TvChannel> {
        val result = linkedMapOf<String, TvChannel>()
        channelGroups.flatten().forEach { channel ->
            val key = AceStreamUrl.identityKey(channel.url)
            if (key.isNotBlank()) {
                val current = result[key]
                if (current == null || preferChannel(channel, current)) result[key] = channel
            }
        }
        return result.values.toList()
    }

    private fun preferChannel(candidate: TvChannel, current: TvChannel): Boolean {
        return AceStreamUrl.infoHash(candidate.url) != null &&
            AceStreamUrl.infoHash(current.url) != null &&
            candidate.url.contains("100.100.122.18") && !current.url.contains("100.100.122.18")
    }
}
