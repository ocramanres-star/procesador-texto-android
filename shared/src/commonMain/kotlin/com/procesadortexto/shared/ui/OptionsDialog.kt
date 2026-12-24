package com.procesadortexto.shared.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.procesadortexto.shared.config.BarSide
import com.procesadortexto.shared.config.RibbonEdit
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

/** Pestañas del cuadro Opciones. */
enum class OptionsTab(val label: String) {
    APPEARANCE("Apariencia"), BARS("Barras"), RIBBON("Cinta"), USE("Uso"), PROOFING("Revisión"), NOTICES("Avisos"), FILES("Archivos")
}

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
    val tab = state.optionsTab
    // La pestaña Cinta se guarda a cada cambio; Cancelar la deja como estaba al abrir.
    val savedRibbon = remember { state.config.ribbon }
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
        message = "Todas las opciones volverán a sus valores de fábrica, menos las herramientas de la cinta, que se restauran en la pestaña Cinta. Podrás revisarlas antes de pulsar Aceptar, o deshacerlo con Cancelar.",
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
        state.editRibbon { r -> if (RibbonEdit.sameButtons(r, savedRibbon)) r else savedRibbon }
        onClose()
    }
    MovableDialog(
        title = "Opciones",
        onDismiss = cancel,
        onConfirm = accept,
        // Más ancho para las dos listas de la cinta.
        maxWidth = if (tab == OptionsTab.RIBBON) 760 else 560,
        buttons = {
            // Ocram (2026-12-11): se pregunta antes de restaurar.
            TextButton(onClick = { confirmRestore = true }) { Text("Restaurar predeterminados", maxLines = 1) }
            TextButton(onClick = cancel) { Text("Cancelar") }
            TextButton(onClick = accept) { Text("Aceptar") }
        },
    ) {
        PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 0.dp) {
            for (t in OptionsTab.entries) {
                Tab(selected = tab == t, onClick = { state.optionsTab = t }, text = { Text(t.label, maxLines = 1, softWrap = false) })
            }
        }
        when (tab) {
            OptionsTab.APPEARANCE -> {
                OptionGroup("General", first = true) {
                    FontMenu(ui.font) { preview(ui.copy(font = it)) }
                    OptionCheck("Modo oscuro (el documento se sigue viendo en blanco)", ui.dark) { preview(ui.copy(dark = it)) }
                    OptionCheck("Pantalla completa: oculta las barras del sistema (salen al deslizar desde el borde)", ui.fullScreen) { preview(ui.copy(fullScreen = it)) }
                }
                OptionGroup("Cinta de herramientas") {
                    Text("Qué muestran los botones")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for ((mode, name) in listOf("texto" to "Solo texto", "iconoTexto" to "Icono y texto", "icono" to "Solo icono")) {
                            FilterChip(selected = ui.buttonMode == mode, onClick = { preview(ui.copy(buttonMode = mode)) }, label = { Text(name, maxLines = 1, softWrap = false) })
                        }
                    }
                    OptionSlider("Tamaño de la cinta: ${ui.ribbonScale.roundToInt()} %", ui.ribbonScale, 50f..200f) { preview(ui.copy(ribbonScale = (it / 5f).roundToInt() * 5f)) }
                    OptionSlider("Tamaño del texto: ${ui.textSize.roundToInt()}", ui.textSize, 8f..28f) { preview(ui.copy(textSize = it.roundToInt().toFloat())) }
                    OptionSlider("Tamaño de los botones: ${ui.buttonSize.roundToInt()}", ui.buttonSize, 20f..72f) { preview(ui.copy(buttonSize = it.roundToInt().toFloat())) }
                    OptionSlider("Tamaño de los iconos: ${ui.iconSize.roundToInt()}", ui.iconSize, 10f..36f) { preview(ui.copy(iconSize = it.roundToInt().toFloat())) }
                    Text("Clic derecho o pulsación larga en una herramienta para cambiar su sitio, su icono o su atajo.", style = MaterialTheme.typography.bodySmall)
                }
                OptionGroup("Barra inferior") {
                    OptionSlider("Tamaño de la barra: ${ui.statusScale.roundToInt()} %", ui.statusScale, 50f..200f) { preview(ui.copy(statusScale = (it / 5f).roundToInt() * 5f)) }
                    OptionSlider("Tamaño del texto: ${ui.statusTextSize.roundToInt()}", ui.statusTextSize, 8f..28f) { preview(ui.copy(statusTextSize = it.roundToInt().toFloat())) }
                }
                OptionGroup("Barras de desplazamiento") {
                    OptionCheck("Vertical", ui.verticalScrollbar) { preview(ui.copy(verticalScrollbar = it)) }
                    OptionCheck("Horizontal", ui.horizontalScrollbar) { preview(ui.copy(horizontalScrollbar = it)) }
                }
            }
            OptionsTab.BARS -> BarOptions(ui, ::preview)
            OptionsTab.RIBBON -> RibbonOptions(state)
            OptionsTab.USE -> {
                OptionGroup("Pantalla táctil", first = true) {
                    OptionCheck("Modo táctil: botones grandes y teclado en pantalla", ui.touchMode) { preview(ui.copy(touchMode = it)) }
                }
                OptionGroup("Teclado físico (teclado.json)") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (l in state.config.keyboard.layouts.values) {
                            FilterChip(selected = layout == l.id, onClick = { chooseLayout(l.id) }, label = { Text(l.name, maxLines = 1, softWrap = false) })
                        }
                    }
                }
            }
            OptionsTab.PROOFING -> {
                OptionCheck("Revisar la ortografía mientras se escribe (subrayado rojo)", ui.spellCheck) { preview(ui.copy(spellCheck = it)) }
                OptionCheck("Marcar gramática, puntuación y espacios mientras se escribe (doble línea azul)", ui.grammarCheck) { preview(ui.copy(grammarCheck = it)) }
                Text("Clic derecho en una palabra marcada: sugerencias, Omitir y Agregar al diccionario.", style = MaterialTheme.typography.bodySmall)
            }
            OptionsTab.NOTICES -> {
                val secs = ui.noticeSeconds.roundToInt()
                Text(if (secs == 0) "Los avisos se quedan hasta cerrarlos" else "Los avisos se van solos a los $secs s")
                Slider(ui.noticeSeconds, { preview(ui.copy(noticeSeconds = it.roundToInt().toFloat())) }, valueRange = 0f..30f)
                Text("Los errores se quedan siempre hasta cerrarlos.", style = MaterialTheme.typography.bodySmall)
            }
            OptionsTab.FILES -> {
                OptionGroup("Historial de versiones", first = true) {
                    Text("Se guardan las ${ui.historyVersions} últimas copias de cada documento")
                    Slider(ui.historyVersions.toFloat(), { preview(ui.copy(historyVersions = it.roundToInt().coerceAtLeast(1))) }, valueRange = 1f..100f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Ocupa ${formatMegabytes(historyBytes)} de 500 MB. Se borra solo lo más antiguo al pasar de 500 MB y el historial de los documentos que no se abren en 90 días.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(enabled = historyBytes > 0, onClick = { confirmClearHistory = true }) { Text("Vaciar historial", maxLines = 1) }
                    }
                }
                OptionGroup("Carpeta de configuración") {
                    Text(state.configLocation, style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        if (state.files.canPickConfigFolder) TextButton(onClick = { state.changeConfigFolder() }) { Text("Cambiar carpeta…", maxLines = 1) }
                        TextButton(onClick = { state.reloadConfig() }) { Text("Recargar archivos", maxLines = 1) }
                        TextButton(onClick = { state.openConfigFolder() }) { Text("Abrir carpeta", maxLines = 1) }
                    }
                }
            }
        }
    }
}

