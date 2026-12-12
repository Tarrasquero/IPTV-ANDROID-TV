package es.tarrasquero.iptvandroidtv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale

/**
 * Completa los canales sin tvg-logo con catálogos públicos.
 * La resolución se hace íntegramente en el dispositivo: no se envían nombres,
 * tvg-id, URL ni ningún otro dato de las listas privadas a terceros.
 *
 * Prioridad: logo de la lista > picons Doble M (incluye canales premium/deportivos) > TDTChannels > IPTV-org.
 */
object LogoRepository {
    private const val CATALOG_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    private const val MAX_CATALOG_BYTES = 20 * 1024 * 1024
    private const val LOGOS_URL = "https://iptv-org.github.io/api/logos.json"
    private const val CHANNELS_URL = "https://iptv-org.github.io/api/channels.json"
    private const val SPAIN_CATALOG_URL = "https://www.tdtchannels.com/lists/tv.json"

    fun enrichMissingLogos(context: Context, channels: List<TvChannel>): List<TvChannel> {
        if (channels.none { it.logo.isNullOrBlank() }) return channels

        // Primero el catálogo Doble M: incluye canales españoles de pago y deportivos.
        val picons = try { loadDobleMPicons(context) } catch (_: Exception) { emptyMap() }
        val withPicons = channels.map { channel ->
            if (!channel.logo.isNullOrBlank()) return@map channel
            val candidates = sequenceOf(channel.tvgId, channel.tvgName, channel.name)
                .filterNotNull()
                .flatMap { piconNameCandidates(it).asSequence() }
                .distinct()
            val logo = candidates.mapNotNull { picons[it] }.firstOrNull()
            if (logo.isNullOrBlank()) channel else channel.copy(logo = logo)
        }
        if (withPicons.none { it.logo.isNullOrBlank() }) return withPicons

        // Respaldo: catálogo español TDTChannels y catálogo internacional IPTV-org.
        val spanishCatalog = try { loadSpanishCatalog(context) } catch (_: Exception) { SpanishLogoIndex() }
        val iptvOrgCatalog = try { loadIptvOrgCatalog(context) } catch (_: Exception) { IptvOrgLogoIndex() }

        return withPicons.map { channel ->
            if (!channel.logo.isNullOrBlank()) return@map channel
            val tvgId = channel.tvgId?.trim().orEmpty()
            val names = sequenceOf(channel.tvgName, channel.name)
                .map { normalize(it.orEmpty()) }
                .filter { it.isNotBlank() }
                .distinct()
                .toList()
            val spanishLogo = spanishCatalog.byTvgId[tvgId]
                ?: names.firstNotNullOfOrNull { spanishCatalog.uniqueByName[it] }
            val iptvOrgId = tvgId.takeIf { it.isNotBlank() && iptvOrgCatalog.logosByChannel.containsKey(it) }
                ?: names.asSequence()
                    .mapNotNull { iptvOrgCatalog.uniqueIdByName[it] }
                    .firstOrNull { iptvOrgCatalog.logosByChannel.containsKey(it) }
            val logo = spanishLogo ?: iptvOrgId?.let { iptvOrgCatalog.logosByChannel[it] }
            if (logo.isNullOrBlank()) channel else channel.copy(logo = logo)
        }
    }

    private fun loadDobleMPicons(context: Context): Map<String, String> {
        val root = context.assets.open("spanish_picons_doblem.json").bufferedReader(Charsets.UTF_8).use {
            JSONObject(it.readText())
        }
        val entries = root.optJSONObject("logos") ?: JSONObject()
        return buildMap {
            entries.keys().forEach { name ->
                val url = entries.optString(name).trim()
                if (url.startsWith("https://")) putIfAbsent(normalize(name), url)
            }
        }
    }

