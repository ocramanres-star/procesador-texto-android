package com.procesadortexto.shared.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.HtmlView
import com.procesadortexto.shared.export.HtmlPage

/** Ancla de la página HTML a la que ir; [request] distingue dos peticiones seguidas al mismo sitio. */
data class HtmlTarget(val anchor: String, val request: Int)

/** Modo visualización (RF-063): el documento en HTML, para leerlo con comodidad. */
@Composable
internal fun ReadingView(state: AppState, modifier: Modifier) {
    val doc = state.doc ?: return
    val revision = state.version.let { doc.editor.revision }
    var page by remember(doc) { mutableStateOf<HtmlPage?>(null) }
    var error by remember(doc) { mutableStateOf<String?>(null) }
    LaunchedEffect(doc, revision) {
        try {
            page = state.htmlPage(doc)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "No se ha podido preparar la visualización: ${e.message}"
        }
    }
    Box(
        modifier.background(Color.White).pointerInput(state) {
            // Ctrl + rueda: tamaño del texto, como el zoom del documento (RF-036).
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type != PointerEventType.Scroll || !event.keyboardModifiers.isCtrlPressed || !state.ui.controls.mouse.wheelZoom) continue
                    val delta = event.changes.sumOf { it.scrollDelta.y.toDouble() }
                    if (delta != 0.0) state.shownZoom = (state.shownZoom * if (delta < 0) 1.1f else 1f / 1.1f).coerceIn(MIN_ZOOM, MAX_ZOOM)
                    event.changes.forEach { it.consume() }
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        val ready = page
        if (ready != null) {
            HtmlView(ready, state.viewTarget, state.shownZoom, { link -> state.uriOpener?.invoke(link) }, Modifier.fillMaxSize())
        } else {
            Text(error ?: "Preparando la visualización…", color = Color.DarkGray)
        }
    }
}

/** Botón ☰ de la barra inferior (RF-063) con su menú: barras, modo visualización e índice. */
@Composable
internal fun MenuButton(state: AppState, size: Dp = if (state.ui.touchMode) 44.dp else 32.dp) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.padding(start = 6.dp)) {
        Box(
            Modifier.size(size).clip(RoundedCornerShape(4.dp)).clickable { state.menuOpen = true }.semantics { contentDescription = "Menú" },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(18.dp)) {
                val stroke = 2.dp.toPx()
                for (k in 0..2) {
                    val y = this.size.height * (0.2f + 0.3f * k)
                    drawLine(color, Offset(0f, y), Offset(this.size.width, y), stroke)
                }
            }
        }
        if (state.menuOpen) {
            KeepBarsOpen()
            MainMenu(state) { state.menuOpen = false }
        }
    }
}

/** El botón ☰ suelto sobre el documento, cuando la barra inferior no está a la vista. */
@Composable
internal fun FloatingMenuButton(state: AppState) {
    Surface(Modifier.padding(10.dp), shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f), shadowElevation = 4.dp) {
        Box(Modifier.padding(end = 6.dp)) { MenuButton(state) }
    }
}

@Composable
private fun MainMenu(state: AppState, onClose: () -> Unit) {
    DropdownMenu(expanded = true, onDismissRequest = onClose) {
        // Con sitio para los nombres enteros junto al pin y al botón de girar; en un teléfono, hasta donde llegue la pantalla.
        Spacer(Modifier.width(MENU_WIDTH))
        @Composable
        fun option(command: String, label: String, pin: String? = null, turn: String? = null) {
            val h = state.handlers.getValue(command)
            val shortcut = state.config.shortcuts.label(command)
            DropdownMenuItem(
                text = { Text(label + (shortcut?.let { "    $it" } ?: ""), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                // El tic, a la izquierda del nombre, dice si está a la vista o activado.
                leadingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (h.checked() == true) "✓" else "", Modifier.width(18.dp))
                        MenuIcon(state, command, 20.dp)
                    }
                },
                trailingIcon = pin?.let {
                    {
                        val bar = label.removePrefix("Ver ")
                        Row {
                            BarPin(state, it, if (bar.startsWith("panel")) "del $bar" else "de la $bar")
                            if (turn != null) TurnButton(state, turn)
                        }
                    }
                },
                enabled = h.enabled(),
                onClick = {
                    onClose()
                    state.run(command)
                },
            )
        }
        option("verBarraSuperior", "Ver barra superior", pin = "fijarBarraSuperior", turn = "girarBarraSuperior")
        option("verBarraHerramientas", "Ver barra de herramientas", pin = "fijarBarraHerramientas", turn = "girarBarraHerramientas")
        option("verBarraInferior", "Ver barra inferior", pin = "fijarBarraInferior", turn = "girarBarraInferior")
        option("panelNavegacion", "Ver panel de navegación", pin = "fijarPanelNavegacion", turn = "girarPanelNavegacion")
        HorizontalDivider()
        option("modoVisualizacion", "Modo visualización")
        HorizontalDivider()
        // Siempre a mano, aunque se haya quitado de la cinta (RF-061).
        option("opciones", "Opciones…")
        HorizontalDivider()
        val headings = remember(state.version) { state.headings() }
        if (headings.isEmpty()) {
            Text(
                if (state.doc == null) "Índice: no hay ningún documento abierto" else "Índice: el documento no tiene títulos",
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            // Tamaño fijo: un documento largo tiene cientos de títulos y solo se crean los que se ven.
            LazyColumn(Modifier.width(MENU_WIDTH).height(minOf(headings.size * 36, 288).dp)) {
                items(headings) { h ->
                    Row(
                        Modifier.fillMaxWidth().height(36.dp).clickable {
                            onClose()
                            state.goToHeading(h)
                        }.padding(start = (12 + 14 * (h.level - 1).coerceAtMost(6)).dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            h.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (h.level == 1) FontWeight.SemiBold else FontWeight.Normal,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pin a la derecha de cada "Ver barra…" del menú ☰ (Ocram, 2026-12-27): puesto, la barra se queda
 * fija, y a la vista si estaba oculta; quitado, sale al llevar el ratón a su lado de la ventana o al
 * pulsarlo. No cierra el menú.
 */
@Composable
internal fun BarPin(state: AppState, command: String, bar: String) {
    val h = state.handlers.getValue(command)
    val pinned = h.checked() == true
    val color = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)).clickable { state.run(command) }
            .semantics { contentDescription = "Pin $bar: " + if (pinned) (if (bar.startsWith("del ")) "fijo" else "fija") else "sale al pasar el ratón o pulsar" },
        contentAlignment = Alignment.Center,
    ) { PinIcon(pinned, color) }
}

/** A la derecha del pin: pasa la barra al lado siguiente en el sentido de las agujas del reloj. No cierra el menú. */
@Composable
private fun TurnButton(state: AppState, command: String) {
    val label = com.procesadortexto.shared.commands.CommandCatalog.info(command)?.label ?: command
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)).clickable { state.run(command) }.semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { MenuIcon(state, command, 20.dp) }
}

/** Ancho del menú ☰. */
private val MENU_WIDTH = 368.dp
