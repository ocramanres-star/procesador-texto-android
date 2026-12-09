package com.procesadortexto.shared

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
