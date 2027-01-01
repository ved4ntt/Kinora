package app.kinora.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.runtime.key
import app.kinora.shared.R
import app.kinora.ui.VideoGlass
import dev.chrisbanes.haze.hazeSource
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
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.kinora.core.Engine
import app.kinora.core.MediaKind
import app.kinora.core.MimeSniff
import app.kinora.core.Subtitles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Android's primary engine: Media3 / ExoPlayer. Hardware decoding through MediaCodec (with decoder fallback and asynchronous queueing on),
 * system HDR and Dolby output, HLS / DASH / progressive. The network layer is [PlaybackNetwork] (IPv4 first, tolerant of bad certificates on
 * video hosts, Authorization kept across redirects), the link's real type is found out before opening it, and the request headers an
 * add-on asks for travel with every request, including the range requests used for seeking.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class Media3Engine(private val ctx: Context) : PlayerEngine {
    override val engine = Engine.MEDIA3
    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state

    private val main = Handler(Looper.getMainLooper())
    private var player by mutableStateOf<ExoPlayer?>(null)
    private var zoomed by mutableStateOf(false)
    private var textureOk = true
    override fun preferOverlaySurface(allow: Boolean) { textureOk = allow }
    override fun setZoom(on: Boolean) { zoomed = on }
    @Volatile private var released = false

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
        _state.value = PlayerState(status = PlayStatus.LOADING)
        Thread {
            // what is it really? The link's text can lie (a ".mpd" that is a plain file) or say nothing (no extension), so the host is asked
            val byUrl = MimeSniff.resolve(null, emptyMap(), request.url)
            var kind = byUrl
            if (byUrl != MediaKind.PROGRESSIVE) PlaybackNetwork.probe(request.url, request.headers).let { if (it != MediaKind.UNKNOWN) kind = it }
            main.post { start(request, kind, byUrl) }
        }.also { it.isDaemon = true }.start()
    }

    private fun start(request: MediaRequest, kind: MediaKind, urlKind: MediaKind) {
        if (released) return
        val http = OkHttpDataSource.Factory(PlaybackNetwork.clientFor(request.headers)).setDefaultRequestProperties(request.headers)
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS)
            .setTsExtractorTimestampSearchBytes(1500 * TsExtractor.TS_PACKET_SIZE)
            .setConstantBitrateSeekingEnabled(true)
        val renderers = DefaultRenderersFactory(ctx)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true)
            .forceEnableMediaCodecAsynchronousQueueing()
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(25_000, 120_000, 2_500, 5_000).setPrioritizeTimeOverSizeThresholds(true).build()
        val p = ExoPlayer.Builder(ctx, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ctx, extractors).setDataSourceFactory(http))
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
        val item = MediaItem.Builder().setUri(Uri.parse(request.url)).setSubtitleConfigurations(subs)
            .apply {
                // a playlist type is set when known; a plain file whose link looks like a playlist is declared a plain file, otherwise ExoPlayer would
                // look for a DASH / HLS module ("No suitable media source factory") and fail
                val mime = MimeSniff.mimeFor(kind) ?: if (kind == MediaKind.PROGRESSIVE && urlKind != MediaKind.PROGRESSIVE) "video/mp4" else null
                mime?.let { setMimeType(it) }
            }
            .build()
        p.setMediaItem(item, request.startMs)
        p.prepare()
        p.playWhenReady = true
        player = p
        main.post(ticker)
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

        override fun onRenderedFirstFrame() { _state.update { it.copy(firstFrame = true) } }

        override fun onVideoSizeChanged(size: VideoSize) {
            val codec = player?.videoFormat?.sampleMimeType?.substringAfter('/')?.uppercase().orEmpty()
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
            val chain = generateSequence<Throwable>(error) { it.cause }
            val http = chain.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            val type = chain.filterIsInstance<HttpDataSource.InvalidContentTypeException>().firstOrNull()?.contentType
            val detail = if (type != null) "the server sent $type instead of a video" else error.message
            _state.update { it.copy(status = PlayStatus.ERROR, error = PlayerError("${error.errorCodeName}: $detail", http)) }
        }
    }

    override fun play() { main.post { player?.play() } }
    override fun pause() { main.post { player?.pause() } }
    override fun seekTo(positionMs: Long) { main.post { player?.seekTo(positionMs) } }
    override fun setSpeed(speed: Float) { main.post { player?.setPlaybackSpeed(speed) } }
    private var subScale by mutableStateOf(1f)
    private var subColor by mutableStateOf(0)
    private var subBold by mutableStateOf(false)
    private var subBox by mutableStateOf(false)
    private var subPos by mutableStateOf(100f)
    override fun tune(name: String, value: Float) {
        main.post {
            if (name == "volume") { player?.volume = value / 100f }
            if (name == "sub-scale") { subScale = value }
            if (name == "sub-color") { subColor = value.toInt() }
            if (name == "sub-bold") { subBold = value > 0 }
            if (name == "sub-box") { subBox = value > 0 }
            if (name == "sub-pos") { subPos = value }
        }
    }
    override fun details(): List<InfoGroup> {
        val p = player ?: return emptyList()
        fun codec(mime: String?) = mime?.substringAfter('/')?.let { if (it == "mp4a-latm") "AAC" else it.uppercase() }
        val v = p.videoFormat
        val a = p.audioFormat
        return listOf(
            infoGroup(
                "VIDEO",
                "Codec" to codec(v?.sampleMimeType),
                "Resolution" to v?.takeIf { it.width > 0 && it.height > 0 }?.let { "${it.width} × ${it.height}" },
                "Frame rate" to v?.frameRate?.takeIf { it > 0f }?.let { "%.3f fps".format(it) },
                "Bitrate" to v?.bitrate?.takeIf { it > 0 }?.let { "%.1f Mbps".format(it / 1e6) },
            ),
            infoGroup(
                "AUDIO",
                "Codec" to codec(a?.sampleMimeType),
                "Channels" to channelName(a?.channelCount),
                "Sample rate" to a?.sampleRate?.takeIf { it > 0 }?.let { "${it / 1000.0} kHz" },
                "Language" to a?.language,
            ),
        ).filter { it.rows.isNotEmpty() }
    }

    override fun stats(): String? = player?.let {
        "Bitrate ${(it.videoFormat?.bitrate ?: 0).coerceAtLeast(0) / 1000} kb/s, dropped frames ${it.videoDecoderCounters?.droppedBufferCount ?: 0}, buffer ${it.totalBufferedDuration / 1000} s"
    }

    private fun override(id: String, type: Int) {
        val p = player ?: return
        val parts = id.drop(1).split(':').map { it.toIntOrNull() ?: return }
        val group = p.currentTracks.groups.getOrNull(parts[0])?.takeIf { it.type == type } ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, parts[1])).build()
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
        val haze = if (textureOk) VideoGlass.haze else null
        key(haze != null) { AndroidView(
            modifier = if (haze != null) modifier.hazeSource(haze) else modifier,
            factory = { c ->
                (if (haze != null) LayoutInflater.from(c).inflate(R.layout.kinora_texture_player, null) as PlayerView else PlayerView(c)).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
            },
            update = { it.player = p; it.resizeMode = if (zoomed) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT; it.subtitleView?.setFractionalTextSize(0.0533f * subScale)
                it.subtitleView?.setStyle(androidx.media3.ui.CaptionStyleCompat(0xFF000000.toInt() or SUB_COLORS.getOrElse(subColor) { SUB_COLORS[0] }.second, if (subBox) 0xB0000000.toInt() else 0, 0, androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, if (subBold) android.graphics.Typeface.DEFAULT_BOLD else null))
                it.subtitleView?.setBottomPaddingFraction((108f - subPos) / 100f) },
        ) }
    }
}
