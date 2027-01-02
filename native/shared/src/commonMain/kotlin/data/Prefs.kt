package app.kinora.data

import app.kinora.core.RankPrefs

/** Playback preferences, kept per device (a phone and a TV want different things). */
class Prefs(private val store: KeyValueStore) {
    var preferredHeight: Int
        get() = store.get("pref.height")?.toIntOrNull() ?: 1080
        set(v) = store.put("pref.height", v.toString())

    var minHeight: Int
        get() = store.get("pref.min")?.toIntOrNull() ?: 720
        set(v) = store.put("pref.min", v.toString())

    var languages: List<String>
        get() = (store.get("pref.lang") ?: "en").split(',').filter { it.isNotBlank() }
        set(v) = store.put("pref.lang", v.joinToString(","))

    var preferHdr: Boolean
        get() = store.get("pref.hdr") != "0"
        set(v) = store.put("pref.hdr", if (v) "1" else "0")

    var allowCam: Boolean
        get() = store.get("pref.cam") == "1"
        set(v) = store.put("pref.cam", if (v) "1" else "0")

    var autoPlay: Boolean
        get() = store.get("pref.auto") != "0"
        set(v) = store.put("pref.auto", if (v) "1" else "0")

    var audioLang: String
        get() = store.get("pref.audio") ?: ""
        set(v) = store.put("pref.audio", v)
    fun rankPrefs(durationSec: Int? = null) = RankPrefs(
        preferredHeight = preferredHeight, minHeight = minHeight, languages = languages, allowCam = allowCam, preferHdr = preferHdr, durationSec = durationSec,
    )
}
