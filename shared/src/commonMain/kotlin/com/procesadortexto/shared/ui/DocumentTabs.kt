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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.config.BarSide
import com.procesadortexto.shared.config.PartColor
import com.procesadortexto.shared.config.ThemeColor
import com.procesadortexto.shared.config.ThemePart
import kotlin.math.roundToInt

/** Pestaña que se está arrastrando fuera de la barra (RF-051): su nombre y dónde va, en la ventana. */
class TabDrag {
    var name by mutableStateOf<String?>(null)
        internal set
    var at by mutableStateOf(Offset.Zero)
        internal set

    /** Qué pasará al soltarla. */
    internal var target by mutableStateOf(TabTarget.NONE)

    /** Sitio de cada vista de la vista doble en la ventana, con su barra de pestañas. */
    internal val views = arrayOfNulls<Rect>(2)
}

/** Dónde caería la pestaña que se arrastra: en su barra, en una ventana nueva o en la otra vista. */
internal enum class TabTarget { NONE, NEW_WINDOW, OTHER_VIEW }

/** Lo que hay que alejar la pestaña de su barra para sacarla. */
private val PULL_OUT = 32.dp

/**
 * Pestañas de los documentos abiertos en esta ventana (RF-044): un clic cambia de documento, ✕ lo
 * cierra (preguntando si tiene cambios) y • marca los que tienen cambios sin guardar. Solo se ven
 * con dos documentos o más, para no quitar sitio a las páginas. En la vista doble cada vista lleva
 * las suyas ([side]: 0, izquierda; 1, derecha), y una pestaña pasa de una a otra desde su menú o
 * arrastrándola hasta allí (Ocram, 2026-12-23).
 *
 * Con el clic derecho (o la pulsación larga) se abre su menú: abrir en una ventana nueva y vista
 * doble. Arrastrada con el botón izquierdo, o con el dedo tras mantenerla pulsada, y soltada fuera
 * de la barra, pasa a una ventana nueva (Ocram, 2026-12-23).
 */
@Composable
internal fun DocumentTabs(state: AppState, drag: TabDrag, side: Int? = null) {
    if (side == null && (state.docs.size < 2 || state.split != null)) return
    Themed(ThemePart.DOCUMENT_TABS) { ThemedDocumentTabs(state, drag, side) }
}

