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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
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
    @Suppress("UNUSED_VARIABLE") val v = state.version
    var labelsVersion by remember { mutableStateOf(0) }
    val labels = remember(labelsVersion, state.version) { state.captionLabels() }
    var label by remember { mutableStateOf(labels.first()) }
    var extra by remember { mutableStateOf("") }
    var above by remember { mutableStateOf(false) }
    // Nuevo rótulo o cambio de nombre: campo en el propio cuadro (null = cerrado).
    var labelEdit by remember { mutableStateOf<Boolean?>(null) }
    var labelName by remember { mutableStateOf("") }
    val number = e.nextCaptionNumber(label, above)
    val accept = { state.insertCaption(label, extra, above) }
    val renaming = labelEdit == true
    val problem = state.captionLabelProblem(labelName, except = if (renaming) label else null, allowExisting = renaming)
        ?.takeIf { !(renaming && labelName.trim() == label) }
    val applyLabel: () -> Unit = {
        if (problem == null) {
            val name = labelName.trim()
            val done = if (renaming) state.renameCaptionLabel(label, name) else state.addCaptionLabel(name)
            if (done || name == label) { label = name; labelEdit = null; labelsVersion++ }
        }
    }
    MovableDialog(
        title = "Título",
        onDismiss = { state.captionDialog = false },
        // Intro con el campo del rótulo abierto acepta ese campo, no el cuadro.
        onConfirm = { if (labelEdit != null) applyLabel() else accept() },
        buttons = {
            TextButton(onClick = { state.captionDialog = false }) { Text("Cancelar") }
            TextButton(onClick = accept) { Text("Aceptar") }
        },
    ) {
        // Rótulo y número siempre a la vista, y al día al cambiar el rótulo o la posición (Ocram, 2026-12-15).
        CaptionTextRow("$label $number", extra) { extra = it }
        // Cómo quedará, con el espacio entre el rótulo y el texto (Ocram, 2026-12-18).
        if (extra.isNotEmpty()) Text(
            "Vista previa: $label $number" + DocxEditor.captionTail(extra),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
        )
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pick("Rótulo", labels, label) { label = it }
            TextButton(onClick = { labelEdit = false; labelName = "" }) { Text("Nuevo rótulo…") }
            TextButton(onClick = { labelEdit = true; labelName = label }) { Text("Cambiar nombre…") }
        }
        labelEdit?.let { renaming ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = labelName,
                    onValueChange = { labelName = it },
                    label = { Text(if (renaming) "Nuevo nombre de \"$label\"" else "Nuevo rótulo") },
                    isError = problem != null && labelName.isNotEmpty(),
                    supportingText = problem?.takeIf { labelName.isNotEmpty() }?.let { m -> { Text(m) } },
                    singleLine = true,
                    modifier = Modifier.width(260.dp),
                )
                TextButton(enabled = problem == null, onClick = applyLabel) { Text("Aceptar") }
                TextButton(onClick = { labelEdit = null }) { Text("Cancelar") }
            }
            val merging = renaming && labelName.trim().let { n -> !n.equals(label, ignoreCase = true) && labels.any { it.equals(n, ignoreCase = true) } }
            if (renaming) Text(
                if (merging) "Ya existe \"${labelName.trim()}\": los títulos de \"$label\" se unirán a los suyos y se volverán a numerar."
                else "Cambia el rótulo en todos los títulos y referencias del documento.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
            )
        }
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
fun CrossReferenceDialog(state: AppState, replacing: DocxEditor.RefEntry? = null) {
    val e = state.editor ?: return
    val kinds = remember { listOf(DocxEditor.HEADING_KIND) + e.captionLabels() }
    var kind by remember { mutableStateOf(replacing?.targetKind?.takeIf { it in kinds } ?: kinds.first()) }
    val contents = if (kind == DocxEditor.HEADING_KIND) {
        listOf(DocxEditor.RefContent.TEXT to "Texto del título", DocxEditor.RefContent.PAGE to "Número de página")
    } else {
        listOf(DocxEditor.RefContent.LABEL_NUMBER to "Rótulo y número solamente", DocxEditor.RefContent.TEXT to "Todo el título", DocxEditor.RefContent.PAGE to "Número de página")
    }
    var content by remember(kind) {
        mutableStateOf(replacing?.content?.takeIf { c -> replacing.targetKind == kind && contents.any { it.first == c } } ?: contents.first().first)
    }
    @Suppress("UNUSED_VARIABLE") val v = state.version
    val targets = e.crossRefTargets(kind)
    var selected by remember(kind) {
        mutableStateOf(replacing?.targetParagraph?.let { tp -> targets.indexOfFirst { it.paragraph == tp } }?.takeIf { it >= 0 } ?: 0)
    }
    val close = { if (replacing != null) state.crossRefEdit = null else state.crossRefDialog = false }
    val insert = {
        targets.getOrNull(selected)?.let {
            if (replacing != null) state.replaceCrossReference(replacing, kind, it, content) else state.insertCrossReference(kind, it, content)
        }
    }
    MovableDialog(
        title = if (replacing != null) "Modificar referencia cruzada" else "Referencia cruzada",
        onDismiss = { close() },
        onConfirm = { insert() },
        maxWidth = 620,
        buttons = {
            TextButton(onClick = { close() }) { Text(if (replacing != null) "Cancelar" else "Cerrar") }
            TextButton(enabled = targets.isNotEmpty(), onClick = { insert() }) { Text(if (replacing != null) "Aceptar" else "Insertar") }
        },
    ) {
        if (replacing?.broken == true) Text(
            "Esta referencia ha perdido su destino (${replacing.bookmark}). Elige otro.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
        )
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

/** Modificar título (clic derecho en un título o desde Administrar títulos): rótulo y texto tras el número. */
@Composable
fun CaptionEditDialog(state: AppState, c: DocxEditor.CaptionEntry) {
    val all = remember { state.editor?.captions().orEmpty() }
    val labels = remember { state.captionLabels().let { if (it.any { l -> l.equals(c.label, ignoreCase = true) }) it else listOf(c.label) + it } }
    var label by remember { mutableStateOf(c.label) }
    var text by remember { mutableStateOf(c.text) }
    // Estilo y alineación respecto a la imagen, para todos los títulos del rótulo (Ocram, 2026-12-18).
    val styles = remember { state.editor?.styleList().orEmpty().filter { !it.character } }
    val format = remember { state.editor?.captionFormat(c) }
    val startStyle = format?.first
    val startAlign = format?.second ?: "left"
    var styleId by remember { mutableStateOf(startStyle) }
    var align by remember { mutableStateOf(startAlign) }
    val accept = {
        state.editCaption(c, label, text, styleId?.takeIf { it != startStyle }, align.takeIf { it != startAlign })
    }
    MovableDialog(
        title = "Modificar título",
        onDismiss = { state.captionEdit = null },
        onConfirm = { accept() },
        buttons = {
            TextButton(onClick = { state.captionEdit = null }) { Text("Cancelar") }
            TextButton(onClick = { accept() }) { Text("Aceptar") }
        },
    ) {
        Pick("Rótulo", labels, label) { label = it }
        // Con otro rótulo, el número que tendrá entre los títulos de ese rótulo.
        val number = if (label.equals(c.label, ignoreCase = true)) c.number.ifBlank { "?" }
        else (1 + all.count { it.label.equals(label, ignoreCase = true) && it.index < c.index }).toString()
        CaptionTextRow("$label $number", text) { text = it.replace("\n", " ") }
        val styleName = styles.firstOrNull { it.id == styleId }?.name ?: styleId ?: "Normal"
        Pick("Estilo", styles.map { it.name }, styleName) { n -> styles.firstOrNull { it.name == n }?.let { styleId = it.id } }
        Text("Alineación respecto a la imagen o la tabla", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((v, name) in listOf("left" to "Izquierda", "center" to "Centrada", "right" to "Derecha")) {
                FilterChip(selected = align == v, onClick = { align = v }, label = { Text(name) })
            }
        }
        Text(
            "El estilo y la alineación se aplican a todos los títulos de \"$label\".",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
        )
        Text(
            "Las referencias cruzadas a este título se actualizan al aceptar.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
        )
    }
}

/** Fila seleccionable de las listas de los gestores. */
@Composable
private fun ManagerRow(text: String, detail: String?, selected: Boolean, warn: Boolean, onClick: () -> Unit, onDouble: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .pointerInput(onClick, onDouble) { detectTapGestures(onTap = { onClick() }, onDoubleTap = { onDouble() }) }
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(text, maxLines = 1, color = if (warn) MaterialTheme.colorScheme.error else Color.Unspecified)
        detail?.let { Text(it, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline) }
    }
}

/**
 * Administrar títulos (Referencias > Títulos, Ocram 2026-12-14): todos los títulos con buscador,
 * Ir, Modificar y Eliminar, y los rótulos disponibles con cuántos títulos tiene cada uno.
 * Los títulos vacíos (campos que quedaron al borrar uno) salen en rojo para poder quitarlos.
 */
@Composable
fun CaptionManagerDialog(state: AppState) {
    val e = state.editor ?: return
    @Suppress("UNUSED_VARIABLE") val v = state.version
    val all = remember(state.version) { e.captions() }
    var query by remember { mutableStateOf("") }
    val shown = all.filter { query.isBlank() || it.display.contains(query.trim(), ignoreCase = true) }
    var selected by remember { mutableStateOf<Int?>(null) }
    val current = shown.firstOrNull { it.index == selected }
    val labels = remember(state.version) { state.captionLabels() }
    MovableDialog(
        title = "Administrar títulos",
        onDismiss = { state.captionManager = false },
        maxWidth = 640,
        buttons = {
            TextButton(enabled = current != null, onClick = { current?.let { state.deleteCaption(it); selected = null } }) { Text("Eliminar") }
            TextButton(enabled = current != null, onClick = { current?.let { state.captionEdit = it } }) { Text("Modificar…") }
            TextButton(enabled = current != null, onClick = { current?.let { state.goToField(it.paragraph, it.start) } }) { Text("Ir") }
            TextButton(onClick = { state.captionManager = false }) { Text("Cerrar") }
        },
    ) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, label = { Text("Buscar") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.fillMaxWidth()) {
                if (shown.isEmpty()) Text(if (all.isEmpty()) "No hay títulos en el documento." else "Ninguno coincide.", Modifier.padding(10.dp), color = MaterialTheme.colorScheme.outline)
                for (c in shown) ManagerRow(
                    c.display, "Párrafo ${c.paragraph + 1}", c.index == selected, c.empty,
                    onClick = { selected = c.index }, onDouble = { state.goToField(c.paragraph, c.start) },
                )
            }
        }
        Text("Rótulos disponibles", style = MaterialTheme.typography.labelMedium)
        Text(
            labels.joinToString("   ") { l -> "$l (${all.count { it.label.equals(l, ignoreCase = true) }})" },
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "Para crear un rótulo o cambiarle el nombre en todos los títulos, usa Insertar título.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
        )
    }
}

