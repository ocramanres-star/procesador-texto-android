package com.procesadortexto.shared.ui

import androidx.compose.ui.semantics.selected
import com.procesadortexto.shared.config.PartColor
import com.procesadortexto.shared.config.ThemePart
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.procesadortexto.shared.commands.CommandCatalog
import com.procesadortexto.shared.commands.CommandHandler
import com.procesadortexto.shared.config.ButtonPlace
import com.procesadortexto.shared.config.RibbonConfig
import com.procesadortexto.shared.config.ShortcutConfig
import com.procesadortexto.shared.config.TextSide
import com.procesadortexto.shared.config.UiConfig

/**
 * Cinta de pestañas como la de Word (RF-015, RF-016), construida desde cinta.json: cada
 * botón solo nombra un comando (RNF-012). Los grupos van en una sola línea con desplazamiento,
 * para que no se descoloque con la letra grande del sistema ni en vertical
 * (RF-046, RF-050). Los comandos de fases posteriores se ven atenuados.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Ribbon(
    ribbon: RibbonConfig,
    shortcuts: ShortcutConfig,
    ui: UiConfig,
    font: FontFamily,
    handlers: Map<String, CommandHandler>,
    version: Int,
    title: String,
    onCommand: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Contextos activos ("tabla"): sus pestañas se muestran, como la pestaña Tabla de Word (RF-011). */
    contexts: Set<String> = emptySet(),
    /** Imágenes de la carpeta iconos/ (RF-061). */
    iconFiles: Map<String, ByteArray> = emptyMap(),
    /** Menú de cada herramienta (clic derecho o pulsación larga): icono y atajo (RF-061). */
    customizer: ButtonCustomizer? = null,
    /** Pestaña elegida: fuera de aquí para que sea la misma en la cinta fija y en la que sale con el ratón (RF-063). */
    selectedTab: MutableState<String?> = remember { mutableStateOf(null) },
    /** Qué partes se ven (RF-063): la barra de arriba y la de herramientas. */
    showTop: Boolean = true,
    showTools: Boolean = true,
    /** Clic en una pestaña (con la barra de herramientas oculta, la enseña). */
    onTab: () -> Unit = {},
    /** A un lado de la ventana: los botones, las pestañas y los grupos van de arriba abajo (RF-061). */
    vertical: Boolean = false,
) {
    val tabs = ribbon.tabs.filter { it.context == null || it.context in contexts }
    var selected = tabs.indexOfFirst { it.name == selectedTab.value }
    if (selected < 0) {
        // La pestaña elegida era de contexto y ya no se ve (el cursor salió de la tabla): Inicio.
        selected = tabs.indexOfFirst { it.name == "Inicio" }.let { if (it >= 0) it else 1.coerceAtMost(tabs.size - 1) }
    }
    // Cada barra, con su fuente y sus tamaños (Ocram, 2026-12-24).
    @Composable
    fun barFont(name: String) = if (name.isBlank()) font else com.procesadortexto.shared.rememberUiFont(name)

    fun height(size: Float) = if (ui.touchMode) maxOf(size, 48f) else size
    val theme = LocalAppTheme.current
    val topPlain = TextStyle(fontFamily = barFont(ui.topFont), fontSize = ui.topTextSize.sp)
    val textStyle = partTextStyle(ThemePart.TOP_BAR, topPlain)
    val activeStyle = partTextStyle(ThemePart.ACTIVE_TAB, topPlain)
    val topHeight = height(ui.topButtonSize)
    val quickLook = ButtonLook(ui.quickMode, ui.topTextSide, ui.topIconSize, topHeight, textStyle, topPlain, theme.of(ThemePart.TOP_BAR, PartColor.TEXT), theme.of(ThemePart.TOP_BAR, PartColor.ICON), theme.of(ThemePart.TOP_BAR, PartColor.SELECTION))
    val tabLook = ButtonLook(ui.tabMode, ui.topTextSide, ui.topIconSize, topHeight, textStyle, topPlain, theme.of(ThemePart.TOP_BAR, PartColor.TEXT), theme.of(ThemePart.TOP_BAR, PartColor.ICON), theme.of(ThemePart.TOP_BAR, PartColor.SELECTION))
    val toolPlain = TextStyle(fontFamily = barFont(ui.toolFont), fontSize = ui.textSize.sp)
    val toolLook = ButtonLook(
        ui.buttonMode, ui.textSide, ui.iconSize, height(ui.buttonSize), partTextStyle(ThemePart.TOOLS, toolPlain), toolPlain,
        theme.of(ThemePart.TOOLS, PartColor.TEXT), theme.of(ThemePart.TOOLS, PartColor.ICON), theme.of(ThemePart.TOOLS, PartColor.SELECTION),
    )
    val groupStyle = partTextStyle(ThemePart.GROUP_NAMES, TextStyle(fontFamily = barFont(ui.groupFont), fontSize = ui.groupNameSize.sp))
    val topBack = theme.of(ThemePart.TOP_BAR, PartColor.BACKGROUND)
    val toolBack = theme.of(ThemePart.TOOLS, PartColor.BACKGROUND)
    val activeBack = theme.of(ThemePart.ACTIVE_TAB, PartColor.BACKGROUND)
    val activeColor = theme.of(ThemePart.ACTIVE_TAB, PartColor.TEXT)
    @Composable
    fun quickButtons() {
        ribbon.quickAccess.forEachIndexed { i, id ->
            RibbonButton(id, handlers[id], shortcuts, quickLook, version, onCommand, ribbon.icons, iconFiles, customizer, ButtonPlace.quick(i), vertical, compact = true)
        }
    }

    @Composable
    fun tabNames() {
        tabs.forEachIndexed { i, tab ->
            TabButton(tab.name, i == selected, if (i == selected) activeStyle else textStyle, if (i == selected) activeColor else tabLook.text, if (i == selected) activeBack else Color.Transparent, tabLook, ribbon.icons, iconFiles, customizer, vertical, ui.touchMode) {
                selectedTab.value = tab.name
                onTab()
            }
        }
        // Dentro de una ecuación (RF-021): junto a la última pestaña, abrir o cerrar los símbolos de ecuación.
        if ("ecuacion" in contexts && handlers["panelSimbolos"] != null) {
            val on = version.let { handlers["panelSimbolos"]?.checked?.invoke() == true }
            val tint = if (on) activeColor else tabLook.text
            Row(
                Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onCommand("panelSimbolos") }
                    .background(if (on) activeBack else Color.Transparent)
                    .padding(horizontal = 10.dp, vertical = if (ui.tabMode == "iconoTexto") 2.dp else if (ui.touchMode) 12.dp else 6.dp)
                    .semantics { contentDescription = if (on) "Cerrar los símbolos de ecuación" else "Abrir los símbolos de ecuación" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconAndText(
                    ui.topTextSide,
                    if (ui.tabMode == "texto") null else ({ FlatIcon("panelSimbolos", ui.topIconSize.dp, color = tint) }),
                    if (ui.tabMode == "icono") null else ({
                        Text("Símbolos", style = if (on) activeStyle else textStyle, color = tint, maxLines = 1, softWrap = false)
                    }),
                )
            }
        }
    }

    @Composable
    fun documentName(modifier: Modifier) = Text(
        title,
        style = partTextStyle(ThemePart.DOCUMENT_NAME, topPlain),
        color = theme.of(ThemePart.DOCUMENT_NAME, PartColor.TEXT),
        maxLines = if (vertical) 3 else 1,
        softWrap = vertical,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )

    // Fijo al final de la barra: pantalla completa sí o no (RF-060).
    @Composable
    fun fullScreen() {
        if (handlers["pantallaCompleta"] != null) FullScreenButton(
            on = version.let { handlers["pantallaCompleta"]?.checked?.invoke() == true },
            size = if (ui.touchMode) 40.dp else 28.dp,
            color = quickLook.icon,
        ) { onCommand("pantallaCompleta") }
    }

    /** Botones de un grupo, repartidos en líneas por igual y ocupando todo su sitio (Ocram, 2026-12-24). */
    @Composable
    fun groupButtons(tabIndex: Int, groupIndex: Int, commands: List<String>, modifier: Modifier) {
        val lines = ui.toolLines(commands.size, vertical)
        // En una sola columna, con el texto al lado del icono, los iconos quedan alineados.
        val arrangement = when {
            !vertical || !toolLook.besideText || lines.any { it > 1 } -> Arrangement.SpaceEvenly
            toolLook.side == TextSide.RIGHT -> Arrangement.Start
            else -> Arrangement.End
        }
        Column(modifier, verticalArrangement = Arrangement.SpaceEvenly) {
            var first = 0
            for (n in lines) {
                val line = first until first + n
                first += n
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = arrangement) {
                    for (i in line) RibbonButton(
                        commands[i], handlers[commands[i]], shortcuts, toolLook, version, onCommand, ribbon.icons, iconFiles, customizer,
                        ButtonPlace(tabIndex, groupIndex, i), vertical,
                    )
                }
            }
        }
    }

    @Composable
    fun groupName(name: String) = Text(
        name,
        style = groupStyle,
        color = theme.of(ThemePart.GROUP_NAMES, PartColor.TEXT),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
    )

    // La barra mantiene su grueso aunque ningún grupo de la pestaña llegue a llenar las filas o columnas.
    val lineSize = if (toolLook.mode == "iconoTexto" && !toolLook.besideText) maxOf(toolLook.height, toolLook.iconSize * 1.15f + ui.textSize * 1.4f + 4f) else toolLook.height
    val thickness = when {
        ui.ribbonPerLine > 0 -> 0f
        vertical -> toolLook.height * ui.ribbonColumns
        else -> lineSize * ui.ribbonRows
    }
    val tab = tabs[selected]
    val tabIndex = ribbon.tabs.indexOf(tab)
    // Un grupo sin botones (recién creado en Opciones > Cinta) no se ve.
    val groups = tab.groups.withIndex().filter { it.value.commands.isNotEmpty() }
    if (vertical) {
        // Solo con iconos, la barra superior se queda en lo que ocupan: ahí no cabe el nombre del documento.
        val narrow = ui.tabMode == "icono" && ui.quickMode == "icono"
        val beside = if (tabLook.besideText || quickLook.besideText) ui.topIconSize + 6f else 0f
        val topWidth = if (narrow) topHeight + 16f else ui.topTextSize * 8.5f + beside
        Row(modifier.fillMaxHeight()) {
            if (showTop) Themed(ThemePart.TOP_BAR) { Column(Modifier.background(topBack).fillMaxHeight().width(topWidth.dp).padding(vertical = 4.dp)) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { quickButtons() }
                BarLine()
                Column(Modifier.weight(1f).fillMaxWidth().mouseScroll(vertical = true)) { tabNames() }
                // El nombre no se pulsa: va tras una línea y en un tono más suave (Ocram, 2026-12-23).
                BarLine()
                if (!narrow) documentName(Modifier.fillMaxWidth().padding(horizontal = 8.dp))
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)) { fullScreen() }
            } }
            if (showTools) Themed(ThemePart.TOOLS) { Column(
                Modifier.fillMaxHeight().widthIn(max = 280.dp).background(toolBack).mouseScroll(vertical = true).padding(horizontal = 2.dp, vertical = 4.dp)
                    .widthIn(min = thickness.dp).width(IntrinsicSize.Max),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                groups.forEachIndexed { k, (gi, group) ->
                    if (k > 0) BarLine()
                    groupButtons(tabIndex, gi, group.commands, Modifier.fillMaxWidth())
                    if (ui.groupNames) groupName(group.name)
                }
            } }
        }
        return
    }
    // La barra de arriba (barra rápida, pestañas y nombre) y la cinta de herramientas se deslizan
    // cada una por su cuenta, y solo si no caben en la ventana; el botón de pantalla completa se
    // queda fijo a la derecha (Ocram, 2026-12-15).
    Column(modifier.fillMaxWidth()) {
        if (showTop) Themed(ThemePart.TOP_BAR) { Row(Modifier.fillMaxWidth().background(topBack), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
                val full = maxWidth
                Row(
                    Modifier.mouseScroll().widthIn(min = full).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        quickButtons()
                        Box(Modifier.width(8.dp))
                        tabNames()
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // El nombre no se pulsa: va tras una línea vertical y en un tono más suave (Ocram, 2026-12-23).
                        BarDivider(ui.topTextSize.dp * 1.6f)
                        documentName(Modifier.widthIn(max = 220.dp).padding(horizontal = 8.dp))
                    }
                }
            }
            fullScreen()
        } }
        // Grupos de la pestaña elegida.
        if (showTools) Themed(ThemePart.TOOLS) { Row(
            Modifier.fillMaxWidth().background(toolBack).mouseScroll().padding(horizontal = 4.dp, vertical = 2.dp).heightIn(min = thickness.dp).height(IntrinsicSize.Max),
            verticalAlignment = Alignment.Top,
        ) {
            groups.forEachIndexed { k, (gi, group) ->
                if (k > 0) Box(Modifier.padding(horizontal = 4.dp).width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                Column(Modifier.fillMaxHeight().width(IntrinsicSize.Max), horizontalAlignment = Alignment.CenterHorizontally) {
                    groupButtons(tabIndex, gi, group.commands, Modifier.weight(1f).fillMaxWidth())
                    if (ui.groupNames) groupName(group.name)
                }
            }
        } }
    }
}

