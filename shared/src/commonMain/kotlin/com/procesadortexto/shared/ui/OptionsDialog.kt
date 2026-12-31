package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.procesadortexto.shared.config.AppConfig
import com.procesadortexto.shared.config.BarSide
import com.procesadortexto.shared.config.Corner
import com.procesadortexto.shared.config.RibbonEdit
import com.procesadortexto.shared.config.TextSide
import com.procesadortexto.shared.config.Themes
import com.procesadortexto.shared.config.ThemesConfig
import com.procesadortexto.shared.config.UiConfig
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Familias que se pueden elegir para la interfaz (RF-046): la del sistema o una de las incluidas. */
val UI_FONTS = listOf("Sistema", "Carlito", "Caladea", "Liberation Sans", "Liberation Serif")

/** Pestañas del cuadro Opciones (Ocram, 2026-12-27): cada grupo tiene dentro sus páginas ([OptionsTab]). */
enum class OptionsGroup(val label: String) {
    INTERFACE("Interfaz"), APPEARANCE("Apariencia"), CONTROLS("Controles"), PROOFING("Revisión"), NOTICES("Avisos"), FILES("Archivos");

    val tabs: List<OptionsTab> get() = OptionsTab.entries.filter { it.group == this }
}

/** Páginas del cuadro Opciones; las de un grupo con varias se eligen en una segunda fila de pestañas. */
enum class OptionsTab(val group: OptionsGroup, val label: String) {
    TOP(OptionsGroup.INTERFACE, "Barra superior"),
    TOOLS(OptionsGroup.INTERFACE, "Barra de herramientas"),
    BOTTOM(OptionsGroup.INTERFACE, "Barra inferior"),
    DOCUMENT_TABS(OptionsGroup.INTERFACE, "Barra de pestañas"),
    NAVIGATION(OptionsGroup.INTERFACE, "Panel de navegación"),
    SCROLLBARS(OptionsGroup.INTERFACE, "Desplazamiento"),
    APPEARANCE(OptionsGroup.APPEARANCE, "General"),
    THEMES(OptionsGroup.APPEARANCE, "Temas"),
    TOUCH(OptionsGroup.CONTROLS, "Táctil"),
    MOUSE(OptionsGroup.CONTROLS, "Ratón"),
    KEYBOARD(OptionsGroup.CONTROLS, "Teclado"),
    PEN(OptionsGroup.CONTROLS, "Lápiz"),
    PROOFING(OptionsGroup.PROOFING, "Revisión"),
    NOTICES(OptionsGroup.NOTICES, "Avisos"),
    FILES(OptionsGroup.FILES, "Archivos"),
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
    val lastTabs = remember { HashMap<OptionsGroup, OptionsTab>() }
    // La cinta y los atajos se guardan a cada cambio; Cancelar los deja como estaban al abrir.
    val savedRibbon = remember { state.config.ribbon }
    val savedShortcuts = remember { state.configFileText(AppConfig.ATAJOS) }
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
    // Los temas (RF-064) se prueban al momento, como lo demás, y se escriben al aceptar.
    val savedThemes = remember { state.config.themes }
    var themes by remember { mutableStateOf(savedThemes) }
    var editedTheme by remember { mutableStateOf<String?>(null) }
    fun previewThemes(new: ThemesConfig) {
        themes = new
        state.previewThemes(new)
    }
    // El modo táctil puede cambiar solo con el cuadro abierto (RF-048): Aceptar no debe deshacerlo.
    val touchNow = state.config.ui.touchMode
    LaunchedEffect(touchNow) {
        if (touchNow != saved.touchMode || ui.touchMode != saved.touchMode) ui = ui.copy(touchMode = touchNow).also(state::previewUi)
    }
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
        message = "Todas las opciones volverán a sus valores de fábrica, menos las herramientas de la cinta y los atajos de teclado, que se restauran en su barra y en Teclado, y los temas propios, que se conservan. Podrás revisarlas antes de pulsar Aceptar, o deshacerlo con Cancelar.",
        confirmLabel = "Restaurar",
        onConfirm = {
            confirmRestore = false
            preview(ui.withDefaultOptions())
            chooseLayout(DEFAULT_LAYOUT)
            previewThemes(themes.copy(light = Themes.DEFAULT, dark = Themes.DEFAULT))
        },
        onDismiss = { confirmRestore = false },
    )
    val accept = {
        state.previewUi(null)
        state.previewThemes(null)
        if (ui != saved) state.saveUi(ui)
        if (themes != savedThemes) state.saveThemes(themes)
        onClose()
    }
    val cancel = {
        state.previewUi(null)
        state.previewThemes(null)
        if (state.config.keyboard.active != savedLayout) state.setKeyboardLayout(savedLayout)
        if (state.configFileText(AppConfig.ATAJOS) != savedShortcuts) state.saveConfigFile(AppConfig.ATAJOS, savedShortcuts)
        state.editRibbon { r -> if (RibbonEdit.sameButtons(r, savedRibbon)) r else savedRibbon }
        onClose()
    }
    MovableDialog(
        title = "Opciones",
        onDismiss = cancel,
        onConfirm = accept,
        // Más ancho para las dos listas de Personalización.
        maxWidth = if (tab == OptionsTab.TOP || tab == OptionsTab.TOOLS) 760 else 560,
        letters = DialogLetters(ui.optionsFont, ui.optionsTextSize / UiConfig.OPTIONS_TEXT_SIZE),
        buttons = {
            // Ocram (2026-12-11): se pregunta antes de restaurar.
            TextButton(onClick = { confirmRestore = true }) { Text("Restaurar predeterminados", maxLines = 1) }
            TextButton(onClick = cancel) { Text("Cancelar") }
            TextButton(onClick = accept) { Text("Aceptar") }
        },
    ) {
        PrimaryScrollableTabRow(selectedTabIndex = tab.group.ordinal, edgePadding = 0.dp) {
            for (g in OptionsGroup.entries) {
                // Cada grupo recuerda la página que se estaba viendo.
                Tab(selected = tab.group == g, onClick = { if (tab.group != g) state.optionsTab = lastTabs[g] ?: g.tabs.first() }, text = { Text(g.label, maxLines = 1, softWrap = false) })
            }
        }
        val pages = tab.group.tabs
        if (pages.size > 1) SecondaryScrollableTabRow(selectedTabIndex = pages.indexOf(tab), edgePadding = 0.dp) {
            for (t in pages) {
                Tab(selected = tab == t, onClick = { state.optionsTab = t; lastTabs[t.group] = t }, text = { Text(t.label, maxLines = 1, softWrap = false) })
            }
        }
        when (tab) {
            OptionsTab.APPEARANCE -> {
                OptionGroup("General", first = true) {
                    FontMenu("Fuente de la interfaz", ui.font) { preview(ui.copy(font = it)) }
                    OptionCheck("Pantalla completa: oculta las barras del sistema (salen al deslizar desde el borde)", ui.fullScreen) { preview(ui.copy(fullScreen = it)) }
                }
                OptionGroup("Letra de este cuadro (Opciones)") {
                    FontMenu("Fuente", ui.optionsFont, withDefault = true) { preview(ui.copy(optionsFont = it)) }
                    SizeSlider("Tamaño del texto", ui.optionsTextSize, 8f..28f) { preview(ui.copy(optionsTextSize = it)) }
                }
            }
            OptionsTab.THEMES -> ThemeOptions(state, ui, themes, editedTheme, { editedTheme = it }, ::preview, ::previewThemes)
            OptionsTab.TOP -> TopBarOptions(state, ui, ::preview)
            OptionsTab.TOOLS -> ToolBarOptions(state, ui, ::preview)
            OptionsTab.BOTTOM -> BottomBarOptions(ui, ::preview)
            OptionsTab.DOCUMENT_TABS -> OptionGroup("Posición", first = true) { BarSideRow("Pestañas de los documentos abiertos", ui.documentTabsSide) { preview(ui.copy(documentTabsSide = it)) } }
            OptionsTab.SCROLLBARS -> OptionGroup("Barras de desplazamiento", first = true) {
                OptionCheck("Vertical", ui.verticalScrollbar) { preview(ui.copy(verticalScrollbar = it)) }
                OptionCheck("Horizontal", ui.horizontalScrollbar) { preview(ui.copy(horizontalScrollbar = it)) }
            }
            OptionsTab.NAVIGATION -> NavigationOptions(ui, ::preview)
            OptionsTab.TOUCH -> TouchOptions(ui, ::preview)
            OptionsTab.MOUSE -> MouseOptions(ui, ::preview)
            OptionsTab.KEYBOARD -> KeyboardOptions(state, layout, ::chooseLayout)
            OptionsTab.PEN -> PenOptions(ui, ::preview)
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
                OptionGroup("Archivos de configuración") {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) { ConfigTransferButtons(state) }
                    Text("Carpeta: " + state.configLocation, style = MaterialTheme.typography.bodySmall)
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

/** Opciones > Barra superior (RF-059): la barra rápida, las pestañas y el nombre del documento. */
@Composable
private fun TopBarOptions(state: AppState, ui: UiConfig, preview: (UiConfig) -> Unit) {
    OptionGroup("Visibilidad", first = true) {
        BarModeRow("Cuándo se ve la barra superior", ui.topBar, ui.topBarPinned) { shown, pinned -> preview(ui.copy(topBar = shown, topBarPinned = pinned)) }
    }
    OptionGroup("Qué muestra") {
        ModeRow("Pestañas (Archivo, Inicio…)", ui.tabMode) { preview(ui.copy(tabMode = it)) }
        ModeRow("Barra rápida (Guardar, Deshacer…)", ui.quickMode) { preview(ui.copy(quickMode = it)) }
        if (ui.tabMode == "iconoTexto" || ui.quickMode == "iconoTexto") TextSideRow(ui.topTextSide) { preview(ui.copy(topTextSide = it)) }
        Text("Clic derecho o pulsación larga en una pestaña para cambiar su icono.", style = MaterialTheme.typography.bodySmall)
    }
    OptionGroup("Tamaño") {
        PercentSlider("Tamaño de la barra", ui.topScale) { preview(ui.copy(topScale = it)) }
        SizeSlider("Tamaño de los botones", ui.topButtonSize, 20f..72f) { preview(ui.copy(topButtonSize = it)) }
        SizeSlider("Tamaño de los iconos", ui.topIconSize, 10f..36f) { preview(ui.copy(topIconSize = it)) }
    }
    OptionGroup("Texto") {
        FontMenu("Fuente", ui.topFont, withDefault = true) { preview(ui.copy(topFont = it)) }
        SizeSlider("Tamaño del texto", ui.topTextSize, 8f..28f) { preview(ui.copy(topTextSize = it)) }
    }
    OptionGroup("Posición") {
        BarSideRow("Barra superior", ui.topBarSide) { preview(ui.copy(topBarSide = it)) }
    }
    CustomizeGroup(state) { RibbonOptions(state, quick = true) }
}

/** Opciones > Barra de herramientas (RF-059): la barra de herramientas y los nombres de sus grupos. */
@Composable
private fun ToolBarOptions(state: AppState, ui: UiConfig, preview: (UiConfig) -> Unit) {
    OptionGroup("Visibilidad", first = true) {
        BarModeRow("Cuándo se ve la barra de herramientas", ui.toolBar, ui.toolBarPinned) { shown, pinned -> preview(ui.copy(toolBar = shown, toolBarPinned = pinned)) }
    }
    OptionGroup("Qué muestra") {
        ModeRow("Herramientas", ui.buttonMode) { preview(ui.copy(buttonMode = it)) }
        if (ui.buttonMode == "iconoTexto") TextSideRow(ui.textSide) { preview(ui.copy(textSide = it)) }
        Text("Clic derecho o pulsación larga en una herramienta para cambiar su sitio, su icono o su atajo.", style = MaterialTheme.typography.bodySmall)
    }
    OptionGroup("Nombres de los grupos") {
        OptionCheck("Mostrar el nombre de cada grupo", ui.groupNames) { preview(ui.copy(groupNames = it)) }
        if (ui.groupNames) {
            FontMenu("Fuente", ui.groupFont, withDefault = true) { preview(ui.copy(groupFont = it)) }
            SizeSlider("Tamaño de los nombres", ui.groupNameSize, 6f..28f) { preview(ui.copy(groupNameSize = it)) }
        }
    }
    OptionGroup("Tamaño") {
        PercentSlider("Tamaño de la barra", ui.ribbonScale) { preview(ui.copy(ribbonScale = it)) }
        SizeSlider("Tamaño de los botones", ui.buttonSize, 20f..72f) { preview(ui.copy(buttonSize = it)) }
        SizeSlider("Tamaño de los iconos", ui.iconSize, 10f..36f) { preview(ui.copy(iconSize = it)) }
    }
    OptionGroup("Texto de las herramientas") {
        FontMenu("Fuente", ui.toolFont, withDefault = true) { preview(ui.copy(toolFont = it)) }
        SizeSlider("Tamaño del texto", ui.textSize, 8f..28f) { preview(ui.copy(textSize = it)) }
    }
    OptionGroup("Reparto") {
        val byLine = ui.ribbonPerLine > 0
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(selected = !byLine, onClick = { preview(ui.copy(ribbonPerLine = 0)) }, label = { Text("Filas o columnas fijas", maxLines = 1, softWrap = false) })
            FilterChip(
                selected = byLine, onClick = { if (!byLine) preview(ui.copy(ribbonPerLine = DEFAULT_PER_LINE)) },
                label = { Text("Máximo por línea en cada grupo", maxLines = 1, softWrap = false) },
            )
        }
        if (byLine) OptionSlider("Herramientas por línea en cada grupo: ${ui.ribbonPerLine}", ui.ribbonPerLine.toFloat(), 1f..UiConfig.MAX_PER_LINE.toFloat()) {
            preview(ui.copy(ribbonPerLine = it.roundToInt()))
        } else {
            OptionSlider("Filas, con la barra arriba o abajo: ${ui.ribbonRows}", ui.ribbonRows.toFloat(), 1f..UiConfig.MAX_RIBBON_ROWS.toFloat()) { preview(ui.copy(ribbonRows = it.roundToInt())) }
            OptionSlider("Columnas, con la barra a un lado: ${ui.ribbonColumns}", ui.ribbonColumns.toFloat(), 1f..UiConfig.MAX_RIBBON_ROWS.toFloat()) { preview(ui.copy(ribbonColumns = it.roundToInt())) }
        }
    }
    OptionGroup("Posición") {
        BarSideRow("Barra de herramientas", ui.toolBarSide) { preview(ui.copy(toolBarSide = it)) }
    }
    CustomizeGroup(state) { RibbonOptions(state, quick = false) }
}

/** Qué herramientas hay en una barra y en qué orden (RF-061), al final de su página; a la vista si se ha abierto para eso. */
@Composable
private fun CustomizeGroup(state: AppState, content: @Composable ColumnScope.() -> Unit) {
    val title = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        if (!state.optionsAtCustomize) return@LaunchedEffect
        state.optionsAtCustomize = false
        // Aún no está colocado al abrirse el cuadro.
        repeat(3) { withFrameNanos { } }
        // Con un rectángulo muy alto, el título queda arriba del todo.
        title.bringIntoView(Rect(0f, 0f, 1f, 10_000f))
    }
    Column(Modifier.bringIntoViewRequester(title)) { OptionGroup("Personalización", content = content) }
}

