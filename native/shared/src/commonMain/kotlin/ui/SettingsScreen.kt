package app.kinora.ui

import app.kinora.player.SUB_COLORS

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.kinora.core.Addon
import app.kinora.data.KinoraRepository
import app.kinora.data.PlatformServices
import app.kinora.data.Prefs
import kotlinx.coroutines.launch

@Composable
fun KSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    val x by animateDpAsState(if (on) 22.dp else 2.dp)
    val c by animateColorAsState(if (on) K.accent else Color(0x33FFFFFF))
    Pressable(lift = 1f, onClick = { onChange(!on) }) {
        Box(Modifier.width(50.dp).height(30.dp).clip(RoundedCornerShape(100.dp)).background(c)) {
            Box(Modifier.offset(x = x, y = 2.dp).size(26.dp).clip(CircleShape).background(if (on) K.bg else Color.White))
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(bottom = 22.dp)) {
        Txt(title, T.tiny(K.muted), Modifier.padding(start = 6.dp, bottom = 8.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0x14FFFFFF)).padding(horizontal = 18.dp, vertical = 6.dp)) { content() }
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String? = null, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Txt(title, T.body())
            if (subtitle != null) Txt(subtitle, T.small(), Modifier.padding(top = 2.dp))
        }
        trailing()
    }
}

@Composable
private fun Choice(options: List<Pair<String, Int>>, selected: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((label, v) in options) {
            val on = v == selected
            Pressable(onClick = { onPick(v) }) {
                Box(Modifier.clip(RoundedCornerShape(100.dp)).background(if (on) Color(0xFFF4F2EE) else Color(0x1FFFFFFF)).padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Txt(label, T.small(if (on) K.bg else K.text))
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(repo: KinoraRepository, svc: PlatformServices, prefs: Prefs, wide: Boolean, onSignIn: () -> Unit) {
    val scope = rememberCoroutineScope()
    val session by repo.supabase.session.collectAsState()
    val name by repo.profileName.collectAsState()
    val addons by repo.addons.collectAsState()
    var height by remember { mutableStateOf(prefs.preferredHeight) }
    var minH by remember { mutableStateOf(prefs.minHeight) }
    var hdr by remember { mutableStateOf(prefs.preferHdr) }
    var cam by remember { mutableStateOf(prefs.allowCam) }
    var auto by remember { mutableStateOf(prefs.autoPlay) }
    var link by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var editName by remember(name) { mutableStateOf(name) }
    var cat by remember { mutableStateOf<String?>(null) } // null: the list of categories
    app.kinora.data.PlatformBackHandler(enabled = cat != null) { cat = null }
    val pad = if (wide) 40.dp else 18.dp

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad, end = pad, top = if (wide) 96.dp else 58.dp, bottom = 150.dp)) {
        item {
            Pressable(lift = 1f, onClick = { cat = null }) { Txt(if (cat == null) "Settings" else "\u2039  $cat", T.display(), Modifier.padding(bottom = 20.dp)) }
        }
        if (cat == null) items(CATEGORIES.size) { g ->
            Group("") { for ((title, sub, ic) in CATEGORIES[g]) CategoryRow(title, sub, ic) { cat = title } }
        }
        if (cat == "Account") item {
            Group("ACCOUNT") {
                if (session == null) {
                    SettingRow("Sign in", "Sync your library, history and add-ons across devices") { PrimaryButton("Sign in", Modifier.width(120.dp), onClick = onSignIn) }
                } else {
                    SettingRow("Name", session?.email) {
                        BasicTextField(editName, { editName = it }, Modifier.width(150.dp), singleLine = true, textStyle = T.body(), cursorBrush = SolidColor(K.accent))
                    }
                    SettingRow("Save name") { Pressable(onClick = { repo.setProfile(editName.trim(), repo.avatar.value) }) { Txt("Save", T.body(K.accent)) } }
                    SettingRow("Sync now", "Merge this device with your account") { Pressable(onClick = { scope.launch { repo.sync(); message = "Synced" } }) { Txt("Sync", T.body(K.accent)) } }
                    SettingRow("Sign out") { Pressable(onClick = { repo.signOut() }) { Txt("Sign out", T.body(K.danger)) } }
                }
            }
        }
        if (cat == "Home") item { HomeSettings(repo) }
        if (cat == "Playback") item {
            Group("PLAYBACK") {
                SettingRow("Preferred quality", "Used to pick the source automatically") {
                    Choice(listOf("720p" to 720, "1080p" to 1080, "4K" to 2160), height) { height = it; prefs.preferredHeight = it }
                }
                SettingRow("Lowest quality to auto-play", "Anything below is only used if nothing better exists") {
                    Choice(listOf("480p" to 480, "720p" to 720, "1080p" to 1080), minH) { minH = it; prefs.minHeight = it }
                }
                SettingRow("Prefer HDR sources", "Only ranks higher when this screen can show it") { KSwitch(hdr) { hdr = it; prefs.preferHdr = it } }
                SettingRow("Start playing automatically", "Off: always choose the source yourself") { KSwitch(auto) { auto = it; prefs.autoPlay = it } }
                SettingRow("Show camera recordings", "Cam / telesync sources are hidden by default") { KSwitch(cam) { cam = it; prefs.allowCam = it } }
            }
        }
        if (cat == "Add-ons") item {
            Group("SOURCES AND ADD-ONS") {
                for (a in addons) AddonRow(a) { repo.removeAddon(a.url) }
                SettingRow("Add an add-on", message ?: "Paste a link that starts with https:// or stremio://") {}
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(100.dp)).background(Color(0x1FFFFFFF)).padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
                        if (link.isEmpty()) Txt("Add-on link", T.body(K.faint))
                        BasicTextField(link, { link = it }, Modifier.fillMaxWidth(), singleLine = true, textStyle = T.body(), cursorBrush = SolidColor(K.accent))
                    }
                    PrimaryButton("Add", Modifier.width(96.dp)) {
                        scope.launch {
                            message = try { repo.installAddon(link); link = ""; "Added" } catch (e: IllegalArgumentException) { e.message } catch (e: Exception) { "Could not add it" }
                        }
                    }
                }
            }
        }
        if (cat == "Subtitles") item { SubtitleSettings(svc) }
        if (cat == "Player") item {
            Group("PLAYER") {
                ShortcutList(svc)
                listOf(
                    Triple("Hold to play at (x)", "holdSpeed", listOf("2", "1.5", "3")),
                    Triple("Double-tap jumps (seconds)", "tapSeek", listOf("10", "15", "30")),
                    Triple("Swipe gestures", "gestures", listOf("on", "off")),
                    Triple("Pause screen", "pauseScreen", listOf("on", "off")),
                    Triple("Play the next episode automatically", "autoNext", listOf("on", "off")),
                ).forEach { (title, key, values) ->
                    var value by remember { mutableStateOf(svc.store.get(key) ?: values.first()) }
                    SettingRow(title, "") {
                        Pressable(onClick = { value = values[(values.indexOf(value) + 1) % values.size]; svc.store.put(key, value) }) { Txt(value, T.body(K.accent)) }
                    }
                }
            }
        }
        if (cat == "About") item {
            Group("UPDATES") {
                var autoUp by remember { mutableStateOf(svc.store.get("autoUpdate") != "off") }
                SettingRow("Check for updates", Updates.status.ifEmpty { "Version ${svc.appVersion}" }) {
                    Pressable(onClick = { scope.launch { Updates.check(svc) } }) { Txt("Check", T.body(K.accent)) }
                }
                Updates.release?.let { r ->
                    SettingRow("Kinora ${r.version}", r.notes.take(500)) {
                        Pressable(onClick = { Updates.start(svc) }) { Txt(if (Updates.busy) "Working..." else if (Updates.downloaded) "Install" else "Update", T.body(K.accent)) }
                    }
                }
                SettingRow("Check when Kinora starts", "Shows what is new and offers the download") {
                    KSwitch(autoUp) { autoUp = it; svc.store.put("autoUpdate", if (it) "on" else "off") }
                }
            }
        }
        if (cat == "About") item {
            Group("ABOUT") {
                SettingRow("Kinora", "Version ${svc.appVersion}  ·  ${svc.platform.name.lowercase()}") {}
                SettingRow("Open source licences", "Third-party components used by this app") { Pressable(onClick = { svc.openUrl("https://github.com/ved4ntt/Kinora/blob/main/native/docs/LICENSES.md") }) { Txt("View", T.body(K.accent)) } }
            }
        }
    }
}

