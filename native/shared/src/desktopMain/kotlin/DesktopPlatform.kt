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

class DesktopServices(dataDir: File) : PlatformServices {
    override val platform = Platform.WINDOWS
    override val transport: HttpTransport = createTransport()
    override val store: KeyValueStore = FileStore(File(dataDir, "store.json"))
    override val appVersion: String = System.getProperty("kinora.version") ?: "2.0.0"
    override val supportsGoogleSignIn = false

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
