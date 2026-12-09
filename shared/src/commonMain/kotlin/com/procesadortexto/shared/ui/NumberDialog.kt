package com.procesadortexto.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Un número que pide un cuadro de la pestaña Tabla (RF-011): columnas, filas, centímetros… */
class NumberField(val label: String, val initial: Float, val min: Float, val max: Float, val integer: Boolean = false)

class NumberPrompt(val title: String, val fields: List<NumberField>, val accept: (List<Float>) -> Unit)

/** Formatea [v] con coma decimal y sin ceros sobrantes (3,5 y no 3.50). */
internal fun formatNumber(v: Float, integer: Boolean): String =
    if (integer) v.toInt().toString()
    else ((kotlin.math.round(v * 100f) / 100f).toString().removeSuffix(".0")).replace('.', ',')

internal fun parseNumber(s: String): Float? = s.trim().replace(',', '.').toFloatOrNull()

@Composable
fun NumberDialog(prompt: NumberPrompt, onClose: () -> Unit) {
    val texts = remember(prompt) { mutableStateListOf(*prompt.fields.map { formatNumber(it.initial, it.integer) }.toTypedArray()) }
    val values = prompt.fields.indices.map { i ->
        parseNumber(texts[i])?.takeIf { v -> v >= prompt.fields[i].min && v <= prompt.fields[i].max && (!prompt.fields[i].integer || v == kotlin.math.floor(v)) }
    }
    val valid = values.all { it != null }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(prompt.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                prompt.fields.forEachIndexed { i, f ->
                    OutlinedTextField(
                        texts[i], { texts[i] = it.filter { c -> c.isDigit() || c == ',' || c == '.' || c == '-' }.take(8) },
                        label = { Text(f.label) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = if (f.integer) KeyboardType.Number else KeyboardType.Decimal),
                    )
                }
                if (!valid) {
                    Text(
                        prompt.fields.joinToString(" ") { f ->
                            "${f.label}: entre ${formatNumber(f.min, f.integer)} y ${formatNumber(f.max, f.integer)}."
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onClose()
                prompt.accept(values.map { it!! })
            }) { Text("Aceptar") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } },
    )
}
