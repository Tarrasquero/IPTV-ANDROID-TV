package es.tarrasquero.iptvandroidtv.data

data class TvChannel(
    val name: String,
    val url: String,
    val tvgId: String? = null,
    val tvgName: String? = null,
    val logo: String? = null,
    val group: String? = null
)

data class PlaylistSource(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true
)
