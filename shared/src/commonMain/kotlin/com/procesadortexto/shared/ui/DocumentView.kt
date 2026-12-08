package com.procesadortexto.shared.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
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
import com.procesadortexto.shared.layout.ImageItem
import com.procesadortexto.shared.layout.LineItem
import com.procesadortexto.shared.layout.LineStyle
import com.procesadortexto.shared.layout.PageLayout
import com.procesadortexto.shared.layout.RectItem
import com.procesadortexto.shared.layout.TextItem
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
private val DESK_COLOR = Color(0xFFE6E6E6)

/**
 * Vista de diseño de página (RF-014): las páginas una debajo de otra, siempre en blanco
 * aunque la interfaz esté en modo oscuro (RF-045). El zoom (RF-036) solo cambia la escala
 * del dibujo; la maquetación no cambia.
 */
@Composable
fun DocumentView(
    pages: List<PageLayout>,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    onViewportWidth: (Float) -> Unit = {},
) {
    val families = rememberDocumentFontFamilies()
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val currentZoom = rememberUpdatedState(zoom)
    BoxWithConstraints(
        modifier = modifier
            .background(DESK_COLOR)
            // Ctrl + rueda del ratón: zoom, como en Word (RF-036).
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Scroll && event.keyboardModifiers.isCtrlPressed) {
                            val delta = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat()
                            if (delta != 0f) {
                                val factor = if (delta < 0) 1.1f else 1f / 1.1f
                                onZoomChange((currentZoom.value * factor).coerceIn(MIN_ZOOM, MAX_ZOOM))
                            }
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        val viewport = maxWidth.value
        LaunchedEffect(viewport) { onViewportWidth(viewport) }
        val widest = (pages.maxOfOrNull { it.width } ?: 612f) * zoom * PT_TO_DP + 48f
        val contentWidth = maxOf(viewport, widest)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxHeight().horizontalScroll(rememberScrollState()).width(contentWidth.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(vertical = 24.dp),
        ) {
            itemsIndexed(pages) { _, page ->
                PageCanvas(page, families, measurer, zoom)
            }
        }
    }
}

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
private fun PageCanvas(page: PageLayout, families: Map<String, FontFamily>, measurer: TextMeasurer, zoom: Float) {
    val texts = remember(page, families) {
        val map = HashMap<TextItem, TextLayoutResult>()
        for (item in page.items) {
            if (item !is TextItem) continue
            map[item] = measurer.measure(
                text = item.text,
                style = TextStyle(
                    fontFamily = families[item.face.key],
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
        for (item in page.items) {
            if (item is ImageItem) map[item] = item.data?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() }
        }
        map
    }
    val w = page.width * zoom * PT_TO_DP
    val h = page.height * zoom * PT_TO_DP
    Canvas(Modifier.size(w.dp, h.dp).shadow(2.dp).background(Color.White)) {
        val s = size.width / page.width // píxeles por punto
        for (item in page.items) {
            when (item) {
                is RectItem -> drawRect(Color(item.color), Offset(item.x * s, item.y * s), Size(item.width * s, item.height * s))
                is LineItem -> drawLineItem(item, s)
                is TextItem -> texts[item]?.let { drawTextItem(item, it, s) }
                is ImageItem -> drawImageItem(item, images[item], s)
            }
        }
    }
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
    }) {
        drawText(layout, color = Color(item.color), topLeft = Offset(item.x * REF, item.baseline * REF - layout.firstBaseline))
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
        drawImage(bitmap, dstOffset = offset, dstSize = size)
    } else {
        // Formato que aún no se puede mostrar (p. ej. EMF): marco en su sitio para no mover el texto.
        val gray = Color(0xFFB0B0B0)
        val tl = Offset(offset.x.toFloat(), offset.y.toFloat())
        val br = Offset(tl.x + size.width, tl.y + size.height)
        drawRect(gray, tl, Size(size.width.toFloat(), size.height.toFloat()), style = Stroke(1f))
        drawLine(gray, tl, br)
        drawLine(gray, Offset(br.x, tl.y), Offset(tl.x, br.y))
    }
}
