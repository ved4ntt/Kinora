package app.kinora.core

/* Link and request-header handling for stream URLs. Add-ons hand out links with spaces, brackets and accents in them; players are stricter than browsers. */

object StreamUrl {
    private const val KEEP = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~:/?#@!$&'()*+,;=%"
    private const val HEX = "0123456789ABCDEFabcdef"

    /** percent-encodes what a strict HTTP client rejects (spaces, [ ], { }, |, accents ...) and leaves existing %XX escapes and URL syntax alone */
    fun sanitize(url: String): String {
        val u = url.trim()
        val sb = StringBuilder(u.length + 16)
        var i = 0
        while (i < u.length) {
            val c = u[i]
            when {
                c == '%' -> {
                    val ok = i + 2 < u.length && HEX.indexOf(u[i + 1]) >= 0 && HEX.indexOf(u[i + 2]) >= 0
                    sb.append(if (ok) "%" else "%25")
                    i++
                }
                KEEP.indexOf(c) >= 0 -> { sb.append(c); i++ }
                else -> {
                    val piece = if (c.isHighSurrogate() && i + 1 < u.length && u[i + 1].isLowSurrogate()) u.substring(i, i + 2) else c.toString()
                    for (b in piece.encodeToByteArray()) {
                        val v = b.toInt() and 0xFF
                        sb.append('%').append("0123456789ABCDEF"[v shr 4]).append("0123456789ABCDEF"[v and 15])
                    }
                    i += piece.length
                }
            }
        }
        return sb.toString()
    }

    const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun origin(url: String): String? = Regex("^(https?://[^/?#]+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)

    /**
     * Request headers for one attempt.
     * ORIGINAL: what the add-on asked for (proxyHeaders) plus a normal browser User-Agent. Many hosts answer 403 / 428 to the default
     * user agent of a player library, so this is the first thing every request sends.
     * BROWSER: also looks like a tab of the same site (Referer, Accept, language). MINIMAL: only a plain app user agent, for hosts that
     * refuse browser user agents (the reverse problem, answered with 403 / 428).
     * Headers the add-on asked for always win over the generated ones.
     */
    fun headers(variant: HeaderVariant, url: String, requested: Map<String, String>): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        when (variant) {
            HeaderVariant.ORIGINAL -> h["User-Agent"] = BROWSER_UA
            HeaderVariant.BROWSER -> {
                h["User-Agent"] = BROWSER_UA
                h["Accept"] = "*/*"
                h["Accept-Language"] = "en-US,en;q=0.9"
                origin(url)?.let { h["Referer"] = "$it/" }
            }
            HeaderVariant.MINIMAL -> h["User-Agent"] = "Kinora/2"
        }
        for ((k, v) in requested) {
            h.keys.firstOrNull { it.equals(k, ignoreCase = true) }?.let { h.remove(it) }
            h[k] = v
        }
        return h
    }
}
