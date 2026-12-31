package com.procesadortexto.shared.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.PointerButtons
import com.procesadortexto.shared.config.Controls
import com.procesadortexto.shared.config.GestureAction
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.positionChanged
import com.procesadortexto.shared.config.PartColor
import com.procesadortexto.shared.config.Theme
import com.procesadortexto.shared.config.ThemePart
import com.procesadortexto.shared.editing.CaretMap
import com.procesadortexto.shared.editing.FormattingMark
import com.procesadortexto.shared.editing.Selection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.procesadortexto.shared.layout.CellBox
import com.procesadortexto.shared.layout.EquationBox
import com.procesadortexto.shared.layout.CaretLine
import com.procesadortexto.shared.layout.ImageItem
import com.procesadortexto.shared.layout.ShapeItem
import com.procesadortexto.shared.layout.LineItem
import com.procesadortexto.shared.layout.LineStyle
import com.procesadortexto.shared.layout.PageLayout
import com.procesadortexto.shared.layout.PageItem
import com.procesadortexto.shared.layout.RectItem
import com.procesadortexto.shared.layout.TextItem
import com.procesadortexto.shared.layout.Turn
import com.procesadortexto.shared.layout.TurnedItem
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.roundToInt

/**
 * [SUP-L10] Zoom 100 % = el tamaño con que Word muestra la página a 100 % en Windows
 * (96 píxeles por pulgada): 1 punto = 4/3 dp. Así un A4 mide unos 794 dp de ancho.
 */
const val PT_TO_DP = 4f / 3f

/** Escala de referencia para medir el texto: se mide a 4 veces el tamaño y se dibuja reducido, para evitar redondeos. */
private const val REF = 4f

const val MIN_ZOOM = 0.1f
const val MAX_ZOOM = 5f

/** Color de fondo alrededor de las páginas, como en Word. */

/** Evento de ratón o dedo sobre una página, en puntos desde su esquina superior izquierda. */
class PagePointer(
    val page: Int,
    val x: Float,
    val y: Float,
    val kind: Kind,
    /** 1 = clic, 2 = doble clic, 3 = triple clic. */
    val clicks: Int,
    val shift: Boolean,
    val ctrl: Boolean,
    /** Separación entre páginas en puntos, para seguir una selección que pasa de página. */
    val gapPt: Float,
    /** Posición en la vista (para el menú contextual), en dp. */
    val viewX: Float = 0f,
    val viewY: Float = 0f,
    /** Con el dedo (los tiradores de una imagen se cogen con más holgura). */
    val touch: Boolean = false,
) {
    /**
     * LONG_PRESS: pulsación larga con el dedo (modo táctil, RF-048) u otro gesto que selecciona la palabra
     * (RF-065); los DRAG y RELEASE que siguen son suyos. LINE: lo mismo con la línea. PASTE: un gesto que
     * pega donde se ha pulsado.
     */
    enum class Kind { PRESS, DRAG, RELEASE, SECONDARY, TAP, HOVER, LONG_PRESS, LINE, PASTE }
}

/** Lo que se dibuja encima de las páginas: selección y cursor (no se imprimen, RF-014). */
class Overlay(
    val caretMap: CaretMap?,
    val selection: Selection?,
    val caretOn: Boolean,
    /** Mostrar todo (RF-031): marcas de formato de cada página; null si están ocultas. */
    val marks: ((PageLayout) -> List<FormattingMark>)? = null,
    /** Párrafos de las celdas seleccionadas, si la selección es de celdas (RF-011): se sombrean enteras. */
    val cellSelection: Set<Int>? = null,
    /** Tabla (su primer párrafo) que muestra el icono para seleccionarla entera (RF-011). */
    val tableHandle: Int? = null,
    /** Puntero del ratón: flecha sobre los selectores de fila y columna, mano sobre el icono. */
    val pointerIcon: PointerIcon = PointerIcon.Text,
    /** Coincidencias de la búsqueda (RF-013), resaltadas en amarillo como en Word. */
    val highlights: List<Selection> = emptyList(),
    /** Fallos del revisor (RF-034): rango y true = ortografía (rojo ondulado), false = gramática (azul doble). */
    val proofMarks: List<Pair<Selection, Boolean>> = emptyList(),
    /** Imagen seleccionada: marco con tiradores (RF-027). */
    val imageFrame: ImageFrame? = null,
    /** Tamaño nuevo mientras se arrastra un tirador. */
    val imagePreview: ImageFrame? = null,
    /** Dónde quedará una imagen en línea que se arrastra (RF-012): cursor de puntos, como en Word. */
    val dropCaret: com.procesadortexto.shared.editing.DocPos? = null,
    /** Modo recortar (RF-027): la imagen original entera; los tiradores pasan a ser de recorte. */
    val cropFull: ImageFrame? = null,
    /** Ecuación que se está escribiendo (RF-019): su recuadro, como el de Word. */
    val equationFrame: ImageFrame? = null,
    /** Cursor dentro de la ecuación que se escribe y lo seleccionado en ella. */
    val equationCaret: EquationCaret? = null,
    /** Encabezado o pie que se edita (su parte), o null en el cuerpo (RF-033); y su página. */
    val story: String? = null,
    val storyPage: Int = -1,
    /** [story] es la parte de las notas al pie (RF-038), que se editan en su sitio como el cuerpo. */
    val notesStory: Boolean = false,
    /** Modo táctil (RF-048): tiradores en los dos extremos de la selección. */
    val touchHandles: Boolean = false,
)

/** Cursor (raya de [caret].height) y selección dentro de una ecuación, en puntos de su página. */
class EquationCaret(val caret: ImageFrame?, val selection: List<ImageFrame>, val visible: Boolean)

/** Rectángulo de una imagen en su página, en puntos. */
data class ImageFrame(val page: Int, val x: Float, val y: Float, val width: Float, val height: Float, val rotation: Float = 0f) {
    /** Giro del marco (una forma girada, DOCX-013), o null. */
    val turn: Turn? get() = if (rotation == 0f) null else Turn(x + width / 2, y + height / 2, rotation)
}

/**
 * Vista de diseño de página (RF-014): las páginas una debajo de otra, siempre en blanco
 * aunque la interfaz esté en modo oscuro (RF-045). El zoom (RF-036) solo cambia la escala
 * del dibujo; la maquetación no cambia. Con ratón se coloca el cursor y se selecciona como
 * en Word; con el dedo, un toque coloca el cursor y arrastrar desplaza (RF-005, RF-048).
 */