@Composable
private fun ThemedDocumentTabs(state: AppState, drag: TabDrag, side: Int?) {
    val theme = LocalAppTheme.current
    val activeView = side != null && state.doc?.side == side
    @Suppress("UNUSED_VARIABLE") val v = state.version
    var bar by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val vertical = state.ui.documentTabsSide.vertical
    TabStrip(
        vertical,
        (if (vertical) Modifier.fillMaxHeight().width(TAB_COLUMN) else Modifier.fillMaxWidth()).background(if (activeView) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .onGloballyPositioned { bar = it },
    ) {
        for (d in if (side == null) state.docs.toList() else state.tabsOf(side)) key(d.id) {
            val active = d === state.doc
            // En la otra vista también hay una pestaña a la vista, aunque no sea la activa.
            val shown = active || side != null && state.split?.let { d === it.first || d === it.second } == true
            var menu by remember { mutableStateOf(false) }
            var here by remember { mutableStateOf<LayoutCoordinates?>(null) }
            val name = (if (d.editor.modified) "• " else "") + d.name
            val shownName by rememberUpdatedState(name)
            Box {
                Row(
                    Modifier
                        .onGloballyPositioned { here = it }
                        .background(if (shown) theme.of(ThemePart.ACTIVE_DOCUMENT, PartColor.BACKGROUND) else Color.Transparent)
                        .pointerInput(d) {
                            tabGestures(
                                onMenu = { menu = true },
                                onMove = { p ->
                                    val at = here?.takeIf { it.isAttached }?.localToRoot(p)
                                    if (at != null) {
                                        val b = bar?.takeIf { it.isAttached }
                                        val top = b?.localToRoot(Offset.Zero) ?: Offset.Zero
                                        val right = top.x + (b?.size?.width?.toFloat() ?: Float.MAX_VALUE)
                                        val bottom = top.y + (b?.size?.height ?: 0)
                                        drag.at = at
                                        // Hay que alejarla de la barra; por los extremos basta con salirse.
                                        val out = PULL_OUT.toPx()
                                        val (outX, outY) = if (vertical) out to 0f else 0f to out
                                        drag.target = when {
                                            side != null && drag.views[1 - side]?.contains(at) == true -> TabTarget.OTHER_VIEW
                                            state.canMoveToNewWindow() && (at.y > bottom + outY || at.y < top.y - outY ||
                                                at.x < top.x - outX || at.x > right + outX) -> TabTarget.NEW_WINDOW
                                            else -> TabTarget.NONE
                                        }
                                        drag.name = shownName
                                    }
                                },
                                onEnd = { dropped ->
                                    val target = if (drag.name != null) drag.target else TabTarget.NONE
                                    drag.name = null
                                    drag.target = TabTarget.NONE
                                    if (dropped) when (target) {
                                        TabTarget.NEW_WINDOW -> state.moveToNewWindow(d)
                                        TabTarget.OTHER_VIEW -> state.moveToOtherView(d)
                                        TabTarget.NONE -> {}
                                    }
                                },
                            )
                        }
                        .clickable { state.switchTo(state.docs.indexOf(d)) }
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        name,
                        style = if (active) partTextStyle(ThemePart.ACTIVE_DOCUMENT, MaterialTheme.typography.bodyMedium) else MaterialTheme.typography.bodyMedium,
                        color = if (active) theme.of(ThemePart.ACTIVE_DOCUMENT, PartColor.TEXT) else MaterialTheme.colorScheme.onSurface,
                        maxLines = if (vertical) 2 else 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = if (vertical) Modifier.weight(1f) else Modifier,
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
                    for ((window, target) in if (state.viewing) emptyList() else state.otherWindows) {
                        item("Pasar a la ventana de $window", "pasarAVentana", true) { state.moveToWindow(d, target) }
                    }
                    if (side != null) {
                        item("Pasar a la otra vista", "vistaDoble", state.tabsOf(side).size > 1) { state.moveToOtherView(d) }
                        item("Cerrar la vista doble", "vistaDoble", true) { state.closeSplit() }
                    } else item("Añadir a vista doble", "vistaDoble", !state.viewing) { state.addToSplit(d) }
                }
            }
        }
    }
}

/** Ancho de las pestañas de documentos puestas a un lado de la ventana (RF-061). */
private val TAB_COLUMN = 180.dp

/** Las pestañas, una al lado de otra o, a un lado de la ventana, una debajo de otra; se deslizan si no caben. */
@Composable
private fun TabStrip(vertical: Boolean, modifier: Modifier, tabs: @Composable () -> Unit) {
    if (vertical) Column(modifier.mouseScroll(vertical = true)) { tabs() }
    else Row(modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { tabs() }
}

/**
 * Gestos de una pestaña: clic derecho o pulsación larga del dedo sin moverse → [onMenu]; arrastre
 * con el botón izquierdo, o con el dedo tras la pulsación larga → [onMove] y, al acabar, [onEnd]
 * (true si se ha soltado). [onDown]: dónde empieza. El clic y el desplazamiento de la barra siguen siendo de quien eran.
 */
internal suspend fun androidx.compose.ui.input.pointer.PointerInputScope.tabGestures(onMenu: () -> Unit, onDown: (Offset) -> Unit = {}, onMove: (Offset) -> Unit, onEnd: (Boolean) -> Unit) {
    awaitEachGesture {
        val first = awaitPointerEvent(PointerEventPass.Initial)
        val down = first.changes.firstOrNull()?.takeIf { first.type == PointerEventType.Press && it.pressed } ?: return@awaitEachGesture
        if (first.buttons.isSecondaryPressed) {
            first.changes.forEach { it.consume() }
            onMenu()
            return@awaitEachGesture
        }
        onDown(down.position)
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
            // Junto al puntero, pero siempre entera dentro de la ventana.
            Modifier.layout { measurable, c ->
                val p = measurable.measure(c.copy(minWidth = 0, minHeight = 0))
                val gap = 12.dp.roundToPx()
                layout(c.maxWidth, c.maxHeight) {
                    p.place(
                        (drag.at.x.roundToInt() + gap).coerceIn(0, maxOf(0, c.maxWidth - p.width)),
                        (drag.at.y.roundToInt() + gap).coerceIn(0, maxOf(0, c.maxHeight - p.height)),
                    )
                }
            },
            shape = RoundedCornerShape(6.dp),
            color = if (drag.target != TabTarget.NONE) LocalAppTheme.current.of(ThemeColor.DROP) else MaterialTheme.colorScheme.surfaceVariant,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                val hint = when (drag.target) {
                    TabTarget.NEW_WINDOW -> "Suelta para abrirlo en una ventana nueva"
                    TabTarget.OTHER_VIEW -> "Suelta para pasarlo a esta vista"
                    TabTarget.NONE -> null
                }
                if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    }
}

/**
 * El documento activo o, con la vista doble (Ocram, 2026-12-23), dos vistas con sus pestañas: una a
 * cada lado, o una encima de la otra si la ventana es estrecha. El activo es [active], con todo lo que se edita; el
 * otro se desplaza igual y, al pulsarlo, pasa a ser el activo.
 */
@Composable
internal fun DocumentPanes(state: AppState, drag: TabDrag, modifier: Modifier, active: @Composable (Modifier) -> Unit) {
    val pair = state.split
    if (pair == null) {
        active(modifier)
        return
    }
    BoxWithConstraints(modifier) {
        val sideBySide = maxWidth >= 600.dp
        val total = if (sideBySide) constraints.maxWidth else constraints.maxHeight

        @Composable
        fun pane(side: Int, d: OpenDocument, m: Modifier) {
            val at = m.onGloballyPositioned { drag.views[side] = it.boundsInRoot() }
            val where = state.ui.documentTabsSide
            val first = where == BarSide.TOP || where == BarSide.LEFT
            val document: @Composable (Modifier) -> Unit = { if (d === state.doc) active(it) else OtherDocument(state, d, it) }
            // Las pestañas de cada vista, en el lado elegido para las de los documentos (RF-061).
            if (where.vertical) Row(at) {
                if (first) DocumentTabs(state, drag, side)
                document(Modifier.weight(1f).fillMaxHeight())
                if (!first) DocumentTabs(state, drag, side)
            } else Column(at) {
                if (first) DocumentTabs(state, drag, side)
                document(Modifier.weight(1f).fillMaxWidth())
                if (!first) DocumentTabs(state, drag, side)
            }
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
            pane(0, pair.first, Modifier.weight(f).fillMaxHeight())
            Box(separator.width(8.dp).fillMaxHeight())
            pane(1, pair.second, Modifier.weight(1f - f).fillMaxHeight())
        } else Column(Modifier.fillMaxSize()) {
            pane(0, pair.first, Modifier.weight(f).fillMaxWidth())
            Box(separator.height(8.dp).fillMaxWidth())
            pane(1, pair.second, Modifier.weight(1f - f).fillMaxWidth())
        }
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
        touchMode = state.ui.touchMode,
        controls = state.ui.controls,
        hScroll = d.horizontalScroll,
        verticalScrollbar = state.ui.verticalScrollbar,
        horizontalScrollbar = state.ui.horizontalScrollbar,
    )
}
