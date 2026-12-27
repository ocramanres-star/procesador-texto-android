package com.procesadortexto.shared.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent

// En Windows (plataforma secundaria) se usa la distribución del sistema y sus teclas muertas.
internal actual fun KeyEvent.physicalKey(): String? = null

internal actual fun KeyEvent.isAltGr(): Boolean = (nativeKeyEvent as? java.awt.event.KeyEvent)?.isAltGraphDown == true

internal actual fun KeyEvent.isCapsLock(): Boolean = false

internal actual fun Modifier.softKeyboardInput(active: Boolean, requests: Int, sink: SoftKeyboardSink): Modifier = this