@Composable
fun DocumentView(
    pages: List<PageLayout>,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    onViewportWidth: (Float) -> Unit = {},
    overlay: Overlay = Overlay(null, null, false),
    onPointer: (PagePointer) -> Unit = {},
    /** El dedo empieza donde se arrastra algo (un tirador): no desplaza, envía PRESS/DRAG/RELEASE. */
    capturesTouch: (PagePointer) -> Boolean = { false },
    /** Modo táctil (RF-048): zoom con pellizco de dos dedos (RF-052) y los gestos del dedo. */
    touchMode: Boolean = false,
    /** Qué hace cada gesto (RF-065). */
    controls: Controls = Controls(),
    /** Desplazamiento horizontal de las páginas (la regla, RF-054, lo sigue). */
    hScroll: ScrollState = rememberScrollState(),
    /** Barras de desplazamiento (Opciones > Apariencia). */
    verticalScrollbar: Boolean = false,
    horizontalScrollbar: Boolean = false,
) {
    val families = rememberDocumentFontFamilies()
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val currentZoom = rememberUpdatedState(zoom)
    val pointer = rememberUpdatedState(onPointer)
    val capture = rememberUpdatedState(capturesTouch)
    // El dedo ha empezado sobre un tirador (imagen, tabla…): entonces no desplaza.
    val touchCaptured = remember { booleanArrayOf(false) }
    // Al cambiar el zoom, el documento queda centrado y en la misma zona vertical (Ocram, 2026-12-11).
    // Con el pellizco (RF-052), lo que hay entre los dedos se queda bajo ellos.
    val lastZoom = remember { floatArrayOf(zoom) }
    val pinchFocus = remember { arrayOfNulls<Offset>(1) }
    LaunchedEffect(zoom) {
        val before = lastZoom[0]
        if (before == zoom) return@LaunchedEffect
        val first = listState.firstVisibleItemIndex
        val offset = listState.firstVisibleItemScrollOffset
        val h = hScroll.value
        androidx.compose.runtime.withFrameNanos { }
        val k = zoom / before
        val focus = pinchFocus[0]
        if (focus != null) {
            listState.scrollToItem(first, ((offset + focus.y) * k - focus.y).roundToInt().coerceAtLeast(0))
            hScroll.scrollTo(((h + focus.x) * k - focus.x).roundToInt().coerceIn(0, hScroll.maxValue))
        } else {
            listState.scrollToItem(first, (offset * k).roundToInt())
            hScroll.scrollTo(hScroll.maxValue / 2)
        }
        // Solo cuando la vista ya está ajustada: si llega otro zoom antes, se ajusta desde aquí.
        lastZoom[0] = zoom
        pinchFocus[0] = null
    }
    val currentControls = rememberUpdatedState(controls)
    val touchGestures = rememberUpdatedState(touchMode)
    val pinchEnabled = rememberUpdatedState(touchMode && controls.touch.pinchZoom)
    BoxWithConstraints(
        modifier = modifier
            .background(LocalAppTheme.current.of(ThemePart.DESK, PartColor.BACKGROUND))
            // Ctrl + rueda del ratón: zoom, como en Word (RF-036).
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Scroll && event.keyboardModifiers.isCtrlPressed && currentControls.value.mouse.wheelZoom) {
                            val delta = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat()
                            if (delta != 0f) {
                                val factor = if (delta < 0) 1.1f else 1f / 1.1f
                                onZoomChange((currentZoom.value * factor).coerceIn(MIN_ZOOM, MAX_ZOOM))
                            }
                            event.changes.forEach { it.consume() }
                        } else if (event.type == PointerEventType.Scroll) {
                            // Desplazamiento horizontal con el ratón: Mayús + rueda, o la rueda/panel horizontal.
                            val dy = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat()
                            val dx = event.changes.sumOf { it.scrollDelta.x.toDouble() }.toFloat()
                            val h = if (event.keyboardModifiers.isShiftPressed) dy + dx else dx
                            if (h != 0f && hScroll.maxValue > 0) {
                                hScroll.dispatchRawDelta(h * WHEEL_STEP_DP * density)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
            }
    ) {
        val viewport = maxWidth.value
        // Pellizco con dos dedos (RF-052): solo cambia la vista; ni el cursor ni la selección.
        val pinch = Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (!pinchEnabled.value) continue
                    val fingers = e.changes.filter { it.pressed && it.type == PointerType.Touch }
                    if (fingers.size < 2) continue
                    var previous = (fingers[0].position - fingers[1].position).getDistance()
                    // Dos dedos quietos son un toque (= clic derecho, Ocram 2026-12-18): el pellizco
                    // empieza solo cuando la distancia entre ellos cambia de verdad.
                    val start = previous
                    var pinching = false
                    while (!pinching) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val now = ev.changes.filter { it.pressed }
                        if (now.size < 2) break
                        val d = (now[0].position - now[1].position).getDistance()
                        if (kotlin.math.abs(d - start) > viewConfiguration.touchSlop) {
                            pinching = true
                            previous = d
                            ev.changes.forEach { it.consume() }
                        }
                    }
                    if (!pinching) continue
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val now = ev.changes.filter { it.pressed }
                        if (now.size < 2) {
                            ev.changes.forEach { it.consume() }
                            break
                        }
                        val d = (now[0].position - now[1].position).getDistance()
                        if (previous > 0f && d > 0f) {
                            val next = (currentZoom.value * d / previous).coerceIn(MIN_ZOOM, MAX_ZOOM)
                            if (next != currentZoom.value) {
                                pinchFocus[0] = (now[0].position + now[1].position) / 2f
                                onZoomChange(next)
                            }
                        }
                        previous = d
                        ev.changes.forEach { it.consume() }
                    }
                    // Hasta levantar todos los dedos, nada (ni toques ni desplazamientos sueltos).
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        ev.changes.forEach { it.consume() }
                        if (ev.changes.none { it.pressed }) break
                    }
                }
            }
        }
        // Dedo: arrastrar hacia los lados desplaza en horizontal (arriba y abajo lo hace la lista).
        // Va en la lista, no en las barras de desplazamiento, que tienen su propio arrastre.
        val touchPan = Modifier
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent(PointerEventPass.Initial)
                        val first = down.changes.firstOrNull() ?: continue
                        val finger = first.type == PointerType.Touch || (first.type == PointerType.Stylus && !currentControls.value.pen.asMouse)
                        if (down.type != PointerEventType.Press || !finger) continue
                        touchCaptured[0] = false
                        val start = first.position
                        var horizontal: Boolean? = null
                        var last = start
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            val c = e.changes.firstOrNull { it.id == first.id } ?: break
                            if (!c.pressed || e.changes.count { it.pressed } > 1) break
                            if (horizontal == null && (c.position - start).getDistance() > viewConfiguration.touchSlop) {
                                val d = c.position - start
                                horizontal = !touchCaptured[0] && hScroll.maxValue > 0 && kotlin.math.abs(d.x) > kotlin.math.abs(d.y)
                                last = c.position
                            }
                            if (horizontal == true) {
                                hScroll.dispatchRawDelta(last.x - c.position.x)
                                last = c.position
                                c.consume()
                            } else if (horizontal == false) break
                        }
                    }
                }
            }

        LaunchedEffect(viewport) { onViewportWidth(viewport) }
        val widest = (pages.maxOfOrNull { it.width } ?: 612f) * zoom * PT_TO_DP + 48f
        val contentWidth = maxOf(viewport, widest)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxHeight().then(pinch).then(touchPan).horizontalScroll(hScroll, enabled = false).width(contentWidth.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PAGE_GAP_DP.dp),
            contentPadding = PaddingValues(vertical = 24.dp),
        ) {
            itemsIndexed(pages) { index, page ->
                PageCanvas(page, index, families, measurer, zoom, overlay, { capture.value(it).also { c -> touchCaptured[0] = c } }, { touchGestures.value }, { currentControls.value }) { pointer.value(it) }
            }
        }
        if (verticalScrollbar) {
            // Alto total de las páginas, en píxeles, para situar la barra (las páginas no tienen todas el mismo tamaño).
            val pxPerPt = zoom * PT_TO_DP * androidx.compose.ui.platform.LocalDensity.current.density
            val gap = with(androidx.compose.ui.platform.LocalDensity.current) { PAGE_GAP_DP.dp.toPx() }
            val pad = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.toPx() }
            val heights = pages.map { it.height * pxPerPt }
            val total = heights.sum() + gap * (pages.size - 1).coerceAtLeast(0) + 2 * pad
            val viewportH = constraints.maxHeight.toFloat()
            val first = listState.firstVisibleItemIndex
            val position = heights.take(first).sum() + gap * first + listState.firstVisibleItemScrollOffset
            Scrollbar(vertical = true, position, total, viewportH, Modifier.align(Alignment.CenterEnd)) { listState.dispatchRawDelta(it) }
        }
        if (horizontalScrollbar && hScroll.maxValue > 0) {
            val viewportW = constraints.maxWidth.toFloat()
            Scrollbar(vertical = false, hScroll.value.toFloat(), viewportW + hScroll.maxValue, viewportW, Modifier.align(Alignment.BottomCenter)) { hScroll.dispatchRawDelta(it) }
        }
    }
}

