package com.procesadortexto.shared.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.procesadortexto.shared.layout.CellBox
import kotlin.math.abs
import kotlin.math.roundToInt

/** Alto de la regla, en dp. */
const val RULER_HEIGHT_DP = 24f

/** Un centímetro en puntos. */
private const val CM = 72f / 2.54f

/** Paso al arrastrar un marcador, como Word sin Alt: 0,25 cm. */
private const val SNAP = CM / 4f

/** Los cuatro marcadores de sangría de Word. */
internal enum class RulerMarker { FIRST_LINE, HANGING, LEFT, RIGHT }

/** Qué cambia en el párrafo al soltar [marker] en [x] (puntos desde el origen del texto): izquierda, primera línea, derecha. */
internal fun rulerIndents(marker: RulerMarker, x: Float, left: Float, firstLine: Float, textWidth: Float): Triple<Float?, Float?, Float?> =
    when (marker) {
        // La primera línea se mueve sola: cambia w:firstLine o w:hanging.
        RulerMarker.FIRST_LINE -> Triple(null, x - left, null)
        // La francesa mueve la izquierda pero deja la primera línea donde estaba.
        RulerMarker.HANGING -> Triple(x, left + firstLine - x, null)
        // El rectángulo mueve las dos a la vez.
        RulerMarker.LEFT -> Triple(x, null, null)
        RulerMarker.RIGHT -> Triple(null, null, textWidth - x)
    }

/** Texto de la medida mientras se arrastra un marcador: qué sangría queda y cuánto, en cm. */
internal fun rulerLabel(marker: RulerMarker, indents: Triple<Float?, Float?, Float?>): String {
    fun cm(pt: Float) = formatNumber(pt / CM, false) + " cm"
    val (l, f, r) = indents
    return when (marker) {
        RulerMarker.FIRST_LINE -> if ((f ?: 0f) < 0f) "Francesa: ${cm(-f!!)}" else "Primera línea: ${cm(f ?: 0f)}"
        RulerMarker.HANGING -> "Sangría izquierda: ${cm(l ?: 0f)} · " +
            if ((f ?: 0f) < 0f) "francesa ${cm(-f!!)}" else "primera línea ${cm(f ?: 0f)}"
        RulerMarker.LEFT -> "Sangría izquierda: ${cm(l ?: 0f)}"
        RulerMarker.RIGHT -> "Sangría derecha: ${cm(r ?: 0f)}"
    }
}

/** Ajusta [x] (puntos) a la rejilla de 0,25 cm de la regla. */
internal fun snapRuler(x: Float): Float = (x / SNAP).roundToInt() * SNAP

/**
 * Regla horizontal como la de Word (RF-054): centímetros desde el margen izquierdo, márgenes en
 * gris y los cuatro marcadores de sangría del párrafo del cursor. Al soltar un marcador se
 * cambia la sangría de los párrafos seleccionados (un paso de deshacer). Sigue el zoom y el
 * desplazamiento horizontal de las páginas.
 */