/** Línea horizontal que separa las partes de una barra vertical. */
@Composable
internal fun BarLine() {
    Box(Modifier.padding(vertical = 5.dp, horizontal = 4.dp).fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
}

/** Línea vertical que separa las partes de una barra. */
@Composable
internal fun BarDivider(height: androidx.compose.ui.unit.Dp) {
    Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(height).background(MaterialTheme.colorScheme.outline))
}

/** Cuatro esquinas: hacia fuera para entrar en pantalla completa, hacia dentro para salir. */
@Composable
private fun FullScreenButton(on: Boolean, size: androidx.compose.ui.unit.Dp, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.padding(start = 6.dp).size(size).clip(RoundedCornerShape(4.dp)).clickable(onClick = onClick)
            .semantics { contentDescription = if (on) "Salir de pantalla completa" else "Pantalla completa" },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(size * 0.5f)) {
            val w = this.size.width
            val k = w * 0.35f
            val stroke = maxOf(1.5f, w / 12f)
            for ((cx, cy) in listOf(0f to 0f, w to 0f, 0f to w, w to w)) {
                val sx = if (cx == 0f) 1f else -1f
                val sy = if (cy == 0f) 1f else -1f
                // Fuera: la esquina en el borde; dentro: la esquina hacia el centro.
                val px = if (on) cx + sx * k else cx
                val py = if (on) cy + sy * k else cy
                val hx = if (on) -sx else sx
                val hy = if (on) -sy else sy
                drawLine(color, androidx.compose.ui.geometry.Offset(px, py), androidx.compose.ui.geometry.Offset(px + hx * k, py), stroke)
                drawLine(color, androidx.compose.ui.geometry.Offset(px, py), androidx.compose.ui.geometry.Offset(px, py + hy * k), stroke)
            }
        }
    }
}

