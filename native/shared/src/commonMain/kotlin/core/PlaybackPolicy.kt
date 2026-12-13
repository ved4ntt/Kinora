package app.kinora.core

/*
 * Playback policy shared by every platform: why a stream failed, and what to do about it. This is the part that makes playback
 * "recover" instead of just showing an error: try other request headers, retry transient network problems, switch to another player
 * engine for codec/audio problems, and only then move on to the next source. Pure logic, covered by unit tests.
 */

enum class Platform { ANDROID, WINDOWS, WEB }

enum class FailureKind {
    GONE,               // 404 / 410: the link is dead
    NOT_VIDEO,          // the server answered with a web page or an error page
    REFUSED,            // 400 / 401 / 403 / 406: the server did not like our request headers
    RANGE,              // 416: the server rejected the byte range used for seeking
    RATE_LIMITED,       // 429
    TIMEOUT,
    NETWORK,
    DECODER,            // the codec could not be decoded
    UNSUPPORTED_FORMAT, // the container could not be read
    AUDIO_UNSUPPORTED,  // video plays but the sound format cannot be decoded
    UNKNOWN,
}

enum class HeaderVariant { ORIGINAL, BROWSER, MINIMAL }

sealed interface Recovery {
    data class RetrySame(val delayMs: Long) : Recovery
    data class RetryHeaders(val variant: HeaderVariant) : Recovery
    data class SwitchEngine(val engine: Engine) : Recovery
    data class NextSource(val reason: String) : Recovery
}

object PlaybackPolicy {

    fun classifyHttp(status: Int, contentType: String? = null): FailureKind = when {
        status == 404 || status == 410 -> FailureKind.GONE
        status == 416 -> FailureKind.RANGE
        status == 429 -> FailureKind.RATE_LIMITED
        status in intArrayOf(400, 401, 403, 406, 428, 451) -> FailureKind.REFUSED
        status == 408 || status == 504 || status == 524 -> FailureKind.TIMEOUT
        status >= 500 -> FailureKind.NETWORK
        status in 200..299 && contentType != null && Regex("text/html|application/json", RegexOption.IGNORE_CASE).containsMatchIn(contentType) -> FailureKind.NOT_VIDEO
        else -> FailureKind.UNKNOWN
    }

    /** from an engine's own error text (ExoPlayer, libVLC and mpv word things differently) */
    fun classifyMessage(message: String?, httpStatus: Int? = null): FailureKind {
        if (httpStatus != null && httpStatus >= 400) return classifyHttp(httpStatus)
        val m = (message ?: "").lowercase()
        return when {
            Regex("404|410|not found|gone").containsMatchIn(m) && m.contains("http") -> FailureKind.GONE
            Regex("403|forbidden|401|unauthori[sz]ed|406|not acceptable").containsMatchIn(m) -> FailureKind.REFUSED
            Regex("416|range not satisfiable").containsMatchIn(m) -> FailureKind.RANGE
            Regex("429|too many requests").containsMatchIn(m) -> FailureKind.RATE_LIMITED
            Regex("timeout|timed out|etimedout").containsMatchIn(m) -> FailureKind.TIMEOUT
            Regex("unable to connect|connection (reset|refused|closed)|unknownhost|unable to resolve|network is unreachable|ssl|socket|eof").containsMatchIn(m) -> FailureKind.NETWORK
            Regex("audio.*(unsupported|decod|init)|(unsupported|decod|init).*audio|truehd|dts").containsMatchIn(m) -> FailureKind.AUDIO_UNSUPPORTED
            Regex("decoder|codec|mediacodec|hevc|av1|unsupported video|exceeds capabilities").containsMatchIn(m) -> FailureKind.DECODER
            Regex("container|unrecognized|could not read|parsing|malformed|unsupported format|no suitable|demux|input format").containsMatchIn(m) -> FailureKind.UNSUPPORTED_FORMAT
            Regex("<html|text/html|doctype").containsMatchIn(m) -> FailureKind.NOT_VIDEO
            else -> FailureKind.UNKNOWN
        }
    }

    /** how long to wait for the first picture; much longer while bytes are arriving (a slow server is not a broken one) */
    fun startupDeadlineMs(platform: Platform, bytesFlowing: Boolean): Long = when (platform) {
        Platform.ANDROID -> if (bytesFlowing) 60_000 else 32_000
        Platform.WINDOWS -> if (bytesFlowing) 36_000 else 16_000
        Platform.WEB -> if (bytesFlowing) 30_000 else 14_000
    }

    /** one planner per source being tried; ask it what to do after every failure */
    class Planner(private val engines: List<Engine>, private val maxSameRetries: Int = 2) {
        private val variants = ArrayDeque(listOf(HeaderVariant.BROWSER, HeaderVariant.MINIMAL))
        private val enginesTried = LinkedHashSet<Engine>().also { s -> engines.firstOrNull()?.let { s.add(it) } }
        private var sameRetries = 0
        private var rateLimitRetried = false
        val currentEngine: Engine? get() = enginesTried.lastOrNull()

        fun next(kind: FailureKind, httpStatus: Int? = null): Recovery = when (kind) {
            FailureKind.GONE -> Recovery.NextSource("the link no longer exists")
            FailureKind.NOT_VIDEO -> Recovery.NextSource("the server sent a web page instead of a video")
            FailureKind.REFUSED, FailureKind.RANGE -> {
                // 428: the host rejects BROWSER user agents (a plain one works), so that is the first thing to try; anything else tries the browser look first
                if (httpStatus == 428 && variants.remove(HeaderVariant.MINIMAL)) Recovery.RetryHeaders(HeaderVariant.MINIMAL)
                else variants.removeFirstOrNull()?.let { Recovery.RetryHeaders(it) } ?: Recovery.NextSource("the server refused every request style")
            }
            FailureKind.RATE_LIMITED ->
                if (!rateLimitRetried) { rateLimitRetried = true; Recovery.RetrySame(2500) } else Recovery.NextSource("the server is limiting requests")
            FailureKind.TIMEOUT, FailureKind.NETWORK ->
                if (sameRetries < maxSameRetries + 1) { sameRetries++; Recovery.RetrySame(600L * sameRetries) } else Recovery.NextSource("the connection kept failing")
            FailureKind.DECODER, FailureKind.UNSUPPORTED_FORMAT, FailureKind.AUDIO_UNSUPPORTED -> switchOr("this player cannot decode the stream")
            FailureKind.UNKNOWN ->
                if (sameRetries < 1) { sameRetries++; Recovery.RetrySame(800) } else switchOr("playback failed")
        }

        private fun switchOr(reason: String): Recovery {
            val e = engines.firstOrNull { it !in enginesTried }
            return if (e != null) { enginesTried.add(e); Recovery.SwitchEngine(e) } else Recovery.NextSource(reason)
        }
    }
}
