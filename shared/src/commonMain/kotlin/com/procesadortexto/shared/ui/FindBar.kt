package com.procesadortexto.shared.ui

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
    // Ctrl+F y Ctrl+H dejan el cursor en el campo Buscar para escribir sin tocarlo (RF-013).
    // Se espera un fotograma: la primera vez el campo aún no está colocado.
    LaunchedEffect(state.findFocusRequests) {
        withFrameNanos { }
        runCatching { focus.requestFocus() }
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
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                state.findQuery, { state.findQuery = it },
                label = { Text("Buscar", maxLines = 1) },
                singleLine = true,
                modifier = Modifier.width(260.dp).focusRequester(focus).then(keys),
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
                    modifier = Modifier.width(260.dp).then(keys),
                )
                TextButton(onClick = { state.replaceOne() }) { Text("Reemplazar", maxLines = 1, softWrap = false) }
                TextButton(onClick = { state.replaceAll() }) { Text("Reemplazar todo", maxLines = 1, softWrap = false) }
            }
        }
    }
}
