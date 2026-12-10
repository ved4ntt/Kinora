package app.kinora.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.kinora.core.Engine
import app.kinora.core.Subtitles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Android's primary engine: Media3 / ExoPlayer. Hardware decoding through MediaCodec, system HDR and Dolby output, HLS / DASH / progressive,
 * decoder fallback switched on (if the preferred decoder fails, the next one is tried before giving up), and the request headers an
 * add-on asks for are sent with every request, including range requests while seeking.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class Media3Engine(private val ctx: Context) : PlayerEngine {
    override val engine = Engine.MEDIA3
    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state

    private val main = Handler(Looper.getMainLooper())
    private var player by mutableStateOf<ExoPlayer?>(null)
    private var released = false
    private var firstFrame = false

    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (released) return
            _state.update { s ->
                s.copy(
                    positionMs = p.currentPosition.coerceAtLeast(0),
                    durationMs = if (p.duration == C.TIME_UNSET) 0 else p.duration,
                    bufferedMs = p.bufferedPosition.coerceAtLeast(0),
                    playing = p.isPlaying,
                )
            }
            main.postDelayed(this, 400)
        }
    }

    override fun load(request: MediaRequest) {
        main.post {
            if (released) return@post
            val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).retryOnConnectionFailure(true).build()
            val http = OkHttpDataSource.Factory(client).setDefaultRequestProperties(request.headers)
            val renderers = DefaultRenderersFactory(ctx)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
                .setEnableDecoderFallback(true)
            val load = DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 90_000, 2_500, 5_000).setPrioritizeTimeOverSizeThresholds(true).build()
            val p = ExoPlayer.Builder(ctx, renderers)
                .setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(http))
                .setLoadControl(load)
                .setHandleAudioBecomingNoisy(true)
                .build()
            p.addListener(listener)
            val subs = request.subtitles.map {
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(it.url))
                    .setMimeType(Subtitles.mimeType(Subtitles.sniff(it.url)))
                    .setLanguage(Subtitles.normalizeLang(it.lang))
                    .setLabel(Subtitles.languageName(it.lang))
                    .build()
            }
            val item = MediaItem.Builder().setUri(Uri.parse(request.url)).setSubtitleConfigurations(subs).build()
            _state.value = PlayerState(status = PlayStatus.LOADING)
            p.setMediaItem(item, request.startMs)
            p.prepare()
            p.playWhenReady = true
            player = p
            main.post(ticker)
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val st = when (playbackState) {
                Player.STATE_BUFFERING -> PlayStatus.BUFFERING
                Player.STATE_READY -> PlayStatus.READY
                Player.STATE_ENDED -> PlayStatus.ENDED
                else -> PlayStatus.IDLE
            }
            _state.update { it.copy(status = st) }
        }

        override fun onRenderedFirstFrame() { firstFrame = true; _state.update { it.copy(firstFrame = true) } }

        override fun onVideoSizeChanged(size: VideoSize) {
            val f = player?.videoFormat
            val codec = f?.sampleMimeType?.substringAfter('/')?.uppercase().orEmpty()
            _state.update { it.copy(videoInfo = "${size.width}x${size.height} $codec".trim()) }
        }

        override fun onTracksChanged(tracks: Tracks) {
            fun list(type: Int, prefix: String) = tracks.groups.withIndex().filter { it.value.type == type }.flatMap { (gi, g) ->
                (0 until g.length).filter { g.isTrackSupported(it) }.map { ti ->
                    val f = g.getTrackFormat(ti)
                    TrackInfo("$prefix$gi:$ti", Subtitles.trackLabel(f.language, f.label, forced = (f.selectionFlags and C.SELECTION_FLAG_FORCED) != 0), f.language, g.isTrackSelected(ti))
                }
            }
            _state.update { it.copy(audioTracks = list(C.TRACK_TYPE_AUDIO, "a"), subtitleTracks = list(C.TRACK_TYPE_TEXT, "s")) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val http = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            _state.update { it.copy(status = PlayStatus.ERROR, error = PlayerError("${error.errorCodeName}: ${error.message}", http)) }
        }
    }

    override fun play() { main.post { player?.play() } }
    override fun pause() { main.post { player?.pause() } }
    override fun seekTo(positionMs: Long) { main.post { player?.seekTo(positionMs) } }
    override fun setSpeed(speed: Float) { main.post { player?.setPlaybackSpeed(speed) } }

    private fun override(id: String, type: Int) {
        val p = player ?: return
        val (gi, ti) = id.drop(1).split(':').map { it.toIntOrNull() ?: return }.let { it[0] to it[1] }
        val group = p.currentTracks.groups.getOrNull(gi)?.takeIf { it.type == type } ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, ti)).build()
    }

    override fun selectAudio(id: String) { main.post { override(id, C.TRACK_TYPE_AUDIO) } }

    override fun selectSubtitle(id: String?) {
        main.post {
            val p = player ?: return@post
            if (id == null) p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            else override(id, C.TRACK_TYPE_TEXT)
        }
    }

    override fun release() {
        released = true
        main.removeCallbacks(ticker)
        main.post { player?.removeListener(listener); player?.release(); player = null }
    }

    @Composable
    override fun Surface(modifier: Modifier) {
        val p = player
        AndroidView(
            modifier = modifier,
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
            },
            update = { it.player = p },
        )
    }
}
