package app.kinora.core

/*
 * Reading what a stream really is (quality, codec, HDR, audio, size, source type) from the text sources put in it, deciding which player
 * engine can play it on THIS device, and ranking the list. Pure logic: no network, no UI, covered by unit tests (native/tools).
 */

enum class Codec { AVC, HEVC, AV1, VP9, OTHER }
enum class Hdr { NONE, HDR10, HDR10_PLUS, DOLBY_VISION }
enum class AudioFormat { AAC, AC3, EAC3, ATMOS, TRUEHD, DTS, DTS_HD, OPUS, FLAC }
enum class SourceKind { DIRECT, TORRENT, EXTERNAL, YOUTUBE }
enum class Engine { MEDIA3, LIBVLC, MPV, HTML5 }
enum class Level { OK, DEGRADED, NO }

data class StreamInfo(
    val stream: Stream,
    val kind: SourceKind,
    val height: Int,
    val codec: Codec,
    val tenBit: Boolean,
    val hdr: Hdr,
    val audio: Set<AudioFormat>,
    val sizeBytes: Long?,
    val seeders: Int?,
    val cam: Boolean,
    val sample: Boolean,
    val source: String,
    val languages: Set<String>,
    val host: String?,
)

/** What this device can do. Android and Windows fill it from the real decoders; the browser from MediaCapabilities. */
data class DeviceCaps(
    val engines: List<Engine>,
    val maxHeight: Int = 2160,
    val hevc: Boolean = true,
    val av1: Boolean = false,
    val vp9: Boolean = true,
    val tenBit: Boolean = true,
    val hdr10: Boolean = false,
    val dolbyVision: Boolean = false,
    /** audio the platform sends to the receiver untouched (Atmos, DD+, TrueHD ...) */
    val passthrough: Set<AudioFormat> = emptySet(),
    val p2p: Boolean = false,
    /** measured download speed in Mbit/s, null = unknown */
    val netMbps: Double? = null,
)

data class Playability(val level: Level, val notes: List<String>)

data class RankPrefs(
    val preferredHeight: Int = 1080,
    val minHeight: Int = 720,
    /** ISO 639-1 codes, best first, e.g. ["en", "hi"] */
    val languages: List<String> = emptyList(),
    /** add-on ids, best first (for example the add-on you trust most) */
    val addonOrder: List<String> = emptyList(),
    val allowCam: Boolean = false,
    val preferHdr: Boolean = true,
    val durationSec: Int? = null,
)

data class Ranked(val info: StreamInfo, val score: Double, val engines: List<Engine>, val notes: List<String>) {
    val playable: Boolean get() = engines.isNotEmpty()
}

object StreamRanking {
    private val I = RegexOption.IGNORE_CASE

    private val camRe = Regex("(?<![\\w])(cam(rip)?|hd-?cam|hd-?ts|telesync|tele-?cine|hd-?tc|dvd-?scr(eener)?|screener|r5)(?![\\w])", I)
    private val sampleRe = Regex("(?<![\\w])sample(?![\\w])", I)
    private val sizeRe = Regex("(\\d+(?:[.,]\\d+)?)\\s*(TB|GB|MB)(?![a-z])", I)
    private val seedRe = Regex("(?:\uD83D\uDC64|seeders?[:\\s]|\\bS:\\s*)\\s*(\\d{1,6})", I)

    private val langWords = mapOf(
        "english" to "en", "hindi" to "hi", "tamil" to "ta", "telugu" to "te", "malayalam" to "ml", "kannada" to "kn", "bengali" to "bn",
        "punjabi" to "pa", "marathi" to "mr", "spanish" to "es", "french" to "fr", "german" to "de", "italian" to "it", "portuguese" to "pt",
        "russian" to "ru", "japanese" to "ja", "korean" to "ko", "chinese" to "zh", "arabic" to "ar", "turkish" to "tr", "thai" to "th",
    )

