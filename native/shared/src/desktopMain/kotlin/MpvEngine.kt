package app.kinora.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import app.kinora.core.Engine
import app.kinora.core.Subtitles
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.awt.Canvas
import java.io.File

/* libmpv through JNA. libmpv-2.dll must be an LGPL build (see docs/LICENSES.md); it is loaded as a separate, replaceable file. */

internal interface Mpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(ctx: Pointer): Int
    fun mpv_terminate_destroy(ctx: Pointer)
    fun mpv_set_option_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_set_property_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_get_property_string(ctx: Pointer, name: String): Pointer?
    fun mpv_free(data: Pointer?)
    fun mpv_command(ctx: Pointer, args: Array<String>): Int
    fun mpv_wait_event(ctx: Pointer, timeout: Double): Pointer
    fun mpv_request_log_messages(ctx: Pointer, minLevel: String): Int
    fun mpv_error_string(error: Int): String
}

@Structure.FieldOrder("eventId", "error", "replyUserdata", "data")
internal open class MpvEvent(p: Pointer) : Structure(p) {
    @JvmField var eventId: Int = 0
    @JvmField var error: Int = 0
    @JvmField var replyUserdata: Long = 0
    @JvmField var data: Pointer? = null
    init { read() }
}

@Structure.FieldOrder("prefix", "level", "text", "logLevel")
internal open class MpvLog(p: Pointer) : Structure(p) {
    @JvmField var prefix: String? = null
    @JvmField var level: String? = null
    @JvmField var text: String? = null
    @JvmField var logLevel: Int = 0
    init { read() }
}

object MpvLibrary {
    internal val lib: Mpv? by lazy {
        try {
            val dir = System.getProperty("compose.application.resources.dir")
            val file = listOfNotNull(dir?.let { File(it, "libmpv-2.dll") }, File("libmpv-2.dll"), File("mpv-2.dll")).firstOrNull { it.exists() }
            Native.load(file?.absolutePath ?: "libmpv-2", Mpv::class.java)
        } catch (t: Throwable) { null }
    }
    val available: Boolean get() = lib != null
}

private const val SLOTS = 12

/** a blur of the picture inside up to [SLOTS] rounded boxes: this is what the glass panels sit on in Windows */
private fun glassShader(): String = buildString {
    for (i in 0 until SLOTS) for (k in listOf("x", "y", "w", "h", "r")) append("//!PARAM g$i$k\n//!TYPE DYNAMIC float\n0.0\n\n")
    append("//!HOOK OUTPUT\n//!BIND HOOKED\n//!DESC kinora glass\n\n")
    append("bool inbox(vec2 p, vec4 b, float r) { if (b.z <= 0.0) return false; vec2 s = HOOKED_size; vec2 q = abs((p - b.xy - b.zw * 0.5) * s) - b.zw * s * 0.5 + r * s.y; return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r * s.y <= 0.0; }\n")
    append("vec4 hook() {\n vec2 p = HOOKED_pos; bool g = false;\n")
    for (i in 0 until SLOTS) append(" g = g || inbox(p, vec4(g${i}x, g${i}y, g${i}w, g${i}h), g${i}r);\n")
    append(" if (!g) return HOOKED_tex(p);\n vec4 c = vec4(0.0); float rad = HOOKED_size.y * 0.022;\n")
    append(" for (int i = 0; i < 80; i++) { float f = sqrt((float(i) + 0.5) / 80.0); float a = float(i) * 2.39996; c += HOOKED_tex(p + HOOKED_pt * rad * f * vec2(cos(a), sin(a))); }\n return c / 80.0;\n}\n")
}

class MpvEngine : PlayerEngine {
    override val engine = Engine.MPV
    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state

    private val lib = MpvLibrary.lib
    private var ctx: Pointer? = null
    private var pending: MediaRequest? = null
    private var hwnd: Long = 0
    private var stopped = false
    private var started = false
    private var lastProblem: String? = null
    private val lock = Any()
    @Volatile private var glass: List<List<Float>> = emptyList()
    private var sent = ""
    override val blursGlass = true
    override fun setGlass(rects: List<List<Float>>) { glass = rects; applyGlass() }
    override fun setZoom(on: Boolean) = set("panscan", if (on) "1.0" else "0.0")

