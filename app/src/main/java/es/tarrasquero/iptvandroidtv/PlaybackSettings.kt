package es.tarrasquero.iptvandroidtv

import android.content.Context

data class PlaybackSettings(
    val bufferProfile: String = "normal",
    val decoderFallback: Boolean = true,
    val preferredVideo: String = "auto",
    val preferredAudio: String = "auto",
    val userAgent: String = "VLC/3.0.20 LibVLC/3.0.20",
    val aceStreamProxy: String = "http://100.100.122.18:6878"
) {
    companion object {
        private const val PREFS = "iptv_playback_settings"
        private const val DEFAULT_ACE_PROXY = "http://100.100.122.18:6878"
        fun load(context: Context): PlaybackSettings {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val storedProxy = p.getString("ace_proxy", null)
            val proxy = if (storedProxy.isNullOrBlank() || storedProxy == "http://192.168.0.172:6878") DEFAULT_ACE_PROXY else storedProxy
            return PlaybackSettings(
                bufferProfile = p.getString("buffer", "normal") ?: "normal",
                decoderFallback = p.getBoolean("fallback", true),
                preferredVideo = p.getString("video", "auto") ?: "auto",
                preferredAudio = p.getString("audio", "auto") ?: "auto",
                userAgent = p.getString("user_agent", "VLC/3.0.20 LibVLC/3.0.20") ?: "VLC/3.0.20 LibVLC/3.0.20",
                aceStreamProxy = proxy
            )
        }
        fun save(context: Context, settings: PlaybackSettings) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("buffer", settings.bufferProfile)
                .putBoolean("fallback", settings.decoderFallback)
                .putString("video", settings.preferredVideo)
                .putString("audio", settings.preferredAudio)
                .putString("user_agent", settings.userAgent)
                .putString("ace_proxy", settings.aceStreamProxy).apply()
        }
    }
}

object PlaybackLog {
    private const val PREFS = "iptv_playback_logs"
    private const val KEY = "entries"
    private const val MAX_ENTRIES = 250
    private fun redactPrivateData(message: String): String {
        var safe = Regex("(?i)\\b(?:https?|rtsp|acestream)://[^\\s\\\"'<>]+").replace(message, "[URL privada]")
        safe = Regex("(?i)(password|passwd|token|username|authorization)\\s*[:=]\\s*[^\\s,;]+")
            .replace(safe) { it.groupValues[1] + "=[dato privado]" }
        return safe
    }
    @Synchronized fun add(context: Context, level: String, tag: String, message: String) {
        val safeMessage = redactPrivateData(message)
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = redactPrivateData(p.getString(KEY, "").orEmpty())
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        val lines = (old.lines().filter { it.isNotBlank() } + "$stamp [$level] $tag: $safeMessage").takeLast(MAX_ENTRIES)
        p.edit().putString(KEY, lines.joinToString("\n")).apply()
    }
    fun read(context: Context): String =
        redactPrivateData(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty())
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
