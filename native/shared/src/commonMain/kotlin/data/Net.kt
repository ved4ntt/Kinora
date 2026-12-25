package app.kinora.data

import androidx.compose.runtime.Composable
import app.kinora.core.DeviceCaps
import app.kinora.core.Engine
import app.kinora.core.Platform
import app.kinora.player.PlayerEngine

data class HttpResult(val status: Int, val body: String, val contentType: String?) {
    val ok: Boolean get() = status in 200..299
}

interface HttpTransport {
    suspend fun request(method: String, url: String, headers: Map<String, String> = emptyMap(), body: String? = null, timeoutMs: Long = 15_000): HttpResult
}

suspend fun HttpTransport.get(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Long = 15_000) =
    request("GET", url, headers, null, timeoutMs)

/** OkHttp on both targets (Android and the Windows JVM); implemented once per platform. */
expect fun createTransport(): HttpTransport

/** small persistent key/value store: SharedPreferences on Android, a JSON file in %APPDATA%\Kinora on Windows */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
}

/**
 * Public configuration. The Supabase publishable key is meant to ship inside apps (the website ships the same one); row-level security
 * protects the data. Nothing secret lives here: the Xperience link stays on the server (see native/supabase/xperience).
 */
object KinoraConfig {
    const val SUPABASE_URL = "https://tmjrxyspvkiluwrpmsax.supabase.co"
    const val SUPABASE_KEY = "sb_publishable_yZltzDsiXx7pqdzs2D9WGA_SU_g4Hxq"
    const val XPERIENCE_MANIFEST = "$SUPABASE_URL/functions/v1/xperience/manifest.json"
    const val OAUTH_REDIRECT = "app.kinora.next://auth"
}

/** what each app (Android, Windows) provides to the shared code */
interface PlatformServices {
    val platform: Platform
    val transport: HttpTransport
    val store: KeyValueStore
    val appVersion: String

    /** what this device can really decode / output; [netMbps] is the last measured download speed */
    fun deviceCaps(netMbps: Double?): DeviceCaps
    fun createEngine(engine: Engine): PlayerEngine
    fun openUrl(url: String)

    /** the player screen asks for landscape (Android); other platforms ignore it */
    fun setPlayerLandscape(on: Boolean) {}
    /** screen brightness for the player, 0..1; below 0 goes back to the system's own */
    fun setBrightness(level: Float) {}
    /** shrink into a floating window (Android) */
    fun enterPip() {}

    /** where the browser sends the user back after "Continue with Google" */
    val oauthRedirect: String get() = KinoraConfig.OAUTH_REDIRECT

    /**
     * Opens Google sign-in. Windows returns the link the browser came back with (see DesktopServices); Android returns null because the browser
     * comes back through the app's own link, which MainActivity hands to KinoraApp.
     */
    suspend fun googleSignIn(authUrl: String): String? { openUrl(authUrl); return null }

    /** Google sign-in opens the browser and comes back through a link (Android). Windows uses e-mail sign-in for now. */
    val supportsGoogleSignIn: Boolean
    fun nowMs(): Long
}

@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