    /** the panels are placed in window fractions; the shader works in fractions of the video picture inside the window */
    @Synchronized
    private fun applyGlass() {
        val l = lib ?: return
        val c = ctx ?: return
        if (stopped) return
        fun n(k: String) = str(l, c, "osd-dimensions/$k")?.toFloatOrNull() ?: 0f
        val w = n("w"); val h = n("h"); val ml = n("ml"); val mt = n("mt")
        val vw = w - ml - n("mr"); val vh = h - mt - n("mb")
        if (vw <= 0f || vh <= 0f) return
        val opts = (0 until SLOTS).joinToString(",") { i ->
            val r = glass.getOrNull(i)
            val v = if (r == null) listOf(0f, 0f, 0f, 0f, 0f) else listOf((r[0] * w - ml) / vw, (r[1] * h - mt) / vh, r[2] * w / vw, r[3] * h / vh, r[4] * h / vh)
            "g${i}x=${v[0]},g${i}y=${v[1]},g${i}w=${v[2]},g${i}h=${v[3]},g${i}r=${v[4]}"
        }
        if (opts != sent) { sent = opts; set("glsl-shader-opts", opts) }
    }

    override fun load(request: MediaRequest) { synchronized(lock) { pending = request }; tryStart() }

    private fun attach(c: Canvas) {
        Thread {
            var waited = 0
            while (!c.isDisplayable && waited < 6_000 && !stopped) { Thread.sleep(50); waited += 50 }
            if (c.isDisplayable) { hwnd = Native.getComponentID(c); tryStart() }
        }.also { it.isDaemon = true }.start()
    }

    private fun tryStart() {
        val l = lib ?: run { _state.update { it.copy(status = PlayStatus.ERROR, error = PlayerError("libmpv is not installed")) }; return }
        val req: MediaRequest
        synchronized(lock) {
            if (started || pending == null || hwnd == 0L) return
            started = true
            req = pending!!
        }
        val c = l.mpv_create() ?: run { _state.update { it.copy(status = PlayStatus.ERROR, error = PlayerError("libmpv could not start")) }; return }
        ctx = c
        fun opt(n: String, v: String) { l.mpv_set_option_string(c, n, v) }
        opt("wid", hwnd.toString())
        opt("vo", "gpu-next"); opt("gpu-api", "d3d11"); opt("gpu-context", "d3d11")
        opt("hwdec", "auto-safe")
        opt("tls-verify", "no") // video hosts with expired or self-signed certificates still play
        opt("hdr-compute-peak", "yes"); opt("tone-mapping", "bt.2390"); opt("target-colorspace-hint", "yes")
        opt("ao", "wasapi"); opt("audio-channels", "auto-safe"); opt("audio-exclusive", "no")
        opt("cache", "yes"); opt("cache-secs", "120"); opt("demuxer-max-bytes", "300MiB"); opt("demuxer-max-back-bytes", "100MiB")
        // add-on streams often disguise HLS pieces as .jpg or .html; newer FFmpeg refuses those unless told not to
        opt("demuxer-lavf-o", "extension_picky=0,allowed_extensions=ALL,allowed_segment_extensions=ALL")
        opt("network-timeout", "20"); opt("stream-lavf-o", "reconnect=1,reconnect_streamed=1,reconnect_delay_max=5")
        opt("keep-open", "yes"); opt("idle", "yes"); opt("osc", "no"); opt("osd-level", "0"); opt("input-default-bindings", "no"); opt("input-vo-keyboard", "no")
        opt("sub-auto", "fuzzy"); opt("slang", "en,eng"); opt("embeddedfonts", "yes"); opt("sub-font-size", "46")
        req.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { opt("user-agent", it.value) }
        val rest = req.headers.filterKeys { !it.equals("User-Agent", true) }.map { "${it.key}: ${it.value.replace(",", "\\,")}" }
        if (rest.isNotEmpty()) opt("http-header-fields", rest.joinToString(","))
        opt("glsl-shaders", File.createTempFile("kinora-glass", ".glsl").apply { deleteOnExit(); writeText(glassShader()) }.absolutePath)
        l.mpv_request_log_messages(c, "warn")
        if (l.mpv_initialize(c) < 0) { _state.update { it.copy(status = PlayStatus.ERROR, error = PlayerError("libmpv could not initialise")) }; return }
        if (req.startMs > 0) l.mpv_set_property_string(c, "start", (req.startMs / 1000.0).toString())
        l.mpv_command(c, arrayOf("loadfile", req.url, "replace"))
        for (s in req.subtitles) l.mpv_command(c, arrayOf("sub-add", s.url, "auto"))
        _state.value = PlayerState(status = PlayStatus.LOADING)
        Thread({ events(l, c) }, "kinora-mpv").also { it.isDaemon = true }.start()
    }

