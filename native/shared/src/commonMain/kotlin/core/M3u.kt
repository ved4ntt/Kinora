package app.kinora.core

/* Live TV channel lists. The public iptv-org playlists (one per country) are plain M3U files; this reads them. */

data class Channel(
    val name: String,
    val url: String,
    val logo: String?,
    val group: String?,
    val headers: Map<String, String> = emptyMap(),
)

object M3u {
    private val attr = Regex("([A-Za-z][A-Za-z0-9_-]*)=\"([^\"]*)\"")

    fun parse(text: String): List<Channel> {
        val out = ArrayList<Channel>()
        var name: String? = null
        var logo: String? = null
        var group: String? = null
        var headers = LinkedHashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> {}
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val body = line.substringAfter(':')
                    val attrs = attr.findAll(body).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    // the channel name follows the last comma that is outside the quoted attribute values
                    val afterAttrs = body.substring(attr.findAll(body).lastOrNull()?.range?.last?.plus(1) ?: 0)
                    name = (afterAttrs.substringAfter(',', "").ifBlank { body.substringAfterLast(',') }).trim().ifBlank { attrs["tvg-name"] }
                    logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
                    group = attrs["group-title"]?.takeIf { it.isNotBlank() }
                    headers = LinkedHashMap()
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val kv = line.substringAfter(':')
                    val k = kv.substringBefore('=').lowercase()
                    val v = kv.substringAfter('=', "")
                    when (k) {
                        "http-user-agent" -> headers["User-Agent"] = v
                        "http-referrer", "http-referer" -> headers["Referer"] = v
                    }
                }
                line.startsWith("#") -> {}
                else -> {
                    if ((line.startsWith("http://") || line.startsWith("https://")) && name != null) {
                        out.add(Channel(name, line, logo, group, headers))
                    }
                    name = null; logo = null; group = null; headers = LinkedHashMap()
                }
            }
        }
        return out.distinctBy { it.url }
    }

    /** the country playlists Kinora offers: code, name */
    val countries = listOf(
        "in" to "India", "us" to "United States", "gb" to "United Kingdom", "ca" to "Canada", "au" to "Australia", "ae" to "UAE",
        "pk" to "Pakistan", "bd" to "Bangladesh", "np" to "Nepal", "lk" to "Sri Lanka", "de" to "Germany", "fr" to "France",
        "es" to "Spain", "it" to "Italy", "br" to "Brazil", "mx" to "Mexico", "tr" to "Turkey", "ru" to "Russia", "jp" to "Japan", "kr" to "South Korea",
    )

    fun playlistUrl(country: String) = "https://iptv-org.github.io/iptv/countries/$country.m3u"
}
