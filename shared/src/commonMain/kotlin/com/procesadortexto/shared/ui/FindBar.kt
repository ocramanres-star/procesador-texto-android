package com.procesadortexto.shared.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp

/**
 * Buscar (Ctrl+F) y reemplazar (Ctrl+H), RF-013: una barra bajo la cinta. Intro busca la
 * siguiente, Mayús+Intro la anterior y Esc la cierra; las coincidencias se resaltan en el
 * documento y se ve cuál es la actual ("3 de 12").
 */
@Composable
fun FindBar(state: AppState) {
    val focus = remember { FocusRequester() }
    val replaceFocus = remember { FocusRequester() }
    var findFocused by remember { mutableStateOf(false) }
    // El texto de Buscar con su selección: al pulsar Ctrl+F o Ctrl+H queda todo seleccionado,
    // como en Word, para escribir encima.
    var query by remember { mutableStateOf(TextFieldValue(state.findQuery)) }
    if (query.text != state.findQuery) query = TextFieldValue(state.findQuery, TextRange(state.findQuery.length))
    // Ctrl+F y Ctrl+H dejan el cursor en el campo Buscar, siempre, también con la barra ya
    // abierta (RF-013). Se insiste unos fotogramas hasta que el campo tiene el foco: al abrirse
    // aún no está colocado y el documento puede estar soltándolo.
    LaunchedEffect(state.findFocusRequests) {
        query = TextFieldValue(state.findQuery, TextRange(0, state.findQuery.length))
        repeat(20) {
            withFrameNanos { }
            if (findFocused) return@LaunchedEffect
            runCatching { focus.requestFocus() }
        }
    }
    @Suppress("UNUSED_VARIABLE") val v = state.version
    val keys = Modifier.onPreviewKeyEvent { ev ->
        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (ev.key) {
            Key.Enter, Key.NumPadEnter -> {
                state.findNext(backward = ev.isShiftPressed)
                true
            }
            Key.Escape -> {
                state.closeFind()
                true
            }
            else -> false
        }
    }
    // Tab pasa de Buscar a Reemplazar con, y Mayús+Tab vuelve (RF-013).
    val findKeys = Modifier.onPreviewKeyEvent { ev ->
        if (ev.type != KeyEventType.KeyDown || ev.key != Key.Tab || ev.isShiftPressed || !state.findReplace) return@onPreviewKeyEvent false
        runCatching { replaceFocus.requestFocus() }
        true
    }
    val replaceKeys = Modifier.onPreviewKeyEvent { ev ->
        if (ev.type != KeyEventType.KeyDown || ev.key != Key.Tab || !ev.isShiftPressed) return@onPreviewKeyEvent false
        runCatching { focus.requestFocus() }
        true
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                query,
                { query = it; state.findQuery = it.text },
                label = { Text("Buscar", maxLines = 1) },
                singleLine = true,
                modifier = Modifier.width(260.dp).focusRequester(focus).onFocusChanged { findFocused = it.isFocused }.then(findKeys).then(keys),
            )
            Text(state.findStatus(), maxLines = 1, softWrap = false, modifier = Modifier.width(110.dp))
            TextButton(onClick = { state.findNext(backward = true) }) { Text("▲ Anterior", maxLines = 1, softWrap = false) }
            TextButton(onClick = { state.findNext() }) { Text("▼ Siguiente", maxLines = 1, softWrap = false) }
            Checkbox(state.findMatchCase, { state.findMatchCase = it })
            Text("Mayúsculas", maxLines = 1, softWrap = false)
            Checkbox(state.findWholeWord, { state.findWholeWord = it })
            Text("Palabras completas", maxLines = 1, softWrap = false)
            if (!state.findReplace) TextButton(onClick = { state.findReplace = true }) { Text("Reemplazar…", maxLines = 1, softWrap = false) }
            TextButton(onClick = { state.closeFind() }) { Text("✕", maxLines = 1) }
        }
        if (state.findReplace) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    state.replaceText, { state.replaceText = it },
                    label = { Text("Reemplazar con", maxLines = 1) },
                    singleLine = true,
                    modifier = Modifier.width(260.dp).focusRequester(replaceFocus).then(replaceKeys).then(keys),
                )
                TextButton(onClick = { state.replaceOne() }) { Text("Reemplazar", maxLines = 1, softWrap = false) }
                TextButton(onClick = { state.replaceAll() }) { Text("Reemplazar todo", maxLines = 1, softWrap = false) }
            }
        }
    }
}
