package com.procesadortexto.shared.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import com.procesadortexto.shared.config.AppConfig

/**
 * Archivo > Archivos de configuración (RF-025): la lista de los .json, la carpeta donde están y
 * los botones Exportar e Importar configuración (RF-066), Recargar configuración, Restaurar valores por defecto (con confirmación) y Abrir
 * carpeta. Abrir edita un archivo en una ventana nueva (RF-051).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ConfigFilesDialog(state: AppState) {
    var confirmRestore by remember { mutableStateOf(false) }
    @Suppress("UNUSED_VARIABLE") val v = state.config
    val close = { state.configFilesDialog = false }
    if (confirmRestore) ConfirmDialog(
        title = "Restaurar valores por defecto",
        message = "Se sobrescribirán los ${AppConfig.FILES.size} archivos de configuración con los valores de fábrica. Se perderán los cambios hechos a mano en ellos (atajos, cinta, estilos, temas propios…).",
        confirmLabel = "Restaurar",
        onConfirm = { confirmRestore = false; state.restoreConfigDefaults() },
        onDismiss = { confirmRestore = false },
    )
    MovableDialog(
        title = "Archivos de configuración",
        onDismiss = close,
        onConfirm = close,
        maxWidth = 620,
        buttons = { TextButton(onClick = close) { Text("Cerrar") } },
    ) {
        Text("Carpeta: ${state.configLocation}", style = MaterialTheme.typography.bodySmall)
        Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            for ((name, what, _) in AppConfig.FILES) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                        Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // Editar en una ventana nueva (RF-051).
                    TextButton(enabled = InstanceRegistry.openWindow != null, onClick = { state.editConfigFile(name) }) { Text("Abrir", maxLines = 1) }
                }
            }
        }
        Text(
            "Abrir edita el archivo en una ventana nueva; al guardarlo, todas las ventanas lo aplican. " +
                "Si lo cambias con otra app, pulsa Recargar configuración.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            ConfigTransferButtons(state)
            TextButton(onClick = { state.reloadConfig() }) { Text("Recargar configuración", maxLines = 1) }
            TextButton(onClick = { confirmRestore = true }) { Text("Restaurar valores por defecto", maxLines = 1) }
            TextButton(onClick = { state.openConfigFolder() }) { Text("Abrir carpeta", maxLines = 1) }
        }
    }
}
