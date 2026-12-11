package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.editing.DocxEditor

/** Lista desplegable sencilla de los cuadros de títulos. */
@Composable
private fun Pick(label: String, options: List<String>, value: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.width(260.dp)) { Text(value, maxLines = 1) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (o in options) DropdownMenuItem(text = { Text(o) }, onClick = { onSelect(o); open = false })
            }
        }
    }
}

/**
 * Insertar título (RF-043), como el cuadro Título de Word: rótulo (Ilustración, Tabla, Ecuación),
 * texto que sigue al número y posición (debajo o encima de la selección).
 */
@Composable
fun CaptionDialog(state: AppState) {
    val e = state.editor ?: return
    val labels = remember { e.captionLabels() }
    var label by remember { mutableStateOf(labels.first()) }
    var extra by remember { mutableStateOf("") }
    var above by remember { mutableStateOf(false) }
    val number = e.nextCaptionNumber(label, above)
    val accept = { state.insertCaption(label, extra, above) }
    MovableDialog(
        title = "Título",
        onDismiss = { state.captionDialog = false },
        onConfirm = accept,
        buttons = {
            TextButton(onClick = { state.captionDialog = false }) { Text("Cancelar") }
            TextButton(onClick = accept) { Text("Aceptar") }
        },
    ) {
        OutlinedTextField(
            value = extra,
            onValueChange = { extra = it },
            label = { Text("Título") },
            prefix = { Text("$label $number") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Pick("Rótulo", labels, label) { label = it }
        Text("Posición", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !above, onClick = { above = false }, label = { Text("Debajo de la selección") })
            FilterChip(selected = above, onClick = { above = true }, label = { Text("Encima de la selección") })
        }
    }
}

/**
 * Referencia cruzada (RF-043), como en Word: tipo (Título, Ilustración, Tabla, Ecuación), qué
 * insertar (texto, rótulo y número, número de página) y el elemento de la lista. Se queda abierto
 * para insertar varias, como Word; Cerrar lo cierra.
 */
@Composable
fun CrossReferenceDialog(state: AppState) {
    val e = state.editor ?: return
    val kinds = remember { listOf(DocxEditor.HEADING_KIND) + e.captionLabels() }
    var kind by remember { mutableStateOf(kinds.first()) }
    val contents = if (kind == DocxEditor.HEADING_KIND) {
        listOf(DocxEditor.RefContent.TEXT to "Texto del título", DocxEditor.RefContent.PAGE to "Número de página")
    } else {
        listOf(DocxEditor.RefContent.LABEL_NUMBER to "Rótulo y número solamente", DocxEditor.RefContent.TEXT to "Todo el título", DocxEditor.RefContent.PAGE to "Número de página")
    }
    var content by remember(kind) { mutableStateOf(contents.first().first) }
    @Suppress("UNUSED_VARIABLE") val v = state.version
    val targets = e.crossRefTargets(kind)
    var selected by remember(kind) { mutableStateOf(0) }
    val insert = { targets.getOrNull(selected)?.let { state.insertCrossReference(kind, it, content) } }
    MovableDialog(
        title = "Referencia cruzada",
        onDismiss = { state.crossRefDialog = false },
        onConfirm = { insert() },
        maxWidth = 620,
        buttons = {
            TextButton(onClick = { state.crossRefDialog = false }) { Text("Cerrar") }
            TextButton(enabled = targets.isNotEmpty(), onClick = { insert() }) { Text("Insertar") }
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pick("Tipo", kinds, kind) { kind = it }
            Pick("Insertar referencia a", contents.map { it.second }, contents.first { it.first == content }.second) { t ->
                content = contents.first { it.second == t }.first
            }
        }
        Text(if (kind == DocxEditor.HEADING_KIND) "¿Para qué título?" else "¿Para qué título de $kind?", style = MaterialTheme.typography.labelMedium)
        Box(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.fillMaxWidth()) {
                if (targets.isEmpty()) Text("No hay ninguno en el documento.", Modifier.padding(10.dp), color = MaterialTheme.colorScheme.outline)
                for ((k, t) in targets.withIndex()) {
                    Text(
                        t.text,
                        maxLines = 1,
                        modifier = Modifier.fillMaxWidth()
                            .background(if (k == selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .clickable { selected = k }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}
