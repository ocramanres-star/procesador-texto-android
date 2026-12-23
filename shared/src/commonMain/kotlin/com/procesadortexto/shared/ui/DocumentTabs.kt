package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Pestaña que se está arrastrando fuera de la barra (RF-051): su nombre y dónde va, en la ventana. */
class TabDrag {
    var name by mutableStateOf<String?>(null)
        internal set
    var at by mutableStateOf(Offset.Zero)
        internal set

    /** Ya está fuera de la barra: al soltarla se abre en una ventana nueva. */
    var outside by mutableStateOf(false)
        internal set
}

/** Lo que hay que alejar la pestaña de su barra para sacarla. */
private val PULL_OUT = 32.dp

/**
 * Pestañas de los documentos abiertos en esta ventana (RF-044): un clic cambia de documento, ✕ lo
 * cierra (preguntando si tiene cambios) y • marca los que tienen cambios sin guardar. Solo se ven
 * con dos documentos o más, para no quitar sitio a las páginas.
 *
 * Con el clic derecho (o la pulsación larga) se abre su menú: abrir en una ventana nueva y vista
 * doble. Arrastrada con el botón izquierdo, o con el dedo tras mantenerla pulsada, y soltada fuera
 * de la barra, pasa a una ventana nueva (Ocram, 2026-12-23).
 */
@Composable
internal fun DocumentTabs(state: AppState, drag: TabDrag) {
    if (state.docs.size < 2) return
    @Suppress("UNUSED_VARIABLE") val v = state.version
    var bar by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .onGloballyPositioned { bar = it }
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (d in state.docs.toList()) key(d.id) {
            val active = d === state.doc
            var menu by remember { mutableStateOf(false) }
            var here by remember { mutableStateOf<LayoutCoordinates?>(null) }
            val name = (if (d.editor.modified) "• " else "") + d.name
            val shownName by rememberUpdatedState(name)
            Box {
                Row(
                    Modifier
                        .onGloballyPositioned { here = it }
                        .background(if (active) MaterialTheme.colorScheme.surface else Color.Transparent)
                        .pointerInput(d) {
                            tabGestures(
                                onMenu = { menu = true },
                                onMove = { p ->
                                    val at = here?.takeIf { it.isAttached }?.localToRoot(p)
                                    if (at != null && state.canMoveToNewWindow()) {
                                        val b = bar?.takeIf { it.isAttached }
                                        val top = b?.localToRoot(Offset.Zero)?.y ?: 0f
                                        val bottom = top + (b?.size?.height ?: 0)
                                        drag.at = at
                                        drag.outside = at.y > bottom + PULL_OUT.toPx() || at.y < top - PULL_OUT.toPx() ||
                                            at.x < 0f || at.x > (b?.size?.width?.toFloat() ?: Float.MAX_VALUE)
                                        drag.name = shownName
                                    }
                                },
                                onEnd = { dropped ->
                                    val out = drag.outside && drag.name != null
                                    drag.name = null
                                    drag.outside = false
                                    if (dropped && out) state.moveToNewWindow(d)
                                },
                            )
                        }
                        .clickable { state.switchTo(state.docs.indexOf(d)) }
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.inSplit(d)) FlatIcon("vistaDoble", 14.dp, Modifier.padding(end = 4.dp), MaterialTheme.colorScheme.primary)
                    Text(
                        name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    TextButton(onClick = { state.closeDocument(d) }) { Text("✕", maxLines = 1) }
                }
                if (menu) KeepBarsOpen()
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    @Composable
                    fun item(label: String, icon: String, enabled: Boolean, action: () -> Unit) = DropdownMenuItem(
                        text = { Text(label, maxLines = 1, softWrap = false) },
                        leadingIcon = { MenuIcon(state, icon, 20.dp) },
                        enabled = enabled,
                        onClick = { menu = false; action() },
                    )
                    item("Abrir en ventana nueva", "nuevaVentana", state.canMoveToNewWindow()) { state.moveToNewWindow(d) }
                    if (state.inSplit(d)) item("Quitar de la vista doble", "vistaDoble", true) { state.closeSplit() }
                    else item("Añadir a vista doble", "vistaDoble", !state.viewing) { state.addToSplit(d) }
                }
            }
        }
    }
}

/**
 * Gestos de una pestaña: clic derecho o pulsación larga del dedo sin moverse → [onMenu]; arrastre
 * con el botón izquierdo, o con el dedo tras la pulsación larga → [onMove] y, al acabar, [onEnd]
 * (true si se ha soltado). El clic y el desplazamiento de la barra siguen siendo de quien eran.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.tabGestures(onMenu: () -> Unit, onMove: (Offset) -> Unit, onEnd: (Boolean) -> Unit) {
    awaitEachGesture {
        val first = awaitPointerEvent(PointerEventPass.Initial)
        val down = first.changes.firstOrNull()?.takeIf { first.type == PointerEventType.Press && it.pressed } ?: return@awaitEachGesture
        if (first.buttons.isSecondaryPressed) {
            first.changes.forEach { it.consume() }
            onMenu()
            return@awaitEachGesture
        }
        val touch = down.type != PointerType.Mouse
        if (!touch && !first.buttons.isPrimaryPressed) return@awaitEachGesture
        val slop = viewConfiguration.touchSlop

        /** true = se ha movido; false = se ha soltado. */
        suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.moved(): Boolean {
            while (true) {
                val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return false
                if (!c.pressed) return false
                if ((c.position - down.position).getDistance() > slop) return true
            }
        }
        var dragging = false
        if (touch) {
            // Moverse antes de tiempo es desplazar la barra de pestañas; soltar, un toque.
            if (withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { moved() } != null) return@awaitEachGesture
        } else {
            if (!moved()) return@awaitEachGesture
            dragging = true
        }
        var dropped = false
        try {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                val released = !c.pressed
                if (!dragging && (c.position - down.position).getDistance() > slop) dragging = true
                e.changes.forEach { it.consume() }
                if (dragging) onMove(c.position)
                if (released) {
                    dropped = true
                    break
                }
            }
        } finally {
            onEnd(dropped && dragging)
        }
        if (dropped && !dragging) onMenu()
    }
}

