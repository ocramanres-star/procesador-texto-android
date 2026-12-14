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
    androidx.compose.runtime.DisposableEffect(enabled) {
        val controller = androidx.core.view.WindowCompat.getInsetsController(activity.window, view)
        if (enabled) {
            controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }
}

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
