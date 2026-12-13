package app.kinora.core

/* Time helpers that work the same on every platform (no date library needed). */

object Clock {
    /** 2026-12-10T14:03:05.123Z, the format the website writes into kinora_users.updated_at */
    fun isoUtc(epochMs: Long): String {
        val days = epochMs.floorDiv(86_400_000L)
        val msOfDay = epochMs.mod(86_400_000L)
        val z = days + 719_468
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = mp + (if (mp < 10) 3 else -9)
        val y = yoe + era * 400 + (if (m <= 2) 1 else 0)
        fun p(n: Long, w: Int) = n.toString().padStart(w, '0')
        val h = msOfDay / 3_600_000
        val mi = msOfDay / 60_000 % 60
        val s = msOfDay / 1_000 % 60
        return "${p(y, 4)}-${p(m, 2)}-${p(d, 2)}T${p(h, 2)}:${p(mi, 2)}:${p(s, 2)}.${p(msOfDay % 1000, 3)}Z"
    }

    /** 3725 -> "1:02:05", 125 -> "2:05" */
    fun clock(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = s / 60 % 60
        val sec = s % 60
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${sec.toString().padStart(2, '0')}" else "$m:${sec.toString().padStart(2, '0')}"
    }

    /** "148 min", "2h 28m", "2h", "45m", "1 h 5 min" -> seconds; null when it is not a length */
    fun parseRuntime(text: String?): Int? {
        val t = text?.lowercase() ?: return null
        val h = Regex("(\\d+)\\s*h").find(t)?.groupValues?.get(1)?.toIntOrNull()
        val m = Regex("(\\d+)\\s*m").find(t)?.groupValues?.get(1)?.toIntOrNull()
        if (h == null && m == null) return null
        return ((h ?: 0) * 60 + (m ?: 0)) * 60
    }

    /** minutes left as shown on a Continue Watching card: "1h 30m left", "12m left" */
    fun left(positionSec: Double, durationSec: Double): String {
        val rest = (durationSec - positionSec).toLong().coerceAtLeast(0) / 60
        return if (rest >= 60) "${rest / 60}h ${rest % 60}m left" else "${rest}m left"
    }
}