/** Opciones > Barra inferior (RF-059): página, palabras, revisión y zoom. */
@Composable
private fun BottomBarOptions(ui: UiConfig, preview: (UiConfig) -> Unit) {
    OptionGroup("Visibilidad", first = true) {
        BarModeRow("Cuándo se ve la barra inferior", ui.bottomBar, ui.bottomBarPinned) { shown, pinned -> preview(ui.copy(bottomBar = shown, bottomBarPinned = pinned)) }
        Text("El botón ☰ se ve siempre, también con la barra oculta.", style = MaterialTheme.typography.bodySmall)
    }
    OptionGroup("Tamaño") {
        PercentSlider("Tamaño de la barra", ui.statusScale) { preview(ui.copy(statusScale = it)) }
        SizeSlider("Tamaño del texto", ui.statusTextSize, 8f..28f) { preview(ui.copy(statusTextSize = it)) }
    }
    OptionGroup("Posición") { BarSideRow("Barra inferior", ui.bottomBarSide) { preview(ui.copy(bottomBarSide = it)) } }
    OptionGroup("Personalización") {
        Text("Arrastra cada elemento a su sitio o muévelo con las flechas. Con el dedo, mantén pulsado antes de arrastrar. Lo que va antes del hueco queda al principio de la barra, y lo demás, al final.", style = MaterialTheme.typography.bodySmall)
        ReorderList(ui.statusOrder, if (ui.touchMode) 44.dp else 32.dp, { it.label }) { preview(ui.copy(statusOrder = it)) }
        TextButton(enabled = ui.statusOrder != UiConfig().statusOrder, onClick = { preview(ui.copy(statusOrder = UiConfig().statusOrder)) }) { Text("Restaurar el orden original", maxLines = 1) }
        ChipRow("Botón ☰ en la barra", listOf(false to "Al principio", true to "Al final"), ui.menuAtEnd) { preview(ui.copy(menuAtEnd = it)) }
        ChipRow("Botón ☰ con la barra oculta", listOf<Pair<Corner?, String>>(null to "En la misma esquina") + Corner.entries.map { it to it.label }, ui.menuCorner) { preview(ui.copy(menuCorner = it)) }
        Text("Con la barra oculta, también se lleva a otra esquina manteniéndolo pulsado y arrastrándolo.", style = MaterialTheme.typography.bodySmall)
    }
}

