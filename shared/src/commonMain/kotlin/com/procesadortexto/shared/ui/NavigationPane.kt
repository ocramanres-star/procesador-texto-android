package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.procesadortexto.shared.config.BarSide
import com.procesadortexto.shared.config.PartColor
import com.procesadortexto.shared.config.ThemePart
import com.procesadortexto.shared.rememberUiFont

/** Una ventana más estrecha (un teléfono en vertical) no deja sitio a un lado para buscar y ver el documento. */
internal val NARROW_WINDOW = 600.dp

/** Lo que mide como mínimo la lista de resultados o de títulos; si no cabe, se desplaza el panel entero. */
private val MIN_LIST = 96.dp

/**
 * Panel de navegación (RF-017), como en Word: los títulos del documento con sangría según su nivel.
 * Un clic lleva el cursor y la vista al título; el título donde está el cursor se resalta; la lista
 * cambia al editar los títulos. Mientras se busca (RF-013), en su lugar están Buscar y Reemplazar
 * con los resultados. [side] es el lado de la ventana en el que está; su grosor se elige en Opciones.
 */
@Composable
fun NavigationPane(state: AppState, side: BarSide) {
    val ui = state.ui
    val window = LocalWindowInfo.current.containerSize
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
    // En una ventana pequeña, o con el teclado en pantalla, siempre queda sitio para el documento.
    val depth = with(LocalDensity.current) {
        if (side.vertical) minOf(ui.navigationSize.dp, window.width.toDp() * 0.7f) else minOf(ui.navigationSize.dp, (window.height - keyboard).coerceAtLeast(0).toDp() * 0.5f)
    }
    BoxWithConstraints(
        (if (side.vertical) Modifier.width(depth).fillMaxHeight() else Modifier.fillMaxWidth().height(depth))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        var headerHeight by remember { mutableIntStateOf(0) }
        val listHeight = (maxHeight - with(LocalDensity.current) { headerHeight.toDp() }).coerceAtLeast(MIN_LIST)
        // Con el teclado en pantalla o en un teléfono apaisado puede no caber todo.
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Column(Modifier.fillMaxWidth().onSizeChanged { headerHeight = it.height }) {
                Header(state)
                if (state.findOpen) Themed(ThemePart.FIND_BAR) { FindControls(state, this@BoxWithConstraints.maxWidth) }
            }
            if (state.findOpen) FindResults(state, Modifier.fillMaxWidth().height(listHeight)) else Headings(state, Modifier.fillMaxWidth().height(listHeight))
        }
    }
}

/** Fuente y tamaño del texto del panel (Opciones > Interfaz > Panel de navegación). */
@Composable
internal fun navigationTextStyle(state: AppState): TextStyle {
    val base = MaterialTheme.typography.bodyMedium.copy(fontSize = state.ui.navigationTextSize.sp, lineHeight = (state.ui.navigationTextSize * 1.35f).sp)
    return if (state.ui.navigationFont.isEmpty()) base else base.copy(fontFamily = rememberUiFont(state.ui.navigationFont))
}

/** Título del panel, con la lupa y el pin, y ✕: cierra la búsqueda o, sin ella, oculta el panel. */
@Composable
private fun Header(state: AppState) {
    val finding = state.findOpen
    Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (!finding) "Navegación" else if (state.findReplace) "Buscar y reemplazar" else "Buscar", Modifier.weight(1f),
            style = partTextStyle(ThemePart.PANEL_TITLES, MaterialTheme.typography.titleSmall),
            color = LocalAppTheme.current.of(ThemePart.PANEL_TITLES, PartColor.TEXT), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (!finding) {
            if (!state.viewing) Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)).clickable { state.run("buscar") }.semantics { contentDescription = "Buscar en el documento" },
                contentAlignment = Alignment.Center,
            ) { MenuIcon(state, "buscar", 20.dp) }
            BarPin(state, "fijarPanelNavegacion", "del panel de navegación")
        }
        TextButton(
            onClick = { if (finding) state.closeFind() else state.run("panelNavegacion") },
            Modifier.semantics { contentDescription = if (finding) "Cerrar la búsqueda" else "Ocultar el panel de navegación" },
        ) { Text("✕") }
    }
}

@Composable
private fun Headings(state: AppState, modifier: Modifier) {
    val headings = state.headings()
    val current = state.version.let { state.editor?.currentHeading(headings) }
    val colors = MaterialTheme.colorScheme
    val text = navigationTextStyle(state)
    if (headings.isEmpty()) {
        Text("No hay títulos. Aplica un estilo de título (Título 1, Título 2…) para que aparezca aquí.", Modifier.padding(12.dp), style = text)
        return
    }
    LazyColumn(modifier) {
        itemsIndexed(headings, key = { _, h -> h.paragraph }) { _, h ->
            Text(
                h.text,
                Modifier.fillMaxWidth().clickable { state.goToHeading(h) }
                    .background(if (h == current) colors.secondaryContainer else Color.Transparent)
                    .padding(start = (12 + 14 * (h.level - 1).coerceAtMost(6)).dp, end = 8.dp, top = if (state.ui.touchMode) 10.dp else 5.dp, bottom = if (state.ui.touchMode) 10.dp else 5.dp),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (h.level == 1) FontWeight.SemiBold else FontWeight.Normal, style = text,
            )
        }
    }
}
