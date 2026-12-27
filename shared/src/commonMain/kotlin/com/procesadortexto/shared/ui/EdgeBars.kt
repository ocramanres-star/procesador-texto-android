package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.config.BarSide
import com.procesadortexto.shared.config.ThemePart

/** Un sí o no de cada barra (RF-063): la superior, la de herramientas y la inferior. */
data class ShownBars(val top: Boolean, val tools: Boolean, val bottom: Boolean) {
    infix fun and(o: ShownBars) = ShownBars(top && o.top, tools && o.tools, bottom && o.bottom)
    operator fun not() = ShownBars(!top, !tools, !bottom)
}

internal val NO_BARS = ShownBars(top = false, tools = false, bottom = false)

/** Cuándo se ve una barra: las tres posibilidades de su casilla del menú ☰ y de su pin. */
enum class BarMode(val label: String) {
    PINNED("Siempre visible"), AUTO("Al llevar el ratón a su lado o pulsarlo"), HIDDEN("Oculta");

    companion object {
        fun of(shown: Boolean, pinned: Boolean) = if (!shown) HIDDEN else if (pinned) PINNED else AUTO
    }
}

/**
 * Barras sin fijar (RF-063): salen por encima del documento al llevar el ratón al borde de la ventana
 * en el que están colocadas (o al tocarlo) y se van cuando el puntero sale de ellas, salvo con un
 * menú suyo abierto.
 */
class EdgeBars {
    /** Lados cuyas barras han salido. */
    var shown by mutableStateOf(emptySet<BarSide>())
        private set

    /** Lo que ocupan, desde su borde, las barras que han salido por cada lado, en píxeles. */
    internal val thickness = IntArray(BarSide.entries.size)
    internal var cornerSize = IntSize.Zero

    /** Menús abiertos de las barras. */
    internal var openMenus = 0

    /** Lado abierto con un clic en una barra de otro sitio: no se va hasta que el puntero pase por él o se pulse fuera. */
    private var called: BarSide? = null

    /** Lado en el que se ha llamado a la barra de herramientas con un clic en una pestaña: sale aunque esté oculta. */
    var toolsCalled by mutableStateOf<BarSide?>(null)
        private set

    /** Saca la barra de herramientas, que está en [side], sin llevar el puntero a su borde. */
    internal fun callTools(side: BarSide) {
        shown = shown + side
        called = side
        toolsCalled = side
    }

    /** Saca las barras de [side] (con la barrita, sin puntero: lector de pantalla o teclado). */
    internal fun open(side: BarSide) {
        shown = shown + side
        called = side
    }

    internal fun hide(sides: Set<BarSide> = BarSide.entries.toSet()) {
        if (shown.any { it in sides }) shown = shown - sides
        if (toolsCalled in sides) toolsCalled = null
    }

    /**
     * Puntero en [at] de una ventana de tamaño [size]; [edge] es el grosor del borde sensible de cada
     * lado, en píxeles, y [hidden], los lados que tienen alguna barra sin fijar. Con un botón pulsado
     * ([dragging]) no salen: se está seleccionando o arrastrando algo. [press]: acaba de pulsarse.
     */
    internal fun pointerAt(at: Offset, size: IntSize, edge: (BarSide) -> Float, dragging: Boolean, hidden: Set<BarSide>, press: Boolean = false) {
        if (dragging) return
        for (side in BarSide.entries) {
            val distance = when (side) {
                BarSide.TOP -> at.y
                BarSide.BOTTOM -> size.height - at.y
                BarSide.LEFT -> at.x
                BarSide.RIGHT -> size.width - at.x
            }
            val inside = distance <= thickness[side.ordinal]
            if (side == called && (inside || press)) called = null
            if (side in hidden && distance <= edge(side)) shown = shown + side
            else if (side in shown && openMenus == 0 && !inside && side != called) hide(setOf(side))
        }
    }
}

val LocalEdgeBars = staticCompositionLocalOf<EdgeBars?> { null }

/** Mientras está en pantalla (un menú de una barra abierto), las barras que han salido no se van. */
@Composable
internal fun KeepBarsOpen() {
    val bars = LocalEdgeBars.current ?: return
    DisposableEffect(bars) {
        bars.openMenus++
        onDispose { bars.openMenus-- }
    }
}

/**
 * [content] con las barras fijas y, por encima, las de un lado ([barsAt]) cuando alguna está sin fijar
 * ([hidden]) y el puntero llega a ese borde; [touchEdge] es el grosor de cada borde para el dedo.
 * [penHover]: el lápiz también las saca al acercarse sin tocar.
 * [corner], si no es null, se ve abajo a la izquierda.
 * En cada lado con barras sin fijar hay una barrita que dice dónde pulsar, como en PiExplorer: con [strips],
 * en una franja propia del borde; si no, por encima del contenido. [names]: las barras que saca.
 */
