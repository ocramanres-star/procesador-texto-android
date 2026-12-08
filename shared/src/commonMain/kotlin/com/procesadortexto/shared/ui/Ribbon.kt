package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
) {
    var selected by remember { mutableIntStateOf(1.coerceAtMost(ribbon.tabs.size - 1)) }
    if (selected >= ribbon.tabs.size) selected = 0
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
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (id in ribbon.quickAccess) {
                    RibbonButton(id, handlers[id], shortcuts, ui, textStyle, buttonHeight, version, onCommand, compact = true)
                }
                Box(Modifier.width(8.dp))
                ribbon.tabs.forEachIndexed { i, tab ->
                    val active = i == selected
                    Text(
                        tab.name,
                        style = textStyle.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Normal),
                        color = if (active) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { selected = i }
                            .background(if (active) colors.surface else colors.surfaceVariant)
                            .padding(horizontal = 10.dp, vertical = if (ui.touchMode) 12.dp else 6.dp),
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
        }
        // Grupos de la pestaña elegida.
        val tab = ribbon.tabs[selected]
        Row(
            Modifier.fillMaxWidth().background(colors.surface).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp),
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
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        Box(
            Modifier
                .heightIn(min = height.dp)
                .widthIn(min = height.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (checked) colors.secondaryContainer else colors.surface.copy(alpha = 0f))
                .clickable(enabled = enabled) { onCommand(id) }
                .alpha(if (!available || !enabled) 0.38f else 1f)
                .padding(horizontal = if (compact || glyph != null) 4.dp else 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (glyph != null) {
                Text(
                    glyph,
                    style = glyphStyle(id, textStyle.copy(fontSize = ui.iconSize.sp)),
                    color = colors.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
            } else {
                Text(label, style = textStyle, color = colors.onSurface, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** N, K, S y abc se dibujan como en Word: negrita, cursiva, subrayado y tachado. */
private fun glyphStyle(id: String, base: TextStyle): TextStyle = when (id) {
    "negrita" -> base.copy(fontWeight = FontWeight.Bold)
    "cursiva" -> base.copy(fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif)
    "subrayado" -> base.copy(textDecoration = TextDecoration.Underline)
    "tachado" -> base.copy(textDecoration = TextDecoration.LineThrough)
    else -> base
}
