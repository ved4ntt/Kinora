package app.kinora.data

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import app.kinora.core.DeviceCaps
import app.kinora.core.Engine
import app.kinora.core.Json
import app.kinora.core.Platform
import app.kinora.core.asObj
import app.kinora.core.str
import app.kinora.player.MpvEngine
import app.kinora.player.MpvLibrary
import app.kinora.player.PlayerEngine
import java.awt.GraphicsEnvironment
import java.io.File
import java.net.InetSocketAddress
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** settings and cached data in %APPDATA%\Kinora\store.json */
class FileStore(private val file: File) : KeyValueStore {
    private val map = LinkedHashMap<String, String>()

    init {
        file.parentFile?.mkdirs()
        if (file.exists()) runCatching { for ((k, v) in Json.parse(file.readText()).asObj()) v.str()?.let { map[k] = it } }
    }

    @Synchronized private fun flush() { runCatching { file.writeText(Json.stringify(map)) } }
    @Synchronized override fun get(key: String): String? = map[key]
    @Synchronized override fun put(key: String, value: String) { map[key] = value; flush() }
    @Synchronized override fun remove(key: String) { map.remove(key); flush() }
}

/** Back actions for the window: the mouse back button, Alt+Left, and the app's own screens all go through here. */
object BackBus {
    private val handlers = ArrayList<() -> Unit>()
    @Synchronized fun push(h: () -> Unit) { handlers.add(h) }
    @Synchronized fun remove(h: () -> Unit) { handlers.remove(h) }
    @Synchronized fun fire(): Boolean = handlers.lastOrNull()?.let { it(); true } ?: false
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val latest = rememberUpdatedState(onBack)
    DisposableEffect(enabled) {
        val h: () -> Unit = { latest.value() }
        if (enabled) BackBus.push(h)
        onDispose { if (enabled) BackBus.remove(h) }
    }
}

// the page the browser lands on after Google: Supabase puts the tokens after a "#", which no server ever receives, so the page sends them back itself
private const val GOOGLE_PAGE = "<!doctype html><meta charset=\"utf-8\"><title>Kinora</title><body style=\"margin:0;display:grid;place-items:center;height:100vh;background:#07080b;color:#f1efea;font-family:Segoe UI,sans-serif\"><p id=\"m\">Signing in ...</p><script>var h=location.hash.slice(1);var m=document.getElementById('m');if(h){fetch('/token?'+h).then(function(){m.textContent='You are signed in. You can close this tab and go back to Kinora.'})}else{m.textContent='Sign-in did not finish. Go back to Kinora and try again.'}</script>"

class DesktopServices(dataDir: File) : PlatformServices {
    override val platform = Platform.WINDOWS
    override val transport: HttpTransport = createTransport()
    override val store: KeyValueStore = FileStore(File(dataDir, "store.json"))
    override val appVersion: String = System.getProperty("kinora.version") ?: "2.0.0"
    override val supportsGoogleSignIn = true
    override val oauthRedirect = "http://127.0.0.1:53682/auth"

    /**
     * Google sign-in on Windows: the browser goes to Google through Supabase and comes back to a tiny web server that listens on this PC only
     * (127.0.0.1:53682, open for at most three minutes). That address must be in Supabase > Authentication > URL Configuration > Redirect URLs.
     */
    override suspend fun googleSignIn(authUrl: String): String? = withContext(Dispatchers.IO) {
        val answer = CompletableDeferred<String?>()
        val server = try { HttpServer.create(InetSocketAddress("127.0.0.1", 53682), 0) } catch (e: Exception) { return@withContext null }
        fun reply(ex: HttpExchange, html: String) {
            val bytes = html.toByteArray()
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/auth") { ex -> reply(ex, GOOGLE_PAGE) }
        server.createContext("/token") { ex ->
            answer.complete("http://127.0.0.1:53682/auth#" + (ex.requestURI.rawQuery ?: ""))
            reply(ex, "ok")
        }
        server.start()
        try {
            openUrl(authUrl)
            withTimeoutOrNull(180_000) { answer.await() }
        } finally {
            server.stop(0)
        }
    }

    override fun nowMs() = System.currentTimeMillis()

    override fun deviceCaps(netMbps: Double?): DeviceCaps {
        val h = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode.height }.getOrDefault(1080)
        // mpv decodes in hardware where it can and in software otherwise, and tone-maps HDR itself: nothing is excluded by codec
        return DeviceCaps(
            engines = if (MpvLibrary.available) listOf(Engine.MPV) else emptyList(),
            maxHeight = h, hevc = true, av1 = true, vp9 = true, tenBit = true, hdr10 = true, dolbyVision = false, p2p = false, netMbps = netMbps,
        )
    }

    override fun createEngine(engine: Engine): PlayerEngine = MpvEngine()

    override fun openUrl(url: String) { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) } }
}
