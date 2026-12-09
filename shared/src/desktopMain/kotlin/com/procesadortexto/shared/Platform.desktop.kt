package com.procesadortexto.shared

actual fun platformName(): String = "Escritorio (${System.getProperty("os.name")})"

@androidx.compose.runtime.Composable
actual fun PlatformBackHandler(onBack: () -> Unit) {}

@androidx.compose.runtime.Composable
actual fun rememberExitApp(): (() -> Unit)? = null

@androidx.compose.runtime.Composable
actual fun PlatformFullScreen(enabled: Boolean) {}