    fun analyze(s: Stream): StreamInfo {
        val t = s.label
        val kind = when {
            s.isDirect -> SourceKind.DIRECT
            s.isTorrent -> SourceKind.TORRENT
            !s.ytId.isNullOrBlank() -> SourceKind.YOUTUBE
            else -> SourceKind.EXTERNAL
        }
        val height = when {
            Regex("(?<![\\w])(2160p?|4k|uhd)(?![\\w])", I).containsMatchIn(t) -> 2160
            Regex("(?<![\\w])1440p?(?![\\w])", I).containsMatchIn(t) -> 1440
            Regex("(?<![\\w])(1080p?|fhd)(?![\\w])", I).containsMatchIn(t) -> 1080
            Regex("(?<![\\w])720p?(?![\\w])", I).containsMatchIn(t) -> 720
            Regex("(?<![\\w])576p?(?![\\w])", I).containsMatchIn(t) -> 576
            Regex("(?<![\\w])480p?(?![\\w])", I).containsMatchIn(t) -> 480
            Regex("(?<![\\w])360p?(?![\\w])", I).containsMatchIn(t) -> 360
            else -> 0
        }
        val codec = when {
            Regex("hevc|h\\.?265|x265", I).containsMatchIn(t) -> Codec.HEVC
            Regex("(?<![\\w])av1(?![\\w])", I).containsMatchIn(t) -> Codec.AV1
            Regex("(?<![\\w])vp9(?![\\w])", I).containsMatchIn(t) -> Codec.VP9
            Regex("(?<![\\w])(avc|h\\.?264|x264)(?![\\w])", I).containsMatchIn(t) -> Codec.AVC
            else -> Codec.OTHER
        }
        val hdr = when {
            Regex("dolby[\\s.-]?vision|dovi|(?<![\\w])dv(?![\\w])", I).containsMatchIn(t) -> Hdr.DOLBY_VISION
            Regex("hdr10\\+|hdr10plus", I).containsMatchIn(t) -> Hdr.HDR10_PLUS
            Regex("hdr10|(?<![\\w])hdr(?![\\w])", I).containsMatchIn(t) -> Hdr.HDR10
            else -> Hdr.NONE
        }
        val tenBit = hdr != Hdr.NONE || Regex("10[\\s-]?bit|hi10|main[\\s-]?10", I).containsMatchIn(t)

        val audio = LinkedHashSet<AudioFormat>()
        if (Regex("atmos", I).containsMatchIn(t)) audio.add(AudioFormat.ATMOS)
        if (Regex("dd\\+|ddp|e-?ac-?3", I).containsMatchIn(t)) audio.add(AudioFormat.EAC3)
        if (Regex("(?<![\\w])(dd[\\s.]?[257]|ac-?3|dolby[\\s-]digital(?!\\s*plus))", I).containsMatchIn(t)) audio.add(AudioFormat.AC3)
        if (Regex("true-?hd", I).containsMatchIn(t)) audio.add(AudioFormat.TRUEHD)
        if (Regex("dts-?(hd|ma|x)", I).containsMatchIn(t)) audio.add(AudioFormat.DTS_HD)
        else if (Regex("(?<![\\w])dts(?![\\w])", I).containsMatchIn(t)) audio.add(AudioFormat.DTS)
        if (Regex("(?<![\\w])aac(?![\\w])", I).containsMatchIn(t)) audio.add(AudioFormat.AAC)
        if (Regex("(?<![\\w])opus(?![\\w])", I).containsMatchIn(t)) audio.add(AudioFormat.OPUS)
        if (Regex("(?<![\\w])flac(?![\\w])", I).containsMatchIn(t)) audio.add(AudioFormat.FLAC)

        val size = s.videoSize ?: sizeRe.find(t)?.let { m ->
            val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let null
            val mult = when (m.groupValues[2].uppercase()) { "TB" -> 1e12; "GB" -> 1e9; else -> 1e6 }
            (n * mult).toLong()
        }
        val seeders = seedRe.find(t)?.groupValues?.get(1)?.toIntOrNull()
        val source = when {
            Regex("remux", I).containsMatchIn(t) -> "REMUX"
            Regex("blu-?ray|bdrip|brrip", I).containsMatchIn(t) -> "BLURAY"
            Regex("web-?dl", I).containsMatchIn(t) -> "WEB-DL"
            Regex("web-?rip", I).containsMatchIn(t) -> "WEBRIP"
            Regex("hdtv", I).containsMatchIn(t) -> "HDTV"
            Regex("dvd-?rip|(?<![\\w])dvd(?![\\w])", I).containsMatchIn(t) -> "DVD"
            else -> ""
        }
        val langs = LinkedHashSet<String>()
        val low = t.lowercase()
        for ((w, c) in langWords) if (low.contains(w)) langs.add(c)
        if (Regex("(?<![\\w])multi([\\s-]?(audio|lang))?(?![\\w])|dual[\\s-]?audio", I).containsMatchIn(t)) langs.add("multi")
        val host = s.url?.let { hostOf(it) }
        return StreamInfo(
            stream = s, kind = kind, height = height, codec = codec, tenBit = tenBit, hdr = hdr, audio = audio, sizeBytes = size, seeders = seeders,
            cam = camRe.containsMatchIn(t), sample = sampleRe.containsMatchIn(t), source = source, languages = langs, host = host,
        )
    }

