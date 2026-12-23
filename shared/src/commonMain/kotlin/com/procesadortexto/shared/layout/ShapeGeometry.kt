package com.procesadortexto.shared.layout

import com.procesadortexto.shared.model.PathCommand
import com.procesadortexto.shared.model.ShapeGeom
import com.procesadortexto.shared.model.ShapeLine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Forma de dibujo ya colocada en la página (DOCX-013), en puntos: trazados con su relleno y su
 * contorno. Pantalla y PDF la dibujan igual (WYSIWYG). Solo admite MoveTo, LineTo, CubicTo y Close.
 */
class ShapeItem(val outlines: List<ShapeOutline>) : PageItem {
    fun shifted(dx: Float, dy: Float) = ShapeItem(
        outlines.map { o ->
            ShapeOutline(
                o.commands.map { c ->
                    when (c) {
                        is PathCommand.MoveTo -> PathCommand.MoveTo(c.x + dx, c.y + dy)
                        is PathCommand.LineTo -> PathCommand.LineTo(c.x + dx, c.y + dy)
                        is PathCommand.CubicTo -> PathCommand.CubicTo(c.x1 + dx, c.y1 + dy, c.x2 + dx, c.y2 + dy, c.x + dx, c.y + dy)
                        else -> c
                    }
                },
                o.fill, o.stroke,
            )
        },
    )
}

/** Un trazado de la forma: relleno ARGB (null = sin relleno) y contorno (null = sin contorno). */
class ShapeOutline(val commands: List<PathCommand>, val fill: Long?, val stroke: ShapeStroke?)

/** Contorno: grosor en puntos, color ARGB y trazo de a:prstDash ("solid", "dash", "sysDot"…). */
class ShapeStroke(val width: Float, val color: Long, val dash: String = "solid")

/**
 * Geometría de las formas de Word (DOCX-013): las predefinidas más usadas (rectángulos, elipses,
 * líneas y conectores, triángulos, polígonos, estrellas, flechas, diagramas de flujo, bocadillos),
 * las libres (a:custGeom) y las puntas de flecha de las líneas. Las que aún no se conocen se
 * dibujan como su rectángulo (marco), con su relleno y contorno.
 */
object ShapeGeometry {
    /** Coloca [g] dentro del marco del dibujo ([fx], [fy], [fw], [fh], en puntos de la página). */
    fun place(g: ShapeGeom, fx: Float, fy: Float, fw: Float, fh: Float): ShapeItem {
        val w = g.width * fw
        val h = g.height * fh
        val ox = fx + g.x * fw
        val oy = fy + g.y * fh
        val subs = local(g, w, h)
        val rad = g.rotation * PI.toFloat() / 180f
        val c = cos(rad)
        val s = sin(rad)
        fun tx(x: Float, y: Float): Pair<Float, Float> {
            val px = if (g.flipH) w - x else x
            val py = if (g.flipV) h - y else y
            val dx = px - w / 2
            val dy = py - h / 2
            return ox + w / 2 + dx * c - dy * s to oy + h / 2 + dx * s + dy * c
        }
        fun transform(cmds: List<PathCommand>): List<PathCommand> = cmds.map { p ->
            when (p) {
                is PathCommand.MoveTo -> tx(p.x, p.y).let { PathCommand.MoveTo(it.first, it.second) }
                is PathCommand.LineTo -> tx(p.x, p.y).let { PathCommand.LineTo(it.first, it.second) }
                is PathCommand.CubicTo -> {
                    val a = tx(p.x1, p.y1)
                    val b = tx(p.x2, p.y2)
                    val e = tx(p.x, p.y)
                    PathCommand.CubicTo(a.first, a.second, b.first, b.second, e.first, e.second)
                }
                else -> p
            }
        }
        val line = g.line
        val stroke = line?.let { ShapeStroke(it.width, it.color, it.dash) }
        val out = ArrayList<ShapeOutline>()
        for (sub in subs) {
            val cmds = transform(sub.commands)
            out += ShapeOutline(cmds, if (sub.filled) g.fill else null, if (sub.stroked) stroke else null)
        }
        // Puntas de flecha (a:headEnd al principio, a:tailEnd al final) del primer trazado con contorno.
        if (line != null && (line.head != null || line.tail != null)) {
            out.indexOfFirst { it.stroke != null }.takeIf { it >= 0 }?.let { k ->
                val first = out[k]
                ends(first.commands)?.let { (start, end) ->
                    // La línea acaba donde empieza la punta: si llegara al extremo, la punta saldría roma.
                    var cmds = first.commands
                    line.head?.let { cmds = trimStart(cmds, start, trimFor(it, line.headLength, line)) }
                    line.tail?.let { cmds = trimEnd(cmds, end, trimFor(it, line.tailLength, line)) }
                    out[k] = ShapeOutline(cmds, first.fill, first.stroke)
                    line.head?.let { out += arrowHead(it, line.headWidth, line.headLength, line, start) }
                    line.tail?.let { out += arrowHead(it, line.tailWidth, line.tailLength, line, end) }
                }
            }
        }
        return ShapeItem(out)
    }