/** Paso de la rueda del ratón en horizontal, en dp por muesca. */
private const val WHEEL_STEP_DP = 48f

/**
 * Barra de desplazamiento propia (Compose no trae una común para Android): un carril fino con
 * un tirador que se arrastra con el ratón o el dedo; un toque en el carril salta a ese punto.
 */
@Composable
private fun Scrollbar(vertical: Boolean, position: Float, total: Float, viewport: Float, modifier: Modifier, scrollBy: (Float) -> Unit) {
    if (total <= viewport + 1f) return
    val thickness = 12.dp
    val track = viewport
    val thumb = (track * viewport / total).coerceAtLeast(track * 0.06f).coerceAtMost(track)
    val range = (total - viewport).coerceAtLeast(1f)
    val thumbStart = (position / range).coerceIn(0f, 1f) * (track - thumb)
    val current = rememberUpdatedState(thumbStart)
    val scale = range / (track - thumb).coerceAtLeast(1f)
    androidx.compose.foundation.layout.Box(
        (if (vertical) modifier.fillMaxHeight().width(thickness) else modifier.fillMaxWidth().height(thickness))
            .background(Color(0x22000000))
            .pointerInput(vertical, scale) {
                detectTapGestures { at ->
                    val p = if (vertical) at.y else at.x
                    scrollBy((p - current.value - thumb / 2) * scale)
                }
            }
            .pointerInput(vertical, scale) {
                detectDragGestures { change, drag ->
                    change.consume()
                    scrollBy((if (vertical) drag.y else drag.x) * scale)
                }
            },
    ) {
        val d = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.foundation.layout.Box(
            Modifier
                .offset { if (vertical) IntOffset(0, thumbStart.roundToInt()) else IntOffset(thumbStart.roundToInt(), 0) }
                .then(with(d) { if (vertical) Modifier.width(thickness).height(thumb.toDp()) else Modifier.height(thickness).width(thumb.toDp()) })
                .padding(2.dp)
                .background(Color(0x99606060), androidx.compose.foundation.shape.RoundedCornerShape(6.dp)),
        )
    }
}

/** Separación vertical entre páginas, en dp. */
const val PAGE_GAP_DP = 16f

/** Ajuste "ancho de página": zoom para que la página ocupe el ancho visible. */
fun fitWidthZoom(page: PageLayout?, viewportDp: Float): Float =
    if (page == null || viewportDp <= 0f) 1f else ((viewportDp - 48f) / (page.width * PT_TO_DP)).coerceIn(MIN_ZOOM, MAX_ZOOM)

/** Ajuste "página completa": zoom para ver la página entera. */
fun fitPageZoom(page: PageLayout?, viewportWidthDp: Float, viewportHeightDp: Float): Float {
    if (page == null || viewportWidthDp <= 0f || viewportHeightDp <= 0f) return 1f
    val byWidth = (viewportWidthDp - 48f) / (page.width * PT_TO_DP)
    val byHeight = (viewportHeightDp - 48f) / (page.height * PT_TO_DP)
    return minOf(byWidth, byHeight).coerceIn(MIN_ZOOM, MAX_ZOOM)
}

@Composable
private fun PageCanvas(
    page: PageLayout,
    index: Int,
    families: Map<String, FontFamily>,
    measurer: TextMeasurer,
    zoom: Float,
    overlay: Overlay,
    capturesTouch: (PagePointer) -> Boolean,
    touchMode: () -> Boolean = { false },
    controls: () -> Controls = { Controls() },
    onPointer: (PagePointer) -> Unit,
) {
    val texts = remember(page, families) {
        val map = HashMap<TextItem, TextLayoutResult>()
        for (drawn in page.drawItems) {
            val item = (if (drawn is TurnedItem) drawn.item else drawn) as? TextItem ?: continue
            map[item] = measurer.measure(
                text = item.text,
                style = TextStyle(
                    fontFamily = fontFamilyOf(item.face, families),
                    fontSize = (item.sizePt * REF).sp,
                    letterSpacing = (item.letterSpacing * REF).sp,
                    // Sin interletraje ni ligaduras, como Word por omisión.
                    fontFeatureSettings = "kern 0, liga 0, clig 0",
                ),
                overflow = TextOverflow.Visible,
                softWrap = false,
                maxLines = 1,
                density = Density(1f, 1f),
            )
        }
        map
    }
    val images = remember(page) {
        val map = HashMap<ImageItem, ImageBitmap?>()
        for (item in page.drawItems) {
            val image = if (item is TurnedItem) item.item else item
            if (image is ImageItem) map[image] = image.data?.let { DecodedImages.get(it) }
        }
        map
    }
    val showMarks = overlay.marks != null
    val marks = remember(page, showMarks) {
        overlay.marks?.invoke(page)?.map { mark ->
            val (text, size) = when (mark) {
                is FormattingMark.Glyph -> mark.text to mark.sizePt
                is FormattingMark.Label -> mark.text to mark.sizePt
            }
            mark to measurer.measure(
                text = text,
                style = TextStyle(fontSize = (size * REF).sp, color = MARK_COLOR),
                softWrap = false,
                maxLines = 1,
                density = Density(1f, 1f),
            )
        }.orEmpty()
    }
    val w = page.width * zoom * PT_TO_DP
    val h = page.height * zoom * PT_TO_DP
    val currentPage = rememberUpdatedState(page)
    val pointerModifier = Modifier
        .pointerHoverIcon(overlay.pointerIcon)
        .pointerInput(index) { pagePointerInput(index, { currentPage.value }, capturesTouch, touchMode, controls, onPointer) }
    val storyLabels = remember(page, overlay.story) {
        if (overlay.story == null || overlay.notesStory) emptyMap() else page.stories.associate { a ->
            a.partName + a.header to measurer.measure(
                text = if (a.header) "Encabezado" else "Pie de página",
                style = TextStyle(fontSize = (8f * REF).sp, color = STORY_COLOR),
                softWrap = false,
                maxLines = 1,
                density = Density(1f, 1f),
            )
        }
    }
    val theme = LocalAppTheme.current
    val markColors = remember(theme) { MarkColors(theme) }
    Canvas(Modifier.size(w.dp, h.dp).shadow(2.dp).background(Color.White).then(pointerModifier)) {
        val s = size.width / page.width // píxeles por punto
        fun draw(item: PageItem) {
            when (item) {
                is RectItem -> drawRect(Color(item.color), Offset(item.x * s, item.y * s), Size(item.width * s, item.height * s))
                is LineItem -> drawLineItem(item, s)
                is TextItem -> texts[item]?.let { drawTextItem(item, it, s) }
                is ImageItem -> if (item.drawsPicture) drawImageItem(item.drawn, images[item], s)
                is ShapeItem -> drawShapeItem(item, s)
                is TurnedItem -> turned(item.turn, s) { draw(item.item) }
                is CaretLine, is CellBox, is EquationBox -> {}
            }
        }
        // Como Word: lo que no se edita (el encabezado y el pie, o el cuerpo al editarlos) se ve atenuado.
        fun faded(on: Boolean, block: () -> Unit) {
            if (!on) return block()
            drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size), androidx.compose.ui.graphics.Paint().apply { alpha = 0.45f })
            block()
            drawContext.canvas.restore()
        }
        // Las notas al pie (RF-038) se editan en su sitio, como el cuerpo.
        val editingHeader = overlay.story != null && !overlay.notesStory
        if (page.stories.isNotEmpty()) faded(!editingHeader) { for (a in page.stories) a.drawItems.forEach(::draw) }
        faded(overlay.story != null) { page.items.forEach(::draw) }
        page.notes?.let { n -> faded(editingHeader) { n.drawItems.forEach(::draw) } }
        page.endnotes?.let { n -> faded(editingHeader) { n.drawItems.forEach(::draw) } }
        if (editingHeader) for (a in page.stories) {
            // Raya discontinua que separa el encabezado o pie del cuerpo, con su nombre.
            val y = (if (a.header) maxOf(a.bottom, page.bodyTop) else minOf(a.top, page.bodyBottom)) * s
            drawLine(STORY_COLOR, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)))
            storyLabels[a.partName + a.header]?.let { l ->
                val top = if (a.header) y else y - l.size.height * s / REF
                val scale = s / REF
                withTransform({ translate(4f * s, top); scale(scale, scale, Offset.Zero) }) {
                    drawRect(Color(0xFFE8EEF7), Offset.Zero, Size(l.size.width.toFloat() + 8f, l.size.height.toFloat()))
                    drawText(l, topLeft = Offset(4f, 0f))
                }
            }
        }
        for ((mark, layout) in marks) drawMark(mark, layout, s)
        drawOverlay(overlay, index, page, s, markColors)
    }
}

