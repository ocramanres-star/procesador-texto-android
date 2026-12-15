package com.procesadortexto.shared.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * Ventana para editar a mano un archivo de configuración (RF-025, RF-051), abierta desde
 * Archivo > Archivos de configuración > Abrir. Guardar comprueba que es un JSON válido, lo escribe
 * y todas las ventanas lo aplican al momento.
 */
@Composable
fun ConfigFileEditor(state: AppState, name: String, onClose: (() -> Unit)?) {
    var text by remember { mutableStateOf(state.configFileText(name)) }
    var saved by remember { mutableStateOf(text) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text((if (text != saved) "• " else "") + name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val problem = state.saveConfigFile(name, text)
                    if (problem == null || problem.startsWith("Guardado")) saved = text
                    message = (problem ?: "Guardado. Todas las ventanas usan ya los cambios.") to (problem != null)
                }) { Text("Guardar") }
                TextButton(onClick = { text = state.configFileText(name); saved = text; message = null }) { Text("Volver a leer") }
                if (onClose != null) TextButton(onClick = onClose) { Text("Cerrar") }
            }
            message?.let { (m, error) ->
                Text(m, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp),
            )
        }
    }
}
