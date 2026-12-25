package app.kinora.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.kinora.core.Json
import app.kinora.core.Platform
import app.kinora.core.asObj
import app.kinora.core.str
import app.kinora.data.PlatformServices
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

expect suspend fun fetchText(url: String): String
expect suspend fun downloadAndInstall(svc: PlatformServices, url: String, name: String, onProgress: (Float) -> Unit)
/** deletes downloaded installers */
expect fun clearInstallers(svc: PlatformServices)

data class Release(val version: String, val notes: String, val url: String)

/** the pop-up: what is new, then download and install without leaving Kinora */
@Composable
fun UpdatePopup(svc: PlatformServices) {
    val r = Updates.release ?: return
    if (Updates.dismissed) return
    val shape = RoundedCornerShape(26.dp)
    Box(Modifier.fillMaxSize().background(Color(0xB3000000)).pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 440.dp).clip(shape).background(Color(0xF21A1A1F)).border(1.dp, Color(0x1FFFFFFF), shape).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Txt("Kinora ${r.version} is available", T.title())
            Txt("You have ${svc.appVersion}", T.small())
            Column(Modifier.weight(1f, fill = false).heightIn(max = 240.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (line in r.notes.lines().map { it.replace("**", "").replace("`", "").trim() }.filter { it.isNotEmpty() }) {
                    if (line.startsWith("#")) Txt(line.trimStart('#', ' '), T.body())
                    else Txt(if (line.startsWith("- ")) "\u2022 " + line.drop(2) else line, T.small(K.text))
                }
            }
            if (Updates.busy) Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x26FFFFFF))) {
                Box(Modifier.fillMaxWidth(Updates.progress).height(6.dp).background(K.accent))
            }
            if (Updates.status.isNotEmpty()) Txt(Updates.status, T.small())
            PrimaryButton(if (Updates.busy) "Downloading..." else if (Updates.downloaded) "Install" else "Download and install") { Updates.start(svc) }
            Pressable(onClick = { Updates.dismiss() }) { Txt(if (Updates.busy) "Hide" else "Later", T.body(K.muted)) }
        }
    }
}

/** in-app updates from the GitHub releases that the build workflow publishes */
object Updates {
    var release by mutableStateOf<Release?>(null)
        private set
    var status by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var progress by mutableStateOf(0f)
        private set
    var dismissed by mutableStateOf(false)
        private set
    var downloaded by mutableStateOf(false)
        private set

    fun dismiss() { dismissed = true }

    suspend fun check(svc: PlatformServices) {
        status = "Checking..."
        release = null
        dismissed = false
        downloaded = false
        try {
            val text = fetchText("https://api.github.com/repos/ved4ntt/Kinora/releases/latest")
            val o = Json.parse(text).asObj()
            val version = o["tag_name"].str().orEmpty().removePrefix("v")
            val ext = if (svc.platform == Platform.ANDROID) "apk" else "msi"
            val url = Regex("\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.$ext)\"").find(text)?.groupValues?.get(1)
            status = when {
                !isNewer(version, svc.appVersion) -> "You have the latest version (${svc.appVersion})"
                url == null -> "Kinora $version has no $ext download yet"
                else -> { release = Release(version, o["body"].str().orEmpty(), url); "Kinora $version is available" }
            }
        } catch (e: Exception) { status = "Could not check for updates" }
    }

    /** keeps going when the person leaves the Settings screen */
    @OptIn(DelicateCoroutinesApi::class)
    fun start(svc: PlatformServices) { GlobalScope.launch(Dispatchers.Default) { install(svc) } }

    private suspend fun install(svc: PlatformServices) {
        val r = release ?: return
        if (busy) return
        busy = true
        try {
            downloadAndInstall(svc, r.url, "Kinora-${r.version}." + r.url.substringAfterLast('.')) { progress = it.coerceIn(0f, 1f); status = "Downloading ${(it * 100).toInt()}%" }
            downloaded = true
            svc.store.put("downloadedVersion", r.version)
            status = "Downloaded. If the installer closed, tap Install."
        } catch (e: Exception) { status = "Download failed: ${e.message?.take(140) ?: e::class.simpleName}" }
        busy = false
    }

    /** at start-up: look for a new version; the pop-up then offers it */
    suspend fun auto(svc: PlatformServices) {
        // once the downloaded version (or a newer one) is installed, its installer is deleted
        val old = svc.store.get("downloadedVersion")
        if (!old.isNullOrEmpty() && !isNewer(old, svc.appVersion)) { clearInstallers(svc); svc.store.put("downloadedVersion", "") }
        if (svc.store.get("autoUpdate") != "off") check(svc)
    }

    private fun isNewer(latest: String, current: String): Boolean {
        fun parts(v: String) = v.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val a = parts(latest)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }
}