    private class Sub(val commands: List<PathCommand>, val filled: Boolean = true, val stroked: Boolean = true)

    /** Constructor de trazados con arcos de DrawingML (a:arcTo) convertidos en curvas. */
    private class Builder {
        val cmds = ArrayList<PathCommand>()
        var cx = 0f
        var cy = 0f
        fun move(x: Float, y: Float) { cmds += PathCommand.MoveTo(x, y); cx = x; cy = y }
        fun line(x: Float, y: Float) { cmds += PathCommand.LineTo(x, y); cx = x; cy = y }
        fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) { cmds += PathCommand.CubicTo(x1, y1, x2, y2, x, y); cx = x; cy = y }
        fun close() { cmds += PathCommand.Close }
        fun poly(vararg p: Float) {
            move(p[0], p[1])
            var i = 2
            while (i < p.size) { line(p[i], p[i + 1]); i += 2 }
            close()
        }

        /** Arco desde el punto actual: radios [wr], [hr], ángulo inicial y barrido en grados. */
        fun arc(wr: Float, hr: Float, startDeg: Float, sweepDeg: Float) {
            if (sweepDeg == 0f || wr <= 0f || hr <= 0f) return
            val st = startDeg * PI.toFloat() / 180f
            val centerX = cx - wr * cos(st)
            val centerY = cy - hr * sin(st)
            val n = ceil(abs(sweepDeg) / 90f).toInt().coerceAtLeast(1)
            val d = sweepDeg / n * PI.toFloat() / 180f
            val k = 4f / 3f * tan(d / 4f)
            var a = st
            repeat(n) {
                val b = a + d
                val x1 = centerX + wr * (cos(a) - k * sin(a))
                val y1 = centerY + hr * (sin(a) + k * cos(a))
                val x2 = centerX + wr * (cos(b) + k * sin(b))
                val y2 = centerY + hr * (sin(b) - k * cos(b))
                cubic(x1, y1, x2, y2, centerX + wr * cos(b), centerY + hr * sin(b))
                a = b
            }
        }

        fun ellipse(x: Float, y: Float, w: Float, h: Float) {
            move(x + w, y + h / 2)
            arc(w / 2, h / 2, 0f, 360f)
            close()
        }