/** La pestaña arrastrada, junto al puntero, con lo que pasará al soltarla. */
@Composable
internal fun DraggedTab(drag: TabDrag) {
    val name = drag.name ?: return
    Box(Modifier.fillMaxSize()) {
        Surface(
            Modifier.offset { IntOffset((drag.at.x + 12.dp.toPx()).roundToInt(), (drag.at.y + 12.dp.toPx()).roundToInt()) },
            shape = RoundedCornerShape(6.dp),
            color = if (drag.outside) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                if (drag.outside) Text("Suelta para abrirlo en una ventana nueva", style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    }
}

/**
 * El documento activo o, con la vista doble (Ocram, 2026-12-23), los dos: uno a cada lado, o uno
 * encima del otro si la ventana es estrecha. El activo es [active], con todo lo que se edita; el
 * otro se desplaza igual y, al pulsarlo, pasa a ser el activo.
 */
@Composable
internal fun DocumentPanes(state: AppState, modifier: Modifier, active: @Composable (Modifier) -> Unit) {
    val pair = state.split
    if (pair == null) {
        active(modifier)
        return
    }
    BoxWithConstraints(modifier) {
        val sideBySide = maxWidth >= 600.dp
        val total = if (sideBySide) constraints.maxWidth else constraints.maxHeight

        @Composable
        fun pane(d: OpenDocument, m: Modifier) = Column(m) {
            PaneTitle(state, d)
            if (d === state.doc) active(Modifier.weight(1f).fillMaxWidth()) else OtherDocument(state, d, Modifier.weight(1f).fillMaxWidth())
        }

        val separator = Modifier.testTag("separadorVistaDoble").background(MaterialTheme.colorScheme.outlineVariant)
            .pointerHoverIcon(com.procesadortexto.shared.imagePointerIcon(if (sideBySide) 1 else 0, if (sideBySide) 0 else 1))
            .pointerInput(sideBySide, total) {
                detectDragGestures(onDragEnd = { state.refit() }) { change, amount ->
                    change.consume()
                    val step = (if (sideBySide) amount.x else amount.y) / total
                    state.splitFraction = (state.splitFraction + step).coerceIn(0.2f, 0.8f)
                }
            }
        val f = state.splitFraction
        if (sideBySide) Row(Modifier.fillMaxSize()) {
            pane(pair.first, Modifier.weight(f).fillMaxHeight())
            Box(separator.width(8.dp).fillMaxHeight())
            pane(pair.second, Modifier.weight(1f - f).fillMaxHeight())
        } else Column(Modifier.fillMaxSize()) {
            pane(pair.first, Modifier.weight(f).fillMaxWidth())
            Box(separator.height(8.dp).fillMaxWidth())
            pane(pair.second, Modifier.weight(1f - f).fillMaxWidth())
        }
    }
}

/** Nombre de cada lado de la vista doble; el activo, resaltado (la cinta y la barra inferior son suyas). */
@Composable
private fun PaneTitle(state: AppState, d: OpenDocument) {
    @Suppress("UNUSED_VARIABLE") val v = state.version
    val active = d === state.doc
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(if (active) colors.primaryContainer else colors.surfaceVariant)
            .clickable { state.switchTo(state.docs.indexOf(d)) }
            .padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (if (d.editor.modified) "• " else "") + d.name,
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        // Deja de verse este; el otro se queda con toda la ventana.
        Text(
            "✕",
            Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { state.hideFromSplit(d) }.padding(horizontal = 12.dp, vertical = 4.dp),
            color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
        )
    }
}

/** El documento de la vista doble que no está activo: se ve y se desplaza, sin cursor. */
@Composable
private fun OtherDocument(state: AppState, d: OpenDocument, modifier: Modifier) {
    @Suppress("UNUSED_VARIABLE") val v = state.version
    DocumentView(
        pages = d.editor.pages,
        zoom = state.zoom,
        onZoomChange = { state.zoom = it },
        listState = d.listState,
        modifier = modifier,
        onPointer = { state.pointerOnOther(d, it) },
        pinchZoom = state.ui.touchMode,
        dark = state.ui.dark,
        hScroll = d.horizontalScroll,
        verticalScrollbar = state.ui.verticalScrollbar,
        horizontalScrollbar = state.ui.horizontalScrollbar,
    )
}
