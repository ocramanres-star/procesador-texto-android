package com.procesadortexto.shared.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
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
import com.procesadortexto.shared.config.RibbonConfig
import com.procesadortexto.shared.config.ShortcutConfig
import com.procesadortexto.shared.config.UiConfig

/**
 * Cinta de pestañas como la de Word (RF-015, RF-016), construida desde cinta.json: cada
 * botón solo nombra un comando (RNF-012). Todo va en una sola línea con desplazamiento
 * horizontal, para que no se descoloque con la letra grande del sistema ni en vertical
 * (RF-046, RF-050). Los comandos de fases posteriores se ven atenuados.
 */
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
) {
    val tabs = ribbon.tabs.filter { it.context == null || it.context in contexts }
    var selected = tabs.indexOfFirst { it.name == (selectedTab.value ?: tabs.getOrNull(1)?.name) }
    if (selected < 0) {
        // La pestaña elegida era de contexto y ya no se ve (el cursor salió de la tabla): Inicio.
        selected = 1.coerceAtMost(tabs.size - 1)
    }
    val textStyle = TextStyle(fontFamily = font, fontSize = ui.textSize.sp)
    val buttonHeight = if (ui.touchMode) maxOf(ui.buttonSize, 48f) else ui.buttonSize
    val colors = MaterialTheme.colorScheme
    // La barra de arriba (barra rápida, pestañas y nombre) y la cinta de herramientas se deslizan
    // cada una por su cuenta, y solo si no caben en la ventana; el botón de pantalla completa se
    // queda fijo a la derecha (Ocram, 2026-12-15).
    Column(modifier.fillMaxWidth().background(colors.surfaceVariant)) {
        if (showTop) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
        val full = maxWidth
        Row(
            Modifier.mouseScroll().widthIn(min = full).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (id in ribbon.quickAccess) {
                    RibbonButton(id, handlers[id], shortcuts, ui, textStyle, buttonHeight, version, onCommand, ribbon.icons, iconFiles, customizer, compact = true)
                }
                Box(Modifier.width(8.dp))
                tabs.forEachIndexed { i, tab ->
                    val active = i == selected
                    Text(
                        tab.name,
                        style = textStyle.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Normal),
                        color = if (active) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable {
                                selectedTab.value = tab.name
                                onTab()
                            }
                            .background(if (active) colors.surface else colors.surfaceVariant)
                            .padding(horizontal = 10.dp, vertical = if (ui.touchMode) 12.dp else 6.dp),
                    )
                }
                // Dentro de una ecuación (RF-021): junto a la última pestaña, abrir o cerrar los símbolos de ecuación.
                if ("ecuacion" in contexts && handlers["panelSimbolos"] != null) {
                    val on = version.let { handlers["panelSimbolos"]?.checked?.invoke() == true }
                    val tint = if (on) colors.primary else colors.onSurfaceVariant
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { onCommand("panelSimbolos") }
                            .background(if (on) colors.surface else colors.surfaceVariant)
                            .padding(horizontal = 10.dp, vertical = if (ui.buttonMode == "iconoTexto") 2.dp else if (ui.touchMode) 12.dp else 6.dp)
                            .semantics { contentDescription = if (on) "Cerrar los símbolos de ecuación" else "Abrir los símbolos de ecuación" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (ui.buttonMode != "texto") FlatIcon("panelSimbolos", ui.iconSize.dp, color = tint)
                            if (ui.buttonMode != "icono") Text(
                                "Símbolos",
                                style = textStyle.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Normal),
                                color = tint,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
            // El nombre no se pulsa: va tras una línea vertical y en un tono más suave (Ocram, 2026-12-23).
            BarDivider(ui.textSize.dp * 1.6f)
            Text(
                title,
                style = textStyle,
                color = colors.onSurfaceVariant.copy(alpha = 0.72f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp).padding(horizontal = 8.dp),
            )
            }
        }
        }
        // A la derecha del todo, fijo: pantalla completa sí o no (RF-060).
        if (handlers["pantallaCompleta"] != null) FullScreenButton(
            on = version.let { handlers["pantallaCompleta"]?.checked?.invoke() == true },
            size = if (ui.touchMode) 40.dp else 28.dp,
            color = colors.onSurfaceVariant,
        ) { onCommand("pantallaCompleta") }
        }
        // Grupos de la pestaña elegida.
        val tab = tabs[selected]
        if (showTools) Row(
            Modifier.fillMaxWidth().background(colors.surface).mouseScroll().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.Top,
        ) {
            tab.groups.forEachIndexed { gi, group ->
                if (gi > 0) Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(
                    when (ui.buttonMode) {
                        "icono" -> buttonHeight.dp
                        "iconoTexto" -> maxOf(buttonHeight, ui.iconSize + ui.textSize * 1.4f + 4f).dp + 14.dp
                        else -> buttonHeight.dp + 14.dp
                    },
                ).background(colors.outlineVariant))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                        for (id in group.commands) RibbonButton(id, handlers[id], shortcuts, ui, textStyle, buttonHeight, version, onCommand, ribbon.icons, iconFiles, customizer)
                    }
                    // En "solo iconos" no hay más texto que el de las pestañas (Ocram, 2026-12-23).
                    if (ui.buttonMode != "icono") Text(
                        group.name,
                        style = textStyle.copy(fontSize = (ui.textSize * 0.8f).sp),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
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
 * Desplazamiento horizontal de la cinta (RF-053): con el dedo, con la rueda del ratón (sin
 * mover el documento) y manteniendo pulsado el botón central y arrastrando, sin que al soltar
 * se pulse ningún botón. Funciona igual con el modo táctil activado o no.
 */
@Composable
internal fun Modifier.mouseScroll(): Modifier {
    val state = rememberScrollState()
    return this
        .pointerInput(state) {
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
                                state.dispatchRawDelta(last.x - c.position.x)
                                last = c.position
                                e.changes.forEach { it.consume() }
                                if (!e.buttons.isTertiaryPressed || !c.pressed) break
                            }
                        }
                    }
                }
            }
        }
        .horizontalScroll(state)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RibbonButton(
    id: String,
    handler: CommandHandler?,
    shortcuts: ShortcutConfig,
    ui: UiConfig,
    textStyle: TextStyle,
    height: Float,
    @Suppress("UNUSED_PARAMETER") version: Int,
    onCommand: (String) -> Unit,
    icons: Map<String, String>,
    iconFiles: Map<String, ByteArray>,
    customizer: ButtonCustomizer?,
    compact: Boolean = false,
) {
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
    val showIcon = ui.buttonMode != "texto" && source != IconSource.None
    val showLabel = ui.buttonMode == "texto" || ui.buttonMode == "iconoTexto" || source == IconSource.None
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        Box {
            Row(
                Modifier
                    // Sin texto a la vista, el lector de pantalla dice el nombre de la herramienta (RNF-010).
                    .then(if (showLabel) Modifier else Modifier.semantics { contentDescription = tooltip })
                    .heightIn(min = height.dp)
                    .widthIn(min = height.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (checked || menuOpen) colors.secondaryContainer else colors.surface.copy(alpha = 0f))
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
                    .alpha(if (!available || !enabled) 0.38f else 1f)
                    .padding(horizontal = if (compact || (glyph != null && dynamicText == null)) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val icon: @Composable () -> Unit = {
                    CommandIconView(id, source, iconFiles, ui.iconSize.dp, textStyle.copy(fontSize = ui.iconSize.sp), colors.onSurface) { cmd ->
                        Text(
                            CommandCatalog.info(cmd)?.glyph ?: "",
                            style = glyphStyle(cmd, textStyle.copy(fontSize = ui.iconSize.sp)),
                            color = colors.onSurface,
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
                        color = colors.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        // La fuente y el tamaño ocupan siempre lo mismo para que la cinta no salte.
                        modifier = if (dynamicText == null) Modifier else Modifier.widthIn(min = (textStyle.fontSize.value * if (id == "fuente") 5.5f else 2f).dp),
                    )
                }
                when {
                    // Icono y texto: el texto, debajo del icono, como en Word (Ocram, 2026-12-23).
                    showIcon && showLabel -> Column(Modifier.padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        icon()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            name()
                            if (menu != null) MenuArrow(colors.onSurface)
                        }
                    }
                    else -> {
                        if (showIcon) icon() else name()
                        if (menu != null) MenuArrow(colors.onSurface)
                    }
                }
            }
            if (menuOpen || customizeOpen) KeepBarsOpen()
            if (customizer != null && customizeOpen) ButtonMenu(id, label, shortcut, customizer, textStyle) { customizeOpen = false }
            if (menu != null) {
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    for (option in menu()) {
                        if (option.separatorBefore) HorizontalDivider()
                        DropdownMenuItem(
                            text = {
                                Text(
                                    option.label,
                                    style = textStyle.copy(fontWeight = if (option.checked) FontWeight.Bold else FontWeight.Normal),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            },
                            leadingIcon = option.swatch?.let { argb ->
                                {
                                    Box(
                                        Modifier.size((textStyle.fontSize.value * 1.2f).dp)
                                            .background(Color(argb))
                                            .border(1.dp, colors.outline),
                                    )
                                }
                            },
                            trailingIcon = when {
                                option.remove != null -> ({
                                    TooltipBox(
                                        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                                        tooltip = { PlainTooltip { Text("Quitar de la lista") } },
                                        state = rememberTooltipState(),
                                    ) {
                                        Text(
                                            "✕",
                                            style = textStyle,
                                            color = colors.onSurfaceVariant,
                                            modifier = Modifier.clickable { option.remove.invoke() }.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                })
                                option.checked -> ({ Text("✓", style = textStyle) })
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
}

enum class ButtonAction { CHANGE_ICON, RESTORE_ICON, CHANGE_SHORTCUT, REMOVE_SHORTCUT, RESTORE_SHORTCUT }

/** Menú de clic derecho o pulsación larga de una herramienta: su icono y su atajo (RF-061). */
@Composable
private fun ButtonMenu(id: String, label: String, shortcut: String?, c: ButtonCustomizer, textStyle: TextStyle, onClose: () -> Unit) {
    DropdownMenu(expanded = true, onDismissRequest = onClose) {
        Text(label, style = textStyle.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        HorizontalDivider()
        @Composable
        fun item(text: String, action: ButtonAction, enabled: Boolean = true) = DropdownMenuItem(
            text = { Text(text, style = textStyle, maxLines = 1, softWrap = false) },
            enabled = enabled,
            onClick = {
                onClose()
                c.customize(id, action)
            },
        )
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
