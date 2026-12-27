package com.procesadortexto.shared.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.config.ConfigPackage

/** Exportar configuración (RF-066): qué archivos van en el .zip. */
@Composable
internal fun ExportConfigDialog(state: AppState, parts: List<ConfigPackage.Part>) = PartsDialog(
    title = "Exportar configuración",
    intro = "Elige qué archivos quieres guardar en el .zip.",
    note = null,
    parts = parts,
    accept = "Exportar…",
    onClose = { state.configExport = null },
    onAccept = state::exportConfig,
)

/** Importar configuración (RF-066): lo que trae el .zip elegido y qué se aplica. */
@Composable
internal fun ImportConfigDialog(state: AppState, parts: List<ConfigPackage.Part>) = PartsDialog(
    title = "Importar configuración",
    intro = "El archivo trae esto. Elige qué quieres aplicar.",
    note = "Cada archivo elegido sustituye al que tienes ahora; lo que no elijas se queda como está. Las palabras del diccionario, los iconos y los diccionarios se añaden a los tuyos." +
        if (state.optionsOpen) " Los cambios de Opciones que aún no hayas aceptado se descartan." else "",
    parts = parts,
    accept = "Importar",
    onClose = { state.configImport = null },
    onAccept = state::importConfig,
)

@Composable
private fun PartsDialog(
    title: String, intro: String, note: String?, parts: List<ConfigPackage.Part>, accept: String,
    onClose: () -> Unit, onAccept: (List<ConfigPackage.Part>) -> Unit,
) {
    val usable = parts.filter { it.error == null }
    var chosen by remember(parts) { mutableStateOf(usable.map { it.name }.toSet()) }
    val go = { if (chosen.isNotEmpty()) onAccept(usable.filter { it.name in chosen }) }
    MovableDialog(
        title = title,
        onDismiss = onClose,
        onConfirm = go,
        maxWidth = 520,
        pinnable = false,
        buttons = {
            TextButton(onClick = onClose) { Text("Cancelar") }
            TextButton(enabled = chosen.isNotEmpty(), onClick = go) { Text(accept) }
        },
    ) {
        Text(intro)
        val all = chosen.size == usable.size
        TextButton(onClick = { chosen = if (all) emptySet() else usable.map { it.name }.toSet() }) { Text(if (all) "No elegir ninguno" else "Elegir todos", maxLines = 1) }
        Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            for (p in parts) {
                val toggle = { chosen = if (p.name in chosen) chosen - p.name else chosen + p.name }
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = p.error == null, onClick = toggle).padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(p.name in chosen, { toggle() }, enabled = p.error == null)
                    Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                        Text(p.name + if (p.files.size > 1) " (${p.files.size} archivos)" else "", style = MaterialTheme.typography.bodyMedium)
                        Text(p.what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        p.error?.let { Text("No se puede usar: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Botones Exportar e Importar, para Opciones > Archivos y para el panel Archivos de configuración. */
@Composable
internal fun ConfigTransferButtons(state: AppState) {
    TextButton(onClick = state::chooseConfigExport) { Text("Exportar configuración…", maxLines = 1) }
    TextButton(onClick = state::chooseConfigImport) { Text("Importar configuración…", maxLines = 1) }
}