private val CATEGORIES = listOf(
    listOf(Triple("Account", "Name and sync", Ic.SETTINGS)),
    listOf(Triple("Home", "Rows and poster size", Ic.HOME), Triple("Add-ons", "Sources and discovery", Ic.COMPASS)),
    listOf(Triple("Playback", "Quality and auto-play", Ic.PLAY), Triple("Subtitles", "Size, colour and position", Ic.CHAPTERS), Triple("Player", "Controls while watching", Ic.TV)),
    listOf(Triple("About", "Version, updates and licences", Ic.INFO)),
)

@Composable
private fun CategoryRow(title: String, sub: String, ic: Ic, onClick: () -> Unit) {
    Pressable(Modifier.fillMaxWidth(), lift = 1.01f, onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x1FFFFFFF)), contentAlignment = Alignment.Center) { Icon(ic, K.text, 20.dp) }
            Column(Modifier.padding(start = 16.dp)) {
                Txt(title, T.heading())
                Txt(sub, T.small())
            }
        }
    }
}

/** which rows Home shows, and how big its posters are */
@Composable
private fun HomeSettings(repo: KinoraRepository) {
    val hidden by repo.hiddenRows.collectAsState()
    val scale by repo.posterScale.collectAsState()
    val rows = listOf("continue" to "Continue watching", "services" to "Streaming", "later" to "Watch later", "mylist" to "Your list") +
        mainRows(repo.homeRows()).map { repo.rowKey(it) to it.title }
    Group("HOME") {
        SettingRow("Poster size") {
            Choice(listOf("Small" to 100, "Medium" to 120), kotlin.math.round(scale * 100).toInt()) { repo.setPosterScale(it / 100f) }
        }
        for ((key, title) in rows) SettingRow(title) { KSwitch(key !in hidden) { repo.showRow(key, it) } }
    }
}

