package com.procesadortexto.shared

import com.procesadortexto.shared.ui.InstanceRegistry
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import com.procesadortexto.shared.ui.DropdownMenu
import com.procesadortexto.shared.ui.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.procesadortexto.shared.ui.HintBubble
import com.procesadortexto.shared.ui.AppTheme
import com.procesadortexto.shared.ui.Themed
import com.procesadortexto.shared.ui.of
import com.procesadortexto.shared.config.PartColor
import com.procesadortexto.shared.config.ThemePart
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.config.ConfigStorage
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.editing.FormattingMarks
import com.procesadortexto.shared.resources.Res
import com.procesadortexto.shared.resources.allFontResources
import com.procesadortexto.shared.ui.AppState
import com.procesadortexto.shared.ui.TableZone
import com.procesadortexto.shared.ui.ParagraphDialog
import com.procesadortexto.shared.ui.NavigationPane
import com.procesadortexto.shared.ui.EquationPane
import com.procesadortexto.shared.ui.MovableDialog
import com.procesadortexto.shared.ui.SymbolDialog
import com.procesadortexto.shared.ui.HyperlinkDialog
import com.procesadortexto.shared.ui.RULER_HEIGHT_DP
import com.procesadortexto.shared.ui.RulerBar
import com.procesadortexto.shared.ui.DocumentView
import com.procesadortexto.shared.ui.MAX_ZOOM
import com.procesadortexto.shared.ui.MIN_ZOOM
import com.procesadortexto.shared.ui.InsertTableDialog
import com.procesadortexto.shared.ui.NumberDialog
import com.procesadortexto.shared.ui.ImageFrame
import com.procesadortexto.shared.ui.EquationCaret
import com.procesadortexto.shared.ui.ImageBorderDialog
import com.procesadortexto.shared.ui.ImageSizeDialog
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import com.procesadortexto.shared.ui.HyperlinkDialog
import com.procesadortexto.shared.ui.OptionsDialog
import com.procesadortexto.shared.ui.Overlay
import com.procesadortexto.shared.ui.PT_TO_DP
import com.procesadortexto.shared.ui.Ribbon
import com.procesadortexto.shared.ui.documentArea
import com.procesadortexto.shared.ui.mouseScroll
import com.procesadortexto.shared.config.BarSide
import com.procesadortexto.shared.config.StatusItem
import com.procesadortexto.shared.ui.TextClipboard
import com.procesadortexto.shared.ui.fitWidthZoom
import com.procesadortexto.shared.ui.softKeyboardInput
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.Font
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import com.procesadortexto.shared.ui.AlertDialog
import com.procesadortexto.shared.ui.VersionHistoryDialog
import com.procesadortexto.shared.ui.VersionPreviewDialog

/**
 * Una barra o panel en su lado de la ventana (RF-063). [fixed]: siempre a la vista; [auto]: sin fijar,
 * sale al llevar el puntero a su sitio; [called]: oculta, pero llamada con un clic. [repeats]: estando
 * fija, sale también con las que la apartan.
 */
private class SideBar(
    val name: String, val fixed: Boolean, val auto: Boolean, val called: Boolean = false, val repeats: Boolean = true,
    val content: @Composable () -> Unit,
) {
    val comesOut get() = !fixed && (auto || called)
}

/**
 * Pantalla principal (Fase 3): cinta de pestañas (RF-015, RF-016), documento paginado y
 * editable (RF-005 a RF-008, RF-014), atajos de teclado (RF-023), barra inferior con
 * páginas, palabras y zoom (RF-035, RF-036) y configuración en archivos JSON (DT-006).
 *
 * [incomingFile] es un archivo recibido desde "Abrir con" de Android (RF-002).
 */
