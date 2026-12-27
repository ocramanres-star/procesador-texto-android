package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.procesadortexto.shared.config.BarSide
import com.procesadortexto.shared.config.Corner
import com.procesadortexto.shared.config.ThemePart

/** Un sí o no de cada barra (RF-063): la superior, la de herramientas, la inferior y el panel de navegación (RF-017). */
data class ShownBars(val top: Boolean, val tools: Boolean, val bottom: Boolean, val navigation: Boolean = false) {
    infix fun and(o: ShownBars) = ShownBars(top && o.top, tools && o.tools, bottom && o.bottom, navigation && o.navigation)
    operator fun not() = ShownBars(!top, !tools, !bottom, !navigation)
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
 * Barras sin fijar (RF-063): salen por encima del documento al llevar el ratón a su sitio en el borde
 * de la ventana (o al tocarlo), y se van cuando el puntero sale de ellas, salvo con un menú suyo
 * abierto. Con una barra fija más hacia el borde, su sitio está justo detrás de esa.
 */
class EdgeBars {
    /** Lados cuyas barras han salido. */
    var shown by mutableStateOf(emptySet<BarSide>())
        private set

    /** Dónde está el sitio de las barras de cada lado (su franja o, sin ella, su línea), en píxeles de la ventana. */
    internal val places = mutableStateMapOf<BarSide, Rect>()

    /** Lo que ocupan, desde su sitio, las barras que han salido por cada lado, en píxeles. */
    internal val thickness = IntArray(BarSide.entries.size)

    /** La ventana, a la que se refieren todos los sitios. */
    internal var window by mutableStateOf<LayoutCoordinates?>(null)

    /** Dónde está el botón suelto de la esquina, en píxeles de la ventana. */
    internal var cornerPlace = Rect.Zero

    /** El documento, entre las barras fijas y las franjas: en sus esquinas va el botón suelto. */
    internal var area by mutableStateOf(Rect.Zero)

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

    /** Lo que hay entre el borde de la ventana y el sitio de las barras de [side]: las que están fijas delante. */
    private fun start(side: BarSide, size: IntSize): Float {
        val place = places[side] ?: return 0f
        return when (side) {
            BarSide.TOP -> place.top
            BarSide.BOTTOM -> size.height - place.bottom
            BarSide.LEFT -> place.left
            BarSide.RIGHT -> size.width - place.right
        }
    }

    /** [at] está a la altura del sitio de [side]: a un lado de la ventana, ni por encima ni por debajo de él. */
    private fun alongside(side: BarSide, at: Offset): Boolean {
        val place = places[side] ?: return true
        return if (side.vertical) at.y in place.top..place.bottom else at.x in place.left..place.right
    }

