package es.tarrasquero.iptvandroidtv.data

import android.net.Uri
import es.tarrasquero.iptvandroidtv.PlaybackSettings

/** Normaliza AceStream sin confundir infohash con Content ID (id). */
object AceStreamUrl {
    private val hashPattern = Regex("^[a-fA-F0-9]{40}$")
    fun infoHash(rawUrl: String): String? {
        val uri = runCatching { Uri.parse(rawUrl.trim()) }.getOrNull() ?: return null
        return uri.getQueryParameter("infohash")?.takeIf { hashPattern.matches(it) }?.lowercase()
    }
    fun identityKey(rawUrl: String): String {
        val value = rawUrl.trim()
        val uri = runCatching { Uri.parse(value) }.getOrNull()
        val hash = infoHash(value)
        if (hash != null) return "ace-infohash:${hash}"
        val id = uri?.getQueryParameter("id")
        if (!id.isNullOrBlank()) return "ace-content:${id.lowercase()}"
        if (hashPattern.matches(value)) return "ace-infohash:${value.lowercase()}"
        return value
    }
    fun resolve(rawUrl: String, settings: PlaybackSettings = PlaybackSettings()): String {
        val value = rawUrl.trim()
        if (value.isEmpty()) return value
        val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return value
        val scheme = uri.scheme?.lowercase()
        val isAceScheme = scheme == "acestream" || scheme == "ace" || scheme == "infohash"
        val isAceEndpoint = uri.path?.contains("/ace/getstream", ignoreCase = true) == true
        val bareHash = hashPattern.matches(value)
        if (!isAceScheme && !isAceEndpoint && !bareHash) return value
        require(settings.aceStreamProxy.isNotBlank()) { "Configura la dirección del motor AceStream en Configuración." }
        require(settings.aceStreamProxy.startsWith("http://", true) || settings.aceStreamProxy.startsWith("https://", true)) {
            "La dirección del motor AceStream debe comenzar por http:// o https://"
        }
        val hash = if (bareHash) value.lowercase() else
            (uri.getQueryParameter("infohash") ?: if (isAceScheme) uri.host?.takeIf { hashPattern.matches(it) } else null)
                ?.takeIf { hashPattern.matches(it) }?.lowercase()
        val contentId = uri.getQueryParameter("id")
            ?: if (isAceScheme) uri.host?.takeIf { hashPattern.matches(it) } else null
        require(hash != null || !contentId.isNullOrBlank()) { "Enlace AceStream no válido: falta infohash o Content ID." }
        val builder = Uri.parse(settings.aceStreamProxy.trim().trimEnd('/') + "/ace/getstream").buildUpon()
        if (hash != null) builder.appendQueryParameter("infohash", hash)
        else builder.appendQueryParameter("id", contentId)
        uri.getQueryParameter("pid")?.takeIf { it.isNotBlank() }?.let { builder.appendQueryParameter("pid", it) }
        uri.getQueryParameter("quality")?.let { builder.appendQueryParameter("quality", it) }
        return builder.build().toString()
    }
}