private val MARK_COLOR = Color(0xFF4A6FA5)

/** Raya y nombre del encabezado o pie que se edita (RF-033). */
private val STORY_COLOR = Color(0xFF2B579A)

/** Una marca de "Mostrar todo" (RF-031); no se imprime porque no está en la maquetación. */
private fun DrawScope.drawMark(mark: FormattingMark, layout: TextLayoutResult, s: Float) {
    val k = s / REF
    when (mark) {
        is FormattingMark.Glyph -> {
            val width = layout.size.width * k
            val x = if (mark.centered) mark.x * s - width / 2 else mark.x * s + 0.5f * s
            val y = mark.baseline * s - layout.firstBaseline * k
            withTransform({ translate(x, y); scale(k, k, Offset.Zero) }) { drawText(layout) }
        }
        is FormattingMark.Label -> {
            val x0 = mark.x0 * s
            val x1 = maxOf(mark.x1 * s, x0 + layout.size.width * k + 8f * s)
            val tw = layout.size.width * k
            val th = layout.size.height * k
            val mid = (x0 + x1) / 2
            val cy = mark.centerY * s
            val dash = PathEffect.dashPathEffect(floatArrayOf(1.5f * s, 1.5f * s))
            val stroke = maxOf(1f, 0.5f * s)
            for (dy in if (mark.double) listOf(-1f * s, 1f * s) else listOf(0f)) {
                drawLine(MARK_COLOR, Offset(x0, cy + dy), Offset(mid - tw / 2 - 2f * s, cy + dy), stroke, pathEffect = dash)
                drawLine(MARK_COLOR, Offset(mid + tw / 2 + 2f * s, cy + dy), Offset(x1, cy + dy), stroke, pathEffect = dash)
            }
            withTransform({ translate(mid - tw / 2, cy - th / 2); scale(k, k, Offset.Zero) }) { drawText(layout) }
        }
    }
}

/** Colores de lo que se marca sobre la página, solo en pantalla (RF-064). */
private class MarkColors(theme: Theme) {
    val selection = theme.of(ThemePart.TEXT_SELECTION, PartColor.BACKGROUND).copy(alpha = 1 / 3f)
    val found = theme.of(ThemePart.FOUND, PartColor.BACKGROUND).copy(alpha = 0.4f)
    val spelling = theme.of(ThemePart.SPELLING, PartColor.BACKGROUND)
    val grammar = theme.of(ThemePart.GRAMMAR, PartColor.BACKGROUND)
}

/** Dibuja [block] con el giro [turn] (texto de una forma girada, DOCX-013); sin giro, tal cual. */
private inline fun DrawScope.turned(turn: Turn?, s: Float, block: DrawScope.() -> Unit) {
    if (turn == null) block() else rotate(turn.degrees, Offset(turn.cx * s, turn.cy * s)) { block() }
}

