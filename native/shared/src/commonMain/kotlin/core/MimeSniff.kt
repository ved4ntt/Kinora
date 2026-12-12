package app.kinora.core

/*
 * What kind of media a link is. Players cannot tell an HLS or DASH playlist from a plain file when the link has no ".m3u8" / ".mpd" in it
 * (very common with resolver and debrid links), and then fail with "unsupported format". The answer comes from, in this order:
 * what the add-on says (a stream type, or a response header it wants applied), what the host itself answers (Content-Type, the first bytes),
 * and only then the link's own text.
 */
enum class MediaKind { HLS, DASH, SMOOTH, PROGRESSIVE, UNKNOWN }

object MimeSniff {
    const val HLS_MIME = "application/x-mpegURL"
    const val DASH_MIME = "application/dash+xml"
    const val SMOOTH_MIME = "application/vnd.ms-sstr+xml"

    fun mimeFor(k: MediaKind): String? = when (k) {
        MediaKind.HLS -> HLS_MIME
        MediaKind.DASH -> DASH_MIME
        MediaKind.SMOOTH -> SMOOTH_MIME
        else -> null
    }

    fun fromStreamType(t: String?): MediaKind = when (t?.trim()?.lowercase()) {
        "hls", "m3u8" -> MediaKind.HLS
        "dash", "mpd" -> MediaKind.DASH
        "smoothstreaming", "ss", "ism" -> MediaKind.SMOOTH
        else -> MediaKind.UNKNOWN
    }

    fun fromContentType(contentType: String?): MediaKind {
        val ct = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return MediaKind.UNKNOWN
        return when {
            ct == "application/x-mpegurl" || ct == "application/vnd.apple.mpegurl" || ct == "audio/mpegurl" || ct == "audio/x-mpegurl" -> MediaKind.HLS
            ct == "application/dash+xml" -> MediaKind.DASH
            ct == "application/vnd.ms-sstr+xml" -> MediaKind.SMOOTH
            ct.startsWith("video/") || ct == "application/octet-stream" || ct == "binary/octet-stream" || ct == "application/x-matroska" -> MediaKind.PROGRESSIVE
            else -> MediaKind.UNKNOWN // text/html, application/json and the like: not a video, and not decided here
        }
    }

    fun fromUrl(url: String): MediaKind {
        val u = url.lowercase()
        val path = u.substringBefore('?').substringBefore('#')
        return when {
            Regex("\\.m3u8(?![a-z0-9])").containsMatchIn(u) -> MediaKind.HLS      // in the path or in a query value
            Regex("\\.mpd(?![a-z0-9])").containsMatchIn(u) -> MediaKind.DASH
            path.contains(".ism/manifest") || path.endsWith(".ism") -> MediaKind.SMOOTH
            Regex("\\.(mp4|m4v|mkv|webm|avi|mov|ts|flv|wmv|mpg|mpeg)$").containsMatchIn(path) -> MediaKind.PROGRESSIVE
            else -> MediaKind.UNKNOWN
        }
    }

    /** the first bytes of the answer */
    fun fromBody(head: String?): MediaKind {
        val h = head?.trimStart('\uFEFF', ' ', '\n', '\r', '\t') ?: return MediaKind.UNKNOWN
        return when {
            h.startsWith("#EXTM3U") -> MediaKind.HLS
            h.startsWith("<?xml") && h.contains("<MPD") || h.startsWith("<MPD") -> MediaKind.DASH
            h.contains("<SmoothStreamingMedia") -> MediaKind.SMOOTH
            else -> MediaKind.UNKNOWN
        }
    }

    /** add-on hints first, then what the host sent, then the link; the first definite answer wins */
    fun resolve(streamType: String?, responseHeaders: Map<String, String>, url: String): MediaKind {
        fromStreamType(streamType).let { if (it != MediaKind.UNKNOWN) return it }
        val ct = responseHeaders.entries.firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value
        fromContentType(ct).let { if (it != MediaKind.UNKNOWN && it != MediaKind.PROGRESSIVE) return it }
        fromUrl(url).let { if (it != MediaKind.UNKNOWN) return it }
        return fromContentType(ct)
    }
}