@Composable
internal fun EdgeBarsBox(
    bars: EdgeBars,
    hidden: Set<BarSide>,
    touchEdge: (BarSide) -> Dp,
    penHover: Boolean,
    modifier: Modifier,
    strips: Boolean,
    names: (BarSide) -> String,
    barsAt: @Composable (BarSide) -> Unit,
    corner: (@Composable () -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val fingerEdge by rememberUpdatedState(touchEdge)
    val hiddenNow by rememberUpdatedState(hidden)
    val hoverPen by rememberUpdatedState(penHover)
    val withStrips by rememberUpdatedState(strips)
    val hasCorner by rememberUpdatedState(corner != null)
    LaunchedEffect(hidden) { bars.hide(BarSide.entries.toSet() - hidden - setOfNotNull(bars.toolsCalled)) }
    Box(
        modifier.pointerInput(bars) {
            awaitPointerEventScope {
                while (true) {
                    // Paso inicial y sin consumir: el documento y las barras reciben lo mismo que siempre.
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Exit) continue
                    val change = event.changes.firstOrNull() ?: continue
                    if (change.type == PointerType.Stylus && !change.pressed && !hoverPen) continue
                    // Sobre el botón suelto de la esquina no sale la barra de ese borde, que lo taparía al ir a pulsarlo.
                    val onCorner = hasCorner && change.position.x < bars.cornerSize.width && change.position.y >= size.height - bars.cornerSize.height
                    if (onCorner) continue
                    bars.pointerAt(
                        change.position, size, { (if (change.type == PointerType.Mouse) (if (withStrips) HANDLE_STRIP else EDGE) else fingerEdge(it)).toPx() },
                        dragging = change.pressed && event.type != PointerEventType.Press,
                        hidden = hiddenNow, press = event.type == PointerEventType.Press,
                    )
                }
            }
        },
    ) {
        @Composable
        fun strip(side: BarSide) {
            if (strips && side in hidden) Themed(ThemePart.TOOLS) {
                Box(
                    (if (side.vertical) Modifier.fillMaxHeight().width(HANDLE_STRIP) else Modifier.fillMaxWidth().height(HANDLE_STRIP))
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center,
                ) { BarHandle(bars, side, names(side), MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Column(Modifier.fillMaxSize()) {
            strip(BarSide.TOP)
            Row(Modifier.weight(1f).fillMaxWidth()) {
                strip(BarSide.LEFT)
                Column(Modifier.weight(1f).fillMaxHeight(), content = content)
                strip(BarSide.RIGHT)
            }
            strip(BarSide.BOTTOM)
        }
        for (side in BarSide.entries) {
            val out = side in bars.shown && (side in hidden || side == bars.toolsCalled)
            if (!out && (strips || side !in hidden)) continue
            val place = when (side) {
                BarSide.TOP -> Alignment.TopCenter
                BarSide.BOTTOM -> Alignment.BottomCenter
                BarSide.LEFT -> Alignment.CenterStart
                BarSide.RIGHT -> Alignment.CenterEnd
            }
            // Leyendo, la barrita va encima de la página, sin quitarle sitio (blanca, como el documento: el gris no depende del tema).
            if (!out) {
                Box(Modifier.align(place).padding(6.dp)) { BarHandle(bars, side, names(side), Color(0x99616161)) }
                continue
            }
            Surface(
                Modifier.align(place).then(if (side.vertical) Modifier.fillMaxHeight() else Modifier.fillMaxWidth())
                    .onSizeChanged { bars.thickness[side.ordinal] = if (side.vertical) it.width else it.height },
                shadowElevation = 6.dp,
            ) { barsAt(side) }
        }
        if (corner != null) Box(Modifier.align(Alignment.BottomStart).onSizeChanged { bars.cornerSize = it }) { corner() }
    }
}

/** La barrita de un lado con barras sin fijar: horizontal arriba y abajo, vertical a los lados. */
@Composable
private fun BarHandle(bars: EdgeBars, side: BarSide, names: String, color: Color) {
    Box(
        (if (side.vertical) Modifier.size(4.dp, 40.dp) else Modifier.size(40.dp, 4.dp))
            .background(color, RoundedCornerShape(2.dp))
            .semantics {
                contentDescription = "Mostrar: $names"
                onClick { bars.open(side); true }
            },
    )
}

/** Lo que ocupa la franja de la barrita, como en PiExplorer. */
internal val HANDLE_STRIP = 18.dp

/** Grosor del borde de la pantalla que hace salir las barras. */
internal val EDGE = 4.dp

/** El mismo borde para el dedo y el lápiz: más ancho, porque no llegan a la última línea de la pantalla. */
internal val TOUCH_EDGE = 24.dp

/** Y con una barra fija en ese lado, para que pulsar sus botones no saque la otra. */
internal val TOUCH_EDGE_WITH_BAR = 8.dp
