package app.kinora.ui

import androidx.compose.runtime.Composable

@Composable
actual fun VideoOverlay(content: @Composable () -> Unit) = content()