/** how subtitles look; the player reads these when a video starts */
@Composable
private fun SubtitleSettings(svc: PlatformServices) {
    var size by remember { mutableStateOf(svc.store.get("subScale")?.toFloatOrNull() ?: 1f) }
    var pos by remember { mutableStateOf(svc.store.get("subPos")?.toFloatOrNull() ?: 100f) }
    var color by remember { mutableStateOf(svc.store.get("subColor")?.toIntOrNull() ?: if (svc.store.get("subYellow") == "on") 1 else 0) }
    var bold by remember { mutableStateOf(svc.store.get("subBold") == "on") }
    var box by remember { mutableStateOf(svc.store.get("subBox") == "on") }
    Group("SUBTITLES") {
        SubtitlePreview(size, color, bold, box, pos)
        SettingRow("Text size") {
            Choice(listOf("S" to 8, "M" to 10, "L" to 14, "XL" to 18), kotlin.math.round(size * 10).toInt()) { size = it / 10f; svc.store.put("subScale", size.toString()) }
        }
        SettingRow("Text colour") {
            Choice(SUB_COLORS.mapIndexed { i, c -> c.first to i }, color) { color = it; svc.store.put("subColor", it.toString()) }
        }
        SettingRow("Bold text") { KSwitch(bold) { bold = it; svc.store.put("subBold", if (it) "on" else "off") } }
        SettingRow("Position") {
            Choice(listOf("Low" to 100, "Middle" to 92, "High" to 80), pos.toInt()) { pos = it.toFloat(); svc.store.put("subPos", pos.toString()) }
        }
        SettingRow("Dark box behind text") { KSwitch(box) { box = it; svc.store.put("subBox", if (it) "on" else "off") } }
    }
}

@Composable
private fun AddonRow(a: Addon, onRemove: () -> Unit) {
    SettingRow(a.name, buildString {
        append("v").append(a.manifest.version)
        append("  ·  ").append(a.manifest.catalogs.size).append(" rows")
        if (a.private) append("  ·  private") else if (a.builtIn) append("  ·  built in")
    }) {
        if (!a.builtIn) Pressable(onClick = onRemove) { Txt("Remove", T.small(K.danger)) }
    }
}

@Composable
fun AuthScreen(repo: KinoraRepository, svc: PlatformServices, onDone: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var signUp by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.width(380.dp).glass(RoundedCornerShape(28.dp), 1f).padding(26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Txt(if (signUp) "Create your account" else "Welcome back", T.title())
            Txt("One account keeps your library, history and add-ons in sync.", T.small())
            Spacer(Modifier.height(4.dp))
            if (signUp) Field("Name", name, false) { name = it }
            Field("Email", email, false) { email = it }
            Field("Password", pass, true) { pass = it }
            if (error != null) Txt(error.orEmpty(), T.small(K.danger))
            PrimaryButton(if (busy) "Please wait ..." else if (signUp) "Create account" else "Sign in") {
                if (busy) return@PrimaryButton
                busy = true; error = null
                scope.launch {
                    try {
                        if (signUp) {
                            val s = repo.supabase.signUp(email, pass, name)
                            if (s == null) error = "Check your e-mail to confirm the account, then sign in." else { repo.setProfile(name, 0); repo.sync(); repo.loadAddons(); onDone() }
                        } else {
                            repo.supabase.signIn(email, pass); repo.sync(); repo.loadAddons(); onDone()
                        }
                    } catch (e: Exception) { error = e.message ?: "Something went wrong" }
                    busy = false
                }
            }
            if (svc.supportsGoogleSignIn) Pressable(onClick = {
                scope.launch {
                    error = null
                    // Windows: the browser's answer comes back here. Android: it comes back through the app's own link and is handled in KinoraApp.
                    val link = svc.googleSignIn(repo.supabase.googleUrl(svc.oauthRedirect))
                    if (link != null) {
                        if (repo.supabase.completeOAuth(link)) { repo.sync(); repo.loadAddons(); onDone() } else error = "Google sign-in did not finish"
                    }
                }
            }) {
                Box(Modifier.fillMaxWidth().height(50.dp).glass(RoundedCornerShape(100.dp), 0.8f, blur = 14.dp), contentAlignment = Alignment.Center) { Txt("Continue with Google", T.body()) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Pressable(onClick = { signUp = !signUp; error = null }) { Txt(if (signUp) "I have an account" else "Create an account", T.small(K.accent)) }
                Pressable(onClick = onBack) { Txt("Not now", T.small()) }
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, secret: Boolean, onChange: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(100.dp)).background(Color(0x1FFFFFFF)).padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) Txt(label, T.body(K.faint))
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth(), singleLine = true, textStyle = T.body(), cursorBrush = SolidColor(K.accent),
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        )
    }
}