/** Selección (como en Word, un sombreado sobre el texto) y cursor parpadeante. */
private fun DrawScope.drawOverlay(overlay: Overlay, page: Int, layout: PageLayout, s: Float, marks: MarkColors) {
    overlay.tableHandle?.let { key -> drawTableHandle(layout, key, s) }
    overlay.equationFrame?.takeIf { it.page == page }?.let { f ->
        val pad = 2f
        drawRect(Color(0x142B579A), Offset((f.x - pad) * s, (f.y - pad) * s), Size((f.width + 2 * pad) * s, (f.height + 2 * pad) * s))
        drawRect(Color(0xFF8A9BB5), Offset((f.x - pad) * s, (f.y - pad) * s), Size((f.width + 2 * pad) * s, (f.height + 2 * pad) * s), style = Stroke(maxOf(1f, 0.6f * s)))
    }
    overlay.equationCaret?.let { ec ->
        for (r in ec.selection) if (r.page == page) drawRect(marks.selection, Offset(r.x * s, r.y * s), Size(r.width * s, r.height * s))
        val c = ec.caret
        if (ec.visible && c != null && c.page == page) {
            drawLine(Color.Black, Offset(c.x * s, c.y * s), Offset(c.x * s, (c.y + c.height) * s), maxOf(1.5f, 0.8f * s))
        }
    }
    overlay.imageFrame?.takeIf { it.page == page }?.let { f ->
        val preview = overlay.imagePreview?.takeIf { p -> p.page == page }
        val full = overlay.cropFull?.takeIf { it.page == page }
        if (full != null) drawCropFrame(preview ?: f, full, s) else drawImageFrame(f, s, preview)
    }
    val map = overlay.caretMap ?: return
    for (h in overlay.highlights) {
        for (r in map.selectionRects(page, h)) turned(CaretMap.turnOf(r, 4), s) { drawRect(marks.found, Offset(r[0] * s, r[1] * s), Size(r[2] * s, r[3] * s)) }
    }
    // Subrayado del revisor, solo en pantalla (no se imprime ni se guarda, RF-034).
    for ((range, spelling) in overlay.proofMarks) {
        for (u in map.underlines(page, range)) turned(CaretMap.turnOf(u, 3), s) {
            val x1 = u[0] * s
            val x2 = u[1] * s
            val y = u[2] * s
            val w = maxOf(1f, 0.6f * s)
            if (spelling) {
                // Ondulado rojo, como Word.
                val amp = maxOf(1.2f, 0.9f * s)
                val step = maxOf(2f, 1.6f * s)
                val path = androidx.compose.ui.graphics.Path()
                path.moveTo(x1, y)
                var x = x1
                var up = true
                while (x < x2) {
                    val nx = minOf(x + step, x2)
                    path.lineTo(nx, if (up) y - amp else y)
                    up = !up
                    x = nx
                }
                drawPath(path, marks.spelling, style = androidx.compose.ui.graphics.drawscope.Stroke(w))
            } else {
                // Doble línea azul.
                drawLine(marks.grammar, Offset(x1, y - w), Offset(x2, y - w), w)
                drawLine(marks.grammar, Offset(x1, y + w), Offset(x2, y + w), w)
            }
        }
    }
    val sel = overlay.selection ?: return
    val cells = overlay.cellSelection
    if (cells != null) {
        // Selección de celdas: cada celda entera, como en Word.
        for (b in layout.items) {
            if (b is CellBox && b.firstParagraph in cells) drawRect(marks.selection, Offset(b.x * s, b.y * s), Size(b.width * s, b.height * s))
        }
    } else {
        for (r in map.selectionRects(page, sel)) {
            turned(CaretMap.turnOf(r, 4), s) { drawRect(marks.selection, Offset(r[0] * s, r[1] * s), Size(r[2] * s, r[3] * s)) }
        }
    }
    overlay.dropCaret?.let { pos ->
        val placed = map.find(pos) ?: return@let
        if (placed.page != page) return@let
        val l = placed.line
        val x = l.xOf(pos.offset) * s
        drawLine(
            Color.Black, Offset(x, (l.baseline - l.ascent) * s), Offset(x, (l.baseline + l.descent) * s), maxOf(1.5f, 0.75f * s),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.5f * s, 1.5f * s)),
        )
    }
    if (overlay.touchHandles && !sel.isCollapsed && cells == null) {
        for ((k, pos) in listOf(sel.start, sel.end).withIndex()) {
            val placed = map.find(pos) ?: continue
            if (placed.page != page) continue
            val l = placed.line
            turned(l.turn, s) { drawSelectionHandle(l.xOf(pos.offset) * s, (l.baseline + l.descent) * s, start = k == 0) }
        }
    }
    if (overlay.caretOn && sel.isCollapsed) {
        val placed = map.find(sel.focus) ?: return
        if (placed.page != page) return
        val l = placed.line
        val x = l.xOf(sel.focus.offset) * s
        val top = (l.baseline - l.ascent) * s
        val bottom = (l.baseline + l.descent) * s
        turned(l.turn, s) { drawLine(Color.Black, Offset(x, top), Offset(x, bottom), maxOf(1.5f, 0.75f * s)) }
    }
}

/** Radio de los tiradores de la selección táctil, en dp (RF-048). */
const val TOUCH_HANDLE_DP = 11f

private val TOUCH_HANDLE_COLOR = Color(0xFF1A73E8)

/**
 * Tirador de la selección como en Android: una gota bajo el extremo, con la punta en (x, y);
 * el del inicio cuelga hacia la izquierda y el del final hacia la derecha.
 */
private fun DrawScope.drawSelectionHandle(x: Float, y: Float, start: Boolean) {
    val r = TOUCH_HANDLE_DP * density
    val cx = if (start) x - r else x + r
    drawCircle(TOUCH_HANDLE_COLOR, r, Offset(cx, y + r))
    // La esquina que apunta al texto.
    drawRect(TOUCH_HANDLE_COLOR, Offset(if (start) x - r else x, y), Size(r, r))
}

private val HANDLE_COLOR = Color(0xFF5B6B7F)
private val IMAGE_FRAME_COLOR = Color(0xFF2B579A)

/** Imagen seleccionada (RF-027): marco y ocho tiradores, como en Word; al arrastrar, el tamaño nuevo. */
private fun DrawScope.drawImageFrame(f: ImageFrame, s: Float, preview: ImageFrame?) {
    val stroke = maxOf(1f, 0.6f * s)
    if (preview != null) turned(preview.turn, s) {
        drawRect(
            IMAGE_FRAME_COLOR, Offset(preview.x * s, preview.y * s), Size(preview.width * s, preview.height * s),
            style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f * s, 2f * s))),
        )
    }
    turned(f.turn, s) { drawFrameHandles(f, s, stroke) }
}

private fun DrawScope.drawFrameHandles(f: ImageFrame, s: Float, stroke: Float) {
    drawRect(IMAGE_FRAME_COLOR, Offset(f.x * s, f.y * s), Size(f.width * s, f.height * s), style = Stroke(stroke))
    val r = 3.5f * s.coerceAtMost(2.5f).coerceAtLeast(1.2f)
    for (hx in -1..1) for (hy in -1..1) {
        if (hx == 0 && hy == 0) continue
        val c = Offset((f.x + f.width * (hx + 1) / 2f) * s, (f.y + f.height * (hy + 1) / 2f) * s)
        drawCircle(Color.White, r, c)
        drawCircle(IMAGE_FRAME_COLOR, r, c, style = Stroke(stroke))
    }
}

private val CROP_SHADE = Color(0x66000000)

/**
 * Recortar (RF-027), como en Word: lo que se quita queda sombreado dentro del contorno de la
 * imagen original, y la parte visible lleva tiradores negros en las esquinas (en L) y en los lados.
 */
private fun DrawScope.drawCropFrame(f: ImageFrame, full: ImageFrame, s: Float) {
    val stroke = maxOf(1f, 0.6f * s)
    val l = f.x * s
    val t = f.y * s
    val r = (f.x + f.width) * s
    val b = (f.y + f.height) * s
    val fl = full.x * s
    val ft = full.y * s
    val fr = (full.x + full.width) * s
    val fb = (full.y + full.height) * s
    // Sombra de lo recortado (cuatro franjas alrededor de lo visible).
    drawRect(CROP_SHADE, Offset(fl, ft), Size(fr - fl, (t - ft).coerceAtLeast(0f)))
    drawRect(CROP_SHADE, Offset(fl, b), Size(fr - fl, (fb - b).coerceAtLeast(0f)))
    drawRect(CROP_SHADE, Offset(fl, t), Size((l - fl).coerceAtLeast(0f), b - t))
    drawRect(CROP_SHADE, Offset(r, t), Size((fr - r).coerceAtLeast(0f), b - t))
    drawRect(Color.Gray, Offset(fl, ft), Size(fr - fl, fb - ft), style = Stroke(stroke))
    drawRect(Color.Black, Offset(l, t), Size(r - l, b - t), style = Stroke(stroke))
    val arm = minOf(10f * s.coerceIn(1.2f, 2.5f), (r - l) / 3f, (b - t) / 3f)
    val w = 2.5f * s.coerceIn(1.2f, 2.5f)
    fun bar(x1: Float, y1: Float, x2: Float, y2: Float) {
        drawLine(Color.White, Offset(x1, y1), Offset(x2, y2), w + 2f)
        drawLine(Color.Black, Offset(x1, y1), Offset(x2, y2), w)
    }
    // Esquinas en L.
    for ((cx, dx) in listOf(l to 1f, r to -1f)) for ((cy, dy) in listOf(t to 1f, b to -1f)) {
        bar(cx, cy, cx + dx * arm, cy)
        bar(cx, cy, cx, cy + dy * arm)
    }
    // Lados.
    val mx = (l + r) / 2
    val my = (t + b) / 2
    bar(mx - arm / 2, t, mx + arm / 2, t)
    bar(mx - arm / 2, b, mx + arm / 2, b)
    bar(l, my - arm / 2, l, my + arm / 2)
    bar(r, my - arm / 2, r, my + arm / 2)
}

