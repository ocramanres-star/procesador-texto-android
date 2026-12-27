package com.procesadortexto.shared.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent

/**
 * Posición física de la tecla con nombre estándar ("KeyQ", "Semicolon", "IntlBackslash"…),
 * para escribir según teclado.json sea cual sea la distribución del sistema (RF-024).
 * null si la plataforma no la da: entonces se usa el carácter del sistema.
 */
internal expect fun KeyEvent.physicalKey(): String?

/** Está pulsada AltGr (Alt derecha). */
internal expect fun KeyEvent.isAltGr(): Boolean

/** Bloq Mayús activo. */
internal expect fun KeyEvent.isCapsLock(): Boolean

/** Recibe lo que se escribe con el teclado en pantalla (modo táctil, RF-048). */
interface SoftKeyboardSink {
    fun commitText(text: String)
    fun deleteBefore(count: Int)
    fun deleteAfter(count: Int)
    fun enter()
}

/**
 * Conecta el teclado en pantalla de Android con el documento mientras [active] sea true
 * (modo táctil y documento con el foco). Cada vez que cambia [requests] lo vuelve a sacar, por si se ha
 * escondido. En escritorio no hace nada.
 */
internal expect fun Modifier.softKeyboardInput(active: Boolean, requests: Int, sink: SoftKeyboardSink): Modifier

/** Nombres estándar de las teclas por su código de exploración de Linux/Android (HID). */
internal val LINUX_SCAN_CODES: Map<Int, String> = buildMap {
    val digits = listOf("Digit1", "Digit2", "Digit3", "Digit4", "Digit5", "Digit6", "Digit7", "Digit8", "Digit9", "Digit0")
    digits.forEachIndexed { i, n -> put(2 + i, n) }
    put(12, "Minus")
    put(13, "Equal")
    "QWERTYUIOP".forEachIndexed { i, c -> put(16 + i, "Key$c") }
    put(26, "BracketLeft")
    put(27, "BracketRight")
    "ASDFGHJKL".forEachIndexed { i, c -> put(30 + i, "Key$c") }
    put(39, "Semicolon")
    put(40, "Quote")
    put(41, "Backquote")
    put(43, "Backslash")
    "ZXCVBNM".forEachIndexed { i, c -> put(44 + i, "Key$c") }
    put(51, "Comma")
    put(52, "Period")
    put(53, "Slash")
    put(57, "Space")
    put(86, "IntlBackslash")
}
