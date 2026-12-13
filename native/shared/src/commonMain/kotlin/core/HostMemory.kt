package app.kinora.core

/**
 * Remembers, per video host, which kind of request worked last time (a normal browser look, or a plain app user agent), so a host that
 * only accepts one of them is not failed against on every start. Kept as JSON in the app's store: {"pengu.uk":"MINIMAL"}.
 */
class HostMemory(json: String?) {
    private val map = LinkedHashMap<String, HeaderVariant>()

    init {
        for ((host, v) in Json.parseOrNull(json).asObj()) {
            val variant = HeaderVariant.entries.firstOrNull { it.name == v.str() }
            if (variant != null) map[host] = variant
        }
    }

    fun variantFor(host: String?): HeaderVariant? = host?.let { map[it.lowercase()] }

    /** returns true when something changed (and the caller should save [toJson]) */
    fun record(host: String?, variant: HeaderVariant): Boolean {
        val h = host?.lowercase() ?: return false
        if (variant == HeaderVariant.ORIGINAL) return map.remove(h) != null // the default works here again: forget the special case
        if (map[h] == variant) return false
        map[h] = variant
        while (map.size > 300) map.remove(map.keys.first()) // never grows without bound
        return true
    }

    fun toJson(): String = Json.stringify(map.mapValues { it.value.name })
}