    /**
     * Puntero en [at] de una ventana de tamaño [size]; [edge] es el grosor de la zona sensible de cada
     * lado, en píxeles desde el sitio de sus barras, y [hidden], los lados que tienen alguna barra sin fijar. Con un botón pulsado
     * ([dragging]) no salen: se está seleccionando o arrastrando algo. [press]: acaba de pulsarse.
     */
    internal fun pointerAt(at: Offset, size: IntSize, edge: (BarSide) -> Float, dragging: Boolean, hidden: Set<BarSide>, press: Boolean = false) {
        if (dragging) return
        // Desde el sitio de las barras: negativa, sobre una barra fija que está más hacia el borde.
        fun distance(side: BarSide) = when (side) {
            BarSide.TOP -> at.y
            BarSide.BOTTOM -> size.height - at.y
            BarSide.LEFT -> at.x
            BarSide.RIGHT -> size.width - at.x
        } - start(side, size)
        fun inside(side: BarSide) = alongside(side, at) && distance(side) <= thickness[side.ordinal]
        val over = shown.filter { inside(it) && distance(it) >= 0f }
        for (side in BarSide.entries) {
            val inside = inside(side)
            if (side == called && (inside || press)) called = null
            // Lo que queda debajo de unas barras que ya han salido no saca otras.
            val reached = side in hidden && alongside(side, at) && distance(side) in 0f..edge(side) && over.none { it != side }
            if (reached) shown = shown + side
            else if (side in shown && openMenus == 0 && !inside && side != called) hide(setOf(side))
        }
    }
}

val LocalEdgeBars = staticCompositionLocalOf<EdgeBars?> { null }

/** Marca el sitio del documento: el botón suelto de la esquina se pone en él. */
internal fun Modifier.documentArea(bars: EdgeBars) = onGloballyPositioned { at ->
    bars.window?.takeIf { it.isAttached }?.let { bars.area = Rect(it.localPositionOf(at, Offset.Zero), at.size.toSize()) }
}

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
 * ([hidden]) y el puntero llega a su sitio; [touchEdge] es el grosor de ese sitio para el dedo.
 * [content] pone cada sitio, con la función que recibe, donde saldrán esas barras.
 * [penHover]: el lápiz también las saca al acercarse sin tocar.
 * [corner], si no es null, se ve en la esquina [cornerAt] de [EdgeBars.area].
 * En cada lado con barras sin fijar hay una barrita que dice dónde pulsar, como en PiExplorer: con [strips],
 * en una franja propia; si no, por encima del contenido. [names]: las barras que saca.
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
    cornerAt: Corner,
    content: @Composable ColumnScope.(@Composable (BarSide) -> Unit) -> Unit,
) {
    val fingerEdge by rememberUpdatedState(touchEdge)
    val hiddenNow by rememberUpdatedState(hidden)
    val hoverPen by rememberUpdatedState(penHover)
    val withStrips by rememberUpdatedState(strips)
    val hasCorner by rememberUpdatedState(corner != null)
    var windowSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(hidden) { bars.hide(BarSide.entries.toSet() - hidden - setOfNotNull(bars.toolsCalled)) }
    Box(
        modifier.onGloballyPositioned { bars.window = it; windowSize = it.size }.pointerInput(bars) {
            awaitPointerEventScope {
                while (true) {
                    // Paso inicial y sin consumir: el documento y las barras reciben lo mismo que siempre.
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Exit) continue
                    val change = event.changes.firstOrNull() ?: continue
                    if (change.type == PointerType.Stylus && !change.pressed && !hoverPen) continue
                    // Sobre el botón suelto de la esquina no sale la barra de ese borde, que lo taparía al ir a pulsarlo.
                    val onCorner = hasCorner && bars.cornerPlace.contains(change.position)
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
        val place: @Composable (BarSide) -> Unit = { side ->
            // Sin franja (leyendo, o al llamar a unas herramientas ocultas) solo marca el sitio, sin ocupar nada.
            val strip = strips && side in hidden
            val depth = if (strip) HANDLE_STRIP else 0.dp
            DisposableEffect(side) { onDispose { bars.places.remove(side) } }
            Themed(ThemePart.TOOLS) {
                Box(
                    (if (side.vertical) Modifier.fillMaxHeight().width(depth) else Modifier.fillMaxWidth().height(depth))
                        .onGloballyPositioned { at -> bars.window?.takeIf { it.isAttached }?.let { bars.places[side] = Rect(it.localPositionOf(at, Offset.Zero), at.size.toSize()) } }
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center,
                ) { if (strip) BarHandle(bars, side, names(side), MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Column(Modifier.fillMaxSize()) { content(place) }
        // Antes que las barras que salen, que mientras están fuera pasan por encima de él.
        if (corner != null) {
            val margins = with(LocalDensity.current) {
                val a = bars.area
                val (w, h) = windowSize
                fun gap(px: Float) = px.coerceAtLeast(0f).toDp()
                if (a.isEmpty) PaddingValues() else PaddingValues(gap(a.left), gap(a.top), gap(w - a.right), gap(h - a.bottom))
            }
            val align = if (cornerAt.bottom) (if (cornerAt.right) Alignment.BottomEnd else Alignment.BottomStart) else if (cornerAt.right) Alignment.TopEnd else Alignment.TopStart
            Box(
                // A la derecha, sin tapar la barra de desplazamiento.
                Modifier.align(align).padding(margins).padding(end = if (cornerAt.right) 8.dp else 0.dp)
                    .onGloballyPositioned { at -> bars.window?.takeIf { it.isAttached }?.let { bars.cornerPlace = Rect(it.localPositionOf(at, Offset.Zero), at.size.toSize()) } },
            ) { corner() }
        }
        for (side in BarSide.entries) {
            val out = side in bars.shown && (side in hidden || side == bars.toolsCalled)
            if (!out && (strips || side !in hidden)) continue
            // Salen justo desde su sitio: detrás de las barras fijas que haya más hacia el borde.
            val from = bars.places[side] ?: continue
            val margins = with(LocalDensity.current) {
                val (w, h) = windowSize
                fun gap(px: Float) = px.coerceAtLeast(0f).toDp()
                when (side) {
                    BarSide.TOP -> PaddingValues(top = gap(from.top))
                    BarSide.BOTTOM -> PaddingValues(bottom = gap(h - from.bottom))
                    BarSide.LEFT -> PaddingValues(start = gap(from.left), top = gap(from.top), bottom = gap(h - from.bottom))
                    BarSide.RIGHT -> PaddingValues(end = gap(w - from.right), top = gap(from.top), bottom = gap(h - from.bottom))
                }
            }
            val align = when (side) {
                BarSide.TOP -> Alignment.TopCenter
                BarSide.BOTTOM -> Alignment.BottomCenter
                BarSide.LEFT -> Alignment.CenterStart
                BarSide.RIGHT -> Alignment.CenterEnd
            }
            // Leyendo, la barrita va encima de la página, sin quitarle sitio (blanca, como el documento: el gris no depende del tema).
            if (!out) {
                Box(Modifier.align(align).padding(margins).padding(6.dp)) { BarHandle(bars, side, names(side), Color(0x99616161)) }
                continue
            }
            Surface(
                Modifier.align(align).padding(margins).then(if (side.vertical) Modifier.fillMaxHeight() else Modifier.fillMaxWidth())
                    .onSizeChanged { bars.thickness[side.ordinal] = if (side.vertical) it.width else it.height },
                shadowElevation = 6.dp,
            ) { barsAt(side) }
        }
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

/** Grosor de la línea, en el sitio de las barras, que las hace salir. */
internal val EDGE = 4.dp

/** El mismo borde para el dedo y el lápiz: más ancho, porque no llegan a la última línea de la pantalla. */
internal val TOUCH_EDGE = 24.dp

/** Y con una barra fija justo detrás, para que pulsar sus botones no saque la otra. */
internal val TOUCH_EDGE_WITH_BAR = 8.dp
