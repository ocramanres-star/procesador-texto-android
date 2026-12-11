package com.procesadortexto.shared.ui

import androidx.compose.ui.input.pointer.isTertiaryPressed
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
) {
    val tabs = ribbon.tabs.filter { it.context == null || it.context in contexts }
    var selectedName by remember { mutableStateOf(tabs.getOrNull(1)?.name ?: tabs.first().name) }
    var selected = tabs.indexOfFirst { it.name == selectedName }
    if (selected < 0) {
        // La pestaña elegida era de contexto y ya no se ve (el cursor salió de la tabla): Inicio.
        selected = 1.coerceAtMost(tabs.size - 1)
    }
    val textStyle = TextStyle(fontFamily = font, fontSize = ui.textSize.sp)
    val buttonHeight = if (ui.touchMode) maxOf(ui.buttonSize, 48f) else ui.buttonSize
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().background(colors.surfaceVariant)) {
        // Barra rápida, pestañas y nombre del documento.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).mouseScroll(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (id in ribbon.quickAccess) {
                    RibbonButton(id, handlers[id], shortcuts, ui, textStyle, buttonHeight, version, onCommand, compact = true)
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
                            .clickable { selectedName = tab.name }
                            .background(if (active) colors.surface else colors.surfaceVariant)
                            .padding(horizontal = 10.dp, vertical = if (ui.touchMode) 12.dp else 6.dp),
                    )
                }
                // Dentro de una ecuación (RF-021): junto a la última pestaña, abrir o cerrar los símbolos de ecuación.
                if ("ecuacion" in contexts && handlers["panelSimbolos"] != null) {
                    val on = version.let { handlers["panelSimbolos"]?.checked?.invoke() == true }
                    Text(
                        "∑ Símbolos",
                        style = textStyle.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Normal),
                        color = if (on) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { onCommand("panelSimbolos") }
                            .background(if (on) colors.surface else colors.surfaceVariant)
                            .padding(horizontal = 10.dp, vertical = if (ui.touchMode) 12.dp else 6.dp)
                            .semantics { contentDescription = if (on) "Cerrar los símbolos de ecuación" else "Abrir los símbolos de ecuación" },
                    )
                }
            }
            Text(
                title,
                style = textStyle,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp).padding(horizontal = 8.dp),
            )
            // A la derecha del todo de la cinta: pantalla completa sí o no (RF-060).
            if (handlers["pantallaCompleta"] != null) FullScreenButton(
                on = version.let { handlers["pantallaCompleta"]?.checked?.invoke() == true },
                size = if (ui.touchMode) 40.dp else 28.dp,
                color = colors.onSurfaceVariant,
            ) { onCommand("pantallaCompleta") }
        }
        // Grupos de la pestaña elegida.
        val tab = tabs[selected]
        Row(
            Modifier.fillMaxWidth().background(colors.surface).mouseScroll().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.Top,
        ) {
            tab.groups.forEachIndexed { gi, group ->
                if (gi > 0) Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(buttonHeight.dp + 14.dp).background(colors.outlineVariant))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                        for (id in group.commands) RibbonButton(id, handlers[id], shortcuts, ui, textStyle, buttonHeight, version, onCommand)
                    }
                    Text(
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
private fun Modifier.mouseScroll(): Modifier {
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
    compact: Boolean = false,
) {
    val info = CommandCatalog.info(id)
    val label = info?.label ?: id
    val shortcut = shortcuts.label(id)
    val available = handler != null
    val enabled = handler?.enabled?.invoke() ?: true
    val checked = handler?.checked?.invoke() == true
    val tooltip = buildString {
        append(label)
        if (shortcut != null) append(" ($shortcut)")
        if (!available) append(" · llegará en una fase posterior${info?.requirement?.let { " ($it)" } ?: ""}")
    }
    val colors = MaterialTheme.colorScheme
    val glyph = info?.glyph
    val menu = handler?.menu
    val dynamicText = handler?.text?.invoke()
    var menuOpen by remember { mutableStateOf(false) }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        Box {
            Row(
                Modifier
                    .heightIn(min = height.dp)
                    .widthIn(min = height.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (checked || menuOpen) colors.secondaryContainer else colors.surface.copy(alpha = 0f))
                    .clickable(enabled = enabled) { if (menu != null) menuOpen = true else onCommand(id) }
                    .alpha(if (!available || !enabled) 0.38f else 1f)
                    .padding(horizontal = if (compact || (glyph != null && dynamicText == null)) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    dynamicText != null -> Text(
                        dynamicText,
                        style = textStyle,
                        color = colors.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        // La fuente y el tamaño ocupan siempre lo mismo para que la cinta no salte.
                        modifier = Modifier.widthIn(min = (textStyle.fontSize.value * if (id == "fuente") 5.5f else 2f).dp),
                    )
                    FlatIcons.has(id) -> FlatIcon(id, (ui.iconSize * 1.15f).dp)
                    glyph != null -> Text(
                        glyph,
                        style = glyphStyle(id, textStyle.copy(fontSize = ui.iconSize.sp)),
                        color = colors.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    else -> Text(label, style = textStyle, color = colors.onSurface, maxLines = 1, softWrap = false)
                }
                if (menu != null) Text(" ▾", style = textStyle, color = colors.onSurface, maxLines = 1, softWrap = false)
            }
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