@Composable
fun App(
    files: FileAccess,
    incomingFile: PickedFile? = null,
    configStorage: ConfigStorage = MemoryConfigStorage(),
    lastCrash: String? = null,
    /** Almacenamiento privado: autoguardado, recientes e historial (RF-004, RF-040, RF-032). */
    dataStore: com.procesadortexto.shared.storage.AppDataStore = com.procesadortexto.shared.storage.MemoryDataStore(),
    /** Trae esta ventana al frente (otra ventana quiere enseñar un documento abierto aquí, RF-051). */
    bringToFront: () -> Unit = {},
    /** Ventana para editar este archivo de configuración en lugar de documentos (RF-025, RF-051). */
    editConfigFile: String? = null,
    /** Cierra esta ventana (la de editar configuración); null si no se puede. */
    closeWindow: (() -> Unit)? = null,
    /** Ventana abierta para un documento que le pasa otra (RF-051): su resguardo en InstanceRegistry. */
    ticket: Int? = null,
    /** Configuración de [configStorage] que ya se está leyendo aparte; null = se lee aquí. */
    loadedConfig: (() -> com.procesadortexto.shared.config.AppConfig)? = null,
) {
    var crashReport by remember { mutableStateOf(lastCrash) }
    val scope = rememberCoroutineScope()
    val state = remember {
        val config = loadedConfig?.invoke()
        AppState(files, configStorage, scope, dataStore, config).also { if (config == null) it.loadConfig(); ticket?.let(it::adopt) }
    }
    // Ventanas de la app (RF-051): cada una se apunta mientras existe.
    androidx.compose.runtime.DisposableEffect(state) {
        InstanceRegistry.register(state, closeWindow, takesDocuments = editConfigFile == null, bringToFront = bringToFront)
        onDispose { InstanceRegistry.unregister(state) }
    }
    // Modo táctil o de ratón y teclado, según lo que haya conectado (RF-048).
    val inputDevices = rememberMouseOrKeyboard()
    LaunchedEffect(state, inputDevices) { state.inputDevices(inputDevices) }
    // Copia de recuperación (RF-004) y fuentes (RF-047): después de la primera pantalla, sin retrasarla.
    LaunchedEffect(state) {
        androidx.compose.runtime.withFrameNanos { }
        state.checkRecoveryInBackground()
        state.loadFonts()
    }
    // Revisor ortográfico (RF-034): el diccionario se carga en segundo plano, con el primer documento.
    LaunchedEffect(state, state.doc != null) { if (state.doc != null) state.loadSpellingDictionary() }
    // Historial (RF-032): tope de 500 MB y fuera lo de documentos sin abrir en 90 días, pasado el arranque.
    LaunchedEffect(state) {
        delay(HISTORY_CLEANUP_MS)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { state.cleanHistory() }
    }
    // Autoguardado (RF-004): cada 30 s, una copia de recuperación si hay cambios sin guardar.
    LaunchedEffect(state) {
        while (true) {
            kotlinx.coroutines.delay(AUTOSAVE_MS)
            state.autosave()
        }
    }
    @Suppress("DEPRECATION")
    val clipboardManager: ClipboardManager = LocalClipboardManager.current
    state.clipboard = remember(clipboardManager) {
        object : TextClipboard {
            override fun getText(): String? = clipboardManager.getText()?.text
            override fun setText(text: String) = clipboardManager.setText(AnnotatedString(text))
        }
    }

    LaunchedEffect(incomingFile) {
        incomingFile?.let { state.open(it) }
    }

    // Al abrir un documento, se ajusta al ancho de la página (RF-036).
    LaunchedEffect(state.fitWidthPending, state.viewportWidth, state.doc) {
        if (state.fitWidthPending && state.viewportWidth > 100f) {
            state.zoom = minOf(1.5f, fitWidthZoom(state.editor?.pages?.firstOrNull(), state.viewportWidth))
            state.fitWidthPending = false
        }
    }

    val ui = state.ui
    val uiFont = rememberUiFont(ui.font)
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    androidx.compose.runtime.SideEffect { state.systemDark = systemDark }
    if (editConfigFile != null) {
        AppTheme(state.theme, ui.font) {
            com.procesadortexto.shared.ui.ConfigFileEditor(state, editConfigFile, closeWindow)
        }
        return
    }
    val tabDrag = remember { com.procesadortexto.shared.ui.TabDrag() }
    val panelHost = remember { com.procesadortexto.shared.ui.PanelHost() }
    AppTheme(state.theme, ui.font) {
        androidx.compose.runtime.CompositionLocalProvider(com.procesadortexto.shared.ui.LocalPanelHost provides panelHost) {
        Surface(
            modifier = Modifier.fillMaxSize().onKeyEvent { state.onShortcut(it) },
            // Lo que se ve detrás de las barras del sistema.
            color = state.theme.of(ThemePart.TOP_BAR, PartColor.BACKGROUND),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            // RF-060: nada queda bajo la barra de estado ni la de navegación (salvo en pantalla completa,
            // donde las barras están ocultas y aparecen por encima al deslizar desde el borde).
            PlatformFullScreen(ui.fullScreen)
            val bars = remember { com.procesadortexto.shared.ui.EdgeBars() }
            val shown = state.shownBars
            // Al entrar o salir de la visualización no se queda ninguna barra a medio salir.
            LaunchedEffect(state.viewing) {
                bars.hide()
            }
            val ribbonTab = remember { mutableStateOf<String?>(null) }
            val baseDensity = LocalDensity.current
            // Cinta fija (con las partes elegidas en el menú ☰) o, entera, la que sale al llevar el ratón arriba (RF-063).
            // Cada parte se coloca en el lado elegido en Opciones > Barras (RF-061).
            val ribbon: @Composable (Boolean, Boolean) -> Unit = { showTop, vertical ->
                val doc = state.doc
                // Tamaño de cada barra (Opciones): escala toda la barra, botones, textos y márgenes.
                val scale = if (showTop) ui.topScale else ui.ribbonScale
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalDensity provides androidx.compose.ui.unit.Density(baseDensity.density * scale / 100f, baseDensity.fontScale),
                ) {
                    Ribbon(
                        ribbon = state.config.ribbon,
                        shortcuts = state.config.shortcuts,
                        ui = ui,
                        font = uiFont,
                        handlers = state.shownHandlers,
                        version = state.version,
                        title = doc?.let { (if (it.editor.modified) "• " else "") + it.name } ?: AppInfo.NAME,
                        onCommand = state::run,
                        iconFiles = state.config.iconFiles,
                        customizer = state,
                        contexts = state.version.let {
                            if (state.viewing) emptySet()
                            else setOfNotNull("tabla".takeIf { state.editor?.inTable() == true }, "imagen".takeIf { state.editor?.selectedImage() != null }, "ecuacion".takeIf { state.equationEdit != null }, "encabezado".takeIf { state.editor?.story != null && state.editor?.editingNotes == false })
                        },
                        selectedTab = ribbonTab,
                        showTop = showTop,
                        showTools = !showTop,
                        onTab = { if (!state.shownBars.tools) bars.callTools(ui.toolBarSide) },
                        vertical = vertical,
                    )
                }
            }
            val statusBar: @Composable (Boolean) -> Unit = { vertical ->
                // Tamaño de la barra inferior (Opciones > Apariencia), como el de la cinta.
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalDensity provides androidx.compose.ui.unit.Density(baseDensity.density * ui.statusScale / 100f, baseDensity.fontScale),
                ) {
                    Themed(ThemePart.STATUS_BAR) {
                        androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(fontSize = ui.statusTextSize.sp)) {
                            if (vertical) VerticalStatusBar(state) else StatusBar(state)
                        }
                    }
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(com.procesadortexto.shared.ui.LocalEdgeBars provides bars) {
            val auto = state.autoBars
            // Mientras se busca, el panel está fijo, siempre en su lado y con su tamaño (RF-013, Ocram 2026-12-27).
            val panelOpen = state.findOpen || state.titlesAfterFind || shown.navigation
            val tabsFixed = !state.viewing || shown.top

            /** Las barras de [side], desde el borde de la ventana hacia el documento. */
            fun barsAt(side: BarSide): List<SideBar> {
                val top = SideBar("barra superior", shown.top, auto.top) { ribbon(true, side.vertical) }.takeIf { ui.topBarSide == side }
                val tools = SideBar("barra de herramientas", shown.tools, auto.tools, called = bars.toolsCalled == side) { ribbon(false, side.vertical) }.takeIf { ui.toolBarSide == side }
                val status = SideBar("barra inferior", shown.bottom, auto.bottom) { statusBar(side.vertical) }.takeIf { ui.bottomBarSide == side }
                val documents = SideBar("documentos abiertos", tabsFixed, !tabsFixed, repeats = false) { com.procesadortexto.shared.ui.DocumentTabs(state, tabDrag) }.takeIf { ui.documentTabsSide == side }
                val panel = SideBar("panel de navegación", panelOpen, !panelOpen && auto.navigation, repeats = false) {
                    Themed(ThemePart.PANELS) { NavigationPane(state, side) }
                }.takeIf { ui.navigationSide == side && state.doc != null }
                // La de herramientas, siempre más cerca del documento que la superior. La inferior queda detrás de ellas
                // por la izquierda y por arriba, y la más pegada al borde por abajo y por la derecha.
                val outer = if (side == BarSide.BOTTOM || side == BarSide.RIGHT) listOf(status, top, tools) else listOf(top, tools, status)
                return (outer + documents + panel).filterNotNull()
            }
            val sideBars = BarSide.entries.associateWith { barsAt(it) }

            // Lados con alguna barra sin fijar: salen al llevar el ratón a su sitio o al pulsarlo.
            val hidden = sideBars.filterValues { list -> list.any { it.auto } }.keys

            /** En fila o en columna, según el lado y en el orden que les toca. */
            @Composable
            fun Line(side: BarSide, parts: List<@Composable () -> Unit>) {
                val inOrder = if (side == BarSide.BOTTOM || side == BarSide.RIGHT) parts.asReversed() else parts
                if (side.vertical) Row(Modifier.fillMaxHeight()) { inOrder.forEach { it() } } else Column { inOrder.forEach { it() } }
            }

            /** Las barras fijas de [side] y, justo donde van a salir las que no lo están, su [place]. */
            @Composable
            fun FixedBars(side: BarSide, place: @Composable (BarSide) -> Unit) {
                val list = sideBars.getValue(side)
                val first = list.indexOfFirst { it.comesOut }
                Line(side, buildList {
                    list.forEachIndexed { i, bar ->
                        if (i == first) add { place(side) }
                        if (bar.fixed) add(bar.content)
                    }
                })
            }

            /** Lo que sale en [side]: las que no están fijas y, detrás, las fijas a las que apartan. */
            @Composable
            fun ComingBars(side: BarSide) =
                Line(side, sideBars.getValue(side).dropWhile { !it.comesOut }.filter { it.comesOut || it.fixed && it.repeats }.map { it.content })
            com.procesadortexto.shared.ui.EdgeBarsBox(
                bars = bars,
                hidden = hidden,
                touchEdge = { if (!state.viewing) com.procesadortexto.shared.ui.HANDLE_STRIP else if (sideBars.getValue(it).dropWhile { b -> !b.comesOut }.any { b -> b.fixed }) com.procesadortexto.shared.ui.TOUCH_EDGE_WITH_BAR else com.procesadortexto.shared.ui.TOUCH_EDGE },
                penHover = ui.controls.pen.hover,
                modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
                strips = !state.viewing,
                names = { side -> sideBars.getValue(side).filter { it.auto }.joinToString { it.name } },
                barsAt = { side -> ComingBars(side) },
                // El botón ☰ está siempre a la vista (Ocram, 2026-12-27): sin la barra inferior, suelto en la esquina.
                corner = if (!shown.bottom && !(auto.bottom && ui.bottomBarSide in bars.shown)) { { com.procesadortexto.shared.ui.FloatingMenuButton(state, bars) } } else null,
                cornerAt = ui.menuCorner ?: com.procesadortexto.shared.config.Corner.ofBar(ui.bottomBarSide, ui.menuAtEnd),
            ) { place ->
                FixedBars(BarSide.TOP, place)
                Themed(ThemePart.NOTICES) { Column(Modifier.background(MaterialTheme.colorScheme.surface)) { Banners(state) } }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    FixedBars(BarSide.LEFT, place)
                    Box(Modifier.weight(1f).fillMaxHeight().documentArea(bars)) {
                        if (state.viewing) com.procesadortexto.shared.ui.ReadingView(state, Modifier.fillMaxSize())
                        else com.procesadortexto.shared.ui.DocumentPanes(state, tabDrag, Modifier.fillMaxSize()) { DocumentArea(state, it) }
                    }
                    if (ui.equationPane && state.doc != null && !state.viewing) Themed(ThemePart.PANELS) { EquationPane(state) }
                    FixedBars(BarSide.RIGHT, place)
                }
                FixedBars(BarSide.BOTTOM, place)
            }
            }
            if (state.optionsOpen) androidx.compose.runtime.key(state.optionsSession) { OptionsDialog(state) { state.optionsOpen = false } }
            state.iconPickerFor?.let { com.procesadortexto.shared.ui.IconPickerDialog(state, it) }
            if (state.proofLanguageDialog) com.procesadortexto.shared.ui.ProofLanguageDialog(state)
            if (state.personalDictionaryDialog) com.procesadortexto.shared.ui.PersonalDictionaryDialog(state)
            state.shortcutDialogFor?.let { com.procesadortexto.shared.ui.ShortcutDialog(state, it) }
            if (state.confirmClearRecents) {
                AlertDialog(
                    onDismissRequest = { state.confirmClearRecents = false },
                    title = { Text("Borrar la lista de recientes") },
                    text = { Text("Se quitan todos los documentos de la lista. Los archivos no se borran.") },
                    confirmButton = { TextButton(onClick = { state.clearRecents() }) { Text("Borrar") } },
                    dismissButton = { TextButton(onClick = { state.confirmClearRecents = false }) { Text("Cancelar") } },
                )
            }
            state.confirmReplacePdf?.let { s ->
                AlertDialog(
                    onDismissRequest = { state.confirmReplacePdf = null },
                    title = { Text("Exportar a PDF") },
                    text = { Text("Ya existe ${s.target.name} en la carpeta del documento. ¿Quieres reemplazarlo?") },
                    confirmButton = { TextButton(onClick = state::replacePdf) { Text("Reemplazar") } },
                    dismissButton = { TextButton(onClick = { state.confirmReplacePdf = null }) { Text("Cancelar") } },
                )
            }
            if (state.pdfNeedsFolder) {
                AlertDialog(
                    onDismissRequest = { state.pdfNeedsFolder = false },
                    title = { Text("Exportar a PDF") },
                    text = { Text(if (state.doc?.location == null) "El documento aún no está guardado en ninguna carpeta. Elige dónde guardar el PDF." else "No se puede crear el PDF junto al documento en esta ubicación. Elige otra carpeta.") },
                    confirmButton = { TextButton(onClick = state::printToPdf) { Text("Elegir carpeta") } },
                    dismissButton = { TextButton(onClick = { state.pdfNeedsFolder = false }) { Text("Cancelar") } },
                )
            }
            if (state.insertTableOpen) InsertTableDialog(state) { state.insertTableOpen = false }
            state.imageSizeDialog?.let {
                ImageSizeDialog(it, onPreview = state::previewImageSize, onAccept = state::acceptImageSize, onCancel = state::cancelImageSize)
            }
            state.recovery?.let { r ->
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("Recuperar documento") },
                    text = { Text("La app se cerró con cambios sin guardar en ${r.name}. Hay una copia del ${com.procesadortexto.shared.formatDateTime(r.time)}. ¿Quieres recuperarla?") },
                    confirmButton = { TextButton(onClick = state::recover) { Text("Recuperar") } },
                    dismissButton = { TextButton(onClick = state::discardRecovery) { Text("Descartar") } },
                )
            }
            if (state.historyOpen) VersionHistoryDialog(state)
            state.versionPreview?.let { (v, editor) -> VersionPreviewDialog(state, v, editor) }
            state.imageBorderDialog?.let {
                ImageBorderDialog(if (state.editor?.shapeSelected() == true) "Contorno de forma" else "Borde de imagen", it.first(), onPreview = state::previewImageBorder, onAccept = state::acceptImageBorder, onCancel = state::cancelImageBorder)
            }
            if (state.stylesDialog) com.procesadortexto.shared.ui.StylesDialog(state)
            if (state.configFilesDialog) com.procesadortexto.shared.ui.ConfigFilesDialog(state)
            state.configExport?.let { com.procesadortexto.shared.ui.ExportConfigDialog(state, it) }
            state.configImport?.let { com.procesadortexto.shared.ui.ImportConfigDialog(state, it) }
            if (state.captionDialog) com.procesadortexto.shared.ui.CaptionDialog(state)
            if (state.crossRefDialog) com.procesadortexto.shared.ui.CrossReferenceDialog(state)
            if (state.captionManager) com.procesadortexto.shared.ui.CaptionManagerDialog(state)
            if (state.crossRefManager) com.procesadortexto.shared.ui.CrossRefManagerDialog(state)
            state.captionEdit?.let { com.procesadortexto.shared.ui.CaptionEditDialog(state, it) }
            state.crossRefEdit?.let { com.procesadortexto.shared.ui.CrossReferenceDialog(state, replacing = it) }
            state.styleEdit?.let { com.procesadortexto.shared.ui.StyleFormDialog(state, it) }
            state.styleOverwrite?.let { com.procesadortexto.shared.ui.StyleOverwriteDialog(state, it) }
            state.paragraphDialog?.let {
                ParagraphDialog(it, onPreview = state::previewParagraphFormat, onAccept = state::acceptParagraphFormat, onCancel = state::cancelParagraphFormat)
            }
            if (state.symbolDialogOpen) {
                SymbolDialog(ui.recentSymbols, onInsert = state::insertSymbol) {
                    state.symbolDialogOpen = false
                    state.focusRequests++
                }
            }
            state.numberPrompt?.let { NumberDialog(it) { state.numberPrompt = null } }
            // La app se cerró por un error la última vez: se enseña para poder copiarlo y enviarlo.
            crashReport?.let { report ->
                MovableDialog(
                    title = "La app se cerró por un error",
                    onDismiss = { crashReport = null },
                    onConfirm = { crashReport = null },
                    buttons = {
                        TextButton(onClick = { state.clipboard?.setText(report) }) { Text("Copiar") }
                        TextButton(onClick = { crashReport = null }) { Text("Cerrar") }
                    },
                ) {
                    Text("Copia este texto y envíamelo para arreglarlo:")
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(report, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            state.hyperlinkPrompt?.let {
                HyperlinkDialog(it, onAccept = state::acceptHyperlink, onRemove = state::removeHyperlink) {
                    state.hyperlinkPrompt = null
                    state.focusRequests++
                }
            }
            val uriHandler = LocalUriHandler.current
            state.uriOpener = { uri -> if (runCatching { uriHandler.openUri(uri) }.isFailure) state.show("No se puede abrir $uri.") }
            // Atrás del sistema (y Esc sin otro uso): nunca sale de la app sin preguntar.
            val exitApp = rememberExitApp()
            if (exitApp != null) PlatformBackHandler { state.onBack() }
            if (state.confirmExit && exitApp != null) {
                val changedDocs = state.modifiedDocs
                val modified = changedDocs.isNotEmpty()
                MovableDialog(
                    title = "¿Salir de la app?",
                    onDismiss = { state.confirmExit = false },
                    // Intro = el botón principal: guardar y salir si hay cambios; si no, salir.
                    onConfirm = {
                        state.confirmExit = false
                        if (modified) state.saveAll(exitApp) else exitApp()
                    },
                    buttons = {
                        TextButton(onClick = { state.confirmExit = false }) { Text("Cancelar") }
                        if (modified) {
                            TextButton(onClick = {
                                state.confirmExit = false
                                state.saveAll(exitApp)
                            }) { Text("Guardar y salir") }
                        }
                        TextButton(onClick = {
                            state.confirmExit = false
                            exitApp()
                        }) { Text(if (modified) "Salir sin guardar" else "Salir") }
                    },
                    maxWidth = 480,
                ) {
                    Text(
                        if (changedDocs.size == 1) "${changedDocs[0].name} tiene cambios sin guardar. Si sales sin guardar, se perderán."
                        else if (modified) "${changedDocs.size} documentos tienen cambios sin guardar: ${changedDocs.joinToString { it.name }}. Si sales sin guardar, se perderán."
                        else "Se cerrará la app.",
                    )
                }
            }
            state.confirmDiscard?.let { next ->
                MovableDialog(
                    title = "¿Guardar los cambios?",
                    onDismiss = { state.confirmDiscard = null },
                    onConfirm = {
                        state.confirmDiscard = null
                        state.save(then = next)
                    },
                    buttons = {
                        TextButton(onClick = { state.confirmDiscard = null }) { Text("Cancelar") }
                        TextButton(onClick = {
                            state.confirmDiscard = null
                            next()
                        }) { Text("No guardar") }
                        TextButton(onClick = {
                            state.confirmDiscard = null
                            state.save(then = next)
                        }) { Text("Guardar") }
                    },
                    maxWidth = 460,
                ) { Text("¿Quieres guardar los cambios de ${state.doc?.name}?") }
            }
            com.procesadortexto.shared.ui.DraggedTab(tabDrag)
            // Paneles fijados con el pin (Ocram, 2026-12-18): encima de todo, dentro de la ventana.
            panelHost.Panels()
        }
        }
    }
}

