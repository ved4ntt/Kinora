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
        opt("network-timeout", "20"); opt("stream-lavf-o", "reconnect=1,reconnect_streamed=1,reconnect_delay_max=5")
        opt("keep-open", "yes"); opt("idle", "yes"); opt("osc", "no"); opt("osd-level", "0"); opt("input-default-bindings", "no"); opt("input-vo-keyboard", "no")
        opt("sub-auto", "fuzzy"); opt("slang", "en,eng"); opt("embeddedfonts", "yes"); opt("sub-font-size", "46")
        req.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { opt("user-agent", it.value) }
        val rest = req.headers.filterKeys { !it.equals("User-Agent", true) }.map { "${it.key}: ${it.value.replace(",", "%2C")}" }
        if (rest.isNotEmpty()) opt("http-header-fields", rest.joinToString(","))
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
            val label = Subtitles.trackLabel(str(l, c, "track-list/$i/lang"), str(l, c, "track-list/$i/title"), forced = str(l, c, "track-list/$i/forced") == "yes")
            val sel = str(l, c, "track-list/$i/selected") == "yes"
            if (type == "audio") audio.add(TrackInfo("a$id", label, null, sel)) else if (type == "sub") subs.add(TrackInfo("s$id", label, null, sel))
        }
        _state.update { it.copy(audioTracks = audio, subtitleTracks = subs) }
    }

    private fun set(name: String, v: String) { val l = lib; val c = ctx; if (l != null && c != null) l.mpv_set_property_string(c, name, v) }

    override fun play() = set("pause", "no")
    override fun pause() = set("pause", "yes")
    override fun seekTo(positionMs: Long) { val l = lib; val c = ctx; if (l != null && c != null) l.mpv_command(c, arrayOf("seek", (positionMs / 1000.0).toString(), "absolute")) }
    override fun setSpeed(speed: Float) = set("speed", speed.toString())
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
