package app.kinora.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.net.Uri
import android.os.Build
import android.view.Display
import android.hardware.display.DisplayManager
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import app.kinora.core.DeviceCaps
import app.kinora.core.Engine
import app.kinora.core.Platform
import app.kinora.player.Media3Engine
import app.kinora.player.PlayerEngine
import app.kinora.player.VlcEngine

class SharedPrefsStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    override fun remove(key: String) { prefs.edit().remove(key).apply() }
}

/** Everything Android-specific the shared app needs: real decoder detection, the two engines, the browser. */
class AndroidServices(internal val ctx: Context) : PlatformServices {
    override val platform = Platform.ANDROID
    override val transport: HttpTransport = createTransport()
    override val store: KeyValueStore = SharedPrefsStore(ctx.getSharedPreferences("kinora", Context.MODE_PRIVATE))
    override val appVersion: String = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "2.0" }.getOrDefault("2.0")
    override val supportsGoogleSignIn = true

    override fun nowMs() = System.currentTimeMillis()

    override fun setBrightness(level: Float) {
        val window = (ctx as? android.app.Activity)?.window ?: return
        window.attributes = window.attributes.apply { screenBrightness = level }
    }

    override fun enterPip() {
        (ctx as? android.app.Activity)?.enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().build())
    }

    override fun setPlayerLandscape(on: Boolean) {
        val activity = ctx as? android.app.Activity ?: return
        activity.requestedOrientation =
            if (on) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        // the player owns the whole screen: status and navigation bars stay away until swiped for
        val bars = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val all = androidx.core.view.WindowInsetsCompat.Type.systemBars()
        if (on) bars.hide(all) else bars.show(all)
    }

    private val codecs by lazy { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { !it.isEncoder } }

    private fun decoder(mime: String) = codecs.firstOrNull { c -> c.supportedTypes.any { it.equals(mime, true) } && !c.name.startsWith("OMX.google.") && !c.name.startsWith("c2.android.") }

    private fun hevcMain10(): Boolean {
        val c = decoder("video/hevc") ?: return false
        return c.getCapabilitiesForType("video/hevc").profileLevels.any { it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 }
    }

    @Suppress("DEPRECATION")
    override fun deviceCaps(netMbps: Double?): DeviceCaps {
        val dm = ctx.resources.displayMetrics
        val display = (ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)?.getDisplay(Display.DEFAULT_DISPLAY)
        val hdr = if (Build.VERSION.SDK_INT >= 24) display?.hdrCapabilities?.supportedHdrTypes?.toList().orEmpty() else emptyList()
        return DeviceCaps(
            engines = listOf(Engine.MEDIA3, Engine.LIBVLC),
            maxHeight = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(720),
            hevc = decoder("video/hevc") != null,
            av1 = decoder("video/av01") != null,
            vp9 = decoder("video/x-vnd.on2.vp9") != null,
            tenBit = hevcMain10(),
            hdr10 = hdr.contains(Display.HdrCapabilities.HDR_TYPE_HDR10) || hdr.contains(Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS),
            dolbyVision = hdr.contains(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION),
            p2p = false,
            netMbps = netMbps,
        )
    }

    override fun createEngine(engine: Engine): PlayerEngine = if (engine == Engine.LIBVLC) VlcEngine(ctx) else Media3Engine(ctx)

    override fun openUrl(url: String) {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled = enabled, onBack = onBack)
