package app.kinora.player

import android.content.Context
import app.kinora.ui.VideoGlass
import dev.chrisbanes.haze.hazeSource
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.kinora.core.Engine
import app.kinora.core.Subtitles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * Android's fallback engine: libVLC (LGPL-2.1, shipped as separate shared libraries). Used when Media3 cannot decode a stream: DTS / TrueHD
 * sound, unusual containers, styled ASS subtitles, AV1 or 10-bit HEVC on a device without hardware support. Software decoding is slower on
 * 4K, which the ranking already accounts for. Only User-Agent and Referer can be passed through to libVLC.
 */
class VlcEngine(private val ctx: Context) : PlayerEngine {
    override val engine = Engine.LIBVLC
    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state
    private val main = Handler(Looper.getMainLooper())

    private var lib: LibVLC? = null
    private var player by mutableStateOf<MediaPlayer?>(null)
    private var released = false

    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (released) return
            _state.update { it.copy(positionMs = p.time.coerceAtLeast(0), durationMs = p.length.coerceAtLeast(0), playing = p.isPlaying) }
            main.postDelayed(this, 400)
        }
    }

    override fun load(request: MediaRequest) {
        main.post {
            if (released) return@post
            val l = LibVLC(ctx, arrayListOf("--network-caching=4000", "--file-caching=3000", "--no-drop-late-frames", "--no-skip-frames", "--avcodec-hw=any"))
            lib = l
            val p = MediaPlayer(l)
            p.setEventListener { e ->
                when (e.type) {
                    MediaPlayer.Event.Opening -> _state.update { it.copy(status = PlayStatus.LOADING) }
                    MediaPlayer.Event.Buffering -> _state.update { it.copy(status = if (e.buffering >= 100f) PlayStatus.READY else PlayStatus.BUFFERING) }
                    MediaPlayer.Event.Playing -> _state.update { it.copy(status = PlayStatus.READY, playing = true) }
                    MediaPlayer.Event.Paused -> _state.update { it.copy(playing = false) }
                    MediaPlayer.Event.Vout -> if (e.voutCount > 0) _state.update { it.copy(firstFrame = true) }
                    MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESSelected -> refreshTracks(p)
                    MediaPlayer.Event.EndReached -> _state.update { it.copy(status = PlayStatus.ENDED, playing = false) }
                    MediaPlayer.Event.EncounteredError -> _state.update { it.copy(status = PlayStatus.ERROR, error = PlayerError("libVLC could not play this stream")) }
                    else -> {}
                }
            }
            val m = Media(l, Uri.parse(request.url))
            request.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { m.addOption(":http-user-agent=${it.value}") }
            request.headers.entries.firstOrNull { it.key.equals("Referer", true) }?.let { m.addOption(":http-referrer=${it.value}") }
            if (request.startMs > 0) m.addOption(":start-time=${request.startMs / 1000}")
            m.setHWDecoderEnabled(true, false)
            p.media = m
            m.release()
            for (s in request.subtitles) p.addSlave(IMedia.Slave.Type.Subtitle, Uri.parse(s.url), false)
            _state.value = PlayerState(status = PlayStatus.LOADING)
            player = p
            main.post(ticker)
        }
    }

    private fun refreshTracks(p: MediaPlayer) {
        val a = (p.audioTracks ?: emptyArray()).filter { it.id >= 0 }.map { TrackInfo("a${it.id}", Subtitles.trackLabel(null, it.name), null, it.id == p.audioTrack) }
        val s = (p.spuTracks ?: emptyArray()).filter { it.id >= 0 }.map { TrackInfo("s${it.id}", Subtitles.trackLabel(null, it.name), null, it.id == p.spuTrack) }
        _state.update { it.copy(audioTracks = a, subtitleTracks = s) }
    }

    override fun play() { main.post { player?.play() } }
    override fun pause() { main.post { player?.pause() } }
    override fun seekTo(positionMs: Long) { main.post { player?.time = positionMs } }
    override fun setSpeed(speed: Float) { main.post { player?.rate = speed } }
    override val canDelay = true
    private var textureOk = true
    override fun preferOverlaySurface(allow: Boolean) { textureOk = allow }
    override fun tune(name: String, value: Float) {
        main.post {
            val p = player ?: return@post
            if (name == "volume") p.setVolume(value.toInt())
            if (name == "sub-delay") p.setSpuDelay((value * 1_000_000).toLong())
            if (name == "audio-delay") p.setAudioDelay((value * 1_000_000).toLong())
        }
    }
    override fun selectAudio(id: String) { main.post { id.drop(1).toIntOrNull()?.let { player?.audioTrack = it } } }
    override fun selectSubtitle(id: String?) { main.post { player?.spuTrack = id?.drop(1)?.toIntOrNull() ?: -1 } }

    override fun release() {
        released = true
        main.removeCallbacks(ticker)
        main.post {
            player?.setEventListener(null)
            player?.stop(); player?.detachViews(); player?.release(); player = null
            lib?.release(); lib = null
        }
    }

    @Composable
    override fun Surface(modifier: Modifier) {
        val p = player
        val haze = if (textureOk) VideoGlass.haze else null
        AndroidView(
            modifier = if (haze != null) modifier.hazeSource(haze) else modifier,
            factory = { c -> VLCVideoLayout(c) },
            // the last "true" asks VLC for a TextureView, which the glass panels can blur
            update = { layout -> if (p != null && !p.vlcVout.areViewsAttached()) p.attachViews(layout, null, true, textureOk) },
        )
    }
}