    private fun str(l: Mpv, c: Pointer, name: String): String? {
        val p = l.mpv_get_property_string(c, name) ?: return null
        return try { p.getString(0) } finally { l.mpv_free(p) }
    }

    private fun events(l: Mpv, c: Pointer) {
        var nextPoll = 0L
        var loaded = false
        while (!stopped) {
            val ev = MpvEvent(l.mpv_wait_event(c, 0.25))
            when (ev.eventId) {
                1 -> break
                2 -> ev.data?.let { d -> MpvLog(d).text?.trim()?.let { t -> if (t.isNotEmpty()) lastProblem = t } }
                7 -> ev.data?.let { d ->
                    val reason = d.getInt(0)
                    val err = d.getInt(4)
                    if (reason == 4) {
                        val msg = lastProblem ?: l.mpv_error_string(err)
                        val http = Regex("HTTP error (\\d{3})").find(msg)?.groupValues?.get(1)?.toIntOrNull()
                        _state.update { it.copy(status = PlayStatus.ERROR, error = PlayerError(msg, http)) }
                    }
                }
                8 -> { loaded = true; tracks(l, c) }
                21 -> _state.update { it.copy(firstFrame = true, status = PlayStatus.READY) }
            }
            val now = System.currentTimeMillis()
            if (loaded && now >= nextPoll) {
                nextPoll = now + 400
                applyGlass()
                val pos = str(l, c, "time-pos")?.toDoubleOrNull() ?: 0.0
                val dur = str(l, c, "duration")?.toDoubleOrNull() ?: 0.0
                val cache = str(l, c, "demuxer-cache-time")?.toDoubleOrNull() ?: pos
                val paused = str(l, c, "pause") == "yes"
                val waiting = str(l, c, "paused-for-cache") == "yes"
                val eof = str(l, c, "eof-reached") == "yes"
                val w = str(l, c, "video-params/w"); val h = str(l, c, "video-params/h"); val codec = str(l, c, "video-codec")?.substringBefore(' ')
                _state.update {
                    it.copy(
                        positionMs = (pos * 1000).toLong(), durationMs = (dur * 1000).toLong(), bufferedMs = (cache * 1000).toLong(),
                        playing = !paused && !waiting && !eof,
                        status = if (eof) PlayStatus.ENDED else if (waiting) PlayStatus.BUFFERING else if (it.status == PlayStatus.ERROR) it.status else PlayStatus.READY,
                        videoInfo = if (w != null && h != null) "${w}x$h ${codec ?: ""}".trim() else it.videoInfo,
                    )
                }
            }
        }
        l.mpv_terminate_destroy(c)
    }

    private fun tracks(l: Mpv, c: Pointer) {
        val n = str(l, c, "track-list/count")?.toIntOrNull() ?: return
        val audio = ArrayList<TrackInfo>(); val subs = ArrayList<TrackInfo>()
        for (i in 0 until n) {
            val type = str(l, c, "track-list/$i/type") ?: continue
            val id = str(l, c, "track-list/$i/id") ?: continue
            val lang = str(l, c, "track-list/$i/lang")
            val label = Subtitles.trackLabel(lang, str(l, c, "track-list/$i/title"), forced = str(l, c, "track-list/$i/forced") == "yes")
            val sel = str(l, c, "track-list/$i/selected") == "yes"
            if (type == "audio") audio.add(TrackInfo("a$id", label, lang, sel)) else if (type == "sub") subs.add(TrackInfo("s$id", label, lang, sel))
        }
        _state.update { it.copy(audioTracks = audio, subtitleTracks = subs) }
    }

