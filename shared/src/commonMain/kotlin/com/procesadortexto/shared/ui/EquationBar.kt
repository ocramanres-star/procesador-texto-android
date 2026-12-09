package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.procesadortexto.shared.fonts.BundledFonts
import com.procesadortexto.shared.math.LinearMath
import kotlinx.coroutines.delay

/**
 * Editor de ecuaciones (RF-019, RF-020): una barra bajo la cinta donde se escribe la ecuación
 * en el formato lineal de Word (x^2, a/b, √(x), \alpha + espacio…); el documento la muestra
 * ya construida mientras se escribe. Intro acepta, Esc cancela y Tab salta al siguiente hueco.
 */
@Composable
fun EquationBar(state: AppState) {
    val edit = state.equationEdit ?: return
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var value by remember(edit) { mutableStateOf(TextFieldValue(edit.initial, TextRange(0, edit.initial.length))) }
    val families = rememberDocumentFontFamilies()
    val mathFont = families[BundledFonts.MATH_KEY]

    fun set(v: TextFieldValue) {
        value = v
        state.equationText = v.text
    }

    // Lo que manda el panel de ecuaciones entra en el cursor (o en lugar de lo seleccionado).
    LaunchedEffect(state.equationInsert) {
        val text = state.equationInsert ?: return@LaunchedEffect
        val r = LinearMath.insert(value.text, value.selection.min, value.selection.max, text)
        set(TextFieldValue(r.text, TextRange(r.start, r.end)))
        state.equationInsert = null
    }
    LaunchedEffect(state.equationFocusRequests) {
        repeat(20) {
            withFrameNanos { }
            if (focused) return@LaunchedEffect
            runCatching { focus.requestFocus() }
        }
    }
    // Vista previa en el documento, sin rehacerla en cada tecla si se escribe deprisa.
    LaunchedEffect(value.text) {
        delay(120)
        state.previewEquation(value.text)
    }
    val keys = Modifier.onPreviewKeyEvent { ev ->
        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (ev.key) {
            Key.Enter, Key.NumPadEnter -> {
                state.acceptEquation(value.text)
                true
            }
            Key.Escape -> {
                state.cancelEquation()
                true
            }
            Key.Tab -> {
                val from = if (ev.isShiftPressed) 0 else value.selection.max
                LinearMath.nextPlaceholder(value.text, from)?.let { k ->
                    value = value.copy(selection = TextRange(k, k + LinearMath.PLACEHOLDER.length))
                }
                true
            }
            else -> false
        }
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value,
                { v ->
                    // Autocorrección: "\alpha" + espacio → α; "\frac" + espacio → fracción con huecos.
                    val grew = v.text.length == value.text.length + 1 && v.selection.collapsed
                    val fixed = if (grew) LinearMath.autocorrect(v.text, v.selection.start, state.equationShortcuts) else null
                    set(if (fixed != null) TextFieldValue(fixed.text, TextRange(fixed.start, fixed.end)) else v)
                },
                label = { Text("Ecuación (formato lineal)", maxLines = 1) },
                singleLine = true,
                textStyle = TextStyle(fontFamily = mathFont, fontSize = 18.sp),
                modifier = Modifier.widthIn(min = 320.dp, max = 640.dp).focusRequester(focus).onFocusChanged { focused = it.isFocused }.then(keys),
            )
            TextButton(onClick = { state.acceptEquation(value.text) }) { Text("Aceptar", maxLines = 1, softWrap = false) }
            TextButton(onClick = { state.cancelEquation() }) { Text("Cancelar", maxLines = 1, softWrap = false) }
            TextButton(onClick = { state.run("panelSimbolos") }) {
                Text(if (state.ui.equationPane) "Ocultar símbolos" else "Símbolos", maxLines = 1, softWrap = false)
            }
        }
        Text(
            "Escribe como en Word: x^2, x_i, a/b, √(x), ∑_(i=1)^n▒i, (■(a&b@c&d)), sin⁡x. Atajos: \\alpha + espacio. Tab: siguiente hueco ⬚.",
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp).horizontalScroll(rememberScrollState()),
        )
    }
}
