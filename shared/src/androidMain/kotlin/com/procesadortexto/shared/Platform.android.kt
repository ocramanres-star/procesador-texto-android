package com.procesadortexto.shared

import androidx.compose.ui.graphics.asImageBitmap

import android.os.Build

actual fun platformName(): String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

@androidx.compose.runtime.Composable
actual fun PlatformBackHandler(onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled = true, onBack = onBack)
}

@androidx.compose.runtime.Composable
actual fun rememberExitApp(): (() -> Unit)? {
    val context = androidx.compose.ui.platform.LocalContext.current
    return androidx.compose.runtime.remember(context) {
        {
            var c = context
            while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
            (c as? android.app.Activity)?.finish()
            Unit
        }
    }
}

@androidx.compose.runtime.Composable
actual fun PlatformFullScreen(enabled: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    var c = androidx.compose.ui.platform.LocalContext.current
    while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
    val activity = c as? android.app.Activity ?: return
    // Ventana libre (escritorio de Android 15+): pantalla completa la amplía a toda la pantalla y,
    // al quitarla, vuelve al tamaño y sitio de antes (Ocram, 2026-12-15).
    // Solo al pulsar el botón, no al abrir la app con la opción ya puesta.
    val enteredWindow = androidx.compose.runtime.remember { booleanArrayOf(false) }
    val previous = androidx.compose.runtime.remember { booleanArrayOf(enabled) }
    androidx.compose.runtime.DisposableEffect(enabled) {
        val controller = androidx.core.view.WindowCompat.getInsetsController(activity.window, view)
        if (enabled) {
            controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            if (!previous[0] && android.os.Build.VERSION.SDK_INT >= 35 && activity.isInMultiWindowMode) {
                runCatching { activity.requestFullscreenMode(android.app.Activity.FULLSCREEN_MODE_REQUEST_ENTER, null) }
                    .onSuccess { enteredWindow[0] = true }
            }
        } else {
            controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            if (android.os.Build.VERSION.SDK_INT >= 35 && enteredWindow[0]) {
                enteredWindow[0] = false
                runCatching { activity.requestFullscreenMode(android.app.Activity.FULLSCREEN_MODE_REQUEST_EXIT, null) }
            }
        }
        previous[0] = enabled
        onDispose { }
    }
}

@androidx.compose.runtime.Composable
actual fun rememberMouseOrKeyboard(): Boolean? {
    val context = androidx.compose.ui.platform.LocalContext.current
    // La configuración también cambia al plegar o soltar la funda con teclado.
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val manager = androidx.compose.runtime.remember(context) { context.getSystemService(android.hardware.input.InputManager::class.java) } ?: return null
    val changes = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.DisposableEffect(manager) {
        val listener = object : android.hardware.input.InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) { changes.intValue++ }
            override fun onInputDeviceRemoved(deviceId: Int) { changes.intValue++ }
            override fun onInputDeviceChanged(deviceId: Int) { changes.intValue++ }
        }
        manager.registerInputDeviceListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        // Lo conectado antes de empezar a escuchar.
        changes.intValue++
        onDispose { manager.unregisterInputDeviceListener(listener) }
    }
    val keyboardOpen = configuration.hardKeyboardHidden != android.content.res.Configuration.HARDKEYBOARDHIDDEN_YES
    return androidx.compose.runtime.remember(manager, changes.intValue, keyboardOpen) {
        manager.inputDeviceIds.any { id -> manager.getInputDevice(id)?.let { isMouse(it) || keyboardOpen && isKeyboard(it) } == true }
    }
}

/** Ratón o panel táctil; el lápiz y la propia pantalla, que algunos fabricantes anuncian también como ratón, no cuentan. */
private fun isMouse(d: android.view.InputDevice): Boolean =
    !d.isVirtual && (d.supportsSource(android.view.InputDevice.SOURCE_MOUSE) || d.supportsSource(android.view.InputDevice.SOURCE_TOUCHPAD)) &&
        !d.supportsSource(android.view.InputDevice.SOURCE_TOUCHSCREEN) && !d.supportsSource(android.view.InputDevice.SOURCE_STYLUS)

/** Teclado con letras: los botones de volumen y de encendido también son teclados para Android. */
private fun isKeyboard(d: android.view.InputDevice): Boolean =
    !d.isVirtual && d.supportsSource(android.view.InputDevice.SOURCE_KEYBOARD) && d.keyboardType == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC

actual fun imagePointerIcon(hx: Int, hy: Int): androidx.compose.ui.input.pointer.PointerIcon {
    val type = when {
        hx == 0 && hy == 0 -> android.view.PointerIcon.TYPE_ALL_SCROLL
        hx == 0 -> android.view.PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW
        hy == 0 -> android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW
        hx == hy -> android.view.PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW
        else -> android.view.PointerIcon.TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW
    }
    return androidx.compose.ui.input.pointer.PointerIcon(type)
}

actual fun nowMillis(): Long = System.currentTimeMillis()

actual fun maxMemoryBytes(): Long = Runtime.getRuntime().maxMemory()

actual fun formatDateTime(millis: Long): String =
    java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", java.util.Locale("es", "ES")).format(java.util.Date(millis))

actual fun decodeImageScaled(bytes: ByteArray, maxPixels: Int): androidx.compose.ui.graphics.ImageBitmap? {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        while ((bounds.outWidth.toLong() / sample) * (bounds.outHeight.toLong() / sample) > maxPixels) sample *= 2
    }
    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
    return bmp.asImageBitmap()
}

// Android solo dibuja con fuentes que estén en un archivo suyo: se copia a la caché de la app.
actual fun fontFamilyFrom(key: String, data: ByteArray): androidx.compose.ui.text.font.FontFamily {
    val dir = java.io.File(System.getProperty("java.io.tmpdir"), "fuentes").apply { mkdirs() }
    val file = java.io.File(dir, "${data.size}-${data.contentHashCode().toUInt()}.ttf")
    if (file.length() != data.size.toLong()) {
        val tmp = java.io.File.createTempFile("fuente", null, dir)
        tmp.writeBytes(data)
        if (!tmp.renameTo(file)) error("No se puede preparar la fuente")
    }
    return androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Font(file))
}