/** Mensajes, errores de configuración y avisos del documento: plegables, para no quitar sitio a las páginas. */
@Composable
private fun Banners(state: AppState) {
    // Los avisos se van solos al cabo de unos segundos (Opciones); los errores se quedan hasta cerrarlos.
    val seconds = state.ui.noticeSeconds
    // Lo que queda (de 1 a 0) antes de que se vaya el aviso: el disco junto al ✕ se va vaciando.
    val left = remember { androidx.compose.animation.core.Animatable(1f) }
    val timed = state.message != null && !state.messageIsError && seconds > 0f
    LaunchedEffect(state.messageId, seconds) {
        left.snapTo(1f)
        if (timed) {
            left.animateTo(0f, androidx.compose.animation.core.tween((seconds * 1000).toInt(), easing = androidx.compose.animation.core.LinearEasing))
            state.show(null)
        }
    }
    state.message?.let {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // Un aviso largo se ve entero desplazándolo con el dedo o la rueda, y se puede seleccionar para copiarlo.
            Box(
                Modifier.weight(1f)
                    .heightIn(max = 110.dp)
                    .verticalScroll(androidx.compose.foundation.rememberScrollState()),
            ) {
                val link = state.messageLink
                val links = state.messageLinks
                if (links.isNotEmpty()) {
                    Column {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        for ((label, action) in links) Text(
                            label,
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                            modifier = Modifier.clickable { action() },
                        )
                    }
                } else if (link != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            link.first,
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                            modifier = Modifier.clickable { link.second() },
                        )
                        // Icono de carpeta: abre en el explorador la carpeta del archivo (RF-049, Ocram 2026-12-18).
                        state.messageFolder?.let { openFolder ->
                            Box(
                                Modifier.padding(start = 8.dp).clickable { openFolder() }.padding(2.dp),
                            ) { com.procesadortexto.shared.ui.FlatIcon("abrir", 20.dp) }
                        }
                    }
                } else androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(
                        it,
                        color = if (state.messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (timed) {
                val color = MaterialTheme.colorScheme.primary
                androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
                    // Disco que se vacía: el trozo que falta, sobre un círculo transparente con borde.
                    drawCircle(color.copy(alpha = 0.35f), style = Stroke(1.dp.toPx()))
                    drawArc(color.copy(alpha = 0.7f), startAngle = -90f, sweepAngle = 360f * left.value, useCenter = true)
                }
            }
            TextButton(onClick = { state.show(null) }) { Text("✕", maxLines = 1) }
        }
    }
    // Errores de configuración y avisos del documento: se pueden cerrar con ✕ (vuelven si cambian).
    val errors = state.config.errors
    var errorsClosed by remember(state.config) { mutableStateOf(false) }
    if (errors.isNotEmpty() && !errorsClosed) {
        Fold(
            summary = "⚠ ${errors.size} error(es) en la configuración: ${errors.first()}",
            lines = errors + "Carpeta: ${state.config.location}",
            open = state.configErrorsOpen,
            onToggle = { state.configErrorsOpen = !state.configErrorsOpen },
            onClose = { errorsClosed = true },
        )
    }
    var warningsOpen by remember(state.doc) { mutableStateOf(false) }
    var warningsClosed by remember(state.doc) { mutableStateOf(false) }
    state.doc?.warnings?.takeIf { it.isNotEmpty() && !warningsClosed }?.let { warnings ->
        Fold("⚠ ${warnings.size} aviso(s): ${warnings.first()}", warnings, warningsOpen, { warningsOpen = !warningsOpen }) { warningsClosed = true }
    }
}