/** Icono de la esquina superior izquierda de la tabla (RF-011): un cuadrito con una cruz, como en Word. */
private fun DrawScope.drawTableHandle(layout: PageLayout, key: Int, s: Float) {
    val boxes = layout.items.filterIsInstance<CellBox>().filter { it.table == key && it.row == 0 }
    if (boxes.isEmpty()) return
    val left = boxes.minOf { it.x }
    val top = boxes.minOf { it.y }
    val side = 8f * s
    val x = left * s - side - 2f * s
    val y = top * s - side - 2f * s
    val stroke = maxOf(1f, 0.6f * s)
    drawRect(Color.White, Offset(x, y), Size(side, side))
    drawRect(HANDLE_COLOR, Offset(x, y), Size(side, side), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
    val cx = x + side / 2
    val cy = y + side / 2
    val arm = side * 0.32f
    drawLine(HANDLE_COLOR, Offset(cx - arm, cy), Offset(cx + arm, cy), stroke)
    drawLine(HANDLE_COLOR, Offset(cx, cy - arm), Offset(cx, cy + arm), stroke)
}

/**
 * Ratón: pulsar coloca el cursor (doble y triple clic cuentan), arrastrar selecciona,
 * botón derecho abre el menú contextual. Dedo: un toque sin desplazamiento coloca el cursor;
 * arrastrar se deja a la lista para desplazar las páginas. El lápiz hace como uno o como otro.
 * Los tiempos y lo que hace cada gesto salen de Opciones > Controles (RF-065).
 */
private suspend fun PointerInputScope.pagePointerInput(
    index: Int,
    page: () -> PageLayout,
    capturesTouch: (PagePointer) -> Boolean,
    touchMode: () -> Boolean,
    controls: () -> Controls,
    onPointer: (PagePointer) -> Unit,
) {
    var lastPressTime = 0L
    var lastPressPos = Offset.Zero
    var clicks = 0
    // Los toques seguidos del dedo, para el doble y el triple.
    var lastTapTime = 0L
    var lastTapPos = Offset.Zero
    var taps = 0
    // Suceso ya recibido al esperar si llegaba un tercer toque.
    var pending: PointerEvent? = null
    awaitPointerEventScope {
        while (true) {
            val event = pending ?: awaitPointerEvent()
            pending = null
            val change = event.changes.firstOrNull() ?: continue
            val c0 = controls()
            val pen = change.type == PointerType.Stylus
            val asMouse = change.type == PointerType.Mouse || (pen && c0.pen.asMouse)
            val pt = size.width / page().width // píxeles por punto
            fun make(kind: PagePointer.Kind, pos: Offset, n: Int) = PagePointer(
                index, pos.x / pt, pos.y / pt, kind, n,
                event.keyboardModifiers.isShiftPressed, event.keyboardModifiers.isCtrlPressed,
                PAGE_GAP_DP.dp.toPx() / pt, pos.x / density, pos.y / density,
                touch = change.type == PointerType.Touch || (pen && !c0.pen.asMouse),
            )
            /** Un gesto terminado que no arrastra nada (botones, dos dedos, doble toque). */
            fun act(action: GestureAction, pos: Offset) {
                when (action) {
                    GestureAction.NONE -> {}
                    GestureAction.MENU -> onPointer(make(PagePointer.Kind.SECONDARY, pos, 1))
                    GestureAction.PASTE -> onPointer(make(PagePointer.Kind.PASTE, pos, 1))
                    GestureAction.WORD, GestureAction.LINE -> {
                        onPointer(make(if (action == GestureAction.LINE) PagePointer.Kind.LINE else PagePointer.Kind.LONG_PRESS, pos, 1))
                        onPointer(make(PagePointer.Kind.RELEASE, pos, 1))
                    }
                }
            }
            if (event.type == PointerEventType.Move && !change.pressed && (change.type == PointerType.Mouse || (pen && c0.pen.hover))) {
                onPointer(make(PagePointer.Kind.HOVER, change.position, 0))
                continue
            }
            if (event.type != PointerEventType.Press) continue
            val button = pointerButton(change.type, event.buttons)
            if (button != PointerButtonKind.TIP) {
                change.consume()
                act(
                    when (button) {
                        PointerButtonKind.PEN -> c0.pen.button
                        PointerButtonKind.MIDDLE -> c0.mouse.middle
                        PointerButtonKind.RIGHT -> c0.mouse.right
                        else -> GestureAction.NONE
                    },
                    change.position,
                )
                continue
            }
            if (asMouse) {
                val now = change.uptimeMillis
                val doubleMs = if (pen) c0.pen.doubleMs else c0.mouse.doubleMs
                // La punta del lápiz no cae dos veces en el mismo punto.
                val near = if (pen) 16.dp.toPx() else 8f
                clicks = if (now - lastPressTime < doubleMs && (change.position - lastPressPos).getDistance() < near) clicks % 3 + 1 else 1
                lastPressTime = now
                lastPressPos = change.position
                change.consume()
                onPointer(make(PagePointer.Kind.PRESS, change.position, clicks))
                // Arrastrar para seleccionar, hasta soltar el botón.
                val threshold = (if (pen) c0.pen.dragDp else c0.mouse.dragDp).dp.toPx()
                var dragging = false
                while (true) {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull { it.id == change.id } ?: break
                    if (!c.pressed) {
                        c.consume()
                        onPointer(make(PagePointer.Kind.RELEASE, if (dragging) c.position else change.position, clicks))
                        break
                    }
                    if (c.positionChanged()) {
                        c.consume()
                        if ((c.position - change.position).getDistance() >= threshold) dragging = true
                        if (dragging) onPointer(make(PagePointer.Kind.DRAG, c.position, clicks))
                    }
                }
            } else {
                // Dedo sobre un tirador: arrastrar cambia el tamaño en vez de desplazar (RF-027).
                // Un toque seguido de otro no coge los tiradores que el anterior haya puesto ahí mismo.
                val again = (pen || touchMode()) && change.uptimeMillis - lastTapTime < c0.touch.doubleMs && (change.position - lastTapPos).getDistance() < 24.dp.toPx()
                if (!again && capturesTouch(make(PagePointer.Kind.PRESS, change.position, 1))) {
                    change.consume()
                    onPointer(make(PagePointer.Kind.PRESS, change.position, 1))
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == change.id } ?: break
                        c.consume()
                        if (!c.pressed) {
                            onPointer(make(PagePointer.Kind.RELEASE, c.position, 1))
                            break
                        }
                        // Ya consumido: positionChanged() daría false; se compara a mano.
                        if (c.position != c.previousPosition) onPointer(make(PagePointer.Kind.DRAG, c.position, 1))
                    }
                    continue
                }
                // Dedo: se espera a levantarlo; si no se ha movido, es un toque. Si se deja quieto,
                // es una pulsación larga: en modo táctil selecciona la palabra y, sin levantar el
                // dedo, arrastrar amplía la selección (RF-048).
                val down = change.position
                val downTime = change.uptimeMillis
                // Los gestos del dedo son del modo táctil; los del lápiz, si se ha elegido que haga de dedo, siempre.
                val gestures = pen || touchMode()
                val hold = if (!gestures) GestureAction.NONE else if (pen) c0.pen.hold else c0.touch.hold
                val holdMs = if (pen) c0.pen.holdMs else c0.touch.holdMs
                var moved = false
                var longPress = false
                var lastTime = downTime
                // Modo táctil: tocar con dos dedos a la vez es el clic derecho (Ocram, 2026-12-18).
                var twoFingers = false
                while (true) {
                    val wait = holdMs - (lastTime - downTime)
                    val e = if (!moved && !longPress && !twoFingers) withTimeoutOrNull(wait.coerceAtLeast(1L)) { awaitPointerEvent() } else awaitPointerEvent()
                    if (e != null && !longPress && touchMode() && e.changes.count { it.pressed } >= 2) twoFingers = true
                    if (twoFingers && e != null) {
                        // Se mueven (desplazar, pellizcar) o el pellizco se los queda: no es un toque.
                        for (k in e.changes) if (k.isConsumed || (k.id == change.id && (k.position - down).getDistance() > viewConfiguration.touchSlop)) moved = true
                        if (e.changes.none { it.pressed }) {
                            if (!moved) act(c0.touch.twoFingers, down)
                            break
                        }
                        continue
                    }
                    if (e == null) {
                        if (hold == GestureAction.WORD || hold == GestureAction.LINE) {
                            longPress = true
                            onPointer(make(if (hold == GestureAction.LINE) PagePointer.Kind.LINE else PagePointer.Kind.LONG_PRESS, down, 1))
                        } else {
                            // Ni toque ni arrastre: lo que quede del gesto no hace nada más.
                            act(hold, down)
                            moved = true
                        }
                        continue
                    }
                    val c = e.changes.firstOrNull { it.id == change.id } ?: break
                    lastTime = c.uptimeMillis
                    if (longPress) {
                        c.consume()
                        if (!c.pressed) {
                            onPointer(make(PagePointer.Kind.RELEASE, c.position, 1))
                            break
                        }
                        // Ya consumido: positionChanged() daría false; se compara a mano.
                        if (c.position != c.previousPosition) onPointer(make(PagePointer.Kind.DRAG, c.position, 1))
                        continue
                    }
                    if ((c.position - down).getDistance() > viewConfiguration.touchSlop || c.isConsumed) moved = true
                    if (!c.pressed) {
                        if (moved) break
                        val double = if (pen) GestureAction.NONE else c0.touch.double
                        val triple = if (pen) GestureAction.NONE else c0.touch.triple
                        taps = if (again) taps % (if (triple == GestureAction.NONE) 2 else 3) + 1 else 1
                        lastTapTime = c.uptimeMillis
                        lastTapPos = down
                        when {
                            taps == 3 -> act(triple, down)
                            taps == 2 && double != GestureAction.NONE -> {
                                // El menú y pegar no se pueden deshacer con el tercer toque: se espera por si llega.
                                val waits = triple != GestureAction.NONE && (double == GestureAction.MENU || double == GestureAction.PASTE)
                                if (waits) pending = withTimeoutOrNull(c0.touch.doubleMs.toLong()) { awaitPointerEvent() }
                                val next = pending?.takeIf { it.type == PointerEventType.Press }?.changes?.firstOrNull()
                                if (next == null || (next.position - down).getDistance() >= 24.dp.toPx()) act(double, down)
                            }
                            else -> onPointer(make(PagePointer.Kind.TAP, c.position, 1))
                        }
                        break
                    }
                }
            }
        }
    }
}

