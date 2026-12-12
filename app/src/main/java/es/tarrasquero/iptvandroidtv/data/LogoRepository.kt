package es.tarrasquero.iptvandroidtv.data

import android.content.Context
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale

/**
 * Completa los canales sin tvg-logo usando el catálogo público de IPTV-org.
 * La búsqueda se realiza localmente: nunca se envían datos de las listas
 * privadas del usuario a ningún servicio de búsqueda.
 */
object LogoRepository {
    private const val CATALOG_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    private const val MAX_CATALOG_BYTES = 20 * 1024 * 1024
    private const val LOGOS_URL = "https://iptv-org.github.io/api/logos.json"
    private const val CHANNELS_URL = "https://iptv-org.github.io/api/channels.json"

    fun enrichMissingLogos(context: Context, channels: List<TvChannel>): List<TvChannel> {
        if (channels.none { it.logo.isNullOrBlank() }) return channels
        return try {
            val logos = JSONArray(loadCatalog(context, "logos.json", LOGOS_URL))
            val channelCatalog = JSONArray(loadCatalog(context, "channels.json", CHANNELS_URL))
            val idsByName = HashMap<String, MutableSet<String>>()

            for (i in 0 until channelCatalog.length()) {
                val item = channelCatalog.optJSONObject(i) ?: continue
                val id = item.optString("id").trim()
                if (id.isBlank()) continue
                addName(idsByName, item.optString("name"), id)
                val alternatives = item.optJSONArray("alt_names")
                if (alternatives != null) {
                    for (j in 0 until alternatives.length()) {
                        addName(idsByName, alternatives.optString(j), id)
                    }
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

            channels.map { channel ->
                if (!channel.logo.isNullOrBlank()) return@map channel

                val directId = channel.tvgId?.trim()?.takeIf { it.isNotBlank() }
                val matchedId = directId?.takeIf { logosByChannel.containsKey(it) }
                    ?: sequenceOf(channel.tvgName, channel.name)
                        .mapNotNull { name ->
                            val key = normalize(name.orEmpty())
                            val matches = idsByName[key]
                            if (key.isNotBlank() && matches?.size == 1) matches.first() else null
                        }
                        .firstOrNull { logosByChannel.containsKey(it) }

                val logo = matchedId?.let { logosByChannel[it] }
                if (logo.isNullOrBlank()) channel else channel.copy(logo = logo)
            }
        } catch (_: Exception) {
            // Un fallo del catálogo nunca debe impedir importar ni reproducir canales.
            channels
        }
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

    private fun loadCatalog(context: Context, fileName: String, url: String): String {
        val directory = context.filesDir.resolve("logo-catalog").apply { mkdirs() }
        val file = directory.resolve(fileName)
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < CATALOG_TTL_MS) {
            return file.readText(Charsets.UTF_8)
        }

        val downloaded = try {
            downloadText(url).also { JSONArray(it) }
        } catch (error: Exception) {
            // Si no hay red, se permite usar una copia anterior aunque esté caducada.
            if (file.exists()) return file.readText(Charsets.UTF_8)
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
            setRequestProperty("User-Agent", "IPTV-Android-TV/0.8")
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
