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
 * Editor de ecuaciones (RF-019, RF-020): la ecuación se escribe en el propio documento, como en
 * Word, que la muestra ya construida; esta barra bajo la cinta enseña el texto sin construir
 * (formato lineal: x^2, a/b, √(x), \alpha + espacio…) y también deja escribir en él.
 * Intro acepta, Esc cancela y Tab salta al siguiente hueco.
 */
@Composable
fun EquationBar(state: AppState) {
    val edit = state.equationEdit ?: return
    val families = rememberDocumentFontFamilies()
    val mathFont = families[BundledFonts.MATH_KEY]
    val value = state.equationValue

    // Vista previa en el documento, sin rehacerla en cada tecla si se escribe deprisa.
    LaunchedEffect(value.text, edit) {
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
                    state.editEquationValue(value.copy(selection = TextRange(k, k + LinearMath.PLACEHOLDER.length)))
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
                // Autocorrección: "\alpha" + espacio → α; "\frac" + espacio → fracción con huecos.
                { v -> state.editEquationValue(v) },
                label = { Text("Ecuación (texto sin construir)", maxLines = 1) },
                singleLine = true,
                textStyle = TextStyle(fontFamily = mathFont, fontSize = 18.sp),
                modifier = Modifier.widthIn(min = 320.dp, max = 640.dp).then(keys),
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