@Composable
private fun Fold(summary: String, lines: List<String>, open: Boolean, onToggle: () -> Unit, onClose: () -> Unit) = Themed(ThemePart.WARNINGS) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onToggle) { Text(if (open) "Ocultar" else "Ver", maxLines = 1, softWrap = false) }
            TextButton(onClick = onClose) { Text("✕", maxLines = 1) }
        }
        if (open) for (l in lines) Text("• $l", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun DocumentArea(state: AppState, modifier: Modifier) {
    val guideText = rememberTextMeasurer()
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var caretOn by remember { mutableStateOf(true) }
    val density = LocalDensity.current

    LaunchedEffect(state.focusRequests) {
        // Al abrirse, el documento puede no estar colocado aún: se insiste unos fotogramas.
        repeat(20) {
            if (state.findOpen && it > 0 || runCatching { focus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { }
        }
    }
    // Cursor parpadeante, como en Word; se reinicia al moverlo.
    LaunchedEffect(state.version, focused) {
        caretOn = true
        while (focused) {
            delay(530)
            caretOn = !caretOn
        }
    }
    // El cursor siempre a la vista.
    LaunchedEffect(state.version) {
        if (state.consumeKeepView()) return@LaunchedEffect
        val e = state.editor ?: return@LaunchedEffect
        val placed = state.caretMap?.find(e.selection.focus) ?: return@LaunchedEffect
        val pxPerPt = state.zoom * PT_TO_DP * density.density
        val info = state.listState.layoutInfo
        val top = placed.line.top * pxPerPt
        val bottom = (placed.line.top + placed.line.height) * pxPerPt
        val item = info.visibleItemsInfo.firstOrNull { it.index == placed.page }
        val margin = 24f * density.density
        if (item != null) {
            val y1 = item.offset + top
            val y2 = item.offset + bottom
            if (y1 < info.viewportStartOffset) {
                state.listState.scrollBy(y1 - info.viewportStartOffset - margin)
            } else if (y2 > info.viewportEndOffset) {
                state.listState.scrollBy(y2 - info.viewportEndOffset + margin)
            }
        } else if (info.viewportSize.height > 0) {
            state.listState.scrollToItem(placed.page, (top - info.viewportSize.height / 2).roundToInt().coerceAtLeast(0))
        }
        // Con el panel a un lado de una ventana estrecha, la coincidencia puede quedar fuera por la izquierda o la derecha (RF-013).
        val scroll = (state.doc ?: return@LaunchedEffect).horizontalScroll
        if (!state.findOpen || e.selection.isCollapsed || scroll.maxValue <= 0) return@LaunchedEffect
        val rects = state.caretMap?.selectionRects(placed.page, e.selection)?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        val viewport = state.viewportWidth * density.density
        val pageLeft = (viewport + scroll.maxValue - (e.pages.getOrNull(placed.page)?.width ?: return@LaunchedEffect) * pxPerPt) / 2
        val left = pageLeft + rects.minOf { it[0] } * pxPerPt
        val right = pageLeft + rects.maxOf { it[0] + it[2] } * pxPerPt
        if (left < scroll.value || right > scroll.value + viewport) scroll.scrollTo(((left + right - viewport) / 2).roundToInt().coerceIn(0, scroll.maxValue))
    }

    BoxWithConstraints(modifier) {
        LaunchedEffect(maxWidth, maxHeight) {
            state.viewportWidth = maxWidth.value
            state.viewportHeight = maxHeight.value
            // Al poner, quitar o repartir la vista doble, las páginas se ajustan al ancho que les queda.
            if (state.refitOnResize) {
                state.refitOnResize = false
                state.zoom = minOf(1.5f, fitWidthZoom(state.editor?.pages?.firstOrNull(), state.viewportWidth))
            }
        }
        val doc = state.doc
        if (doc == null) Themed(ThemePart.HOME) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (state.busy) "Abriendo…" else "Crea un documento nuevo o abre un .docx para verlo y editarlo como en Word.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Row(Modifier.padding(top = 16.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(enabled = !state.busy, onClick = { state.run("nuevo") }) { Text("Documento en blanco", maxLines = 1, softWrap = false) }
                    OutlinedButton(enabled = !state.busy, onClick = { state.run("abrir") }) { Text("Abrir .docx…", maxLines = 1, softWrap = false) }
                }
                // Documentos recientes (RF-040), con su ubicación y la fecha.
                val recents = remember(state, state.recentsVersion) { state.recentDocuments() }
                if (recents.isNotEmpty()) {
                    Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(top = 24.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recientes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        // Papelera: borra toda la lista (con confirmación).
                        HintBox("Borrar la lista de recientes") {
                            TextButton(onClick = { state.confirmClearRecents = true }) {
                                com.procesadortexto.shared.ui.FlatIcon("papelera", 20.dp)
                            }
                        }
                    }
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.widthIn(max = 640.dp).heightIn(max = 360.dp)) {
                        items(recents.size) { k ->
                            val r = recents[k]
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).clickable(enabled = !state.busy) { state.openRecent(r) }.padding(vertical = 6.dp, horizontal = 8.dp)) {
                                    Text(r.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, softWrap = false)
                                    Text(
                                        listOf(r.place, com.procesadortexto.shared.formatDateTime(r.time)).filter { it.isNotEmpty() }.joinToString("  ·  "),
                                        style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                // La x quita este documento de la lista, sin preguntar.
                                HintBox("Quitar de la lista") {
                                    TextButton(onClick = { state.removeRecent(r) }) { Text("✕") }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val e = doc.editor
            @Suppress("UNUSED_VARIABLE") val v = state.version
            val hScroll = doc.horizontalScroll
            val dropTarget = remember(state) {
                object : DragAndDropTarget {
                    override fun onDrop(event: DragAndDropEvent): Boolean {
                        val images = state.files.droppedImages(event)
                        state.insertImages(images)
                        return images.isNotEmpty()
                    }
                }
            }
            val rulerShift = if (state.ui.ruler) RULER_HEIGHT_DP else 0f
            Column(Modifier.fillMaxSize()) {
            if (state.ui.ruler) RulerBar(state, hScroll, state.viewportWidth)
            DocumentView(
                pages = e.pages,
                zoom = state.zoom,
                onZoomChange = { state.zoom = it },
                listState = state.listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .drawWithContent {
                        drawContent()
                        // Guía de la regla (RF-054): línea de puntos de arriba abajo mientras se arrastra.
                        state.rulerGuide?.let { x ->
                            drawLine(
                                Color(0xFF555555), Offset(x, 0f), Offset(x, size.height), 1f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 3f)),
                            )
                            // Medida con su unidad, como una etiqueta junto a la guía.
                            state.rulerGuideLabel?.let { label ->
                                val density = this.density
                                val t = guideText.measure(label, TextStyle(fontSize = 13.sp, color = Color.White))
                                val pad = 6f * density
                                val w = t.size.width + 2 * pad
                                val left = (x + 8f * density).coerceAtMost(size.width - w).coerceAtLeast(0f)
                                drawRoundRect(Color(0xE0303030), Offset(left, 6f * density), Size(w, t.size.height + pad), CornerRadius(4f * density))
                                drawText(t, topLeft = Offset(left + pad, 6f * density + pad / 2))
                            }
                        }
                    }
                    // Soltar imágenes arrastradas desde otra app (pantalla dividida o escritorio, RF-012).
                    .dragAndDropTarget(shouldStartDragAndDrop = { state.files.acceptsDrop(it) }, target = dropTarget)
                    .onKeyEvent { state.onDocumentKey(it) }
                    .focusRequester(focus)
                    .onFocusChanged { focused = it.isFocused }
                    .softKeyboardInput(state.ui.touchMode && focused && !e.readOnly, state.keyboardRequests, state.softKeyboard)
                    .focusable(),
                overlay = Overlay(
                    // Mientras se escribe una ecuación, el cursor es el de dentro de la ecuación.
                    state.caretMap, if (state.equationEdit != null) null else e.selection, caretOn && focused && state.equationEdit == null,
                    marks = if (state.showMarks && e.story == null) { page -> FormattingMarks.forPage(e, page) } else null,
                    cellSelection = e.selectedCellParagraphs(),
                    tableHandle = state.handleTable(),
                    highlights = state.findMatches(),
                    proofMarks = state.proofMarks(),
                    story = e.story,
                    notesStory = e.editingNotes,
                    storyPage = e.storyPage,
                    imageFrame = state.selectedImageItem()?.takeIf { e.story == null }?.let { (p, it) -> ImageFrame(p, it.x, it.y, it.width, it.height, it.rotation) },
                    imagePreview = state.imageResizePreview,
                    dropCaret = state.imageDropCaret,
                    equationFrame = state.editingEquationFrame(),
                    equationCaret = state.equationCaret()?.let { (c, sel) -> EquationCaret(c, sel, caretOn && focused) },
                    touchHandles = state.ui.touchMode && state.equationEdit == null,
                    cropFull = if (state.cropMode) state.selectedImageItem()?.let { (p, it) -> state.uncroppedFrame(p, it) } else null,
                    pointerIcon = state.hoverImage?.let { (hx, hy) -> com.procesadortexto.shared.imagePointerIcon(hx, hy) }
                        ?: PointerIcon.Default.takeIf { state.hoverOnImage } ?: when (state.hoverZone) {
                        is TableZone.Handle -> PointerIcon.Hand
                        is TableZone.Row, is TableZone.Column -> PointerIcon.Default
                        null -> PointerIcon.Text
                    },
                ),
                onPointer = {
                    runCatching { focus.requestFocus() }
                    state.onPointer(it)
                    state.askKeyboard(it)
                },
                capturesTouch = state::capturesTouch,
                touchMode = state.ui.touchMode,
                controls = state.ui.controls,
                hScroll = hScroll,
                verticalScrollbar = state.ui.verticalScrollbar,
                horizontalScrollbar = state.ui.horizontalScrollbar,
            )
            }
            // Menú contextual (clic derecho), como en Word.
            state.contextMenuAt?.let { (x, y) ->
                Box(Modifier.offset(x.dp, (y + rulerShift).dp).size(1.dp)) {
                    DropdownMenu(expanded = true, onDismissRequest = { state.contextMenuAt = null }) {
                        // Revisor (RF-034): sugerencias del fallo bajo el cursor, arriba del todo como en Word.
                        state.proofIssueAtCursor()?.let { (para, issue) ->
                            Text(issue.message, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                            val fixes = remember(issue) { state.proofreader.fixesFor(issue) }
                            if (fixes.isEmpty() && issue.spelling) {
                                DropdownMenuItem(text = { Text("(sin sugerencias)") }, enabled = false, onClick = {})
                            }
                            for (fix in fixes) {
                                DropdownMenuItem(
                                    text = { Text(fix.label, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1, softWrap = false) },
                                    // Las del diccionario personal llevan su marca (Ocram, 2026-12-13).
                                    trailingIcon = if (fix.personal) {
                                        { Text("diccionario personal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                                    } else null,
                                    onClick = { state.applyProofFix(para, fix) },
                                )
                            }
                            DropdownMenuItem(text = { Text("Omitir") }, onClick = { state.ignoreProof(issue) })
                            if (issue.spelling) DropdownMenuItem(text = { Text("Agregar al diccionario") }, leadingIcon = { com.procesadortexto.shared.ui.MenuIcon(state, "diccionarioPersonal", 20.dp) }, onClick = { state.addToDictionary(issue.word) })
                            HorizontalDivider()
                        }
                        val onLink = state.handlers["abrirVinculo"]?.enabled?.invoke() == true
                        // Arriba las opciones de siempre; debajo de una línea, las del objeto (Ocram, 2026-12-11).
                        val general = listOf("cortar" to "Cortar", "copiar" to "Copiar", "pegar" to "Pegar", "pegadoEspecial" to "Pegado especial") +
                            if (onLink) emptyList() else listOf("hipervinculo" to "Vínculo…")
                        // Clic derecho en el índice: actualizarlo, como "Actualizar campo" de Word (RF-018).
                        val onToc = state.editor?.let { e -> e.isInTableOfContents(e.selection.focus.paragraph) } == true
                        val onImage = state.editor?.selectedImage() != null
                        val onShape = onImage && state.editor?.shapeSelected() == true
                        val onEquation = state.editor?.selectedEquation() != null
                        val specific =
                            (if (onLink) listOf("hipervinculo" to "Modificar hipervínculo…", "abrirVinculo" to "Abrir hipervínculo", "quitarVinculo" to "Quitar hipervínculo") else emptyList()) +
                            (if (onEquation) listOf("ecuacion" to "Editar ecuación…") else emptyList()) +
                            (if (onToc) listOf("actualizarIndice" to "Actualizar índice") else emptyList()) +
                            (if (!onToc && state.editor?.inUpdatableField() == true) listOf("actualizarCampos" to "Actualizar campo") else emptyList()) +
                            // Editar títulos y referencias cruzadas con el clic derecho (Ocram, 2026-12-14).
                            (if (state.editor?.crossRefAt() != null) listOf("modificarReferencia" to "Modificar referencia cruzada…") else emptyList()) +
                            (if (state.editor?.captionAt() != null) listOf("modificarTitulo" to "Modificar título…") else emptyList()) +
                            // Insertar título también desde el clic derecho, como en Word (Ocram, 2026-12-14),
                            // pero solo con una imagen seleccionada o en una tabla (Ocram, 2026-12-18).
                            (if (state.editor?.story == null && (onImage || state.editor?.inTable() == true)) listOf("insertarTitulo" to "Insertar título…") else emptyList()) +
                            // Una forma de Word (DOCX-013): su contorno y su relleno; no se recorta.
                            (if (onImage && onShape) listOf("ajusteTexto" to "Ajustar texto", "bordeImagen" to "Contorno de forma…", "rellenoForma" to "Relleno de forma")
                            else if (onImage) listOf("ajusteTexto" to "Ajustar texto", "bordeImagen" to "Borde de imagen…", "recortar" to "Recortar") else emptyList())
                        val allItems = general + (if (specific.isNotEmpty()) listOf(MENU_SEPARATOR to "") else emptyList()) + specific
                        // Submenú abierto: con el ratón, el del elemento que tiene el puntero encima (como en Word); con el dedo, al tocarlo.
                        var openSub by remember { mutableStateOf<String?>(null) }
                        for ((id, label) in allItems) {
                            if (id == MENU_SEPARATOR) {
                                HorizontalDivider()
                                continue
                            }
                            val shortcut = state.config.shortcuts.label(id)
                            val handler = state.handlers[id]
                            val sub = handler?.menu
                            val hover = remember { MutableInteractionSource() }
                            val hovered by hover.collectIsHoveredAsState()
                            LaunchedEffect(hovered) { if (hovered) openSub = if (sub != null) id else null }
                            if (sub != null) {
                                Box {
                                    DropdownMenuItem(
                                        text = { Text("$label   ▸", maxLines = 1, softWrap = false) },
                                        leadingIcon = { com.procesadortexto.shared.ui.MenuIcon(state, id, 20.dp) },
                                        enabled = handler.enabled(),
                                        onClick = { openSub = id },
                                        interactionSource = hover,
                                    )
                                    DropdownMenu(
                                        expanded = openSub == id,
                                        onDismissRequest = { if (openSub == id) openSub = null },
                                        offset = DpOffset(160.dp, (-40).dp),
                                        properties = androidx.compose.ui.window.PopupProperties(focusable = false),
                                    ) {
                                        for (o in sub()) {
                                            if (o.separatorBefore) HorizontalDivider()
                                            DropdownMenuItem(
                                                text = { Text((if (o.checked) "✓ " else "    ") + o.label, maxLines = 1, softWrap = false) },
                                                leadingIcon = o.swatch?.let { argb -> { Box(Modifier.size(16.dp).background(Color(argb)).border(1.dp, MaterialTheme.colorScheme.outline)) } },
                                                onClick = {
                                                    openSub = null
                                                    state.contextMenuAt = null
                                                    o.action()
                                                },
                                            )
                                        }
                                    }
                                }
                                continue
                            }
                            DropdownMenuItem(
                                text = { Text(label + (shortcut?.let { "    $it" } ?: ""), maxLines = 1, softWrap = false) },
                                leadingIcon = { com.procesadortexto.shared.ui.MenuIcon(state, id, 20.dp) },
                                enabled = handler?.enabled?.invoke() == true,
                                onClick = {
                                    state.contextMenuAt = null
                                    state.run(id)
                                },
                                interactionSource = hover,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Marca de la línea que separa, en el menú del clic derecho, las opciones de siempre de las del objeto. */
private const val MENU_SEPARATOR = "__separador__"

/**
 * Barra inferior: página y palabras (RF-035), revisión y zoom (RF-036), en el orden elegido en Opciones y
 * en una sola línea que se desplaza si no cabe.
 */
@Composable
private fun StatusBar(state: AppState) {
    val (start, end) = statusParts(state)
    // La barra de abajo se desliza entera, y solo si no cabe en la ventana (Ocram, 2026-12-15).
    // El botón ☰ se queda fijo al principio o al final, tras una línea, sin deslizarse con lo demás (RF-063).
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface), verticalAlignment = Alignment.CenterVertically) {
        val atEnd = state.ui.menuAtEnd
        if (!atEnd) {
            com.procesadortexto.shared.ui.MenuButton(state, Modifier.padding(start = 6.dp))
            com.procesadortexto.shared.ui.BarDivider(24.dp)
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val full = maxWidth
            Row(
                modifier = Modifier.mouseScroll().widthIn(min = full).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                for (part in listOf(start, end)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (item in part) StatusPart(state, item, vertical = false)
                }
            }
        }
        if (atEnd) {
            com.procesadortexto.shared.ui.BarDivider(24.dp)
            com.procesadortexto.shared.ui.MenuButton(state, Modifier.padding(end = 6.dp))
        }
    }
}

/**
 * La barra inferior puesta a un lado (RF-061): lo mismo, de arriba abajo. El botón ☰ se queda fijo
 * arriba o abajo, y el deslizador del zoom va en vertical.
 */
@Composable
private fun VerticalStatusBar(state: AppState) {
    val (start, end) = statusParts(state)
    Column(
        Modifier.fillMaxHeight().width((state.ui.statusTextSize * 7f).dp).background(MaterialTheme.colorScheme.surface),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val atEnd = state.ui.menuAtEnd
        if (!atEnd) {
            com.procesadortexto.shared.ui.MenuButton(state)
            com.procesadortexto.shared.ui.BarLine()
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val full = maxHeight
            Column(
                Modifier.mouseScroll(vertical = true).heightIn(min = full).fillMaxWidth().padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                for (part in listOf(start, end)) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    for (item in part) StatusPart(
                        state,
                        // En vertical, el máximo del deslizador queda arriba: acercar y alejar cambian de sitio.
                        when (item) {
                            StatusItem.ZOOM_IN -> StatusItem.ZOOM_OUT
                            StatusItem.ZOOM_OUT -> StatusItem.ZOOM_IN
                            else -> item
                        },
                        vertical = true,
                    )
                }
            }
        }
        if (atEnd) {
            com.procesadortexto.shared.ui.BarLine()
            com.procesadortexto.shared.ui.MenuButton(state)
        }
    }
}

/** Lo que va al principio y al final de la barra inferior; sin nada antes del hueco, todo va al final. */
private fun statusParts(state: AppState): Pair<List<StatusItem>, List<StatusItem>> {
    val order = state.ui.statusOrder
    val gap = order.indexOf(StatusItem.SPACE)
    return order.take(gap) to order.drop(gap + 1)
}

/** Un botón o un texto de la barra inferior. */
@Composable
private fun StatusPart(state: AppState, item: StatusItem, vertical: Boolean) {
    val currentPage by remember { derivedStateOf { state.listState.firstVisibleItemIndex + 1 } }
    @Suppress("UNUSED_VARIABLE") val v = state.version
    val hasDoc = state.doc != null
    val fs = state.ui.statusTextSize.sp

    @Composable
    fun label(text: String, onClick: (() -> Unit)? = null) = Text(
        text, fontSize = fs, softWrap = vertical, maxLines = if (vertical) Int.MAX_VALUE else 1,
        textAlign = if (vertical) androidx.compose.ui.text.style.TextAlign.Center else null,
        modifier = Modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = if (vertical) 0.dp else 4.dp, vertical = if (vertical) 3.dp else 0.dp),
    )

    @Composable
    fun button(text: String, onClick: () -> Unit) = TextButton(onClick = onClick) { Text(text, fontSize = fs, maxLines = 1, softWrap = false) }
    val proofing = hasDoc && !state.viewing && (state.ui.spellCheck || state.ui.grammarCheck)
    when (item) {
        StatusItem.PAGE -> label(if (state.viewing) "Modo visualización" else state.pageText(currentPage))
        StatusItem.WORDS -> if (!state.viewing) state.wordsText().let { if (it.isNotEmpty()) label(it) }
        // Como en Word: el idioma abre el cuadro Idioma; el número lleva al siguiente fallo (RF-034).
        StatusItem.LANGUAGE -> if (proofing) label(com.procesadortexto.shared.editing.ProofLanguages.name(state.ui.proofLanguage)) { state.proofLanguageDialog = true }
        StatusItem.ISSUES -> if (proofing) {
            val n = state.proofIssues().size
            if (n > 0) label("$n por revisar") { state.nextProofIssue() } else label("✓")
        }
        StatusItem.SPACE -> {}
        StatusItem.FULL_PAGE -> StatusCommand(state, "paginaCompleta", hasDoc && !state.viewing)
        StatusItem.PAGE_WIDTH -> StatusCommand(state, "anchoPagina", hasDoc && !state.viewing)
        StatusItem.ZOOM_OUT -> button("−") { state.shownZoom = (state.shownZoom / 1.1f).coerceIn(MIN_ZOOM, MAX_ZOOM) }
        StatusItem.ZOOM_IN -> button("+") { state.shownZoom = (state.shownZoom * 1.1f).coerceIn(MIN_ZOOM, MAX_ZOOM) }
        StatusItem.ZOOM_VALUE -> button("${(state.shownZoom * 100).roundToInt()} %") { state.run("zoom100") }
        StatusItem.ZOOM_SLIDER -> Slider(
            value = state.shownZoom,
            onValueChange = { state.shownZoom = it },
            valueRange = MIN_ZOOM..MAX_ZOOM,
            // El deslizador de Material es horizontal: en vertical se gira para que el máximo quede arriba.
            modifier = if (!vertical) Modifier.width(160.dp) else Modifier.layout { measurable, _ ->
                val p = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(140.dp.roundToPx(), 40.dp.roundToPx()))
                layout(p.height, p.width) {
                    p.placeWithLayer((p.height - p.width) / 2, (p.width - p.height) / 2) { rotationZ = -90f }
                }
            },
        )
    }
}

/** Botón de la barra inferior: icono, texto o los dos, como los de la cinta (RF-061). */
@Composable
private fun StatusCommand(state: AppState, command: String, enabled: Boolean) {
    val label = com.procesadortexto.shared.commands.CommandCatalog.info(command)?.label ?: command
    val mode = state.ui.buttonMode
    val fs = state.ui.statusTextSize
    HintBox(label) {
        TextButton(enabled = enabled, onClick = { state.run(command) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 2.dp)) {
            // Con icono y texto, el texto va debajo (Ocram, 2026-12-23).
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (mode != "texto") Box(Modifier.alpha(if (enabled) 1f else 0.38f)) { com.procesadortexto.shared.ui.MenuIcon(state, command, (fs * 1.4f).dp) }
                if (mode != "icono") Text(label, fontSize = fs.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Fuente de la interfaz elegida en interfaz.json (RF-046). */
@Composable
internal fun rememberUiFont(name: String): FontFamily {
    if (name.equals("Sistema", ignoreCase = true)) return FontFamily.Default
    val prefix = name.trim().lowercase().replace(' ', '_')
    val res = Res.allFontResources
    val regular = res["${prefix}_regular"] ?: return FontFamily.Default
    val fonts = listOfNotNull(
        Font(regular, FontWeight.Normal, FontStyle.Normal),
        res["${prefix}_bold"]?.let { Font(it, FontWeight.Bold, FontStyle.Normal) },
        res["${prefix}_italic"]?.let { Font(it, FontWeight.Normal, FontStyle.Italic) },
        res["${prefix}_bold_italic"]?.let { Font(it, FontWeight.Bold, FontStyle.Italic) },
    )
    return remember(prefix) { FontFamily(fonts) }
}

/** "informe.docx" → "informe (copia).docx" */
internal fun suggestedCopyName(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0) name.substring(0, dot) + " (copia)" + name.substring(dot) else "$name (copia).docx"
}

/** Cada cuánto se hace la copia de recuperación (RF-004: se pierden como mucho 30 s). */
private const val AUTOSAVE_MS = 30_000L

/** Cuánto espera la limpieza del historial (RF-032) para no competir con el arranque. */
private const val HISTORY_CLEANUP_MS = 10_000L


/** Tooltip al pasar el ratón (o mantener pulsado), como los de la cinta. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HintBox(text: String, content: @Composable () -> Unit) {
    androidx.compose.material3.TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { HintBubble { Text(text) } },
        state = androidx.compose.material3.rememberTooltipState(),
    ) { content() }
}
