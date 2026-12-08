package com.procesadortexto.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Insertar tabla (RF-011): número de columnas y de filas, como el cuadro de Word (5 × 2 por omisión). */
@Composable
fun InsertTableDialog(state: AppState, onClose: () -> Unit) {
    var cols by remember { mutableStateOf("5") }
    var rows by remember { mutableStateOf("2") }
    val c = cols.trim().toIntOrNull()
    val r = rows.trim().toIntOrNull()
    val valid = c != null && r != null && c in 1..63 && r in 1..63
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Insertar tabla") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    cols, { cols = it.filter(Char::isDigit).take(2) },
                    label = { Text("Número de columnas") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    rows, { rows = it.filter(Char::isDigit).take(2) },
                    label = { Text("Número de filas") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (!valid) Text("Entre 1 y 63 columnas y filas.")
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onClose()
                state.insertTable(r!!, c!!)
            }) { Text("Aceptar") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } },
    )
}
