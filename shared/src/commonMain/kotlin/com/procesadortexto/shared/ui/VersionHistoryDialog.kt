package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.formatDateTime
import com.procesadortexto.shared.storage.SavedVersion

/**
 * Historial de versiones (RF-032): cada guardado del documento, con fecha y hora, el más
 * reciente primero. De la elegida: verla, restaurarla (el archivo vuelve a ser exactamente
 * esa versión) o guardar una copia como archivo nuevo.
 */
@Composable
fun VersionHistoryDialog(state: AppState) {
    val versions = state.versions()
    var selected by remember { mutableStateOf<SavedVersion?>(versions.firstOrNull()) }
    MovableDialog(
        title = "Historial de versiones",
        onDismiss = { state.historyOpen = false },
        buttons = {
            val v = selected
            TextButton(enabled = v != null, onClick = { v?.let(state::previewVersion) }) { Text("Ver", maxLines = 1) }
            TextButton(enabled = v != null, onClick = { v?.let(state::restoreVersion) }) { Text("Restaurar", maxLines = 1) }
            TextButton(enabled = v != null, onClick = { v?.let(state::saveVersionCopy) }) { Text("Guardar copia…", maxLines = 1, softWrap = false) }
            TextButton(onClick = { state.historyOpen = false }) { Text("Cerrar", maxLines = 1) }
        },
    ) {
        if (versions.isEmpty()) {
            Text("Todavía no hay versiones: se crea una cada vez que guardas el documento.")
            return@MovableDialog
        }
        Text("${versions.size} versiones (se conservan las ${state.ui.historyVersions} últimas).", style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.heightIn(max = growingHeight(380)).fillMaxWidth().padding(top = 6.dp)) {
            items(versions.size) { k ->
                val v = versions[k]
                val isSel = v == selected
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (isSel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                        .clickable { selected = v }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(formatDateTime(v.time) + if (k == 0) "   (la última)" else "", maxLines = 1, softWrap = false)
                        Text(
                            listOf("${(v.size + 1023) / 1024} KB", v.note).filter { it.isNotEmpty() }.joinToString("  ·  "),
                            style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

/** Vista previa de una versión: sus páginas tal como se guardaron, sin poder editarlas. */
@Composable
fun VersionPreviewDialog(state: AppState, version: SavedVersion, editor: DocxEditor) {
    var zoom by remember { mutableFloatStateOf(0.6f) }
    val list = rememberLazyListState()
    MovableDialog(
        title = "Versión del ${formatDateTime(version.time)}",
        onDismiss = { state.versionPreview = null },
        maxWidth = 900,
        buttons = {
            TextButton(onClick = { state.restoreVersion(version) }) { Text("Restaurar", maxLines = 1) }
            TextButton(onClick = { state.saveVersionCopy(version) }) { Text("Guardar copia…", maxLines = 1, softWrap = false) }
            TextButton(onClick = { state.versionPreview = null }) { Text("Cerrar", maxLines = 1) }
        },
    ) {
        DocumentView(
            pages = editor.pages,
            zoom = zoom,
            onZoomChange = { zoom = it },
            listState = list,
            modifier = Modifier.fillMaxWidth().height(growingHeight(520)),
            dark = state.ui.dark,
        )
    }
}
