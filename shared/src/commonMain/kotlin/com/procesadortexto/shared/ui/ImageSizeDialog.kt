package com.procesadortexto.shared.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val PT_PER_CM = 72f / 2.54f

/** Paso de ▲▼: 0,1 cm. */
private const val STEP_CM = 0.1f

/**
 * Tamaño de imagen (RF-027), como el de Word: ancho y alto en cm con ▲▼, "Bloquear relación
 * de aspecto" (al cambiar una medida, la otra la sigue) y "Restablecer" (tamaño original de la
 * imagen). Cada cambio se ve al momento; Aceptar lo deja en un paso de deshacer y Cancelar lo quita.
 */
@Composable
fun ImageSizeDialog(
    init: AppState.ImageSizeInit,
    onPreview: (Pair<Float, Float>?) -> Unit,
    onAccept: () -> Unit,
    onCancel: () -> Unit,
) {
    var ratio by remember { mutableStateOf(init.height / init.width) }
    var width by remember { mutableStateOf(formatNumber(init.width / PT_PER_CM, false)) }
    var height by remember { mutableStateOf(formatNumber(init.height / PT_PER_CM, false)) }
    var locked by remember { mutableStateOf(true) }

    val w = parseNumber(width)?.takeIf { it in 0.05f..60f }
    val h = parseNumber(height)?.takeIf { it in 0.05f..60f }
    val valid = w != null && h != null

    fun setWidth(v: String) {
        width = v
        if (locked) parseNumber(v)?.let { height = formatNumber(it * ratio, false) }
    }

    fun setHeight(v: String) {
        height = v
        if (locked) parseNumber(v)?.let { width = formatNumber(it / ratio, false) }
    }

    @Composable
    fun field(label: String, value: String, onChange: (String) -> Unit) = OutlinedTextField(
        value, { onChange(it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(7)) },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        trailingIcon = {
            Column {
                for ((arrow, sign) in listOf("▲" to 1, "▼" to -1)) {
                    Box(
                        Modifier.size(width = 28.dp, height = 20.dp).clickable {
                            val v = (parseNumber(value) ?: 0f) + sign * STEP_CM
                            onChange(formatNumber(maxOf(STEP_CM, kotlin.math.round(v / STEP_CM) * STEP_CM), false))
                        },
                        contentAlignment = Alignment.Center,
                    ) { Text(arrow, fontSize = 10.sp) }
                }
            }
        },
        modifier = Modifier.width(170.dp),
    )

    val size = if (valid) w!! * PT_PER_CM to h!! * PT_PER_CM else null
    val start = remember { size }
    // Vista previa en vivo; con el tamaño de partida no se toca el documento.
    LaunchedEffect(size) {
        onPreview(size?.takeIf { s -> start == null || kotlin.math.abs(s.first - start.first) > 0.05f || kotlin.math.abs(s.second - start.second) > 0.05f })
    }

    MovableDialog(
        title = "Tamaño de imagen",
        onDismiss = onCancel,
        onConfirm = { if (valid) onAccept() },
        buttons = {
            TextButton(onClick = {
                // Tamaño original (con el recorte que tenga), como "Restablecer" de Word.
                width = formatNumber(init.originalWidth / PT_PER_CM, false)
                height = formatNumber(init.originalHeight / PT_PER_CM, false)
                ratio = init.originalHeight / init.originalWidth
            }) { Text("Restablecer", maxLines = 1) }
            TextButton(onClick = onCancel) { Text("Cancelar") }
            TextButton(enabled = valid, onClick = onAccept) { Text("Aceptar") }
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            field("Ancho (cm)", width, ::setWidth)
            field("Alto (cm)", height, ::setHeight)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(locked, { locked = it })
            Text("Bloquear relación de aspecto", Modifier.clickable { locked = !locked })
        }
    }
}