    private fun piconNameCandidates(value: String): List<String> {
        val key = normalize(value)
        if (key.isBlank()) return emptyList()
        val qualityRemoved = key
            .replace(Regex("\\b(hd|uhd|4k|hdr|sd|fhd|1080p|720p|50fps|hevc|h265)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val barRemoved = qualityRemoved
            .replace(Regex("\\bbar\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return listOf(key, qualityRemoved, barRemoved).filter { it.isNotBlank() }.distinct()
    }

    private data class SpanishLogoIndex(
        val byTvgId: Map<String, String> = emptyMap(),
        val uniqueByName: Map<String, String> = emptyMap()
    )

    private data class IptvOrgLogoIndex(
        val logosByChannel: Map<String, String> = emptyMap(),
        val uniqueIdByName: Map<String, String> = emptyMap()
    )

    /** Lee todas las categorías españolas: nacionales, autonómicas, locales y temáticas. */
    private fun loadSpanishCatalog(context: Context): SpanishLogoIndex {
        val root = JSONObject(loadObjectCatalog(context, "tdtchannels-tv.json", SPAIN_CATALOG_URL))
        val byTvgId = linkedMapOf<String, String>()
        val names = HashMap<String, MutableSet<String>>()
        val countries = root.optJSONArray("countries") ?: JSONArray()

        for (i in 0 until countries.length()) {
            val country = countries.optJSONObject(i) ?: continue
            val countryName = normalize(country.optString("name"))
            if (countryName !in setOf("spain", "espana")) continue

            val ambits = country.optJSONArray("ambits") ?: continue
            for (j in 0 until ambits.length()) {
                val ambit = ambits.optJSONObject(j) ?: continue
                val channels = ambit.optJSONArray("channels") ?: continue
                for (k in 0 until channels.length()) {
                    val item = channels.optJSONObject(k) ?: continue
                    val logo = item.optString("logo").trim()
                    if (!isHttpUrl(logo)) continue

                    val epgId = item.optString("epg_id").trim()
                    if (epgId.isNotBlank() && epgId != "null" && !byTvgId.containsKey(epgId)) byTvgId[epgId] = logo

                    val name = normalize(item.optString("name"))
                    if (name.isNotBlank()) names.getOrPut(name) { linkedSetOf() }.add(logo)
                }
            }
        }

        return SpanishLogoIndex(
            byTvgId = byTvgId,
            uniqueByName = names.filterValues { it.size == 1 }.mapValues { it.value.first() }
        )
    }

    private fun loadIptvOrgCatalog(context: Context): IptvOrgLogoIndex {
        val logos = JSONArray(loadArrayCatalog(context, "logos.json", LOGOS_URL))
        val channelCatalog = JSONArray(loadArrayCatalog(context, "channels.json", CHANNELS_URL))
        val idsByName = HashMap<String, MutableSet<String>>()

        for (i in 0 until channelCatalog.length()) {
            val item = channelCatalog.optJSONObject(i) ?: continue
            val id = item.optString("id").trim()
            if (id.isBlank()) continue
            addName(idsByName, item.optString("name"), id)
            val alternatives = item.optJSONArray("alt_names")
            if (alternatives != null) {
                for (j in 0 until alternatives.length()) addName(idsByName, alternatives.optString(j), id)
            }
        }

        val logosByChannel = HashMap<String, String>()
        for (i in 0 until logos.length()) {
            val item = logos.optJSONObject(i) ?: continue
            if (!item.optBoolean("in_use", false)) continue
            val id = item.optString("channel").trim()
            val imageUrl = item.optString("url").trim()
            val format = item.optString("format").uppercase(Locale.ROOT)
            if (id.isBlank() || !isHttpUrl(imageUrl) || format == "SVG") continue
            if (format.isNotBlank() && format !in setOf("PNG", "JPEG", "JPG", "WEBP", "GIF", "APNG")) continue
            if (!logosByChannel.containsKey(id)) logosByChannel[id] = imageUrl
        }

        val uniqueIds = idsByName.filterValues { it.size == 1 }.mapValues { it.value.first() }
        return IptvOrgLogoIndex(logosByChannel, uniqueIds)
    }

    private fun addName(index: MutableMap<String, MutableSet<String>>, name: String, id: String) {
        val key = normalize(name)
        if (key.isNotBlank()) index.getOrPut(key) { linkedSetOf() }.add(id)
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("https://", true) || value.startsWith("http://", true)

    private fun loadArrayCatalog(context: Context, fileName: String, url: String): String =
        loadCatalog(context, fileName, url) { JSONArray(it) }

    private fun loadObjectCatalog(context: Context, fileName: String, url: String): String =
        loadCatalog(context, fileName, url) { JSONObject(it) }

    private fun loadCatalog(context: Context, fileName: String, url: String, validate: (String) -> Unit): String {
        val directory = context.filesDir.resolve("logo-catalog").apply { mkdirs() }
        val file = directory.resolve(fileName)
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < CATALOG_TTL_MS) {
            return file.readText(Charsets.UTF_8).also(validate)
        }

        val downloaded = try {
            downloadText(url).also(validate)
        } catch (error: Exception) {
            // Si no hay red se permite usar una copia anterior aunque esté caducada.
            if (file.exists()) return file.readText(Charsets.UTF_8).also(validate)
            throw error
        }
        file.writeText(downloaded, Charsets.UTF_8)
        return downloaded
    }

    private fun downloadText(address: String): String {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 20000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "IPTV-Android-TV/0.9")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_CATALOG_BYTES) throw IllegalStateException("Catálogo demasiado grande")
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }
}
