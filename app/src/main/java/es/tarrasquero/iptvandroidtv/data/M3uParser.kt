package es.tarrasquero.iptvandroidtv.data

object M3uParser {
    private val attributeRegex = Regex("""([\\w-]+)\\s*=\\s*"([^"]*)"""")

    fun parse(content: String): List<TvChannel> {
        val channels = mutableListOf<TvChannel>()
        var pending: Map<String, String> = emptyMap()
        var pendingName: String? = null

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pending = attributeRegex.findAll(line)
                        .associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    pendingName = line.substringAfterLast(',', "").trim().ifBlank {
                        pending["tvg-name"] ?: "Canal sin nombre"
                    }
                }
                line.isNotEmpty() && !line.startsWith("#") -> {
                    channels += TvChannel(
                        name = pendingName ?: "Canal sin nombre",
                        url = line,
                        tvgId = pending["tvg-id"],
                        tvgName = pending["tvg-name"],
                        logo = pending["tvg-logo"],
                        group = pending["group-title"]
                    )
                    pending = emptyMap()
                    pendingName = null
                }
            }
        }
        return channels
    }
}
