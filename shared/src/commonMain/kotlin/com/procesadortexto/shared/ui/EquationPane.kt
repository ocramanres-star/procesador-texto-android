package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.procesadortexto.shared.config.EquationSymbol
import com.procesadortexto.shared.fonts.BundledFonts

/** Ancho del panel de ecuaciones, en dp. */
const val EQUATION_PANE_DP = 260f

/**
 * Panel de símbolos de ecuación (RF-021), a la derecha: las estructuras y símbolos de
 * simbolos.json por grupos. Al pasar el ratón (o mantener el dedo) se ve su nombre y su atajo;
 * un clic lo escribe en la ecuación que se está editando, o crea una nueva con él.
 * Se oculta con ✕, con Vista > Mostrar > Panel de símbolos o con su atajo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EquationPane(state: AppState, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val families = rememberDocumentFontFamilies()
    val mathFont = families[BundledFonts.MATH_KEY]
    Column(modifier.width(EQUATION_PANE_DP.dp).fillMaxHeight().background(colors.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Ecuaciones", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            TextButton(onClick = { state.run("panelSimbolos") }) { Text("✕") }
        }
        val scroll = rememberScrollState()
        Column(Modifier.weight(1f).fillMaxWidth().mouseWheel(scroll).verticalScroll(scroll).padding(horizontal = 8.dp)) {
            for (group in state.config.symbols.groups) {
                Text(group.name, Modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = colors.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (symbol in group.symbols) SymbolButton(symbol, mathFont) { state.insertEquationSymbol(symbol.text) }
                }
            }
            TextButton(onClick = { state.run("referenciaEcuaciones") }, modifier = Modifier.padding(vertical = 8.dp)) {
                Text("Ver todos los atajos", maxLines = 1, softWrap = false)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SymbolButton(symbol: EquationSymbol, font: FontFamily?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tip = symbol.name + if (symbol.shortcut.isNotEmpty()) "   ${symbol.shortcut}" else ""
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tip) } },
        state = rememberTooltipState(),
    ) {
        Box(
            Modifier.heightIn(min = 36.dp).widthIn(min = 36.dp)
                .clip(RoundedCornerShape(4.dp))
                .border(1.dp, colors.outlineVariant, RoundedCornerShape(4.dp))
                .background(colors.surface)
                .clickable(onClick = onClick)
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(symbol.buttonText, style = TextStyle(fontFamily = font, fontSize = 18.sp), maxLines = 1, softWrap = false)
        }
    }
}