/** Opciones > Barras (RF-061): dónde va cada barra y cómo se reparten las herramientas en la cinta. */
@Composable
private fun BarOptions(ui: UiConfig, preview: (UiConfig) -> Unit) {
    OptionGroup("Posición de cada barra", first = true) {
        BarSideRow("Barra superior (Archivo, Inicio…)", ui.topBarSide) { preview(ui.copy(topBarSide = it)) }
        BarSideRow("Barra de herramientas", ui.toolBarSide) { preview(ui.copy(toolBarSide = it)) }
        BarSideRow("Pestañas de los documentos", ui.documentTabsSide) { preview(ui.copy(documentTabsSide = it)) }
        BarSideRow("Barra inferior (página y zoom)", ui.bottomBarSide) { preview(ui.copy(bottomBarSide = it)) }
        Text("A la izquierda o a la derecha, la barra se pone en vertical.", style = MaterialTheme.typography.bodySmall)
    }
    OptionGroup("Reparto de las herramientas") {
        val byLine = ui.ribbonPerLine > 0
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(selected = !byLine, onClick = { preview(ui.copy(ribbonPerLine = 0)) }, label = { Text("Máximo de filas", maxLines = 1, softWrap = false) })
            FilterChip(
                selected = byLine, onClick = { if (!byLine) preview(ui.copy(ribbonPerLine = DEFAULT_PER_LINE)) },
                label = { Text("Máximo por línea en cada grupo", maxLines = 1, softWrap = false) },
            )
        }
        if (byLine) OptionSlider("Herramientas por línea en cada grupo: ${ui.ribbonPerLine}", ui.ribbonPerLine.toFloat(), 1f..UiConfig.MAX_PER_LINE.toFloat()) {
            preview(ui.copy(ribbonPerLine = it.roundToInt()))
        } else OptionSlider("Filas de la cinta (columnas, si está en vertical): ${ui.ribbonRows}", ui.ribbonRows.toFloat(), 1f..UiConfig.MAX_RIBBON_ROWS.toFloat()) {
            preview(ui.copy(ribbonRows = it.roundToInt()))
        }
    }
}

