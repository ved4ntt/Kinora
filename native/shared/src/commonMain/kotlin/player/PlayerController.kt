package app.kinora.player

import app.kinora.core.Engine
import app.kinora.core.FailureKind
import app.kinora.core.Hdr
import app.kinora.core.HeaderVariant
import app.kinora.core.HostMemory
import app.kinora.core.PlaybackPolicy
import app.kinora.core.Ranked
import app.kinora.core.Recovery
import app.kinora.core.StreamRanking
import app.kinora.core.StreamUrl
import app.kinora.core.SubtitleRef
import app.kinora.data.PlatformServices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackUi(
    val sourceIndex: Int = 0,
    val sourceCount: Int = 0,
    val engine: Engine? = null,
    /** what the app is doing about a problem, in plain words ("Trying another player ...") */
    val notice: String? = null,
    val failed: Boolean = false,
    val started: Boolean = false,
    val state: PlayerState = PlayerState(),
)

/**
 * Runs playback of one title: starts the best source, and when it fails decides (with the shared PlaybackPolicy) whether to retry,
 * change the request headers, switch the player engine, or move to the next source, resuming from where it stopped.
 */
class PlayerController(
    private val svc: PlatformServices,
    private val scope: CoroutineScope,
    private val candidates: List<Ranked>,
    private val startMs: Long,
    private val extraSubtitles: List<SubtitleRef>,
    private val onProgress: (positionMs: Long, durationMs: Long) -> Unit,
) {
    private val _ui = MutableStateFlow(PlaybackUi(sourceCount = candidates.size))
    val ui: StateFlow<PlaybackUi> = _ui

    private val _engine = MutableStateFlow<PlayerEngine?>(null)
    val engine: StateFlow<PlayerEngine?> = _engine

    private var index = 0
    private var planner = PlaybackPolicy.Planner(emptyList())
    private var variant = HeaderVariant.ORIGINAL
    private var resumeMs = startMs
    private var current: Engine? = null
    private var started = false
    private var run = 0
    private var collector: Job? = null
    private var watchdog: Job? = null
    private var limit: Job? = null
    private var lastReport = 0L
    private val hosts = HostMemory(svc.store.get("hostvariants"))
    private fun hostOf(i: Int) = StreamRanking.hostOf(candidates[i].info.stream.url ?: "")

    fun start() {
        if (candidates.isEmpty()) { _ui.update { it.copy(failed = true, notice = "No playable source was found") }; return }
        begin(0)
    }

    fun playSource(i: Int) { resumeMs = _engine.value?.state?.value?.positionMs ?: resumeMs; begin(i.coerceIn(0, candidates.lastIndex)) }

    private fun begin(i: Int) {
        if (i >= candidates.size) {
            teardown()
            _ui.update { it.copy(failed = true, notice = "None of the sources could be played") }
            return
        }
        index = i
        val c = candidates[i]
        planner = PlaybackPolicy.Planner(c.engines)
        variant = hosts.variantFor(hostOf(i)) ?: HeaderVariant.ORIGINAL // a host that needed a plain user agent last time gets it straight away
        launch(c.engines.first())
        // 20 seconds for a source to show its first picture, whatever retries happen meanwhile; then the next one
        limit?.cancel()
        limit = scope.launch {
            delay(20_000)
            if (!started && index == i) {
                run++
                _ui.update { it.copy(notice = "Source ${i + 1} did not start, trying the next one ...") }
                begin(i + 1)
            }
        }
    }

    private fun launch(engine: Engine) {
        teardown()
        val my = ++run
        started = false
        current = engine
        val cand = candidates[index]
        val req = MediaRequest(
            url = StreamUrl.sanitize(cand.info.stream.url ?: ""),
            headers = StreamUrl.headers(variant, cand.info.stream.url ?: "", cand.info.stream.requestHeaders),
            startMs = resumeMs,
            subtitles = cand.info.stream.subtitles + extraSubtitles,
        )
        val eng = svc.createEngine(engine)
        eng.preferOverlaySurface(cand.info.hdr == Hdr.NONE)
        _engine.value = eng
        _ui.update { it.copy(sourceIndex = index, engine = engine, failed = false, started = false) }

        collector = scope.launch {
            eng.state.collect { st ->
                if (my != run) return@collect
                _ui.update { it.copy(state = st) }
                if (st.positionMs > 0 && st.firstFrame) resumeMs = st.positionMs
                if (st.firstFrame && st.status == PlayStatus.READY && !started) {
                    started = true
                    limit?.cancel()
                    if (hosts.record(hostOf(index), variant)) svc.store.put("hostvariants", hosts.toJson())
                    _ui.update { it.copy(started = true, notice = null) }
                }
                if (started && (st.positionMs - lastReport >= 10_000 || st.positionMs < lastReport - 1_000)) {
                    lastReport = st.positionMs
                    onProgress(st.positionMs, st.durationMs)
                }
                if (st.status == PlayStatus.ERROR) fail(my, PlaybackPolicy.classifyMessage(st.error?.message, st.error?.httpStatus), st.error?.httpStatus)
            }
        }
        watchdog = scope.launch {
            var waited = 0L
            while (isActive && !started && my == run) {
                delay(500)
                waited += 500
                val flowing = (eng.state.value.bufferedMs > 0)
                if (waited >= PlaybackPolicy.startupDeadlineMs(svc.platform, flowing)) { fail(my, FailureKind.TIMEOUT); break }
            }
        }
        eng.load(req)
        eng.play()
    }

    private fun fail(my: Int, kind: FailureKind, status: Int? = null) {
        if (my != run) return
        run++ // anything still arriving from the failed attempt is ignored
        if (started) planner = PlaybackPolicy.Planner(candidates[index].engines.ifEmpty { listOfNotNull(current) }) // a stall in the middle gets fresh retries
        when (val r = planner.next(kind, status)) {
            is Recovery.RetrySame -> {
                val mine = run
                scope.launch {
                    _ui.update { it.copy(notice = "Reconnecting ...") }
                    delay(r.delayMs)
                    if (mine == run) current?.let { launch(it) }
                }
            }
            is Recovery.RetryHeaders -> { variant = r.variant; _ui.update { it.copy(notice = "Trying a different request style ...") }; current?.let { launch(it) } }
            is Recovery.SwitchEngine -> { _ui.update { it.copy(notice = "Switching player ...") }; launch(r.engine) }
            is Recovery.NextSource -> {
                _ui.update { it.copy(notice = "Source ${index + 1} did not work (${r.reason}), trying the next one ...") }
                // resumeMs already holds the last watched position, so the next source carries on from it
                begin(index + 1)
            }
        }
    }

    private fun teardown() {
        collector?.cancel(); watchdog?.cancel()
        _engine.value?.release()
        _engine.value = null
    }

    fun togglePlay() { _engine.value?.let { if (it.state.value.playing) it.pause() else it.play() } }
    fun seekTo(ms: Long) { _engine.value?.seekTo(ms.coerceAtLeast(0)) }
    fun seekBy(deltaMs: Long) { _engine.value?.let { it.seekTo((it.state.value.positionMs + deltaMs).coerceAtLeast(0)) } }

    fun release() {
        run++
        limit?.cancel()
        val e = _engine.value
        if (e != null && started) onProgress(e.state.value.positionMs, e.state.value.durationMs)
        teardown()
    }
}
