package com.procesadortexto.shared

import org.jetbrains.compose.resources.decodeToImageBitmap

actual fun platformName(): String = "Escritorio (${System.getProperty("os.name")})"

@androidx.compose.runtime.Composable
actual fun PlatformBackHandler(onBack: () -> Unit) {}

@androidx.compose.runtime.Composable
actual fun rememberExitApp(): (() -> Unit)? = null

@androidx.compose.runtime.Composable
actual fun PlatformFullScreen(enabled: Boolean) {}

/** En escritorio no se sabe: el modo táctil se elige a mano. */
@androidx.compose.runtime.Composable
actual fun rememberMouseOrKeyboard(): Boolean? = null

actual fun imagePointerIcon(hx: Int, hy: Int): androidx.compose.ui.input.pointer.PointerIcon {
    val type = when {
        hx == 0 && hy == 0 -> java.awt.Cursor.MOVE_CURSOR
        hx == 0 -> java.awt.Cursor.N_RESIZE_CURSOR
        hy == 0 -> java.awt.Cursor.E_RESIZE_CURSOR
        hx == hy -> java.awt.Cursor.NW_RESIZE_CURSOR
        else -> java.awt.Cursor.NE_RESIZE_CURSOR
    }
    return androidx.compose.ui.input.pointer.PointerIcon(java.awt.Cursor(type))
}

actual fun nowMillis(): Long = System.currentTimeMillis()

actual fun maxMemoryBytes(): Long = Runtime.getRuntime().maxMemory()

actual fun formatDateTime(millis: Long): String =
    java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", java.util.Locale("es", "ES")).format(java.util.Date(millis))

actual fun decodeImageScaled(bytes: ByteArray, maxPixels: Int): androidx.compose.ui.graphics.ImageBitmap? =
    runCatching { bytes.decodeToImageBitmap() }.getOrNull()

actual fun fontFamilyFrom(key: String, data: ByteArray): androidx.compose.ui.text.font.FontFamily =
    androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.platform.Font(identity = "$key-${data.contentHashCode()}", data = data))
