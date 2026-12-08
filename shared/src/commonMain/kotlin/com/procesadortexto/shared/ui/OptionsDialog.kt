package com.procesadortexto.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Familias que se pueden elegir para la interfaz (RF-046): la del sistema o una de las incluidas. */
val UI_FONTS = listOf("Sistema", "Carlito", "Caladea", "Liberation Sans", "Liberation Serif")

/**
 * Archivo > Opciones (RF-046, RF-024, RF-045, RF-048): lo mismo que se puede cambiar a mano
 * en interfaz.json y teclado.json. Al aceptar se escribe el archivo y se aplica al momento.
 */
@Composable
fun OptionsDialog(state: AppState, onClose: () -> Unit) {
    val current = state.ui
    var ui by remember { mutableStateOf(current) }
    var layout by remember { mutableStateOf(state.config.keyboard.active) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Opciones") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Interfaz (interfaz.json)", style = MaterialTheme.typography.titleSmall)
                Text("Fuente de la interfaz")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (f in UI_FONTS) FilterChip(selected = ui.font == f, onClick = { ui = ui.copy(font = f) }, label = { Text(f, maxLines = 1, softWrap = false) })
                }
                Text("Tamaño del texto de la cinta: ${ui.textSize.roundToInt()}")
                Slider(ui.textSize, { ui = ui.copy(textSize = it.roundToInt().toFloat()) }, valueRange = 8f..28f)
                Text("Tamaño de los botones: ${ui.buttonSize.roundToInt()}")
                Slider(ui.buttonSize, { ui = ui.copy(buttonSize = it.roundToInt().toFloat()) }, valueRange = 20f..72f)
                Text("Tamaño de los iconos: ${ui.iconSize.roundToInt()}")
                Slider(ui.iconSize, { ui = ui.copy(iconSize = it.roundToInt().toFloat()) }, valueRange = 10f..36f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ui.dark, { ui = ui.copy(dark = it) })
                    Text("Modo oscuro (el documento se sigue viendo en blanco)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ui.touchMode, { ui = ui.copy(touchMode = it) })
                    Text("Modo táctil: botones grandes y teclado en pantalla")
                }
                Text("Teclado físico (teclado.json)", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (l in state.config.keyboard.layouts.values) {
                        FilterChip(selected = layout == l.id, onClick = { layout = l.id }, label = { Text(l.name, maxLines = 1, softWrap = false) })
                    }
                }
                Text("Carpeta de configuración", style = MaterialTheme.typography.titleSmall)
                Text(state.configLocation, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    if (state.files.canPickConfigFolder) TextButton(onClick = { state.changeConfigFolder() }) { Text("Cambiar carpeta…", maxLines = 1) }
                    TextButton(onClick = { state.reloadConfig() }) { Text("Recargar archivos", maxLines = 1) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (layout != state.config.keyboard.active) state.setKeyboardLayout(layout)
                if (ui != current) state.saveUi(ui)
                onClose()
            }) { Text("Aceptar") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } },
    )
}