/**
 * Administrar referencias cruzadas (Referencias > Títulos, Ocram 2026-12-14): todas, con lo que
 * muestran y adónde apuntan; las que han perdido el destino salen en rojo. Ir, Modificar, Eliminar.
 */
@Composable
fun CrossRefManagerDialog(state: AppState) {
    val e = state.editor ?: return
    @Suppress("UNUSED_VARIABLE") val v = state.version
    val all = remember(state.version) { e.crossReferences() }
    var query by remember { mutableStateOf("") }
    val shown = all.filter { r -> query.isBlank() || listOfNotNull(r.shown, r.targetText).any { it.contains(query.trim(), ignoreCase = true) } }
    var selected by remember { mutableStateOf<Int?>(null) }
    val current = shown.firstOrNull { it.index == selected }
    val kindName = mapOf(
        DocxEditor.RefContent.TEXT to "texto",
        DocxEditor.RefContent.LABEL_NUMBER to "rótulo y número",
        DocxEditor.RefContent.PAGE to "número de página",
    )
    MovableDialog(
        title = "Administrar referencias cruzadas",
        onDismiss = { state.crossRefManager = false },
        maxWidth = 640,
        buttons = {
            TextButton(enabled = current != null, onClick = { current?.let { state.deleteCrossReference(it); selected = null } }) { Text("Eliminar") }
            TextButton(enabled = current != null, onClick = { current?.let { state.crossRefEdit = it } }) { Text("Modificar…") }
            TextButton(enabled = current != null, onClick = { current?.let { state.goToField(it.paragraph, it.start) } }) { Text("Ir") }
            TextButton(onClick = { state.crossRefManager = false }) { Text("Cerrar") }
        },
    ) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, label = { Text("Buscar") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.fillMaxWidth()) {
                if (shown.isEmpty()) Text(if (all.isEmpty()) "No hay referencias cruzadas en el documento." else "Ninguna coincide.", Modifier.padding(10.dp), color = MaterialTheme.colorScheme.outline)
                for (r in shown) ManagerRow(
                    "\u201C${r.shown.ifBlank { "(vacía)" }}\u201D → " + (r.targetText ?: "destino perdido"),
                    "Párrafo ${r.paragraph + 1} · ${kindName[r.content]}",
                    r.index == selected, r.broken,
                    onClick = { selected = r.index }, onDouble = { state.goToField(r.paragraph, r.start) },
                )
            }
        }
    }
}

/**
 * Campo del título: delante, "Ilustración 3" (rótulo y número, que no se escriben), y el texto
 * que sigue. Se enfoca al abrir el cuadro para escribir directamente.
 */
@Composable
private fun CaptionTextRow(labelNumber: String, value: String, onChange: (String) -> Unit) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(labelNumber, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text("Texto del título") },
            singleLine = true,
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
    }
}