@Composable
fun RulerBar(state: AppState, hScroll: ScrollState, viewportWidthDp: Float) {
    val e = state.editor ?: return
    @Suppress("UNUSED_VARIABLE") val v = state.version
    val map = state.caretMap
    val focus = e.selection.focus
    val pageIndex = map?.find(focus)?.page ?: 0
    val page = e.pages.getOrNull(pageIndex) ?: return
    val zoom = state.zoom
    val widest = e.pages.maxOf { it.width } * zoom * PT_TO_DP + 48f
    val contentWidth = maxOf(viewportWidthDp, widest)
    // Zona del texto: la celda si el cursor está en una tabla, si no los márgenes de la página.
    val cell = page.items.filterIsInstance<CellBox>()
        .filter { focus.paragraph in it.firstParagraph..it.lastParagraph }.minByOrNull { it.width }
    // En una sección con columnas, la regla mide la columna del cursor (RF-030).
    val section = e.currentSection()
    val column = if (cell == null && section.columns > 1) {
        val x = map?.find(focus)?.line?.left ?: page.contentLeft
        val step = section.columnWidth + section.columnSpace
        val k = ((x - page.contentLeft + 1f) / step).toInt().coerceIn(0, section.columns - 1)
        (page.contentLeft + k * step).let { it to it + section.columnWidth }
    } else null
    val origin = cell?.let { it.x + 5.4f } ?: column?.first ?: page.contentLeft
    val end = cell?.let { it.x + it.width - 5.4f } ?: column?.second ?: page.contentRight
    val props = e.paragraphs.getOrNull(focus.paragraph)?.props
    val left = props?.indentLeft ?: 0f
    val first = props?.indentFirstLine ?: 0f
    val right = props?.indentRight ?: 0f
    var drag by remember { mutableStateOf<Pair<RulerMarker, Float>?>(null) }
    val measurer = rememberTextMeasurer()
    val current = rememberUpdatedState(Triple(origin, end, Triple(left, first, right)))
    val scale = rememberUpdatedState(zoom * PT_TO_DP)
    val pageLeftState = rememberUpdatedState((contentWidth - page.width * zoom * PT_TO_DP) / 2f)
    val readOnly = e.readOnly
    val desk = LocalAppTheme.current.of(com.procesadortexto.shared.config.ThemePart.RULER, com.procesadortexto.shared.config.PartColor.BACKGROUND)
    Canvas(
        Modifier.fillMaxWidth().height(RULER_HEIGHT_DP.dp).clipToBounds().background(desk)
            .pointerHoverIcon(PointerIcon.Default)
            .pointerInput(readOnly) {
                if (readOnly) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Main)
                        val down = ev.changes.firstOrNull { it.pressed && !it.previousPressed } ?: continue
                        val (o, en, ind) = current.value
                        val (l, f, r) = ind
                        val k = scale.value * density // píxeles por punto
                        val x0 = pageLeftState.value * density - hScroll.value // píxeles del borde de la página
                        fun px(pt: Float) = x0 + (o + pt) * k
                        val y = down.position.y / size.height
                        val tol = 7.dp.toPx()
                        val candidates = buildList {
                            if (y < 0.5f) add(RulerMarker.FIRST_LINE to px(l + f))
                            else {
                                add((if (y > 0.75f) RulerMarker.LEFT else RulerMarker.HANGING) to px(l))
                                add(RulerMarker.RIGHT to px(en - o - r))
                            }
                        }
                        val hit = candidates.filter { abs(it.second - down.position.x) <= tol }.minByOrNull { abs(it.second - down.position.x) } ?: continue
                        down.consume()
                        val marker = hit.first
                        fun valueAt(xPx: Float) = snapRuler((xPx - x0) / k - o)
                        fun move(xPx: Float) {
                            val value = valueAt(xPx)
                            drag = marker to value
                            state.rulerGuide = px(value)
                            state.rulerGuideLabel = rulerLabel(marker, rulerIndents(marker, value, l, f, en - o))
                        }
                        move(down.position.x)
                        while (true) {
                            val e2 = awaitPointerEvent(PointerEventPass.Main)
                            val c = e2.changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            move(c.position.x)
                            if (!c.pressed) break
                        }
                        val result = drag
                        drag = null
                        state.rulerGuide = null
                        state.rulerGuideLabel = null
                        if (result != null) {
                            val (nl, nf, nr) = rulerIndents(result.first, result.second, l, f, en - o)
                            state.applyIndents(nl, nf, nr)
                        }
                    }
                }
            },
    ) {
        val k = zoom * PT_TO_DP * density
        val x0 = ((contentWidth - page.width * zoom * PT_TO_DP) / 2f) * density - hScroll.value
        fun px(pt: Float) = x0 + pt * k
        val h = size.height
        // La página: blanca en la zona del texto y gris en los márgenes.
        drawRect(Color(0xFFBDBDBD), Offset(px(0f), h * 0.2f), Size(page.width * k, h * 0.6f))
        drawRect(Color.White, Offset(px(origin), h * 0.2f), Size((end - origin) * k, h * 0.6f))
        // Marcas cada 0,25 cm y números cada centímetro, contados desde el margen, como Word.
        val tick = Color(0xFF555555)
        val label = TextStyle(fontSize = 8.sp, color = tick)
        var i = -((origin / CM) * 4).toInt()
        while (origin + i * CM / 4 <= page.width) {
            val x = px(origin + i * CM / 4)
            when {
                i == 0 -> {}
                i % 4 == 0 -> {
                    val t = measurer.measure((abs(i) / 4).toString(), label)
                    drawText(t, topLeft = Offset(x - t.size.width / 2f, h / 2 - t.size.height / 2f))
                }
                i % 2 == 0 -> drawLine(tick, Offset(x, h * 0.42f), Offset(x, h * 0.58f), 1f)
                else -> drawLine(tick, Offset(x, h * 0.47f), Offset(x, h * 0.53f), 1f)
            }
            i++
        }
        // Marcadores; el que se arrastra va donde está el dedo o el ratón.
        val d = drag
        fun at(m: RulerMarker, value: Float) = if (d?.first == m) d.second else value
        val pos = when (d?.first) {
            RulerMarker.HANGING, RulerMarker.LEFT -> d.second
            else -> left
        }
        val firstX = if (d?.first == RulerMarker.LEFT) d.second + first else at(RulerMarker.FIRST_LINE, left + first)
        drawMarkers(px(origin + firstX), px(origin + pos), px(origin + at(RulerMarker.RIGHT, end - origin - right)), h, density)
        if (d != null) {
            // Guía vertical de lo que se arrastra, como la línea de puntos de Word.
            val x = px(origin + d.second)
            drawLine(Color(0xFF1E5AA8), Offset(x, 0f), Offset(x, h), 1f)
        }
    }
}

private val MARKER_FILL = Color(0xFFF4F4F4)
private val MARKER_EDGE = Color(0xFF444444)

private fun DrawScope.drawMarkers(firstX: Float, leftX: Float, rightX: Float, h: Float, density: Float) {
    val w = 5f * density
    fun triangle(x: Float, top: Float, bottom: Float, pointsDown: Boolean) {
        val path = Path().apply {
            if (pointsDown) {
                moveTo(x - w, top); lineTo(x + w, top); lineTo(x, bottom)
            } else {
                moveTo(x, top); lineTo(x + w, bottom); lineTo(x - w, bottom)
            }
            close()
        }
        drawPath(path, MARKER_FILL)
        drawPath(path, MARKER_EDGE, style = Stroke(1f))
    }
    // Sangría de primera línea: triángulo hacia abajo, arriba.
    triangle(firstX, 0f, h * 0.42f, pointsDown = true)
    // Sangría francesa: triángulo hacia arriba; debajo, el rectángulo de la sangría izquierda.
    triangle(leftX, h * 0.5f, h * 0.76f, pointsDown = false)
    drawRect(MARKER_FILL, Offset(leftX - w, h * 0.76f), Size(2 * w, h * 0.22f))
    drawRect(MARKER_EDGE, Offset(leftX - w, h * 0.76f), Size(2 * w, h * 0.22f), style = Stroke(1f))
    // Sangría derecha.
    triangle(rightX, h * 0.5f, h * 0.76f, pointsDown = false)
}
