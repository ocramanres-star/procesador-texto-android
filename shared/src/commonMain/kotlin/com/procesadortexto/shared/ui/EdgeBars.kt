package com.procesadortexto.shared.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.config.BarSide

/** Barras fijas en pantalla (RF-063): la superior, la de herramientas y la inferior. */
data class ShownBars(val top: Boolean, val tools: Boolean, val bottom: Boolean)

internal val NO_BARS = ShownBars(top = false, tools = false, bottom = false)

/**
 * Barras ocultas (RF-063): salen por encima del documento al llevar el ratón al borde de la ventana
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

    /** Saca las barras de [side] sin llevar el puntero a su borde. */
    internal fun call(side: BarSide) {
        shown = shown + side
        called = side
    }

    internal fun hide(sides: Set<BarSide> = BarSide.entries.toSet()) {
        if (shown.any { it in sides }) shown = shown - sides
    }

    /**
     * Puntero en [at] de una ventana de tamaño [size]; [edge] es el grosor del borde sensible, en
     * píxeles, y [hidden], los lados que tienen alguna barra oculta. Con un botón pulsado
     * ([dragging]) no salen: se está seleccionando o arrastrando algo. [press]: acaba de pulsarse.
     */
    internal fun pointerAt(at: Offset, size: IntSize, edge: Float, dragging: Boolean, hidden: Set<BarSide>, press: Boolean = false) {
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
            if (side in hidden && distance <= edge) shown = shown + side
            else if (side in shown && openMenus == 0 && !inside && side != called) shown = shown - side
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
 * [content] con las barras fijas y, por encima, las de un lado ([barsAt]) cuando alguna está oculta
 * ([hidden]) y el puntero llega a ese borde; [touchEdge] es el grosor del borde para el dedo.
 * [corner], si no es null, se ve abajo a la izquierda.
 */
@Composable
internal fun EdgeBarsBox(
    bars: EdgeBars,
    hidden: Set<BarSide>,
    touchEdge: Dp,
    modifier: Modifier,
    barsAt: @Composable (BarSide) -> Unit,
    corner: (@Composable () -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val fingerEdge by rememberUpdatedState(touchEdge)
    val hiddenNow by rememberUpdatedState(hidden)
    val hasCorner by rememberUpdatedState(corner != null)
    LaunchedEffect(hidden) { bars.hide(BarSide.entries.toSet() - hidden) }
    Box(
        modifier.pointerInput(bars) {
            awaitPointerEventScope {
                while (true) {
                    // Paso inicial y sin consumir: el documento y las barras reciben lo mismo que siempre.
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Exit) continue
                    val change = event.changes.firstOrNull() ?: continue
                    // Sobre el botón suelto de la esquina no sale la barra de ese borde, que lo taparía al ir a pulsarlo.
                    val onCorner = hasCorner && change.position.x < bars.cornerSize.width && change.position.y >= size.height - bars.cornerSize.height
                    if (onCorner) continue
                    bars.pointerAt(
                        change.position, size, (if (change.type == PointerType.Touch) fingerEdge else EDGE).toPx(),
                        dragging = change.pressed && event.type != PointerEventType.Press,
                        hidden = hiddenNow, press = event.type == PointerEventType.Press,
                    )
                }
            }
        },
    ) {
        Column(Modifier.fillMaxSize(), content = content)
        for (side in BarSide.entries) {
            if (side !in hidden || side !in bars.shown) continue
            val place = when (side) {
                BarSide.TOP -> Alignment.TopCenter
                BarSide.BOTTOM -> Alignment.BottomCenter
                BarSide.LEFT -> Alignment.CenterStart
                BarSide.RIGHT -> Alignment.CenterEnd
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

/** Grosor del borde de la pantalla que hace salir las barras. */
internal val EDGE = 4.dp

/** El mismo borde para el dedo en el modo visualización, donde solo queda a la vista el botón ☰. */
internal val READING_TOUCH_EDGE = 24.dp
