package com.procesadortexto.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Checkbox
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import com.procesadortexto.shared.config.UiConfig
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
 * Archivo > Opciones (RF-046, RF-024, RF-045, RF-048), en pestañas: lo mismo que se puede
 * cambiar a mano en interfaz.json y teclado.json. Cada cambio se ve al momento; Aceptar lo
 * guarda, Cancelar lo deshace y "Restaurar valores predeterminados" vuelve a los de fábrica.
 */
@Composable
fun OptionsDialog(state: AppState, onClose: () -> Unit) {
    val saved = remember { state.config.ui }
    val savedLayout = remember { state.config.keyboard.active }
    var ui by remember { mutableStateOf(saved) }
    var layout by remember { mutableStateOf(savedLayout) }
    var tab by remember { mutableStateOf(0) }
    var confirmRestore by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var historyBytes by remember { mutableStateOf(state.historySize()) }
    if (confirmClearHistory) ConfirmDialog(
        title = "Vaciar historial",
        message = "Se borrarán todas las versiones guardadas de todos los documentos. Los documentos no se tocan. No se puede deshacer.",
        confirmLabel = "Vaciar",
        onConfirm = {
            confirmClearHistory = false
            state.clearHistory()
            historyBytes = state.historySize()
        },
        onDismiss = { confirmClearHistory = false },
    )
    fun preview(new: UiConfig) {
        ui = new
        state.previewUi(new)
    }
    fun chooseLayout(id: String) {
        layout = id
        // El teclado se cambia al momento para poder probarlo; Cancelar vuelve al anterior.
        if (id != state.config.keyboard.active) state.setKeyboardLayout(id)
    }
    if (confirmRestore) ConfirmDialog(
        title = "Restaurar valores predeterminados",
        message = "Todas las opciones volverán a sus valores de fábrica. Podrás revisarlas antes de pulsar Aceptar, o deshacerlo con Cancelar.",
        confirmLabel = "Restaurar",
        onConfirm = {
            confirmRestore = false
            preview(ui.withDefaultOptions())
            chooseLayout(DEFAULT_LAYOUT)
        },
        onDismiss = { confirmRestore = false },
    )
    val accept = {
        state.previewUi(null)
        if (ui != saved) state.saveUi(ui)
        onClose()
    }
    val cancel = {
        state.previewUi(null)
        if (state.config.keyboard.active != savedLayout) state.setKeyboardLayout(savedLayout)
        onClose()
    }
    MovableDialog(
        title = "Opciones",
        onDismiss = cancel,
        onConfirm = accept,
        buttons = {
            // Ocram (2026-12-11): se pregunta antes de restaurar.
            TextButton(onClick = { confirmRestore = true }) { Text("Restaurar predeterminados", maxLines = 1) }
            TextButton(onClick = cancel) { Text("Cancelar") }
            TextButton(onClick = accept) { Text("Aceptar") }
        },
    ) {
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
            for ((i, name) in listOf("Apariencia", "Uso", "Revisión", "Avisos", "Archivos").withIndex()) {
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(name, maxLines = 1, softWrap = false) })
            }
        }
        when (tab) {
            0 -> {
                Text("Fuente de la interfaz")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (f in UI_FONTS) FilterChip(selected = ui.font == f, onClick = { preview(ui.copy(font = f)) }, label = { Text(f, maxLines = 1, softWrap = false) })
                }
                Text("Botones de la cinta")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((mode, name) in listOf("texto" to "Solo texto", "iconoTexto" to "Icono y texto", "icono" to "Solo icono")) {
                        FilterChip(selected = ui.buttonMode == mode, onClick = { preview(ui.copy(buttonMode = mode)) }, label = { Text(name, maxLines = 1, softWrap = false) })
                    }
                }
                Text("Clic derecho o pulsación larga en una herramienta para cambiar su icono o su atajo.", style = MaterialTheme.typography.bodySmall)
                Text("Tamaño de la cinta: ${ui.ribbonScale.roundToInt()} %")
                Slider(ui.ribbonScale, { preview(ui.copy(ribbonScale = (it / 5f).roundToInt() * 5f)) }, valueRange = 50f..200f)
                Text("Tamaño del texto de la cinta: ${ui.textSize.roundToInt()}")
                Slider(ui.textSize, { preview(ui.copy(textSize = it.roundToInt().toFloat())) }, valueRange = 8f..28f)
                Text("Tamaño de los botones: ${ui.buttonSize.roundToInt()}")
                Slider(ui.buttonSize, { preview(ui.copy(buttonSize = it.roundToInt().toFloat())) }, valueRange = 20f..72f)
                Text("Tamaño de los iconos: ${ui.iconSize.roundToInt()}")
                Slider(ui.iconSize, { preview(ui.copy(iconSize = it.roundToInt().toFloat())) }, valueRange = 10f..36f)
                Text("Tamaño de la barra inferior: ${ui.statusScale.roundToInt()} %")
                Slider(ui.statusScale, { preview(ui.copy(statusScale = (it / 5f).roundToInt() * 5f)) }, valueRange = 50f..200f)
                Text("Tamaño del texto de la barra inferior: ${ui.statusTextSize.roundToInt()}")
                Slider(ui.statusTextSize, { preview(ui.copy(statusTextSize = it.roundToInt().toFloat())) }, valueRange = 8f..28f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ui.dark, { preview(ui.copy(dark = it)) })
                    Text("Modo oscuro (el documento se sigue viendo en blanco)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ui.fullScreen, { preview(ui.copy(fullScreen = it)) })
                    Text("Pantalla completa: oculta las barras del sistema (salen al deslizar desde el borde)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ui.verticalScrollbar, { preview(ui.copy(verticalScrollbar = it)) })
                    Text("Barra de desplazamiento vertical")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ui.horizontalScrollbar, { preview(ui.copy(horizontalScrollbar = it)) })
                    Text("Barra de desplazamiento horizontal")
                }
            }
            1 -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ui.touchMode, { preview(ui.copy(touchMode = it)) })
                    Text("Modo táctil: botones grandes y teclado en pantalla")
                }
                Text("Teclado físico (teclado.json)")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (l in state.config.keyboard.layouts.values) {
                        FilterChip(selected = layout == l.id, onClick = { chooseLayout(l.id) }, label = { Text(l.name, maxLines = 1, softWrap = false) })
                    }
                }
            }
            2 -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ui.spellCheck, { preview(ui.copy(spellCheck = it)) })
                    Text("Revisar la ortografía mientras se escribe (subrayado rojo)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ui.grammarCheck, { preview(ui.copy(grammarCheck = it)) })
                    Text("Marcar gramática, puntuación y espacios mientras se escribe (doble línea azul)")
                }
                Text("Clic derecho en una palabra marcada: sugerencias, Omitir y Agregar al diccionario.", style = MaterialTheme.typography.bodySmall)
            }
            3 -> {
                val secs = ui.noticeSeconds.roundToInt()
                Text(if (secs == 0) "Los avisos se quedan hasta cerrarlos" else "Los avisos se van solos a los $secs s")
                Slider(ui.noticeSeconds, { preview(ui.copy(noticeSeconds = it.roundToInt().toFloat())) }, valueRange = 0f..30f)
                Text("Los errores se quedan siempre hasta cerrarlos.", style = MaterialTheme.typography.bodySmall)
            }
            else -> {
                Text("Historial de versiones: se guardan las ${ui.historyVersions} últimas copias de cada documento")
                Slider(ui.historyVersions.toFloat(), { preview(ui.copy(historyVersions = it.roundToInt().coerceAtLeast(1))) }, valueRange = 1f..100f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Ocupa ${formatMegabytes(historyBytes)} de 500 MB. Se borra solo lo más antiguo al pasar de 500 MB y el historial de los documentos que no se abren en 90 días.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(enabled = historyBytes > 0, onClick = { confirmClearHistory = true }) { Text("Vaciar historial", maxLines = 1) }
                }
                Text("Carpeta de configuración", style = MaterialTheme.typography.titleSmall)
                Text(state.configLocation, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    if (state.files.canPickConfigFolder) TextButton(onClick = { state.changeConfigFolder() }) { Text("Cambiar carpeta…", maxLines = 1) }
                    TextButton(onClick = { state.reloadConfig() }) { Text("Recargar archivos", maxLines = 1) }
                    TextButton(onClick = { state.openConfigFolder() }) { Text("Abrir carpeta", maxLines = 1) }
                }
                Text("OneDrive (cuenta Microsoft)", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    ui.oneDriveClientId, { preview(ui.copy(oneDriveClientId = it.trim())) },
                    label = { Text("Id. de aplicación (cliente)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Regístrala gratis en portal.azure.com > Registros de aplicaciones: cuentas de cualquier organización y personales, " +
                        "\"Permitir flujos de clientes públicos\" = Sí y permiso delegado Files.ReadWrite. Pega aquí el Id. de aplicación.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** Distribución de teclado de fábrica (teclado.json). */
private const val DEFAULT_LAYOUT = "es-ES"

/** "12,3 MB" (con coma decimal, como en español). */
internal fun formatMegabytes(bytes: Long): String {
    val tenths = (bytes * 10 + 512 * 1024) / (1024 * 1024)
    return "${tenths / 10},${tenths % 10} MB"
}