/** Herramientas por línea al elegir ese reparto por primera vez. */
private const val DEFAULT_PER_LINE = 5

/** Los cuatro lados de la ventana para una barra. */
@Composable
private fun BarSideRow(label: String, side: BarSide, onChoose: (BarSide) -> Unit) {
    Text(label)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (s in BarSide.entries) FilterChip(
            selected = s == side, onClick = { onChoose(s) },
            modifier = Modifier.semantics { contentDescription = "$label: ${s.id}" },
            label = { Text(s.id.replaceFirstChar { it.uppercase() }, maxLines = 1, softWrap = false) },
        )
    }
}

/** Grupo de opciones con su título, separado del anterior por una línea (Ocram, 2026-12-23). */
@Composable
private fun OptionGroup(title: String, first: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    if (!first) HorizontalDivider(Modifier.padding(vertical = 6.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
}

/** Casilla con su texto, que también se puede pulsar. */
@Composable
private fun OptionCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
        Text(label)
    }
}

@Composable
private fun OptionSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Text(label)
        Slider(value, onChange, valueRange = range)
    }
}

/** Fuente de la interfaz en un desplegable; cada nombre se ve con su propia letra. */
@Composable
private fun FontMenu(font: String, onChoose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Fuente")
        Box {
            OutlinedButton(onClick = { open = true }) { Text("$font  ▾", maxLines = 1, softWrap = false) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (f in UI_FONTS) DropdownMenuItem(
                    text = { Text(f, fontFamily = com.procesadortexto.shared.rememberUiFont(f), maxLines = 1, softWrap = false) },
                    leadingIcon = { Text(if (f == font) "✓" else "") },
                    onClick = { open = false; onChoose(f) },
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