    fun hostOf(url: String): String? = Regex("^[a-z][a-z0-9+.-]*://([^/:?#]+)", I).find(url)?.groupValues?.get(1)?.lowercase()

    // ------------------------------------------------------------------ can this engine play it?

    private fun softwareEngine(e: Engine) = e == Engine.MPV || e == Engine.LIBVLC

    fun playability(info: StreamInfo, engine: Engine, caps: DeviceCaps): Playability {
        val notes = ArrayList<String>()
        var level = Level.OK
        fun degrade(n: String) { if (level == Level.OK) level = Level.DEGRADED; notes.add(n) }
        fun no(n: String) { level = Level.NO; notes.add(n) }

        when (info.kind) {
            SourceKind.TORRENT -> if (!caps.p2p) no("needs a torrent engine, which is off or not available on this device")
            SourceKind.EXTERNAL -> no("opens in another app or the browser")
            SourceKind.YOUTUBE -> no("trailer only")
            SourceKind.DIRECT -> {}
        }
        if (level == Level.NO) return Playability(level, notes)

        if (engine == Engine.HTML5 && info.stream.notWebReady) no("the source says it is not playable in a browser")

        val hardware = engine == Engine.MEDIA3 || engine == Engine.HTML5
        if (hardware) {
            when (info.codec) {
                Codec.HEVC -> if (!caps.hevc) no("this device cannot decode HEVC")
                Codec.AV1 -> if (!caps.av1) no("this device cannot decode AV1")
                Codec.VP9 -> if (!caps.vp9) no("this device cannot decode VP9")
                else -> {}
            }
            if (info.tenBit && !caps.tenBit) no("this device cannot decode 10-bit video")
            if (info.hdr == Hdr.DOLBY_VISION && !caps.dolbyVision) degrade("Dolby Vision plays as HDR10 or standard picture here")
            if ((info.hdr == Hdr.HDR10 || info.hdr == Hdr.HDR10_PLUS) && !caps.hdr10) degrade("HDR shown as standard picture (the screen is not HDR)")
            val unsupportedAudio = info.audio.isNotEmpty() && info.audio.all { it in setOf(AudioFormat.DTS, AudioFormat.DTS_HD, AudioFormat.TRUEHD) && it !in caps.passthrough }
            if (unsupportedAudio && engine == Engine.MEDIA3) degrade("DTS / TrueHD sound is not supported by this player, another engine is used first")
            if (unsupportedAudio && engine == Engine.HTML5) no("the browser cannot play this audio")
            if (engine == Engine.HTML5 && info.audio.any { it == AudioFormat.EAC3 || it == AudioFormat.AC3 || it == AudioFormat.ATMOS } && info.audio.none { it == AudioFormat.AAC }) {
                degrade("Dolby audio plays only in browsers that support it")
            }
        } else if (softwareEngine(engine)) {
            val heavy = info.height >= 2160 && (info.codec == Codec.HEVC || info.codec == Codec.AV1) && info.tenBit
            if (heavy && engine == Engine.LIBVLC) degrade("4K 10-bit video may stutter in this fallback player")
        }
        if (info.height > caps.maxHeight && caps.maxHeight > 0) degrade("above this screen's resolution, scaled down")
        return Playability(level, notes)
    }

    /** engines that can play it, best first: fully capable engines before degraded ones, each group in the platform's own order */
    fun engineChain(info: StreamInfo, caps: DeviceCaps): List<Engine> {
        val ok = ArrayList<Engine>()
        val degraded = ArrayList<Engine>()
        for (e in caps.engines) when (playability(info, e, caps).level) {
            Level.OK -> ok.add(e)
            Level.DEGRADED -> degraded.add(e)
            Level.NO -> {}
        }
        return ok + degraded
    }

    // ------------------------------------------------------------------ ranking

