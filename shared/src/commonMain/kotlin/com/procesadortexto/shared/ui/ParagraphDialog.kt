package com.procesadortexto.shared.ui

import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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

/** Pasos de ▲▼: un 5 % de la unidad de referencia (1 cm, 10 pt, 1 línea). */
private const val CM_STEP = 0.05f
private const val PT_STEP = 0.5f
private const val LINE_STEP = 0.05f

/** Interlineados del cuadro Párrafo de Word: nombre, w:lineRule y valor fijo (null = se escribe "En"). */
private val SPACINGS = listOf(
    Triple("Sencillo", "auto", 1f), Triple("1,5 líneas", "auto", 1.5f), Triple("Doble", "auto", 2f),
    Triple("Mínimo", "atLeast", null), Triple("Exacto", "exact", null), Triple("Múltiple", "auto", null),
)

/**
 * Cuadro Párrafo (RF-008), como el de Word: alineación, sangrías en cm (izquierda, derecha y
 * especial: primera línea o francesa), espaciado anterior y posterior en puntos e interlineado.
 * Cada cambio se ve al momento en el documento (vista previa); Aceptar lo deja, en un solo paso
 * de deshacer, y Cancelar lo quita. Los números tienen botones ▲▼ que suben o bajan un 5 % de
 * la unidad de referencia: 0,05 cm, 0,5 pt (de 10 pt) o 0,05 líneas.
 */
@Composable
fun ParagraphDialog(
    initial: ParagraphFormat,
    onPreview: (ParagraphFormat?) -> Unit,
    onAccept: () -> Unit,
    onCancel: () -> Unit,
) {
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
    fun field(label: String, value: String, step: Float, min: Float = 0f, onChange: (String) -> Unit) = OutlinedTextField(
        value, { onChange(it.filter { c -> c.isDigit() || c == ',' || c == '.' || c == '-' }.take(7)) },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        trailingIcon = {
            Column {
                for ((arrow, sign) in listOf("▲" to 1, "▼" to -1)) {
                    Box(
                        Modifier.size(width = 28.dp, height = 20.dp).clickable {
                            val v = (parseNumber(value) ?: 0f) + sign * step
                            // Se redondea al paso para que no queden decimales sueltos.
                            onChange(formatNumber(maxOf(min, kotlin.math.round(v / step) * step), false))
                        },
                        contentAlignment = Alignment.Center,
                    ) { Text(arrow, fontSize = 10.sp) }
                }
            }
        },
        modifier = Modifier.width(170.dp),
    )

    @Composable
    fun chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) =
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { i, o -> FilterChip(selected = i == selected, onClick = { onSelect(i) }, label = { Text(o, maxLines = 1, softWrap = false) }) }
        }

    val format = if (!valid) null else ParagraphFormat(
        alignment = align,
        left = l!! * PT_PER_CM,
        right = r!! * PT_PER_CM,
        firstLine = when (special) {
            1 -> b!! * PT_PER_CM
            2 -> -b!! * PT_PER_CM
            else -> 0f
        },
        before = sb,
        after = sa,
        lineRule = SPACINGS[spacing].second,
        lineValue = fixed ?: la,
    )
    // Vista previa en vivo: mientras nada cambie respecto a lo que había, no se toca el documento.
    val start = remember { format }
    LaunchedEffect(format) { onPreview(format?.takeIf { it != start }) }

    MovableDialog(
        title = "Párrafo",
        onDismiss = onCancel,
        onConfirm = { if (valid) onAccept() },
        buttons = {
            TextButton(onClick = onCancel) { Text("Cancelar") }
            TextButton(enabled = valid, onClick = onAccept) { Text("Aceptar") }
        },
    ) {
        Text("Alineación", style = MaterialTheme.typography.labelLarge)
        val aligns = listOf(ParagraphAlign.LEFT, ParagraphAlign.CENTER, ParagraphAlign.RIGHT, ParagraphAlign.JUSTIFY)
        chips(listOf("Izquierda", "Centrada", "Derecha", "Justificada"), aligns.indexOf(align)) { align = aligns[it] }
        Text("Sangría", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            field("Izquierda (cm)", left, CM_STEP, min = -50f) { left = it }
            field("Derecha (cm)", right, CM_STEP, min = -50f) { right = it }
        }
        chips(listOf("Ninguna", "Primera línea", "Francesa"), special) { special = it }
        if (special != 0) field("En (cm)", by, CM_STEP) { by = it }
        Text("Espaciado", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            field("Anterior (pt)", before, PT_STEP) { before = it }
            field("Posterior (pt)", after, PT_STEP) { after = it }
        }
        chips(SPACINGS.map { it.first }, spacing) { i ->
            // Al pasar de líneas a puntos (o al revés) se propone un valor con sentido, como Word.
            val wasAuto = SPACINGS[spacing].second == "auto"
            val isAuto = SPACINGS[i].second == "auto"
            if (wasAuto && !isAuto) lineAt = "12"
            if (!wasAuto && isAuto) lineAt = "1"
            spacing = i
        }
        if (fixed == null) {
            val auto = SPACINGS[spacing].second == "auto"
            field(if (auto) "En (líneas)" else "En (pt)", lineAt, if (auto) LINE_STEP else PT_STEP) { lineAt = it }
        }
    }
}
