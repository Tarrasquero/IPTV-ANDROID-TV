package es.tarrasquero.iptvandroidtv.data

import android.net.Uri
import es.tarrasquero.iptvandroidtv.PlaybackSettings

/**
 * Converts AceStream identifiers to the HTTP endpoint exposed by the user's
 * local acestream-http-proxy. Ordinary HTTP/HTTPS IPTV URLs pass through.
 */
object AceStreamUrl {
    private val hashPattern = Regex("^[a-fA-F0-9]{40}$")

    fun resolve(rawUrl: String, settings: PlaybackSettings = PlaybackSettings()): String {
        val value = rawUrl.trim()
        if (value.isEmpty()) return value

        val uri = runCatching { Uri.parse(value) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        val isAceScheme = scheme == "acestream" || scheme == "ace" || scheme == "infohash"

        val hash = when {
            hashPattern.matches(value) -> value
            isAceScheme -> {
                val queryId = uri?.getQueryParameter("id") ?: uri?.getQueryParameter("infohash")
                val host = uri?.host
                val pathId = uri?.lastPathSegment
                listOf(queryId, host, pathId)
                    .firstOrNull { candidate -> candidate != null && hashPattern.matches(candidate) }
            }
            else -> null
        }

        if (isAceScheme || hashPattern.matches(value)) {
            require(!settings.aceStreamProxy.isBlank()) {
                "Configura la dirección del proxy AceStream en Configuración."
            }
            require(settings.aceStreamProxy.startsWith("http://", true) ||
                settings.aceStreamProxy.startsWith("https://", true)) {
                "La dirección del proxy AceStream debe comenzar por http:// o https://"
            }
            require(hash != null) {
                "Enlace AceStream no válido: se necesita un identificador de 40 caracteres hexadecimales."
            }
            return settings.aceStreamProxy.trim().trimEnd('/') +
                "/ace/getstream?id=" + hash.lowercase()
        }

        return value
    }
}
