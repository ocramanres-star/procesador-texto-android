package com.procesadortexto.shared.ui

import android.content.Context
import android.text.InputType
import android.view.KeyEvent as AndroidKeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireView
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputModifierNode
import androidx.compose.ui.platform.establishTextInputSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal actual fun KeyEvent.physicalKey(): String? = LINUX_SCAN_CODES[nativeKeyEvent.scanCode]

internal actual fun KeyEvent.isAltGr(): Boolean = (nativeKeyEvent.metaState and AndroidKeyEvent.META_ALT_RIGHT_ON) != 0

internal actual fun KeyEvent.isCapsLock(): Boolean = nativeKeyEvent.isCapsLockOn

internal actual fun Modifier.softKeyboardInput(active: Boolean, requests: Int, sink: SoftKeyboardSink): Modifier =
    if (active) this.then(SoftKeyboardElement(requests, sink)) else this

private data class SoftKeyboardElement(val requests: Int, val sink: SoftKeyboardSink) : ModifierNodeElement<SoftKeyboardNode>() {
    override fun create() = SoftKeyboardNode(requests, sink)
    override fun update(node: SoftKeyboardNode) {
        node.sink = sink
        if (node.requests != requests) {
            node.requests = requests
            node.showKeyboard()
        }
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "softKeyboardInput"
    }
}

/** Sesión de entrada de texto de Android: el teclado en pantalla escribe en el documento (RF-048). */
private class SoftKeyboardNode(var requests: Int, var sink: SoftKeyboardSink) : Modifier.Node(), PlatformTextInputModifierNode {
    private var job: Job? = null

    /**
     * Saca el teclado. La sesión sigue abierta cuando se esconde (con Atrás o con su propio botón),
     * así que no vuelve solo: hay que pedirlo en cada toque (RF-048).
     */
    fun showKeyboard() {
        val view = requireView()
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        view.post { imm.showSoftInput(view, 0) }
    }

    override fun onAttach() {
        job = coroutineScope.launch {
            establishTextInputSession {
                val view = requireView()
                showKeyboard()
                startInputMethod(
                    object : PlatformTextInputMethodRequest {
                        override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                            // Sin sugerencias ni texto de composición: cada letra se escribe al pulsarla.
                            outAttributes.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                            outAttributes.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                            return Connection(view)
                        }
                    },
                )
            }
        }
    }

    override fun onDetach() {
        job?.cancel()
        job = null
    }

    private inner class Connection(view: android.view.View) : BaseInputConnection(view, false) {
        /** Letras escritas como "composición" (sin confirmar): se sustituyen al cambiar. */
        private var composing = 0

        private fun dropComposing() {
            if (composing > 0) sink.deleteBefore(composing)
            composing = 0
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            dropComposing()
            val s = text?.toString().orEmpty()
            if (s == "\n") sink.enter() else if (s.isNotEmpty()) sink.commitText(s)
            return true
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            // Algunos teclados envían texto en composición aunque se pida sin sugerencias: se ve ya en el documento.
            dropComposing()
            val s = text?.toString().orEmpty()
            if (s.isNotEmpty()) sink.commitText(s)
            composing = s.length
            return true
        }

        override fun finishComposingText(): Boolean {
            composing = 0
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            composing = 0
            if (beforeLength > 0) sink.deleteBefore(beforeLength)
            if (afterLength > 0) sink.deleteAfter(afterLength)
            return true
        }

        override fun sendKeyEvent(event: AndroidKeyEvent): Boolean {
            if (event.action != AndroidKeyEvent.ACTION_DOWN) return true
            when (event.keyCode) {
                AndroidKeyEvent.KEYCODE_DEL -> sink.deleteBefore(1)
                AndroidKeyEvent.KEYCODE_FORWARD_DEL -> sink.deleteAfter(1)
                AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> sink.enter()
                else -> {
                    val c = event.unicodeChar
                    if (c > 0) sink.commitText(String(Character.toChars(c)))
                }
            }
            return true
        }

        override fun performEditorAction(actionCode: Int): Boolean {
            sink.enter()
            return true
        }
    }
}