/** Con qué se ha pulsado: la punta (dedo, lápiz o botón izquierdo) u otro botón. */
internal enum class PointerButtonKind { TIP, RIGHT, MIDDLE, PEN, OTHER }

internal fun pointerButton(type: PointerType, buttons: PointerButtons): PointerButtonKind = when (type) {
    PointerType.Mouse -> when {
        buttons.isSecondaryPressed -> PointerButtonKind.RIGHT
        buttons.isPrimaryPressed -> PointerButtonKind.TIP
        buttons.isTertiaryPressed -> PointerButtonKind.MIDDLE
        else -> PointerButtonKind.OTHER
    }
    // En Android la punta no cuenta como botón: si hay alguno pulsado, es el del lápiz.
    PointerType.Stylus -> if (buttons.isPrimaryPressed || buttons.isSecondaryPressed || buttons.isTertiaryPressed) PointerButtonKind.PEN else PointerButtonKind.TIP
    PointerType.Eraser -> PointerButtonKind.PEN
    else -> PointerButtonKind.TIP
}

private fun DrawScope.drawTextItem(item: TextItem, layout: TextLayoutResult, s: Float) {
    val k = s / REF
    val measured = layout.size.width.toFloat()
    val expected = item.width * REF
    // Corrige diferencias mínimas de anchura entre plataformas para que el texto ocupe
    // exactamente lo calculado por el motor (WYSIWYG, RF-014).
    val stretch = if (measured > 0f && expected > 0f) (expected / measured).takeIf { it in 0.9f..1.1f } ?: 1f else 1f
    withTransform({
        scale(k, k, pivot = Offset.Zero)
        if (stretch != 1f) scale(stretch, 1f, pivot = Offset(item.x * REF, 0f))
        if (item.scaleY != 1f) scale(1f, item.scaleY, pivot = Offset(0f, item.baseline * REF))
        // Cursiva que la fuente del usuario no trae: inclinada desde la línea base (RF-047).
        if (item.face.fakeItalic) transform(Matrix().apply {
            this[1, 0] = -com.procesadortexto.shared.fonts.FontFace.FAKE_SLANT
            this[3, 0] = com.procesadortexto.shared.fonts.FontFace.FAKE_SLANT * item.baseline * REF
        })
    }) {
        val at = Offset(item.x * REF, item.baseline * REF - layout.firstBaseline)
        drawText(layout, color = Color(item.color), topLeft = at)
        // Negrita que no trae: el contorno, por encima.
        if (item.face.fakeBold) drawText(layout, color = Color(item.color), topLeft = at, drawStyle = Stroke(item.sizePt * REF * com.procesadortexto.shared.fonts.FontFace.FAKE_BOLD))
    }
}

