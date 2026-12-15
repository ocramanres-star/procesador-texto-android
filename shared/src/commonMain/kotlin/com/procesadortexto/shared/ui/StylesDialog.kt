package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.procesadortexto.shared.editing.ParagraphAlign
import com.procesadortexto.shared.editing.StyleEntry
import com.procesadortexto.shared.editing.StyleForm
import com.procesadortexto.shared.editing.StyleNames

private const val STYLE_PT_PER_CM = 72f / 2.54f

/**
 * Cuadro Estilos (RF-062), como el panel Estilos de Word: la lista de estilos de párrafo (¶) y
 * de carácter (a), con Aplicar, Nuevo, Modificar, Eliminar y "Actualizar para que coincida con la
 * selección". Modificar y Nuevo abren el cuadro del estilo.
 */
@Composable
fun StylesDialog(state: AppState) {
    val entries = state.styleEntries()
    var selected by remember { mutableStateOf(state.currentStyleId()) }
    var confirmDelete by remember { mutableStateOf<StyleEntry?>(null) }
    val current = entries.firstOrNull { it.id == selected } ?: entries.firstOrNull { !it.character }
    MovableDialog(
        title = "Estilos",
        onDismiss = { state.stylesDialog = false },
        maxWidth = 620,
        buttons = { TextButton(onClick = { state.stylesDialog = false }) { Text("Cerrar") } },
    ) {
        Box(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.fillMaxWidth()) {
                for (e in entries) {
                    val on = e.id == current?.id
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .clickable { selected = e.id }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(e.name, Modifier.weight(1f), maxLines = 1)
                        if (e.inUse) Text("en uso  ", fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
                        Text(if (e.character) "a" else "¶", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        val c = current
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(enabled = c != null, onClick = { c?.let { state.applyStyleEntry(it.id) } }) { Text("Aplicar") }
            OutlinedButton(enabled = c != null, onClick = { c?.let { state.modifyStyle(it.id) } }) { Text("Modificar…") }
            OutlinedButton(onClick = { state.newStyle() }) { Text("Nuevo estilo…") }
            OutlinedButton(enabled = c != null, onClick = { c?.let { state.duplicateStyleEntry(it.id)?.let { id -> selected = id } } }) { Text("Duplicar") }
            OutlinedButton(
                enabled = c != null && !c.id.startsWith("?") && StyleNames.deletable(c.wordName) && !c.builtIn,
                onClick = { confirmDelete = c },
            ) { Text("Eliminar") }
        }
        OutlinedButton(enabled = c != null, onClick = { c?.let { state.updateStyleFromSelection(it.id) } }) {
            Text("Actualizar ${c?.name ?: ""} para que coincida con la selección", maxLines = 1)
        }
    }
    confirmDelete?.let { e ->
        MovableDialog(
            title = "Eliminar estilo",
            onDismiss = { confirmDelete = null },
            onConfirm = { state.deleteStyleEntry(e.id); confirmDelete = null },
            buttons = {
                TextButton(onClick = { confirmDelete = null }) { Text("No") }
                TextButton(onClick = { state.deleteStyleEntry(e.id); confirmDelete = null; selected = null }) { Text("Sí") }
            },
        ) { Text("¿Desea eliminar el estilo ${e.name} del documento? El texto con este estilo pasará a Normal.") }
    }
}

/** Opción de una lista desplegable (Basado en, Párrafo siguiente, Fuente). */
@Composable
private fun Choice(label: String, options: List<Pair<String?, String>>, value: String?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.width(220.dp)) {
                Text(options.firstOrNull { it.first == value }?.second ?: value ?: "", maxLines = 1)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for ((v, text) in options) DropdownMenuItem(text = { Text(text) }, onClick = { onSelect(v); open = false })
            }
        }
    }
}

/**
 * Modificar estilo / Nuevo estilo (RF-062), como en Word: nombre, tipo, basado en, estilo del
 * párrafo siguiente, fuente, párrafo y bordes, y "Documentos nuevos basados en esta plantilla"
 * (guardar también en estilos.json).
 */