    private fun set(name: String, v: String) { val l = lib; val c = ctx; if (l != null && c != null) l.mpv_set_property_string(c, name, v) }

    override fun play() = set("pause", "no")
    override fun pause() = set("pause", "yes")
    override fun seekTo(positionMs: Long) { val l = lib; val c = ctx; if (l != null && c != null) l.mpv_command(c, arrayOf("seek", (positionMs / 1000.0).toString(), "absolute")) }
    override fun setSpeed(speed: Float) = set("speed", speed.toString())
    override fun tune(name: String, value: Float) { // other names are mpv's own
        when (name) {
            "sub-color" -> set("sub-color", "#%06X".format(SUB_COLORS.getOrElse(value.toInt()) { SUB_COLORS[0] }.second))
            "sub-bold" -> set("sub-bold", if (value > 0) "yes" else "no")
            "sub-box" -> { set("sub-border-style", if (value > 0) "background-box" else "outline-and-shadow"); set("sub-back-color", if (value > 0) "#B0000000" else "#00000000") }
            "sub-pos" -> set("sub-pos", value.toInt().toString())
            else -> set(name, value.toString())
        }
    }
    override fun chapters(): List<Pair<Long, String>> {
        val l = lib ?: return emptyList()
        val c = ctx ?: return emptyList()
        if (stopped) return emptyList()
        val count = str(l, c, "chapter-list/count")?.toIntOrNull() ?: 0
        return (0 until count).map { i ->
            val at = ((str(l, c, "chapter-list/$i/time")?.toDoubleOrNull() ?: 0.0) * 1000).toLong()
            at to (str(l, c, "chapter-list/$i/title") ?: "Chapter ${i + 1}")
        }
    }
    override val canDelay = true
    override fun details(): List<InfoGroup> {
        val l = lib ?: return emptyList()
        val c = ctx ?: return emptyList()
        if (stopped) return emptyList()
        fun p(name: String) = str(l, c, name)?.takeIf { it.isNotBlank() }
        val w = p("video-params/w")
        val h = p("video-params/h")
        return listOf(
            infoGroup(
                "VIDEO",
                "Codec" to p("video-format")?.uppercase(),
                "Resolution" to (if (w != null && h != null) "$w × $h" else null),
                "Frame rate" to p("container-fps")?.toDoubleOrNull()?.let { "%.3f fps".format(it) },
                "Bitrate" to p("video-bitrate")?.toDoubleOrNull()?.takeIf { it > 0 }?.let { "%.1f Mbps".format(it / 1e6) },
            ),
            infoGroup(
                "AUDIO",
                "Codec" to p("audio-codec-name")?.uppercase(),
                "Channels" to channelName(p("audio-params/channel-count")?.toIntOrNull()),
                "Sample rate" to p("audio-params/samplerate")?.toDoubleOrNull()?.let { "${it / 1000} kHz" },
                "Language" to p("current-tracks/audio/lang"),
            ),
        ).filter { it.rows.isNotEmpty() }
    }

    override fun stats(): String? {
        val l = lib ?: return null
        val c = ctx ?: return null
        if (stopped) return null
        val kbps = (str(l, c, "video-bitrate")?.toDoubleOrNull() ?: 0.0).toLong() / 1000
        val buffer = str(l, c, "demuxer-cache-duration")?.toDoubleOrNull()?.toInt() ?: 0
        return "Bitrate $kbps kb/s, dropped frames ${str(l, c, "frame-drop-count") ?: "0"}, buffer $buffer s"
    }
    override fun selectAudio(id: String) = set("aid", id.drop(1))
    override fun selectSubtitle(id: String?) = set("sid", id?.drop(1) ?: "no")
    override fun release() { stopped = true; val l = lib; val c = ctx; if (l != null && c != null) l.mpv_command(c, arrayOf("quit")) }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    override fun Surface(modifier: Modifier) {
        SwingPanel(
            modifier = modifier,
            background = Color.Black,
            factory = { Canvas().also { it.background = java.awt.Color.BLACK; attach(it) } },
        )
    }
}
