package com.procesadortexto.shared.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.editing.DocxEditor.ParagraphFormat
import com.procesadortexto.shared.editing.ParagraphAlign

private const val PT_PER_CM = 72f / 2.54f

/** Interlineados del cuadro Párrafo de Word: nombre, w:lineRule y valor fijo (null = se escribe "En"). */
private val SPACINGS = listOf(
    Triple("Sencillo", "auto", 1f), Triple("1,5 líneas", "auto", 1.5f), Triple("Doble", "auto", 2f),
    Triple("Mínimo", "atLeast", null), Triple("Exacto", "exact", null), Triple("Múltiple", "auto", null),
)

/**
 * Cuadro Párrafo (RF-008), como el de Word: alineación, sangrías en cm (izquierda, derecha y
 * especial: primera línea o francesa), espaciado anterior y posterior en puntos e interlineado.
 * Aceptar lo aplica a los párrafos seleccionados en un solo paso de deshacer.
 */
@Composable
fun ParagraphDialog(initial: ParagraphFormat, onAccept: (ParagraphFormat) -> Unit, onClose: () -> Unit) {
    var align by remember { mutableStateOf(initial.alignment ?: ParagraphAlign.LEFT) }
    var left by remember { mutableStateOf(formatNumber((initial.left ?: 0f) / PT_PER_CM, false)) }
    var right by remember { mutableStateOf(formatNumber((initial.right ?: 0f) / PT_PER_CM, false)) }
    val fl = initial.firstLine ?: 0f
    var special by remember { mutableStateOf(if (fl > 0f) 1 else if (fl < 0f) 2 else 0) }
    var by by remember { mutableStateOf(formatNumber(kotlin.math.abs(fl) / PT_PER_CM, false)) }
    var before by remember { mutableStateOf(formatNumber(initial.before ?: 0f, false)) }
    var after by remember { mutableStateOf(formatNumber(initial.after ?: 0f, false)) }
    val startSpacing = SPACINGS.indexOfFirst { (_, rule, v) -> rule == initial.lineRule && v != null && initial.lineValue != null && kotlin.math.abs(v - initial.lineValue) < 0.01f }
        .takeIf { it >= 0 } ?: when (initial.lineRule) { "atLeast" -> 3; "exact" -> 4; else -> 5 }
    var spacing by remember { mutableStateOf(startSpacing) }
    var lineAt by remember { mutableStateOf(formatNumber(initial.lineValue ?: 1f, false)) }

    val l = parseNumber(left)
    val r = parseNumber(right)
    val b = parseNumber(by)
    val sb = parseNumber(before)
    val sa = parseNumber(after)
    val la = parseNumber(lineAt)
    val fixed = SPACINGS[spacing].third
    val valid = l != null && r != null && b != null && b >= 0f && sb != null && sb >= 0f && sa != null && sa >= 0f &&
        (fixed != null || (la != null && la > 0f))

    @Composable
    fun field(label: String, value: String, onChange: (String) -> Unit) = OutlinedTextField(
        value, { onChange(it.filter { c -> c.isDigit() || c == ',' || c == '.' || c == '-' }.take(7)) },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.width(150.dp),
    )

    @Composable
    fun chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) =
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { i, o -> FilterChip(selected = i == selected, onClick = { onSelect(i) }, label = { Text(o, maxLines = 1, softWrap = false) }) }
        }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Párrafo") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Alineación", style = MaterialTheme.typography.labelLarge)
                val aligns = listOf(ParagraphAlign.LEFT, ParagraphAlign.CENTER, ParagraphAlign.RIGHT, ParagraphAlign.JUSTIFY)
                chips(listOf("Izquierda", "Centrada", "Derecha", "Justificada"), aligns.indexOf(align)) { align = aligns[it] }
                Text("Sangría", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    field("Izquierda (cm)", left) { left = it }
                    field("Derecha (cm)", right) { right = it }
                }
                chips(listOf("Ninguna", "Primera línea", "Francesa"), special) { special = it }
                if (special != 0) field("En (cm)", by) { by = it }
                Text("Espaciado", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    field("Anterior (pt)", before) { before = it }
                    field("Posterior (pt)", after) { after = it }
                }
                chips(SPACINGS.map { it.first }, spacing) { spacing = it }
                if (fixed == null) field(if (SPACINGS[spacing].second == "auto") "En (líneas)" else "En (pt)", lineAt) { lineAt = it }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onClose()
                val first = when (special) {
                    1 -> b!! * PT_PER_CM
                    2 -> -b!! * PT_PER_CM
                    else -> 0f
                }
                onAccept(
                    ParagraphFormat(
                        alignment = align,
                        left = l!! * PT_PER_CM,
                        right = r!! * PT_PER_CM,
                        firstLine = first,
                        before = sb,
                        after = sa,
                        lineRule = SPACINGS[spacing].second,
                        lineValue = fixed ?: la,
                    ),
                )
            }) { Text("Aceptar") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } },
    )
}