@Composable
fun StyleFormDialog(state: AppState, edit: AppState.StyleEdit) {
    val start = edit.form
    val isNew = edit.id == null
    val entries = state.styleEntries().filter { !it.id.startsWith("?") }
    val builtIn = entries.firstOrNull { it.id == edit.id }?.builtIn == true
    var name by remember { mutableStateOf(start.name) }
    var character by remember { mutableStateOf(start.character) }
    var basedOn by remember { mutableStateOf(start.basedOn) }
    var next by remember { mutableStateOf(start.next) }
    var font by remember { mutableStateOf(start.font) }
    var size by remember { mutableStateOf(formatNumber(start.sizePt, false)) }
    var bold by remember { mutableStateOf(start.bold) }
    var italic by remember { mutableStateOf(start.italic) }
    var underline by remember { mutableStateOf(start.underline) }
    var color by remember { mutableStateOf(start.color) }
    var align by remember { mutableStateOf(start.alignment) }
    var left by remember { mutableStateOf(formatNumber(start.left / STYLE_PT_PER_CM, false)) }
    var right by remember { mutableStateOf(formatNumber(start.right / STYLE_PT_PER_CM, false)) }
    var special by remember { mutableStateOf(if (start.firstLine > 0f) 1 else if (start.firstLine < 0f) 2 else 0) }
    var by by remember { mutableStateOf(formatNumber(kotlin.math.abs(start.firstLine) / STYLE_PT_PER_CM, false)) }
    var before by remember { mutableStateOf(formatNumber(start.before, false)) }
    var after by remember { mutableStateOf(formatNumber(start.after, false)) }
    var rule by remember { mutableStateOf(start.lineRule) }
    var line by remember { mutableStateOf(formatNumber(start.lineValue, false)) }
    var borders by remember { mutableStateOf(if (start.borderTop && start.borderBottom) 3 else if (start.borderTop) 1 else if (start.borderBottom) 2 else 0) }
    var forNew by remember { mutableStateOf(false) }

    val nums = listOf(size, left, right, by, before, after, line).map { parseNumber(it) }
    val valid = name.isNotBlank() && nums.all { it != null } && nums[0]!! in 1f..1638f && (nums[6]!! > 0f)
    fun form(): StyleForm = StyleForm(
        name = name.trim(), character = character, basedOn = basedOn, next = next,
        font = font, sizePt = nums[0]!!, bold = bold, italic = italic, underline = underline, color = color,
        alignment = align, left = nums[1]!! * STYLE_PT_PER_CM, right = nums[2]!! * STYLE_PT_PER_CM,
        firstLine = when (special) { 1 -> nums[3]!! * STYLE_PT_PER_CM; 2 -> -nums[3]!! * STYLE_PT_PER_CM; else -> 0f },
        before = nums[4]!!, after = nums[5]!!, lineRule = rule, lineValue = nums[6]!!,
        borderTop = borders == 1 || borders == 3, borderBottom = borders == 2 || borders == 3,
    )
    val accept = { if (valid) state.acceptStyle(form(), forNew) }

    @Composable
    fun number(label: String, value: String, onChange: (String) -> Unit) = OutlinedTextField(
        value, { onChange(it.filter { ch -> ch.isDigit() || ch == ',' || ch == '.' || ch == '-' }.take(7)) },
        label = { Text(label, maxLines = 1) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(140.dp),
    )

    @Composable
    fun chips(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) =
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { i, o -> FilterChip(selected = i == selectedIndex, onClick = { onSelect(i) }, label = { Text(o, maxLines = 1, softWrap = false) }) }
        }

    MovableDialog(
        title = if (isNew) "Crear un estilo nuevo" else "Modificar estilo",
        onDismiss = state::cancelStyle,
        onConfirm = { accept() },
        maxWidth = 640,
        buttons = {
            TextButton(onClick = state::cancelStyle) { Text("Cancelar") }
            TextButton(enabled = valid, onClick = { accept() }) { Text("Aceptar") }
        },
    ) {
        Text("Propiedades", style = MaterialTheme.typography.labelLarge)
        OutlinedTextField(name, { name = it.take(100) }, label = { Text("Nombre") }, singleLine = true, enabled = !builtIn, modifier = Modifier.fillMaxWidth())
        if (isNew) chips(listOf("Párrafo", "Carácter"), if (character) 1 else 0) { character = it == 1; if (character) basedOn = null }
        val sameType = entries.filter { it.character == character && it.id != edit.id }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Estilo basado en", listOf<Pair<String?, String>>(null to "(sin estilo)") + sameType.map { it.id to it.name }, basedOn) { basedOn = it }
            if (!character) {
                val paras = entries.filter { !it.character }
                val self = edit.id ?: "\u0000nuevo"
                Choice("Estilo del párrafo siguiente", listOf<Pair<String?, String>>(self to name.ifBlank { "(este)" }) + paras.filter { it.id != edit.id }.map { it.id to it.name }, next ?: self) {
                    next = if (it == self) edit.id else it
                }
            }
        }
        Text("Formato", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            Choice("Fuente", (state.styleFonts + listOf(font).filter { it !in state.styleFonts }).map { it to it }, font) { font = it ?: font }
            number("Tamaño (pt)", size) { size = it }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(bold, { bold = !bold }, label = { Text("N", fontWeight = FontWeight.Bold) })
            FilterChip(italic, { italic = !italic }, label = { Text("K", fontStyle = FontStyle.Italic) })
            FilterChip(underline, { underline = !underline }, label = { Text("S", textDecoration = TextDecoration.Underline) })
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(color == null, { color = null }, label = { Text("Automático") })
            for ((label, hex) in state.styleColors) {
                Box(
                    Modifier.size(26.dp).background(Color(0xFF000000 or hex.toLong(16)), CircleShape)
                        .border(if (color == hex) 3.dp else 1.dp, if (color == hex) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                        .clickable { color = hex },
                )
            }
        }
        if (!character) {
            Text("Párrafo", style = MaterialTheme.typography.labelLarge)
            val aligns = listOf(ParagraphAlign.LEFT, ParagraphAlign.CENTER, ParagraphAlign.RIGHT, ParagraphAlign.JUSTIFY)
            chips(listOf("Izquierda", "Centrada", "Derecha", "Justificada"), aligns.indexOf(align)) { align = aligns[it] }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                number("Sangría izq. (cm)", left) { left = it }
                number("Sangría der. (cm)", right) { right = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                chips(listOf("Sin especial", "Primera línea", "Francesa"), special) { special = it }
                if (special != 0) number("En (cm)", by) { by = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                number("Anterior (pt)", before) { before = it }
                number("Posterior (pt)", after) { after = it }
            }
            val rules = listOf("auto", "atLeast", "exact")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                chips(listOf("Múltiple (líneas)", "Mínimo (pt)", "Exacto (pt)"), rules.indexOf(rule)) { i ->
                    if (rule == "auto" && i != 0) line = "12"
                    if (rule != "auto" && i == 0) line = "1"
                    rule = rules[i]
                }
                number("Interlineado", line) { line = it }
            }
            Text("Bordes", style = MaterialTheme.typography.labelLarge)
            chips(listOf("Ninguno", "Superior", "Inferior", "Superior e inferior"), borders) { borders = it }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { forNew = !forNew }) {
            Checkbox(forNew, { forNew = it })
            Text("Documentos nuevos basados en esta plantilla (guardar también en estilos.json)")
        }
    }
}

/** Ya existe un estilo con ese nombre: Sobrescribir o Cancelar (RF-062). */
@Composable
fun StyleOverwriteDialog(state: AppState, o: AppState.StyleOverwrite) {
    MovableDialog(
        title = "Estilo ya existente",
        onDismiss = { state.cancelOverwrite() },
        buttons = {
            TextButton(onClick = { state.cancelOverwrite() }) { Text("Cancelar") }
            TextButton(onClick = { state.overwriteStyle() }) { Text("Sobrescribir") }
        },
    ) { Text("Ya existe un estilo llamado ${o.existing.name}. ¿Desea sobrescribirlo con este formato?") }
}