/** Lista corta que se ordena arrastrando cada línea o con sus flechas. */
@Composable
private fun <T> ReorderList(items: List<T>, lineHeight: Dp, name: (T) -> String, onChange: (List<T>) -> Unit) {
    var height by remember { mutableStateOf(1) }
    var dragged by remember { mutableStateOf<Int?>(null) }
    var pointer by remember { mutableStateOf(0f) }
    val now by rememberUpdatedState(items)
    val change by rememberUpdatedState(onChange)

    fun move(from: Int, to: Int) {
        if (to in now.indices && to != from) change(now.toMutableList().apply { add(to, removeAt(from)) })
    }
    fun lineAt(y: Float) = (y / height).toInt().coerceIn(now.indices)
    val target = dragged?.let { lineAt(pointer) }
    val mark = MaterialTheme.colorScheme.primary
    Column(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant).pointerInput(Unit) {
            var from = 0
            tabGestures(
                onMenu = {},
                onDown = { from = lineAt(it.y) },
                onMove = {
                    dragged = from
                    pointer = it.y
                },
                onEnd = { dropped ->
                    if (dropped && dragged != null) move(from, lineAt(pointer))
                    dragged = null
                },
            )
        },
    ) {
        items.forEachIndexed { i, item ->
            Row(
                Modifier.fillMaxWidth().height(lineHeight).onSizeChanged { height = it.height.coerceAtLeast(1) }
                    .background(if (i == dragged) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    // Raya donde caerá lo que se arrastra.
                    .drawWithContent {
                        drawContent()
                        if (i == target && i != dragged) {
                            val y = if (i > dragged!!) size.height - 1.dp.toPx() else 1.dp.toPx()
                            drawLine(mark, Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
                        }
                    }.padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(name(item), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                for ((arrow, way) in listOf("▲" to -1, "▼" to 1)) TextButton(
                    enabled = i + way in items.indices, onClick = { move(i, i + way) }, contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.semantics { contentDescription = (if (way < 0) "Subir " else "Bajar ") + name(item) },
                ) { Text(arrow) }
            }
        }
    }
}

/** Opciones > Panel de navegación (RF-017): lo mismo que cualquier otra barra. */
@Composable
private fun NavigationOptions(ui: UiConfig, preview: (UiConfig) -> Unit) {
    OptionGroup("Visibilidad", first = true) {
        BarModeRow("Cuándo se ve el panel de navegación", ui.navigationPane, ui.navigationPinned, "Oculto") { shown, pinned -> preview(ui.copy(navigationPane = shown, navigationPinned = pinned)) }
        Text("Buscar y Reemplazar se abren en este panel, aunque esté oculto, y al cerrarlos vuelve a quedar como estaba.", style = MaterialTheme.typography.bodySmall)
    }
    OptionGroup("Tamaño") {
        OptionSlider("Grosor del panel: ${ui.navigationSize.roundToInt()}", ui.navigationSize, UiConfig.NAVIGATION_SIZES) { preview(ui.copy(navigationSize = (it / 10f).roundToInt() * 10f)) }
    }
    OptionGroup("Texto") {
        FontMenu("Fuente", ui.navigationFont, withDefault = true) { preview(ui.copy(navigationFont = it)) }
        SizeSlider("Tamaño del texto", ui.navigationTextSize, 8f..28f) { preview(ui.copy(navigationTextSize = it)) }
    }
    OptionGroup("Posición") {
        ChipRow("Panel de navegación", BarSide.entries.map { it to it.id.replaceFirstChar { c -> c.uppercase() } }, ui.navigationSide) { preview(ui.copy(navigationSide = it)) }
    }
}

@Composable
private fun PercentSlider(label: String, value: Float, onChange: (Float) -> Unit) =
    OptionSlider("$label: ${value.roundToInt()} %", value, 50f..200f) { onChange((it / 5f).roundToInt() * 5f) }

@Composable
private fun SizeSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) =
    OptionSlider("$label: ${value.roundToInt()}", value, range) { onChange(it.roundToInt().toFloat()) }

/** Una opción entre varias, con sus nombres seguidos, en varias líneas si no caben: se ven todos. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChipRow(label: String, options: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit) {
    Text(label)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((value, name) in options) FilterChip(
            selected = value == chosen, onClick = { onChoose(value) },
            modifier = Modifier.semantics { contentDescription = "$label: ${name.lowercase()}" },
            label = { Text(name, maxLines = 1, softWrap = false) },
        )
    }
}

@Composable
private fun ModeRow(label: String, mode: String, onChoose: (String) -> Unit) =
    ChipRow(label, listOf("texto" to "Solo texto", "iconoTexto" to "Icono y texto", "icono" to "Solo icono"), mode, onChoose)

/** Dónde va el texto respecto al icono. */
@Composable
private fun TextSideRow(side: TextSide, onChoose: (TextSide) -> Unit) =
    ChipRow("Texto respecto al icono", listOf(TextSide.BELOW to "Debajo", TextSide.RIGHT to "A la derecha", TextSide.LEFT to "A la izquierda"), side, onChoose)

/** Herramientas por línea al elegir ese reparto por primera vez. */
private const val DEFAULT_PER_LINE = 5

/** Los cuatro lados de la ventana para una barra. */
@Composable
private fun BarSideRow(label: String, side: BarSide, onChoose: (BarSide) -> Unit) {
    ChipRow(label, BarSide.entries.map { it to it.id.replaceFirstChar { c -> c.uppercase() } }, side, onChoose)
    if (side.vertical) Text("A un lado, la barra se pone en vertical.", style = MaterialTheme.typography.bodySmall)
}

/** Cuándo se ve una barra (RF-063): lo mismo que su casilla y su pin del menú ☰. */
@Composable
private fun BarModeRow(label: String, shown: Boolean, pinned: Boolean, hiddenLabel: String = BarMode.HIDDEN.label, onChoose: (Boolean, Boolean) -> Unit) =
    // Oculta conserva el pin que tenía, para cuando se vuelva a ver.
    ChipRow(label, BarMode.entries.map { it to if (it == BarMode.HIDDEN) hiddenLabel else it.label }, BarMode.of(shown, pinned)) { onChoose(it != BarMode.HIDDEN, if (it == BarMode.HIDDEN) pinned else it == BarMode.PINNED) }

/** Grupo de opciones con su título, separado del anterior por una línea (Ocram, 2026-12-23). */
@Composable
internal fun OptionGroup(title: String, first: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    if (!first) HorizontalDivider(Modifier.padding(vertical = 6.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
}

/** Casilla con su texto, que también se puede pulsar. */
@Composable
internal fun OptionCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
        Text(label)
    }
}

@Composable
internal fun OptionSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Text(label)
        Slider(value, onChange, valueRange = range)
    }
}

/** Una fuente en un desplegable; cada nombre se ve con su propia letra. [withDefault]: vacía es la de la interfaz. */
@Composable
internal fun FontMenu(label: String, font: String, withDefault: Boolean = false, defaultLabel: String = "La de la interfaz", onChoose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f, fill = false))
        Box {
            OutlinedButton(onClick = { open = true }) { Text("${font.ifEmpty { defaultLabel }}  ▾", maxLines = 1, softWrap = false) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (f in if (withDefault) listOf("") + UI_FONTS else UI_FONTS) DropdownMenuItem(
                    text = { DialogMenuLetters { Text(f.ifEmpty { defaultLabel }, fontFamily = if (f.isEmpty()) null else com.procesadortexto.shared.rememberUiFont(f), maxLines = 1, softWrap = false) } },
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