        fun roundRect(w: Float, h: Float, r0: Float) {
            val r = r0.coerceIn(0f, min(w, h) / 2)
            move(r, 0f)
            line(w - r, 0f); arc(r, r, 270f, 90f)
            line(w, h - r); arc(r, r, 0f, 90f)
            line(r, h); arc(r, r, 90f, 90f)
            line(0f, r); arc(r, r, 180f, 90f)
            close()
        }
    }

    /** Trazados de la forma en su propio sistema (0..[w], 0..[h]), sin giro ni volteo. */
    private fun local(g: ShapeGeom, w: Float, h: Float): List<Sub> {
        g.custom?.let { paths ->
            return paths.map { p ->
                val b = Builder()
                val sx = w / p.w
                val sy = h / p.h
                for (c in p.commands) when (c) {
                    is PathCommand.MoveTo -> b.move(c.x * sx, c.y * sy)
                    is PathCommand.LineTo -> b.line(c.x * sx, c.y * sy)
                    is PathCommand.CubicTo -> b.cubic(c.x1 * sx, c.y1 * sy, c.x2 * sx, c.y2 * sy, c.x * sx, c.y * sy)
                    is PathCommand.ArcTo -> b.arc(c.wr * sx, c.hr * sy, c.start, c.sweep)
                    PathCommand.Close -> b.close()
                }
                Sub(b.cmds, p.filled, p.stroked)
            }
        }
        val ss = min(w, h)
        fun adj(name: String, def: Float) = g.adjust[name] ?: def
        val b = Builder()
        var filled = true
        when (g.preset) {
            "line", "straightConnector1" -> { b.move(0f, 0f); b.line(w, h); filled = false }
            "lineInv" -> { b.move(0f, h); b.line(w, 0f); filled = false }
            "bentConnector2" -> { b.move(0f, 0f); b.line(w, 0f); b.line(w, h); filled = false }
            "bentConnector3", "bentConnector4", "bentConnector5" -> {
                val x1 = w * adj("adj1", 50000f) / 100000f
                b.move(0f, 0f); b.line(x1, 0f); b.line(x1, h); b.line(w, h); filled = false
            }
            "curvedConnector2", "curvedConnector3", "curvedConnector4", "curvedConnector5" -> {
                val x1 = w * adj("adj1", 50000f) / 100000f
                b.move(0f, 0f); b.cubic(x1, 0f, x1, h, w, h); filled = false
            }
            "arc" -> {
                val st = adj("adj1", 16200000f) / 60000f
                val en = adj("adj2", 0f) / 60000f
                val sweep = ((en - st) % 360f + 360f) % 360f
                val a = st * PI.toFloat() / 180f
                b.move(w / 2 + w / 2 * cos(a), h / 2 + h / 2 * sin(a))
                b.arc(w / 2, h / 2, st, sweep)
                filled = false
            }
            "ellipse", "flowChartConnector", "circle" -> b.ellipse(0f, 0f, w, h)
            "roundRect" -> b.roundRect(w, h, ss * adj("adj", 16667f) / 100000f)
            "flowChartAlternateProcess" -> b.roundRect(w, h, ss / 6f)
            "flowChartTerminator" -> b.roundRect(w, h, ss / 2f)
            "triangle", "flowChartExtract" -> { val x = w * adj("adj", 50000f) / 100000f; b.poly(x, 0f, w, h, 0f, h) }
            "flowChartMerge" -> b.poly(0f, 0f, w, 0f, w / 2, h)
            "rtTriangle" -> b.poly(0f, 0f, 0f, h, w, h)
            "diamond", "flowChartDecision" -> b.poly(w / 2, 0f, w, h / 2, w / 2, h, 0f, h / 2)
            "parallelogram" -> { val x = (ss * adj("adj", 25000f) / 100000f).coerceAtMost(w); b.poly(0f, h, x, 0f, w, 0f, w - x, h) }
            "flowChartInputOutput" -> { val x = w / 5f; b.poly(0f, h, x, 0f, w, 0f, w - x, h) }
            "trapezoid" -> { val x = (ss * adj("adj", 25000f) / 100000f).coerceAtMost(w / 2); b.poly(0f, h, x, 0f, w - x, 0f, w, h) }
            "flowChartManualOperation" -> b.poly(0f, 0f, w, 0f, w * 0.8f, h, w * 0.2f, h)
            "pentagon" -> b.poly(w / 2, 0f, w, h * 0.3804f, w * 0.809f, h, w * 0.191f, h, 0f, h * 0.3804f)
            "homePlate" -> { val x = w - (ss * adj("adj", 50000f) / 100000f).coerceAtMost(w); b.poly(0f, 0f, x, 0f, w, h / 2, x, h, 0f, h) }
            "chevron" -> { val x = (ss * adj("adj", 50000f) / 100000f).coerceAtMost(w); b.poly(0f, 0f, w - x, 0f, w, h / 2, w - x, h, 0f, h, x, h / 2) }
            "hexagon" -> { val x = (ss * adj("adj", 25000f) / 100000f).coerceAtMost(w / 2); b.poly(x, 0f, w - x, 0f, w, h / 2, w - x, h, x, h, 0f, h / 2) }
            "flowChartPreparation" -> { val x = w / 5f; b.poly(x, 0f, w - x, 0f, w, h / 2, w - x, h, x, h, 0f, h / 2) }
            "octagon" -> { val x = (ss * adj("adj", 29289f) / 100000f).coerceAtMost(ss / 2); b.poly(x, 0f, w - x, 0f, w, x, w, h - x, w - x, h, x, h, 0f, h - x, 0f, x) }
            "plus", "mathPlus" -> {
                val x = (ss * adj("adj", 25000f) / 100000f).coerceAtMost(ss / 2)
                b.poly(x, 0f, w - x, 0f, w - x, x, w, x, w, h - x, w - x, h - x, w - x, h, x, h, x, h - x, 0f, h - x, 0f, x, x, x)
            }
            "star4" -> star(b, w, h, 4, adj("adj", 12500f) / 50000f)
            "star5" -> star(b, w, h, 5, adj("adj", 19098f) / 50000f)
            "star6" -> star(b, w, h, 6, adj("adj", 28868f) / 50000f)
            "star8" -> star(b, w, h, 8, adj("adj", 38250f) / 50000f)
            "rightArrow", "notchedRightArrow" -> arrow(b, w, h, adj("adj1", 50000f), adj("adj2", 50000f), both = false) { a, c -> a to c }
            "leftArrow" -> arrow(b, w, h, adj("adj1", 50000f), adj("adj2", 50000f), both = false) { a, c -> w - a to c }
            "leftRightArrow" -> arrow(b, w, h, adj("adj1", 50000f), adj("adj2", 50000f), both = true) { a, c -> a to c }
            "upArrow" -> arrow(b, h, w, adj("adj1", 50000f), adj("adj2", 50000f), both = false) { a, c -> c to h - a }
            "downArrow" -> arrow(b, h, w, adj("adj1", 50000f), adj("adj2", 50000f), both = false) { a, c -> c to a }
            "upDownArrow" -> arrow(b, h, w, adj("adj1", 50000f), adj("adj2", 50000f), both = true) { a, c -> c to a }
            "flowChartDocument" -> {
                b.move(0f, 0f); b.line(w, 0f); b.line(w, h * 17322f / 21600f)
                b.cubic(w * 10800f / 21600f, h * 17322f / 21600f, w * 10800f / 21600f, h * 23922f / 21600f, 0f, h * 20172f / 21600f)
                b.close()
            }
            "wedgeRectCallout", "wedgeRoundRectCallout" -> callout(b, w, h, adj("adj1", -20833f), adj("adj2", 62500f))
            "wedgeEllipseCallout" -> {
                val tipX = w / 2 + w * adj("adj1", -20833f) / 100000f
                val tipY = h / 2 + h * adj("adj2", 62500f) / 100000f
                b.ellipse(0f, 0f, w, h)
                val ang = atan2(tipY - h / 2, tipX - w / 2)
                val spread = 0.25f
                b.move(w / 2 + w / 2 * cos(ang - spread), h / 2 + h / 2 * sin(ang - spread))
                b.line(tipX, tipY)
                b.line(w / 2 + w / 2 * cos(ang + spread), h / 2 + h / 2 * sin(ang + spread))
                b.close()
            }
            // Rectángulo y cualquier forma que aún no se conoce: su marco.
            else -> b.poly(0f, 0f, w, 0f, w, h, 0f, h)
        }
        return listOf(Sub(b.cmds, filled = filled))
    }

    /** Estrella de [n] puntas con radio interior [inner] (fracción del exterior), ajustada al marco. */
    private fun star(b: Builder, w: Float, h: Float, n: Int, inner: Float) {
        val pts = ArrayList<Pair<Float, Float>>()
        for (i in 0 until 2 * n) {
            val r = if (i % 2 == 0) 1f else inner
            val a = -PI.toFloat() / 2 + i * PI.toFloat() / n
            pts += r * cos(a) to r * sin(a)
        }
        val minX = pts.minOf { it.first }
        val maxX = pts.maxOf { it.first }
        val minY = pts.minOf { it.second }
        val maxY = pts.maxOf { it.second }
        val coords = FloatArray(pts.size * 2)
        for ((i, p) in pts.withIndex()) {
            coords[2 * i] = (p.first - minX) / (maxX - minX) * w
            coords[2 * i + 1] = (p.second - minY) / (maxY - minY) * h
        }
        b.poly(*coords)
    }

    /**
     * Flecha gruesa a lo largo de un eje de longitud [len] y anchura [across]: [a1] grosor del
     * cuerpo (en cienmilésimas de [across]) y [a2] largo de la punta (de min(len, across)). [map]
     * pasa (a lo largo, a lo ancho) a (x, y). Con [both], punta en los dos extremos.
     */
    private fun arrow(b: Builder, len: Float, across: Float, a1: Float, a2: Float, both: Boolean, map: (Float, Float) -> Pair<Float, Float>) {
        val dy = across * a1.coerceIn(0f, 100000f) / 200000f
        val head = (min(len, across) * a2 / 100000f).coerceIn(0f, if (both) len / 2 else len)
        val m = across / 2
        val x1 = len - head
        val pts = if (both) {
            listOf(0f to m, head to 0f, head to m - dy, x1 to m - dy, x1 to 0f, len to m, x1 to across, x1 to m + dy, head to m + dy, head to across)
        } else {
            listOf(0f to m - dy, x1 to m - dy, x1 to 0f, len to m, x1 to across, x1 to m + dy, 0f to m + dy)
        }
        val coords = FloatArray(pts.size * 2)
        for ((i, p) in pts.withIndex()) {
            val (x, y) = map(p.first, p.second)
            coords[2 * i] = x
            coords[2 * i + 1] = y
        }
        b.poly(*coords)
    }

    /** Bocadillo rectangular: rectángulo con un pico hacia ([adj1], [adj2]) desde el centro. */
    private fun callout(b: Builder, w: Float, h: Float, adj1: Float, adj2: Float) {
        val tx = w / 2 + w * adj1 / 100000f
        val ty = h / 2 + h * adj2 / 100000f
        val inside = tx in 0f..w && ty in 0f..h
        if (inside) return b.poly(0f, 0f, w, 0f, w, h, 0f, h)
        // Lado del que sale el pico: el que más se aleja en proporción.
        val horizontal = abs(adj1) / 50000f > abs(adj2) / 50000f
        if (!horizontal && ty > h) {
            val c = (tx.coerceIn(w / 6, w * 5 / 6)); val half = w / 12
            b.poly(0f, 0f, w, 0f, w, h, c + half, h, tx, ty, c - half, h, 0f, h)
        } else if (!horizontal) {
            val c = (tx.coerceIn(w / 6, w * 5 / 6)); val half = w / 12
            b.poly(0f, 0f, c - half, 0f, tx, ty, c + half, 0f, w, 0f, w, h, 0f, h)
        } else if (tx > w) {
            val c = (ty.coerceIn(h / 6, h * 5 / 6)); val half = h / 12
            b.poly(0f, 0f, w, 0f, w, c - half, tx, ty, w, c + half, w, h, 0f, h)
        } else {
            val c = (ty.coerceIn(h / 6, h * 5 / 6)); val half = h / 12
            b.poly(0f, 0f, w, 0f, w, h, 0f, h, 0f, c + half, tx, ty, 0f, c - half)
        }
    }

    /** Extremos del trazado con su dirección: (punta, punto anterior) al principio y al final. */
    private fun ends(cmds: List<PathCommand>): Pair<Pair<Pair<Float, Float>, Pair<Float, Float>>, Pair<Pair<Float, Float>, Pair<Float, Float>>>? {
        val pts = ArrayList<Pair<Float, Float>>()
        for (c in cmds) {
            when (c) {
                is PathCommand.MoveTo -> if (pts.isEmpty()) pts += c.x to c.y else break
                is PathCommand.LineTo -> pts += c.x to c.y
                is PathCommand.CubicTo -> { pts += c.x1 to c.y1; pts += c.x2 to c.y2; pts += c.x to c.y }
                PathCommand.Close -> return null
                else -> {}
            }
        }
        if (pts.size < 2) return null
        val first = pts[0]
        val afterFirst = pts.drop(1).firstOrNull { it != first } ?: return null
        val last = pts.last()
        val beforeLast = pts.dropLast(1).lastOrNull { it != last } ?: return null
        return (first to afterFirst) to (last to beforeLast)
    }

    private fun headFactor(v: String) = when (v) { "sm" -> 2f; "lg" -> 5f; else -> 3f }

    /** Cuánto se acorta la línea para que no asome por la punta [type]. */
    private fun trimFor(type: String, length: String, line: ShapeLine): Float {
        val lw = line.width.coerceAtLeast(0.75f)
        val hl = headFactor(length) * lw
        return when (type) {
            // Un poco menos que la punta, para que no quede una raya entre las dos.
            "triangle" -> hl * 0.9f
            "stealth" -> hl * 0.55f
            "arrow" -> lw * OPEN_TIP
            else -> 0f
        }
    }

    /** El extremo del trazado, [by] puntos antes de la punta (sin pasar del punto anterior). */
    private fun pulled(end: Pair<Pair<Float, Float>, Pair<Float, Float>>, by: Float): Pair<Float, Float> {
        val (tip, from) = end
        val d = hypot(tip.first - from.first, tip.second - from.second)
        if (d <= 0f) return tip
        val k = min(by, d * 0.95f) / d
        return tip.first + (from.first - tip.first) * k to tip.second + (from.second - tip.second) * k
    }

    private fun trimStart(cmds: List<PathCommand>, start: Pair<Pair<Float, Float>, Pair<Float, Float>>, by: Float): List<PathCommand> {
        if (by <= 0f) return cmds
        val (x, y) = pulled(start, by)
        return listOf(PathCommand.MoveTo(x, y)) + cmds.drop(1)
    }

    private fun trimEnd(cmds: List<PathCommand>, end: Pair<Pair<Float, Float>, Pair<Float, Float>>, by: Float): List<PathCommand> {
        if (by <= 0f) return cmds
        val (x, y) = pulled(end, by)
        val last = when (val c = cmds.last()) {
            is PathCommand.LineTo -> PathCommand.LineTo(x, y)
            is PathCommand.CubicTo -> PathCommand.CubicTo(c.x1, c.y1, c.x2, c.y2, x, y)
            else -> return cmds
        }
        return cmds.dropLast(1) + last
    }

    /** Lo que sobresale el pico de la punta abierta, en grosores de línea. */
    private const val OPEN_TIP = 1.1f

    /** Punta de flecha en [end] (punta, punto de dónde viene la línea), como las dibuja Word. */
    private fun arrowHead(type: String, width: String, length: String, line: ShapeLine, end: Pair<Pair<Float, Float>, Pair<Float, Float>>): ShapeOutline {
        val (tip, from) = end
        val lw = line.width.coerceAtLeast(0.75f)
        val hw = headFactor(width) * lw / 2
        val hl = headFactor(length) * lw
        val dx = tip.first - from.first
        val dy = tip.second - from.second
        val d = hypot(dx, dy).takeIf { it > 0f } ?: 1f
        val ux = dx / d
        val uy = dy / d
        val px = -uy
        val py = ux
        fun p(along: Float, side: Float) = (tip.first - ux * along + px * side) to (tip.second - uy * along + py * side)
        val b = Builder()
        fun polyOf(vararg pts: Pair<Float, Float>) {
            b.move(pts[0].first, pts[0].second)
            for (q in pts.drop(1)) b.line(q.first, q.second)
            b.close()
        }
        return when (type) {
            "arrow" -> {
                // Abierta: dos trazos, con el pico justo en el extremo de la línea.
                val l = p(hl, hw)
                val r = p(hl, -hw)
                val t = p(lw * OPEN_TIP, 0f)
                b.move(l.first, l.second); b.line(t.first, t.second); b.line(r.first, r.second)
                ShapeOutline(b.cmds, null, ShapeStroke(line.width, line.color))
            }
            "stealth" -> { polyOf(tip, p(hl, hw), p(hl * 0.6f, 0f), p(hl, -hw)); ShapeOutline(b.cmds, line.color, null) }
            "diamond" -> { polyOf(p(-hl / 2, 0f), p(0f, hw), p(hl / 2, 0f), p(0f, -hw)); ShapeOutline(b.cmds, line.color, null) }
            "oval" -> {
                val c = tip
                b.move(c.first + hl / 2, c.second)
                b.arc(hl / 2, hw, 0f, 360f)
                b.close()
                ShapeOutline(b.cmds, line.color, null)
            }
            else -> { polyOf(tip, p(hl, hw), p(hl, -hw)); ShapeOutline(b.cmds, line.color, null) }
        }
    }
}
