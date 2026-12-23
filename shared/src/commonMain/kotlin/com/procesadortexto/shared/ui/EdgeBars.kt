package com.procesadortexto.shared.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** Barras fijas en pantalla (RF-063): la superior, la de herramientas y la inferior. */
data class ShownBars(val top: Boolean, val tools: Boolean, val bottom: Boolean)

internal val NO_BARS = ShownBars(top = false, tools = false, bottom = false)

/**
 * Barras ocultas (RF-063): salen por encima del documento al llevar el ratón al borde de arriba o
 * de abajo (o al tocarlo) y se van cuando el puntero sale de ellas, salvo con un menú suyo abierto.
 */
class EdgeBars {
    var topShown by mutableStateOf(false)
    var bottomShown by mutableStateOf(false)
    internal var topHeight = 0
    internal var bottomHeight = 0
    internal var cornerSize = IntSize.Zero

    /** Menús abiertos de las barras. */
    internal var openMenus = 0

    /**
     * Puntero en [y] de una ventana de alto [height]; [edge] es el grosor del borde sensible, en
     * píxeles. Con un botón pulsado ([dragging]) no salen: se está seleccionando o arrastrando algo.
     */
    internal fun pointerAt(y: Float, height: Float, edge: Float, dragging: Boolean, topHidden: Boolean, bottomHidden: Boolean) {
        if (dragging) return
        if (topHidden && y <= edge) topShown = true
        else if (topShown && openMenus == 0 && y > topHeight) topShown = false
        if (bottomHidden && y >= height - edge) bottomShown = true
        else if (bottomShown && openMenus == 0 && y < height - bottomHeight) bottomShown = false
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
 * [content] con las barras fijas y, por encima, [top] o [bottom] cuando están ocultas y el puntero
 * llega a su borde; [touchEdge] es el grosor de ese borde para el dedo. [corner] se ve abajo a la izquierda mientras la barra inferior no se ve.
 */
@Composable
internal fun EdgeBarsBox(
    bars: EdgeBars,
    topHidden: Boolean,
    bottomHidden: Boolean,
    touchEdge: Dp,
    modifier: Modifier,
    top: @Composable () -> Unit,
    bottom: @Composable () -> Unit,
    corner: (@Composable () -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val fingerEdge by rememberUpdatedState(touchEdge)
    val hidden by rememberUpdatedState(topHidden to bottomHidden)
    val hasCorner by rememberUpdatedState(corner != null && bottomHidden)
    LaunchedEffect(topHidden) { if (!topHidden) bars.topShown = false }
    LaunchedEffect(bottomHidden) { if (!bottomHidden) bars.bottomShown = false }
    Box(
        modifier.pointerInput(bars) {
            awaitPointerEventScope {
                while (true) {
                    // Paso inicial y sin consumir: el documento y las barras reciben lo mismo que siempre.
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Exit) continue
                    val change = event.changes.firstOrNull() ?: continue
                    // Sobre el botón suelto de la esquina no sale la barra de abajo, que lo taparía al ir a pulsarlo.
                    val onCorner = hasCorner && !bars.bottomShown && change.position.x < bars.cornerSize.width && change.position.y >= size.height - bars.cornerSize.height
                    if (onCorner) continue
                    bars.pointerAt(
                        change.position.y, size.height.toFloat(), (if (change.type == PointerType.Touch) fingerEdge else EDGE).toPx(),
                        dragging = change.pressed && event.type != PointerEventType.Press,
                        topHidden = hidden.first, bottomHidden = hidden.second,
                    )
                }
            }
        },
    ) {
        Column(Modifier.fillMaxSize(), content = content)
        if (topHidden && bars.topShown) {
            Surface(Modifier.align(Alignment.TopCenter).fillMaxWidth().onSizeChanged { bars.topHeight = it.height }, shadowElevation = 6.dp) { top() }
        }
        if (bottomHidden && bars.bottomShown) {
            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { bars.bottomHeight = it.height }, shadowElevation = 6.dp) { bottom() }
        } else if (bottomHidden && corner != null) {
            Box(Modifier.align(Alignment.BottomStart).onSizeChanged { bars.cornerSize = it }) { corner() }
        }
    }
}

/** Grosor del borde de la pantalla que hace salir las barras. */
internal val EDGE = 4.dp

/** El mismo borde para el dedo en el modo visualización, donde solo queda a la vista el botón ☰. */
internal val READING_TOUCH_EDGE = 24.dp
