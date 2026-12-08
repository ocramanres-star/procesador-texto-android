package com.procesadortexto.desktop

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.procesadortexto.shared.App
import com.procesadortexto.shared.AppInfo

/** Punto de entrada en escritorio (Windows, plataforma secundaria, RNF-004). */
fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = AppInfo.NAME) {
        App()
    }
}