    fun rank(streams: List<Stream>, prefs: RankPrefs, caps: DeviceCaps): List<Ranked> {
        val scored = ArrayList<Pair<Int, Ranked>>()
        streams.forEachIndexed { idx, s ->
            val info = analyze(s)
            if ((info.cam || info.sample) && !prefs.allowCam) return@forEachIndexed
            val chain = engineChain(info, caps)
            val notes = ArrayList<String>()
            var sc = 0.0

            sc += when {
                info.height >= 2160 -> 62.0
                info.height >= 1440 -> 56.0
                info.height >= 1080 -> 54.0
                info.height >= 720 -> 38.0
                info.height >= 576 -> 18.0
                info.height >= 480 -> 12.0
                info.height > 0 -> 4.0
                else -> 20.0 // unknown quality: neither rewarded nor buried
            }
            if (info.height in 1..<prefs.minHeight) { sc -= 100.0; notes.add("below the quality floor") }
            if (info.height > prefs.preferredHeight && prefs.preferredHeight in 1..<2160) sc -= 14.0

            // does the connection keep up? needed Mbit/s from file size and film length, else a typical figure for the quality
            val net = caps.netMbps
            if (net != null && net > 0) {
                val dur = prefs.durationSec
                val need = if (info.sizeBytes != null && dur != null && dur > 0) info.sizeBytes * 8.0 / 1e6 / dur else typicalMbps(info.height)
                if (need > net * 1.2) { sc -= 80.0; notes.add("needs more bandwidth than measured") }
                else if (need > net * 0.75) { sc -= 35.0; notes.add("close to the measured speed") }
            }

            // the connection can take it: among equals, the bigger file wins
            if (net != null && info.sizeBytes != null && notes.none { "measured" in it }) sc += minOf(info.sizeBytes / 1e9, 12.0)

            when (info.codec) {
                Codec.AVC -> sc += 4.0
                Codec.AV1 -> if (!caps.av1 && Engine.MEDIA3 in chain.take(1)) sc -= 10.0
                else -> {}
            }
            val top = chain.firstOrNull()
            val tonemaps = top != null && softwareEngine(top) && top == Engine.MPV
            if (prefs.preferHdr) {
                sc += when (info.hdr) {
                    Hdr.DOLBY_VISION -> if (caps.dolbyVision) 8.0 else if (tonemaps) 3.0 else -4.0
                    Hdr.HDR10_PLUS, Hdr.HDR10 -> if (caps.hdr10) 6.0 else if (tonemaps) 3.0 else -6.0
                    Hdr.NONE -> 0.0
                }
            }
            sc += when (info.source) { "REMUX" -> 8.0; "BLURAY" -> 6.0; "WEB-DL" -> 5.0; "WEBRIP" -> 3.0; "HDTV" -> 1.0; "DVD" -> -4.0; else -> 0.0 }
            for (a in info.audio) sc += when (a) { AudioFormat.ATMOS, AudioFormat.EAC3 -> 3.0; AudioFormat.AC3 -> 2.0; AudioFormat.AAC -> 1.0; else -> 0.0 }.coerceAtMost(3.0)

            sc += if (info.kind == SourceKind.DIRECT) 10.0 else (minOf(info.seeders ?: 0, 100) / 10.0)
            val ai = prefs.addonOrder.indexOf(s.addonId)
            if (ai >= 0) sc += maxOf(0.0, 20.0 - ai * 4.0)

            val pl = prefs.languages
            val best = pl.indexOfFirst { it in info.languages }
            if (best >= 0) sc += if (best == 0) 8.0 else 4.0 else if ("multi" in info.languages) sc += 3.0
            if (info.sizeBytes != null && info.sizeBytes < 200_000_000L && info.height >= 1080) { sc -= 15.0; notes.add("suspiciously small for this quality") }

            if (chain.isEmpty()) {
                notes.addAll(engineNotes(info, caps))
                sc -= 1000.0
            }
            scored.add(idx to Ranked(info, sc, chain, notes))
        }
        return scored.sortedWith(compareByDescending<Pair<Int, Ranked>> { it.second.score }.thenBy { it.first }).map { it.second }
    }

    private fun engineNotes(info: StreamInfo, caps: DeviceCaps): List<String> =
        caps.engines.firstOrNull()?.let { playability(info, it, caps).notes } ?: listOf("no player engine available")

    private fun typicalMbps(height: Int) = when {
        height >= 2160 -> 25.0
        height >= 1440 -> 14.0
        height >= 1080 -> 8.0
        height >= 720 -> 4.0
        else -> 2.0
    }

    /** the stream to start without asking: the best playable one that meets the quality floor, else the best playable one */
    fun autoPick(ranked: List<Ranked>, prefs: RankPrefs): Ranked? =
        ranked.firstOrNull { it.playable && (it.info.height == 0 || it.info.height >= prefs.minHeight) } ?: ranked.firstOrNull { it.playable }
}
