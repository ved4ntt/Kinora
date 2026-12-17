package app.kinora.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.window.Window
import app.kinora.data.BackBus
import app.kinora.data.DesktopServices
import app.kinora.ui.GlassButton
import app.kinora.ui.Ic
import app.kinora.ui.K
import app.kinora.ui.KinoraApp
import app.kinora.ui.PrimaryButton
import app.kinora.ui.T
import app.kinora.ui.Txt
import app.kinora.ui.glass
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

fun main() {
    // lets Compose controls draw on top of the video window (libmpv renders into a native child window)
    System.setProperty("compose.interop.blending", "true")
    val appData = System.getenv("APPDATA")?.let { File(it, "Kinora") } ?: File(System.getProperty("user.home"), ".kinora")
    val services = DesktopServices(appData)
    val noLink = MutableStateFlow<String?>(null)

    application {
        val state = rememberWindowState(placement = WindowPlacement.Maximized)
        var confirmQuit by remember { mutableStateOf(false) }
        Window(
            onCloseRequest = { confirmQuit = true },
            state = state,
            title = "Kinora",
            undecorated = true,
            onPreviewKeyEvent = { e ->
                when {
                    e.type == KeyEventType.KeyDown && e.key == Key.F11 -> { state.placement = if (state.placement == WindowPlacement.Fullscreen) WindowPlacement.Maximized else WindowPlacement.Fullscreen; true }
                    e.type == KeyEventType.KeyDown && e.isAltPressed && e.key == Key.DirectionLeft -> BackBus.fire()
                    else -> false
                }
            },
        ) {
            Box(
                Modifier.fillMaxSize().background(K.bg).pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            if (e.type == PointerEventType.Press && e.buttons.isBackPressed) BackBus.fire() // the mouse's back button
                        }
                    }
                },
            ) {
                KinoraApp(services, noLink)
                // thin drag strip + the three window buttons, kept minimal and out of the way
                // thin strip at the top that drags the frameless window (done by hand: the ready-made drag area is not available in this Compose version)
                Box(
                    Modifier.fillMaxWidth().height(14.dp).align(Alignment.TopCenter).pointerInput(Unit) {
                        detectDragGestures { change, drag -> change.consume(); window.setLocation(window.x + drag.x.toInt(), window.y + drag.y.toInt()) }
                    },
                )
                Row(Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(Ic.CHEVRON, { state.isMinimized = true }, size = 34.dp)
                    GlassButton(Ic.FULLSCREEN, { state.placement = if (state.placement == WindowPlacement.Maximized) WindowPlacement.Floating else WindowPlacement.Maximized }, size = 34.dp)
                    GlassButton(Ic.CLOSE, { confirmQuit = true }, size = 34.dp)
                }
                if (confirmQuit) {
                    Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                        Column(Modifier.width(340.dp).glass(RoundedCornerShape(26.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Txt("Quit Kinora?", T.title())
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.weight(1f)) { PrimaryButton("Quit") { exitApplication() } }
                                Box(Modifier.weight(1f).height(52.dp).glass(RoundedCornerShape(100.dp), 0.8f).clickable { confirmQuit = false }, contentAlignment = Alignment.Center) { Txt("Cancel", T.body()) }
                            }
                        }
                    }
                }
            }
        }
    }
}
