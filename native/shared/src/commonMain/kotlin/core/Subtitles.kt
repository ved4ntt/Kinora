package app.kinora.core

/* Subtitle formats and language names. */

enum class SubFormat { SRT, VTT, ASS, SUB, UNKNOWN }

object Subtitles {
    fun sniff(url: String?, head: String? = null): SubFormat {
        val h = head?.trimStart('\uFEFF', ' ', '\n', '\r')?.take(400)?.lowercase().orEmpty()
        if (h.startsWith("webvtt")) return SubFormat.VTT
        if (h.startsWith("[script info]") || h.contains("[v4+ styles]") || h.contains("[v4 styles]")) return SubFormat.ASS
        if (Regex("^\\d+\\s*\\r?\\n\\d\\d:\\d\\d:\\d\\d[,.]\\d\\d\\d\\s*-->").containsMatchIn(h)) return SubFormat.SRT
        val path = (url ?: "").substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".vtt") -> SubFormat.VTT
            path.endsWith(".ass") || path.endsWith(".ssa") -> SubFormat.ASS
            path.endsWith(".srt") -> SubFormat.SRT
            path.endsWith(".sub") -> SubFormat.SUB
            else -> SubFormat.UNKNOWN
        }
    }

    /** Styled ASS/SSA (positioned text, karaoke, signs) needs a libass-class renderer; the engine list is reordered for it. */
    fun preferEnginesFor(format: SubFormat, chain: List<Engine>): List<Engine> =
        if (format != SubFormat.ASS) chain
        else chain.sortedBy { if (it == Engine.MPV || it == Engine.LIBVLC) 0 else 1 } // sortedBy is stable: the platform's own order is kept inside each group

    fun mimeType(f: SubFormat): String = when (f) {
        SubFormat.VTT -> "text/vtt"
        SubFormat.ASS -> "text/x-ssa"
        SubFormat.SUB -> "application/x-subrip"
        else -> "application/x-subrip"
    }

    // iso639-1, iso639-2 (b/t) and the name, for the languages Kinora's add-ons actually return
    private val langs = listOf(
        Triple("en", "eng", "English"), Triple("hi", "hin", "Hindi"), Triple("ta", "tam", "Tamil"), Triple("te", "tel", "Telugu"),
        Triple("ml", "mal", "Malayalam"), Triple("kn", "kan", "Kannada"), Triple("bn", "ben", "Bengali"), Triple("pa", "pan", "Punjabi"),
        Triple("mr", "mar", "Marathi"), Triple("gu", "guj", "Gujarati"), Triple("ur", "urd", "Urdu"), Triple("es", "spa", "Spanish"),
        Triple("fr", "fre|fra", "French"), Triple("de", "ger|deu", "German"), Triple("it", "ita", "Italian"), Triple("pt", "por", "Portuguese"),
        Triple("ru", "rus", "Russian"), Triple("ja", "jpn", "Japanese"), Triple("ko", "kor", "Korean"), Triple("zh", "chi|zho", "Chinese"),
        Triple("ar", "ara", "Arabic"), Triple("tr", "tur", "Turkish"), Triple("th", "tha", "Thai"), Triple("id", "ind", "Indonesian"),
        Triple("vi", "vie", "Vietnamese"), Triple("nl", "dut|nld", "Dutch"), Triple("pl", "pol", "Polish"), Triple("sv", "swe", "Swedish"),
        Triple("da", "dan", "Danish"), Triple("no", "nor", "Norwegian"), Triple("fi", "fin", "Finnish"), Triple("el", "gre|ell", "Greek"),
        Triple("he", "heb", "Hebrew"), Triple("cs", "cze|ces", "Czech"), Triple("hu", "hun", "Hungarian"), Triple("ro", "rum|ron", "Romanian"),
        Triple("uk", "ukr", "Ukrainian"), Triple("fa", "per|fas", "Persian"), Triple("ms", "may|msa", "Malay"), Triple("fil", "fil|tgl", "Filipino"),
    )

    /** any of "en", "eng", "en-US", "pt_BR", "English" -> "en"; unknown codes come back lower-cased */
    fun normalizeLang(code: String?): String {
        val c = (code ?: "").trim().lowercase().replace('_', '-')
        if (c.isEmpty() || c == "und" || c == "unk") return "und"
        val base = c.substringBefore('-')
        for ((a, b, name) in langs) if (base == a || b.split('|').contains(base) || c == name.lowercase()) return a
        return base
    }

    fun languageName(code: String?): String {
        val n = normalizeLang(code)
        if (n == "und") return "Unknown"
        return langs.firstOrNull { it.first == n }?.third ?: (code ?: n).replaceFirstChar { it.uppercase() }
    }

    fun trackLabel(lang: String?, title: String? = null, forced: Boolean = false, hearingImpaired: Boolean = false): String {
        val base = languageName(lang)
        val extra = ArrayList<String>()
        if (forced) extra.add("forced")
        if (hearingImpaired) extra.add("SDH")
        val t = title?.trim().orEmpty()
        if (t.isNotEmpty() && !t.equals(base, ignoreCase = true) && !t.equals(lang, ignoreCase = true)) extra.add(t)
        return if (extra.isEmpty()) base else "$base (${extra.joinToString(", ")})"
    }
}
