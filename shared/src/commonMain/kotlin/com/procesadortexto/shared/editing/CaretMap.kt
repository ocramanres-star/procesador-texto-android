package com.procesadortexto.shared.editing

import com.procesadortexto.shared.layout.CaretLine
import com.procesadortexto.shared.layout.CellBox
import com.procesadortexto.shared.layout.PageLayout
import com.procesadortexto.shared.layout.Turn
import kotlin.math.abs

/** Dónde está cada posición del texto en las páginas: cursor, flechas arriba/abajo y clics (RF-005). */
class CaretMap(val pages: List<PageLayout>) {
    class Placed(val page: Int, val line: CaretLine)

    /** Todas las líneas en orden de lectura (párrafo y posición). */
    val lines: List<Placed> = pages.flatMapIndexed { i, p -> p.lines.map { Placed(i, it) } }
        .sortedWith(compareBy({ it.line.paragraph }, { it.line.start }))

    private val byParagraph: Map<Int, List<Int>> = lines.indices.groupBy { lines[it].line.paragraph }

    /** Línea donde se dibuja el cursor en [pos] (índice en [lines]), o -1. */
    fun indexOf(pos: DocPos): Int {
        val candidates = byParagraph[pos.paragraph] ?: return -1
        for (k in candidates) if (lines[k].line.contains(pos.offset)) return k
        return candidates.last()
    }

    fun find(pos: DocPos): Placed? = indexOf(pos).takeIf { it >= 0 }?.let { lines[it] }

    /** x del cursor en [pos]. */
    fun xOf(pos: DocPos): Float? = find(pos)?.line?.xOf(pos.offset)

    /** Flecha arriba o abajo conservando la x deseada. */
    fun vertical(pos: DocPos, x: Float, down: Boolean): DocPos {
        val k = indexOf(pos)
        if (k < 0) return pos
        val target = if (down) k + 1 else k - 1
        if (target !in lines.indices) return pos
        val l = lines[target].line
        return DocPos(l.paragraph, l.offsetAt(x))
    }

    /** Posición más cercana a [x] en la primera (o última) línea del párrafo [paragraph]. */
    fun inParagraph(paragraph: Int, x: Float, first: Boolean): DocPos? {
        val ks = byParagraph[paragraph] ?: return null
        val l = lines[if (first) ks.first() else ks.last()].line
        return DocPos(paragraph, l.offsetAt(x))
    }

    /** Inicio de la línea (tecla Inicio). */
    fun lineStart(pos: DocPos): DocPos = find(pos)?.line?.let { DocPos(it.paragraph, it.start) } ?: pos

    /** Final de la línea (tecla Fin): antes del espacio o del salto con que acaba si la línea sigue. */
    fun lineEnd(pos: DocPos): DocPos {
        val l = find(pos)?.line ?: return pos
        return DocPos(l.paragraph, if (l.lastOfParagraph || l.endsWithObject || l.end <= l.start) l.end else l.end - 1)
    }

    /** La línea entera (clic en el margen izquierdo). */
    fun lineSelection(pos: DocPos): Selection {
        val l = find(pos)?.line ?: return Selection(pos)
        return Selection(DocPos(l.paragraph, l.start), DocPos(l.paragraph, l.end))
    }

    /** Posición más cercana a un punto de la página [page] (en puntos). */
    fun hit(page: Int, px: Float, py: Float): DocPos? {
        var best: CaretLine? = null
        var bestScore = Float.MAX_VALUE
        val layout = pages.getOrNull(page) ?: return null
        // Dentro de una celda solo cuentan sus líneas: un clic en la parte derecha de una celda
        // con poco texto no salta a la celda siguiente (RF-011).
        val cell = layout.items.filterIsInstance<CellBox>()
            .filter { px >= it.x && px < it.x + it.width && py >= it.y && py < it.y + it.height }
            .minByOrNull { it.width * it.height }
        val candidates = if (cell == null) layout.lines
        else layout.lines.filter { it.paragraph in cell.firstParagraph..cell.lastParagraph }.ifEmpty { layout.lines }
        for (l in candidates) {
            val (x, y) = l.local(px, py)
            val dy = when {
                y < l.top -> l.top - y
                y >= l.top + l.height -> y - (l.top + l.height) + 0.01f
                else -> 0f
            }
            val dx = when {
                x < l.left - 4f -> l.left - x
                x > l.right + 36f -> x - l.right
                else -> 0f
            }
            val score = dy * 1000f + dx
            if (score < bestScore) {
                bestScore = score
                best = l
            }
        }
        val l = best ?: return null
        return DocPos(l.paragraph, l.offsetAt(l.local(px, py).first))
    }

    /**
     * Rectángulos de la selección en la página [page]: (x, y, ancho, alto) en puntos; en una
     * línea girada, detrás van su giro (centro x, centro y, grados), véase [turnOf].
     */
    fun selectionRects(page: Int, s: Selection): List<FloatArray> {
        if (s.isCollapsed) return emptyList()
        val a = s.start
        val b = s.end
        val out = ArrayList<FloatArray>()
        for (l in pages.getOrNull(page)?.lines ?: return out) {
            if (l.paragraph < a.paragraph || l.paragraph > b.paragraph) continue
            val from = if (l.paragraph == a.paragraph) maxOf(a.offset, l.start) else l.start
            val includesMark = l.lastOfParagraph && (l.paragraph < b.paragraph)
            val to = if (l.paragraph == b.paragraph) minOf(b.offset, l.end) else l.end
            if (to < from || (to == from && !includesMark)) continue
            if (l.paragraph == a.paragraph && a.offset > l.end) continue
            if (l.paragraph == b.paragraph && b.offset < l.start) continue
            val x1 = l.xOf(from)
            var x2 = l.xOf(to)
            // La marca de párrafo seleccionada se ve como un hueco del ancho de un espacio, como en Word.
            if (includesMark) x2 += 4f
            if (x2 - x1 > 0.01f) out += withTurn(l, x1, l.top, abs(x2 - x1), l.height)
        }
        return out
    }

    /** Tramos [x1, x2, y] bajo el texto de [s] en la página [page], para subrayar los fallos del revisor (RF-034). */
    fun underlines(page: Int, s: Selection): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        val a = s.start
        val b = s.end
        for (l in pages.getOrNull(page)?.lines ?: return out) {
            if (l.paragraph < a.paragraph || l.paragraph > b.paragraph) continue
            val from = if (l.paragraph == a.paragraph) maxOf(a.offset, l.start) else l.start
            val to = if (l.paragraph == b.paragraph) minOf(b.offset, l.end) else l.end
            if (to <= from) continue
            val x1 = l.xOf(from)
            val x2 = l.xOf(to)
            if (x2 - x1 > 0.5f) out += withTurn(l, x1, x2, l.baseline + l.descent * 0.55f)
        }
        return out
    }

    private fun withTurn(l: CaretLine, vararg v: Float): FloatArray =
        l.turn?.let { v + floatArrayOf(it.cx, it.cy, it.degrees) } ?: v

    companion object {
        /** Giro de un rectángulo de [selectionRects] ([size] 4) o un tramo de [underlines] ([size] 3), o null. */
        fun turnOf(r: FloatArray, size: Int): Turn? = if (r.size >= size + 3) Turn(r[size], r[size + 1], r[size + 2]) else null
    }
}
