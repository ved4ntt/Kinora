package app.kinora.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp
import app.kinora.core.MetaPreview
import app.kinora.core.ProgressEntry
import app.kinora.data.KinoraRepository
import app.kinora.data.PlatformBackHandler
import app.kinora.data.PlatformServices
import app.kinora.data.Prefs
import app.kinora.data.SupabaseClient
import app.kinora.res.Res
import app.kinora.res.kinora_mark
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.painterResource

/**
 * The whole app, shared by Android and Windows. [deepLink] carries the link the browser returns to after "Continue with Google" (Android).
 * Layout adapts: top glass pills on wide windows, a bottom glass dock on phones.
 */
@Composable
fun KinoraApp(svc: PlatformServices, deepLink: StateFlow<String?>) {
    KinoraTheme {
        val scope = rememberCoroutineScope()
        val supa = remember { SupabaseClient(svc.transport, svc.store, svc::nowMs) }
        val repo = remember { KinoraRepository(svc, supa, scope) }
        val prefs = remember { Prefs(svc.store) }
        val haze = rememberHazeState()
        val stack = remember { mutableStateListOf<Route>(Route.TabRoute(Tab.Home)) }
        var authOpen by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }
        var splash by remember { mutableStateOf(true) }
        val session by supa.session.collectAsState()
        val name by repo.profileName.collectAsState()
        val link by deepLink.collectAsState()

        var booted by remember { mutableStateOf(false) }
        val imageContext = coil3.compose.LocalPlatformContext.current
        // sources and add-ons change when the account does (after the first start-up load)
        LaunchedEffect(session?.userId) {
            if (booted) { if (session != null) repo.sync(); repo.loadAddons() }
        }
        LaunchedEffect(link) {
            val l = link ?: return@LaunchedEffect
            if (supa.completeOAuth(l)) { authOpen = false }
        }
        // Start-up takes a moment longer on purpose: the account data, add-ons, the first rows, the banner titles and their artwork are all
        // loaded behind the logo, so Home opens full instead of filling in piece by piece. 3.8 s at most, 1.2 s at least.
        LaunchedEffect(Unit) {
            launch { repo.measureNet() }
            val t0 = svc.nowMs()
            val images = withTimeoutOrNull(3_800) { if (supa.session.value != null) repo.sync(); repo.preloadHome() } ?: emptyList()
            val loader = coil3.SingletonImageLoader.get(imageContext)
            for (u in images) loader.enqueue(coil3.request.ImageRequest.Builder(imageContext).data(u).build())
            booted = true
            val spent = svc.nowMs() - t0
            if (spent < 1_200) delay(1_200 - spent)
            splash = false
        }

        LaunchedEffect(Unit) { previewsAutoplay = svc.platform == app.kinora.core.Platform.ANDROID; Updates.auto(svc) }

        PlatformBackHandler(enabled = authOpen || stack.size > 1) { if (authOpen) authOpen = false else stack.removeLastOrNull() }

        fun open(m: MetaPreview) { stack.add(Route.Details(m)) }
        fun resume(e: ProgressEntry) {
            val p = MetaPreview(e.id, e.type, e.name, poster = e.poster)
            stack.add(Route.Play(PlayRequest(p, e.videoId ?: e.id, e.name, (e.position * 1000).toLong())))
        }

        CompositionLocalProvider(LocalHaze provides haze) {
            BoxWithConstraints(Modifier.fillMaxSize().background(K.bg)) {
                val wide = maxWidth >= 720.dp
                val top = stack.last()

                Box(Modifier.fillMaxSize().hazeSource(haze)) {
                    AnimatedContent(
                        top,
                        transitionSpec = { (fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 28 }) togetherWith fadeOut(tween(160)) },
                        contentKey = { r -> if (r is Route.TabRoute) r.tab else r },
                    ) { r ->
                        when (r) {
                            is Route.TabRoute -> when (r.tab) {
                                Tab.Home -> HomeScreen(repo, wide, ::open, ::resume)
                                Tab.Explore -> ExploreScreen(repo, wide, ::open)
                                Tab.Live -> LiveScreen(repo, wide) { stack.add(Route.Play(it)) }
                                Tab.Library -> LibraryScreen(repo, wide, ::open)
                                Tab.Settings -> SettingsScreen(repo, svc, prefs, wide) { authOpen = true }
                            }
                            is Route.Details -> DetailsScreen(repo, prefs, r.preview, wide, { stack.removeLastOrNull() }, svc::openUrl) { stack.add(Route.Play(it)) }
                            is Route.Play -> PlayerScreen(repo, svc, prefs, r.request, onBack = { stack.removeLastOrNull() }, onNext = { n -> stack.removeLastOrNull(); stack.add(Route.Play(n)) })
                        }
                    }
                }

                if (top is Route.TabRoute) {
                    val select: (Tab) -> Unit = { t -> query = ""; stack.clear(); stack.add(Route.TabRoute(t)) }
                    if (wide) {
                        TopDock(top.tab, name, query, { query = it }, select, Modifier.align(Alignment.TopCenter))
                        // Windows: search is a bar in the dock; the results open under it as you type, best matches first
                        val found by searchState(repo, query)
                        if (query.trim().length >= 2) SearchDropdown(found, query, { m -> query = ""; open(m) }, Modifier.align(Alignment.TopEnd).padding(top = 76.dp, end = 148.dp))
                    } else BottomDock(top.tab, name, select, Modifier.align(Alignment.BottomCenter))
                }

                AnimatedVisibility(authOpen, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xE6000000))) {
                        AuthScreen(repo, svc, onDone = { authOpen = false }, onBack = { authOpen = false })
                    }
                }
                if (!splash && top !is Route.Play) UpdatePopup(svc)
                Splash(splash)
            }
        }
    }
}

@Composable
private fun Splash(show: Boolean) {
    val s = remember { Animatable(0.86f) }
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { launch { s.animateTo(1f, tween(900)) }; a.animateTo(1f, tween(600)) }
    AnimatedVisibility(show, exit = fadeOut(tween(450))) {
        Box(Modifier.fillMaxSize().background(K.bg), contentAlignment = Alignment.Center) {
            Image(painterResource(Res.drawable.kinora_mark), null, Modifier.size(132.dp).scale(s.value).alpha(a.value))
        }
    }
}