private fun DrawScope.drawLineItem(item: LineItem, s: Float) {
    val color = Color(item.color)
    val stroke = maxOf(1f, item.thickness * s)
    val start = Offset(item.x1 * s, item.y1 * s)
    val end = Offset(item.x2 * s, item.y2 * s)
    when (item.style) {
        LineStyle.SOLID -> drawLine(color, start, end, stroke)
        LineStyle.DOTTED -> drawLine(color, start, end, stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(stroke, stroke * 2)))
        LineStyle.DASHED -> drawLine(color, start, end, stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(stroke * 4, stroke * 3)))
        LineStyle.WAVY -> {
            val path = Path()
            val step = 2f * s
            var x = start.x
            var up = true
            path.moveTo(x, start.y)
            while (x < end.x) {
                val nx = minOf(end.x, x + step)
                path.lineTo(nx, start.y + if (up) -step / 2 else step / 2)
                x = nx
                up = !up
            }
            drawPath(path, color, style = Stroke(stroke))
        }
    }
}

private fun DrawScope.drawImageItem(item: ImageItem, bitmap: ImageBitmap?, s: Float) {
    val offset = IntOffset((item.x * s).roundToInt(), (item.y * s).roundToInt())
    val size = IntSize((item.width * s).roundToInt().coerceAtLeast(1), (item.height * s).roundToInt().coerceAtLeast(1))
    if (bitmap != null) {
        val c = item.crop
        if (c == null) {
            drawImage(bitmap, dstOffset = offset, dstSize = size)
        } else {
            // Recorte (RF-027): solo la parte de la imagen original que queda.
            val sx = (c.left * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
            val sy = (c.top * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)
            val sw = ((1f - c.left - c.right) * bitmap.width).roundToInt().coerceIn(1, bitmap.width - sx)
            val sh = ((1f - c.top - c.bottom) * bitmap.height).roundToInt().coerceIn(1, bitmap.height - sy)
            drawImage(bitmap, IntOffset(sx, sy), IntSize(sw, sh), dstOffset = offset, dstSize = size)
        }
    } else {
        // Formato que aún no se puede mostrar (p. ej. EMF): marco en su sitio para no mover el texto.
        val gray = Color(0xFFB0B0B0)
        val tl = Offset(offset.x.toFloat(), offset.y.toFloat())
        val br = Offset(tl.x + size.width, tl.y + size.height)
        drawRect(gray, tl, Size(size.width.toFloat(), size.height.toFloat()), style = Stroke(1f))
        drawLine(gray, tl, br)
        drawLine(gray, Offset(br.x, tl.y), Offset(tl.x, br.y))
    }
    item.border?.let { drawImageBorder(item, it, s) }
}

/** Forma de dibujo (DOCX-013): relleno y contorno de cada trazado, igual que en el PDF. */
private fun DrawScope.drawShapeItem(item: ShapeItem, s: Float) {
    for (o in item.outlines) {
        val path = androidx.compose.ui.graphics.Path()
        for (c in o.commands) when (c) {
            is com.procesadortexto.shared.model.PathCommand.MoveTo -> path.moveTo(c.x * s, c.y * s)
            is com.procesadortexto.shared.model.PathCommand.LineTo -> path.lineTo(c.x * s, c.y * s)
            is com.procesadortexto.shared.model.PathCommand.CubicTo -> path.cubicTo(c.x1 * s, c.y1 * s, c.x2 * s, c.y2 * s, c.x * s, c.y * s)
            com.procesadortexto.shared.model.PathCommand.Close -> path.close()
            else -> {}
        }
        o.fill?.let { drawPath(path, Color(it.toInt())) }
        o.stroke?.let { st ->
            val w = maxOf(0.5f, st.width * s)
            val effect = DASHES[st.dash]?.let { d -> PathEffect.dashPathEffect(FloatArray(d.size) { d[it] * w }) }
            drawPath(path, Color(st.color.toInt()), style = Stroke(w, pathEffect = effect, join = androidx.compose.ui.graphics.StrokeJoin.Miter))
        }
    }
}

/** Trazos de a:prstDash, en múltiplos del grosor de la línea (como los dibuja Word). */
private val DASHES = mapOf(
    "sysDot" to floatArrayOf(1f, 1f), "sysDash" to floatArrayOf(3f, 1f), "dash" to floatArrayOf(4f, 3f),
    "dashDot" to floatArrayOf(4f, 3f, 1f, 3f), "lgDash" to floatArrayOf(8f, 3f), "lgDashDot" to floatArrayOf(8f, 3f, 1f, 3f),
    "lgDashDotDot" to floatArrayOf(8f, 3f, 1f, 3f, 1f, 3f), "sysDashDot" to floatArrayOf(3f, 1f, 1f, 1f),
    "sysDashDotDot" to floatArrayOf(3f, 1f, 1f, 1f, 1f, 1f),
)

/** Contorno de una imagen (RF-027): centrado en su borde, con el trazo y la línea doble de Word. */
private fun DrawScope.drawImageBorder(item: ImageItem, b: com.procesadortexto.shared.model.ImageBorder, s: Float) {
    val color = Color(b.color.toInt())
    val w = maxOf(0.5f, b.width * s)
    val effect = DASHES[b.dash]?.let { d -> PathEffect.dashPathEffect(FloatArray(d.size) { d[it] * w }) }
    fun rect(inset: Float, width: Float) = drawRect(
        color, Offset(item.x * s + inset, item.y * s + inset), Size(item.width * s - 2 * inset, item.height * s - 2 * inset),
        style = Stroke(width, pathEffect = effect),
    )
    when (b.compound) {
        "dbl" -> { rect(-w / 3f, w / 3f); rect(w / 3f, w / 3f) }
        else -> rect(0f, w)
    }
}

/**
 * Imágenes ya decodificadas (RNF-001): al escribir se maqueta de nuevo y cada página se vuelve a
 * componer; sin esto, cada tecla decodificaba otra vez todas las fotos de las páginas a la vista.
 * Se reducen a 4 megapíxeles como mucho y se guardan las últimas (hasta unos 48 megapíxeles).
 */
internal object DecodedImages {
    private const val MAX_IMAGE_PIXELS = 4_000_000
    private const val MAX_TOTAL_PIXELS = 48_000_000L
    private class Key(val bytes: ByteArray) {
        private val hash = run {
            var h = bytes.size
            val step = maxOf(1, bytes.size / 4096)
            var i = 0
            while (i < bytes.size) { h = h * 31 + bytes[i]; i += step }
            h
        }
        override fun hashCode() = hash
        override fun equals(other: Any?) = other is Key && (other.bytes === bytes || (other.hash == hash && other.bytes.contentEquals(bytes)))
    }
    private val cache = LinkedHashMap<Key, ImageBitmap?>()
    private var total = 0L

    fun get(bytes: ByteArray): ImageBitmap? {
        val k = Key(bytes)
        if (cache.containsKey(k)) {
            val v = cache.remove(k)
            cache[k] = v // la más reciente al final
            return v
        }
        val img = runCatching { com.procesadortexto.shared.decodeImageScaled(bytes, MAX_IMAGE_PIXELS) }.getOrNull()
        cache[k] = img
        total += img?.let { it.width.toLong() * it.height } ?: 0L
        while (total > MAX_TOTAL_PIXELS && cache.size > 1) {
            val first = cache.keys.first()
            total -= cache.remove(first)?.let { it.width.toLong() * it.height } ?: 0L
        }
        return img
    }
}