/**
 * Desplazamiento de la cinta (RF-053), horizontal o, puesta a un lado, [vertical]: con el dedo, con la rueda del ratón (sin
 * mover el documento) y manteniendo pulsado el botón central y arrastrando, sin que al soltar
 * se pulse ningún botón. Funciona igual con el modo táctil activado o no.
 */
@Composable
internal fun Modifier.mouseScroll(vertical: Boolean = false): Modifier {
    val state = rememberScrollState()
    return this
        .pointerInput(state, vertical) {
            awaitPointerEventScope {
                while (true) {
                    // Paso inicial: la cinta ve el ratón antes que sus botones.
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull() ?: continue
                    when {
                        event.type == PointerEventType.Scroll -> {
                            val d = change.scrollDelta
                            // Una muesca de la rueda mueve unos 60 dp, a izquierda o derecha.
                            val delta = (if (kotlin.math.abs(d.x) > kotlin.math.abs(d.y)) d.x else d.y) * 60.dp.toPx()
                            if (delta != 0f && state.maxValue > 0) {
                                state.dispatchRawDelta(delta)
                                event.changes.forEach { it.consume() }
                            }
                        }
                        event.type == PointerEventType.Press && event.buttons.isTertiaryPressed -> {
                            event.changes.forEach { it.consume() }
                            var last = change.position
                            while (true) {
                                val e = awaitPointerEvent(PointerEventPass.Initial)
                                val c = e.changes.firstOrNull { it.id == change.id } ?: break
                                state.dispatchRawDelta(if (vertical) last.y - c.position.y else last.x - c.position.x)
                                last = c.position
                                e.changes.forEach { it.consume() }
                                if (!e.buttons.isTertiaryPressed || !c.pressed) break
                            }
                        }
                    }
                }
            }
        }
        .then(if (vertical) Modifier.verticalScroll(state) else Modifier.horizontalScroll(state))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RibbonButton(
    id: String,
    handler: CommandHandler?,
    shortcuts: ShortcutConfig,
    look: ButtonLook,
    @Suppress("UNUSED_PARAMETER") version: Int,
    onCommand: (String) -> Unit,
    icons: Map<String, String>,
    iconFiles: Map<String, ByteArray>,
    customizer: ButtonCustomizer?,
    place: ButtonPlace,
    vertical: Boolean,
    compact: Boolean = false,
) {
    val textStyle = look.textStyle
    val info = CommandCatalog.info(id)
    val label = info?.label ?: id
    val shortcut = shortcuts.label(id)
    val available = handler != null
    val enabled = handler?.enabled?.invoke() ?: true
    val checked = handler?.checked?.invoke() == true
    val dynamicText = handler?.text?.invoke()
    val tooltip = buildString {
        append(label)
        if (dynamicText != null) append(": $dynamicText")
        if (shortcut != null) append(" ($shortcut)")
        if (!available) append(" · llegará en una fase posterior${info?.requirement?.let { " ($it)" } ?: ""}")
    }
    val colors = MaterialTheme.colorScheme
    val glyph = info?.glyph
    val menu = handler?.menu
    var menuOpen by remember { mutableStateOf(false) }
    var customizeOpen by remember { mutableStateOf(false) }
    val source = CommandIcons.resolve(id, icons, iconFiles.keys)
    val showIcon = look.mode != "texto" && source != IconSource.None
    val showLabel = look.mode != "icono" || source == IconSource.None
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { HintBubble { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        Box {
            Row(
                Modifier
                    // Sin texto a la vista, el lector de pantalla dice el nombre de la herramienta (RNF-010).
                    .then(if (showLabel) Modifier else Modifier.semantics { contentDescription = tooltip })
                    .heightIn(min = look.height.dp)
                    .widthIn(min = look.height.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .then(
                        if (customizer == null) Modifier.clickable(enabled = enabled) { if (menu != null) menuOpen = true else onCommand(id) }
                        else Modifier
                            .pointerInput(id) {
                                // Clic derecho: menú de la herramienta (RF-061).
                                awaitPointerEventScope {
                                    while (true) {
                                        val e = awaitPointerEvent(PointerEventPass.Initial)
                                        if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                                            e.changes.forEach { it.consume() }
                                            customizeOpen = true
                                        }
                                    }
                                }
                            }
                            .combinedClickable(
                                enabled = true,
                                onLongClick = { customizeOpen = true },
                                onClick = { if (enabled) { if (menu != null) menuOpen = true else onCommand(id) } },
                            ),
                    )
                    // Encima del color "Al pasar por encima": una herramienta activada lo sigue pareciendo con el ratón encima.
                    .background(if (checked || menuOpen) look.selection else Color.Transparent)
                    .alpha(if (!available || !enabled) 0.38f else 1f)
                    .padding(horizontal = if (compact || (glyph != null && dynamicText == null)) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val icon: @Composable () -> Unit = {
                    CommandIconView(id, source, iconFiles, look.iconSize.dp, textStyle.copy(fontSize = look.iconSize.sp), look.icon) { cmd ->
                        Text(
                            CommandCatalog.info(cmd)?.glyph ?: "",
                            style = glyphStyle(cmd, textStyle.copy(fontSize = look.iconSize.sp)),
                            color = look.icon,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                // La fuente y el tamaño muestran su valor en lugar de su nombre; en "solo iconos", su icono y el valor en la ayuda.
                val name: @Composable () -> Unit = {
                    Text(
                        dynamicText ?: label,
                        style = textStyle,
                        color = look.text,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        // La fuente y el tamaño ocupan siempre lo mismo para que la cinta no salte.
                        modifier = if (dynamicText == null) Modifier else Modifier.widthIn(min = (textStyle.fontSize.value * if (id == "fuente") 5.5f else 2f).dp),
                    )
                }
                when {
                    // Icono y texto: el texto, donde se haya elegido (Ocram, 2026-12-24).
                    showIcon && showLabel -> IconAndText(look.side, icon, {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            name()
                            if (menu != null) MenuArrow(look.text)
                        }
                    }, Modifier.padding(vertical = 2.dp))
                    else -> {
                        if (showIcon) icon() else name()
                        if (menu != null) MenuArrow(look.text)
                    }
                }
            }
            if (menuOpen || customizeOpen) KeepBarsOpen()
            if (customizer != null && customizeOpen) ButtonMenu(id, label, shortcut, customizer, place, vertical, look.plain) { customizeOpen = false }
            if (menu != null) {
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    val menuStyle = partTextStyle(ThemePart.MENUS, look.plain)
                    val menuColors = MaterialTheme.colorScheme
                    for (option in menu()) {
                        if (option.separatorBefore) HorizontalDivider()
                        DropdownMenuItem(
                            text = {
                                Text(
                                    option.label,
                                    style = if (option.checked) menuStyle.copy(fontWeight = FontWeight.Bold) else menuStyle,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            },
                            leadingIcon = option.swatch?.let { argb ->
                                {
                                    Box(
                                        Modifier.size((menuStyle.fontSize.value * 1.2f).dp)
                                            .background(Color(argb))
                                            .border(1.dp, menuColors.outline),
                                    )
                                }
                            },
                            trailingIcon = when {
                                option.remove != null -> ({
                                    TooltipBox(
                                        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                                        tooltip = { HintBubble { Text("Quitar de la lista") } },
                                        state = rememberTooltipState(),
                                    ) {
                                        Text(
                                            "✕",
                                            style = menuStyle,
                                            color = menuColors.onSurfaceVariant,
                                            modifier = Modifier.clickable { option.remove.invoke() }.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                })
                                option.checked -> ({ Text("✓", style = menuStyle) })
                                else -> null
                            },
                            onClick = {
                                menuOpen = false
                                option.action()
                                onCommand(MENU_DONE)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Cómo se ven los botones de una barra (RF-061): qué muestran, dónde va el texto y sus tamaños. */
internal class ButtonLook(
    val mode: String, val side: TextSide, val iconSize: Float, val height: Float, val textStyle: TextStyle,
    /** Tamaño y fuente de Opciones sin los efectos del tema: para los menús, que tienen los suyos. */
    val plain: TextStyle,
    val text: Color, val icon: Color, val selection: Color,
) {
    /** El texto va al lado del icono, no debajo. */
    val besideText: Boolean get() = mode == "iconoTexto" && side != TextSide.BELOW
}

/** Un icono con su texto debajo, a su derecha o a su izquierda; cualquiera de los dos puede faltar. */
@Composable
internal fun IconAndText(side: TextSide, icon: (@Composable () -> Unit)?, text: (@Composable () -> Unit)?, modifier: Modifier = Modifier) {
    if (side == TextSide.BELOW) Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        icon?.invoke()
        text?.invoke()
    } else Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (side == TextSide.RIGHT) icon?.invoke()
        text?.invoke()
        if (side == TextSide.LEFT) icon?.invoke()
    }
}

/**
 * Pestaña de la cinta (Archivo, Inicio…), con su nombre, su icono o los dos. Con el clic derecho o
 * la pulsación larga se cambia su icono (RF-061).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabButton(
    name: String, active: Boolean, style: TextStyle, color: Color, back: Color, look: ButtonLook, icons: Map<String, String>, iconFiles: Map<String, ByteArray>, customizer: ButtonCustomizer?,
    vertical: Boolean, touch: Boolean, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val key = RibbonConfig.tabIconKey(name)
    val source = CommandIcons.resolve(key, icons, iconFiles.keys)
    val showIcon = look.mode != "texto" && source != IconSource.None
    val showName = look.mode != "icono" || source == IconSource.None
    var menu by remember { mutableStateOf(false) }
    val label: @Composable () -> Unit = {
        Text(
            name,
            style = style,
            color = color,
            maxLines = if (vertical) 3 else 1,
            softWrap = vertical,
            overflow = TextOverflow.Ellipsis,
        )
    }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { if (!showName) HintBubble { Text(name) } },
        state = rememberTooltipState(),
    ) {
        Box(
            (if (vertical) Modifier.fillMaxWidth() else Modifier)
                // Sin texto a la vista, el lector de pantalla dice el nombre de la pestaña (RNF-010).
                .then(if (showName) Modifier else Modifier.semantics { contentDescription = name })
                .heightIn(min = look.height.dp)
                .clip(RoundedCornerShape(4.dp))
                .pointerInput(key) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                                e.changes.forEach { it.consume() }
                                menu = true
                            }
                        }
                    }
                }
                .combinedClickable(onLongClick = { menu = true }, onClick = onClick)
                .semantics { selected = active }
                .background(back)
                .padding(horizontal = 10.dp, vertical = if (showIcon && showName) 2.dp else if (touch) 12.dp else 6.dp),
            contentAlignment = if (vertical && showName && !(showIcon && look.side == TextSide.BELOW)) Alignment.CenterStart else Alignment.Center,
        ) {
            IconAndText(look.side, if (!showIcon) null else ({
                CommandIconView(key, source, iconFiles, look.iconSize.dp, look.textStyle.copy(fontSize = look.iconSize.sp), color)
            }), if (showName) label else null)
            if (menu && customizer != null) {
                KeepBarsOpen()
                DropdownMenu(expanded = true, onDismissRequest = { menu = false }) {
                    val menuStyle = partTextStyle(ThemePart.MENUS, look.plain)
                    @Composable
                    fun item(text: String, enabled: Boolean = true, action: () -> Unit) = DropdownMenuItem(
                        text = { Text(text, style = menuStyle, maxLines = 1, softWrap = false) },
                        enabled = enabled,
                        onClick = { menu = false; action() },
                    )
                    Text("Pestaña $name", style = menuStyle.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                    HorizontalDivider()
                    item("Cambiar icono…") { customizer.customize(key, ButtonAction.CHANGE_ICON) }
                    item("Restaurar icono", customizer.iconIsCustom(key)) { customizer.customize(key, ButtonAction.RESTORE_ICON) }
                    item("Personalizar la cinta…") { customizer.openRibbonOptions(quick = false) }
                }
            }
        }
    }
}

/** Punta de flecha de los botones que abren un menú. */
@Composable
private fun MenuArrow(color: Color) {
    androidx.compose.foundation.Canvas(Modifier.padding(start = 3.dp).size(7.dp, 4.dp)) {
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width / 2f, size.height)
            close()
        }
        drawPath(p, color)
    }
}

/** Lo que hace el menú de cada herramienta (RF-061); lo implementa AppState. */
interface ButtonCustomizer {
    fun iconIsCustom(command: String): Boolean
    fun shortcutIsDefault(command: String): Boolean
    fun customize(command: String, action: ButtonAction)

    /** Personalizar la cinta: mover, quitar y barra rápida; [place] es el sitio del botón pulsado. */
    fun inQuickAccess(command: String): Boolean
    fun canMoveButton(place: ButtonPlace, forward: Boolean): Boolean
    fun moveButton(place: ButtonPlace, forward: Boolean)
    fun removeButton(place: ButtonPlace)
    fun toggleQuickAccess(command: String)

    /** Abre Opciones para personalizar la barra rápida ([quick]) o la de herramientas. */
    fun openRibbonOptions(quick: Boolean)
}

enum class ButtonAction { CHANGE_ICON, RESTORE_ICON, CHANGE_SHORTCUT, REMOVE_SHORTCUT, RESTORE_SHORTCUT }

/** Menú de clic derecho o pulsación larga de una herramienta: su sitio en la cinta, su icono y su atajo (RF-061). */
@Composable
private fun ButtonMenu(id: String, label: String, shortcut: String?, c: ButtonCustomizer, place: ButtonPlace, vertical: Boolean, plain: TextStyle, onClose: () -> Unit) {
    DropdownMenu(expanded = true, onDismissRequest = onClose) {
        val textStyle = partTextStyle(ThemePart.MENUS, plain)
        Text(label, style = textStyle.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        HorizontalDivider()
        @Composable
        fun item(text: String, enabled: Boolean = true, action: () -> Unit) = DropdownMenuItem(
            text = { Text(text, style = textStyle, maxLines = 1, softWrap = false) },
            enabled = enabled,
            onClick = {
                onClose()
                action()
            },
        )

        @Composable
        fun item(text: String, action: ButtonAction, enabled: Boolean = true) = item(text, enabled) { c.customize(id, action) }
        item(if (vertical) "Mover hacia arriba" else "Mover a la izquierda", c.canMoveButton(place, false)) { c.moveButton(place, false) }
        item(if (vertical) "Mover hacia abajo" else "Mover a la derecha", c.canMoveButton(place, true)) { c.moveButton(place, true) }
        if (!place.isQuick) item("Quitar de la cinta") { c.removeButton(place) }
        item(if (c.inQuickAccess(id)) "Quitar de la barra rápida" else "Añadir a la barra rápida") { c.toggleQuickAccess(id) }
        item(if (place.isQuick) "Personalizar la barra rápida…" else "Personalizar la cinta…") { c.openRibbonOptions(place.isQuick) }
        HorizontalDivider()
        item("Cambiar icono…", ButtonAction.CHANGE_ICON)
        item("Restaurar icono", ButtonAction.RESTORE_ICON, c.iconIsCustom(id))
        HorizontalDivider()
        Text(
            if (shortcut != null) "Atajo de teclado: $shortcut" else "Sin atajo de teclado",
            style = textStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
        item("Cambiar atajo…", ButtonAction.CHANGE_SHORTCUT)
        item("Quitar atajo", ButtonAction.REMOVE_SHORTCUT, shortcut != null)
        item("Restaurar atajo", ButtonAction.RESTORE_SHORTCUT, !c.shortcutIsDefault(id))
    }
}

/** Aviso a la app de que se ha usado un menú de la cinta (para devolver el foco al documento). */
const val MENU_DONE = "__menu__"

/** N, K, S y abc se dibujan como en Word: negrita, cursiva, subrayado y tachado. */
private fun glyphStyle(id: String, base: TextStyle): TextStyle = when (id) {
    "negrita" -> base.copy(fontWeight = FontWeight.Bold)
    "cursiva" -> base.copy(fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif)
    "subrayado" -> base.copy(textDecoration = TextDecoration.Underline)
    "tachado" -> base.copy(textDecoration = TextDecoration.LineThrough)
    else -> base
}
