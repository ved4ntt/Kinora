package app.kinora.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.kinora.core.Engine
import app.kinora.core.SubtitleRef
import kotlinx.coroutines.flow.StateFlow

enum class PlayStatus { IDLE, LOADING, BUFFERING, READY, ENDED, ERROR }

data class TrackInfo(val id: String, val label: String, val language: String?, val selected: Boolean)

/** one block of the info panel, such as VIDEO with its codec and resolution */
data class InfoGroup(val title: String, val rows: List<Pair<String, String>>)

fun infoGroup(title: String, vararg rows: Pair<String, String?>) = InfoGroup(title, rows.mapNotNull { (k, v) -> v?.let { k to it } })

fun channelName(n: Int?): String? = when {
    n == null || n <= 0 -> null
    n == 1 -> "Mono"
    n == 2 -> "Stereo"
    n == 6 -> "5.1"
    n == 8 -> "7.1"
    else -> "$n channels"
}

/** subtitle text colours (RGB), shared by the player panel, Settings and the players */
val SUB_COLORS = listOf("White" to 0xFFFFFF, "Yellow" to 0xFFE14D, "Cyan" to 0x33D6FF, "Green" to 0x5CE68A, "Red" to 0xFF7A7A)

data class PlayerError(val message: String, val httpStatus: Int? = null)

data class PlayerState(
    val status: PlayStatus = PlayStatus.IDLE,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    /** true once the first video frame has actually been drawn */
    val firstFrame: Boolean = false,
    val audioTracks: List<TrackInfo> = emptyList(),
    val subtitleTracks: List<TrackInfo> = emptyList(),
    /** "3840x2160 HEVC 10-bit HDR10" and similar, as reported by the decoder */
    val videoInfo: String? = null,
    val error: PlayerError? = null,
)

data class MediaRequest(
    val url: String,
    val headers: Map<String, String>,
    val startMs: Long,
    val subtitles: List<SubtitleRef>,
)

/**
 * One video player behind one interface. Android has Media3 (hardware decoding, HDR and Dolby passthrough through the system) with libVLC
 * as the fallback; Windows has libmpv. The app talks to this interface only, so engines can be swapped per platform and per stream.
 */
interface PlayerEngine {
    val engine: Engine
    val state: StateFlow<PlayerState>

    fun load(request: MediaRequest)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun setSpeed(speed: Float)
    /** "volume" 0..100, "sub-scale" 1 = normal, "sub-delay" and "audio-delay" in seconds; engines ignore what they cannot do */
    fun tune(name: String, value: Float) {}
    val canDelay: Boolean get() = false
    /** bitrate, dropped frames and buffer, when the engine can tell */
    fun stats(): String? = null
    /** codec, resolution, channels and so on of what is playing; empty when the engine cannot tell */
    fun details(): List<InfoGroup> = emptyList()
    /** chapter start (ms) and name, when the file carries them */
    fun chapters(): List<Pair<Long, String>> = emptyList()
    fun selectAudio(id: String)

    /** true when the engine itself blurs the picture behind the glass panels (x, y, width, height, corner radius as fractions of the window) */
    val blursGlass: Boolean get() = false
    fun setGlass(rects: List<List<Float>>) {}
    /** false for HDR and Dolby Vision: those need the normal video surface, or they may not start at all */
    fun preferOverlaySurface(allow: Boolean) {}
    fun setZoom(on: Boolean) {}

    /** null turns subtitles off */
    fun selectSubtitle(id: String?)
    fun release()

    /** the video picture; the app draws its own controls on top */
    @Composable
    fun Surface(modifier: Modifier)
}
