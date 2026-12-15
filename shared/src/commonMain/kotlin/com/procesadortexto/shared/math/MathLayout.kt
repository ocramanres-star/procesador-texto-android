package com.procesadortexto.shared.math

import com.procesadortexto.shared.fonts.FontFace
import com.procesadortexto.shared.layout.LineItem
import com.procesadortexto.shared.layout.PageItem
import com.procesadortexto.shared.layout.TextItem

/**
 * Una ecuación (o parte) ya colocada: sus elementos van en coordenadas locales, con la
 * línea base en y = 0 y el borde izquierdo en x = 0 (y crece hacia abajo, como en la página).
 */
class MathBox(val width: Float, val ascent: Float, val descent: Float, val items: List<PageItem>, val stops: List<MathStop> = emptyList())

/**
 * Sitio donde puede ir el cursor dentro de una ecuación que se edita (RF-019): posición [offset]
 * del texto lineal, en x, de [top] a [bottom] (respecto a la línea base). En un hueco (⬚),
 * [placeholderEnd] > [offset] es el fin del ⬚ (el cursor lo selecciona, como Word) y [x]..[right] su recuadro.
 */
data class MathStop(val offset: Int, val x: Float, val top: Float, val bottom: Float, val placeholderEnd: Int = -1, val right: Float = x) {
    val isPlaceholder get() = placeholderEnd >= 0
}

/**
 * Motor de maquetación de ecuaciones (RF-019): coloca el árbol de OMML con las constantes
 * de OpenType Math de STIX Two Math (las mismas reglas que usan Word y TeX): fracciones,
 * índices, raíces, operadores grandes con límites, delimitadores que crecen, matrices,
 * acentos y barras. El resultado son TextItem y LineItem, así que la pantalla y el PDF
 * dibujan exactamente lo mismo (RF-014).
 */
class MathLayout(private val face: FontFace, private val baseSize: Float, private val color: Long) {
    private val font = face.font
    private val mc = font.math
    private val upm = font.unitsPerEm.toFloat()

    private data class St(val level: Int, val display: Boolean, val cramped: Boolean = false) {
        fun script() = St(minOf(level + 1, 2), false, cramped)
        fun sub() = St(minOf(level + 1, 2), false, true)
        fun fracChild() = if (display) St(level, false, cramped) else St(minOf(level + 1, 2), false, cramped)
        fun cramp() = copy(cramped = true)
    }

    private fun size(st: St): Float = when (st.level) {
        0 -> baseSize
        1 -> baseSize * (mc?.scriptPercent ?: 70) / 100f
        else -> baseSize * (mc?.scriptScriptPercent ?: 55) / 100f
    }

    /** Valor de la tabla MATH en puntos para el estilo [st]. */
    private fun u(v: Int?, st: St, fallback: Float): Float = if (v == null) fallback * size(st) else v * size(st) / upm

    fun layout(eq: MathEquation): MathBox = row(eq.row, St(0, eq.display))

    // ------------------------------------------------------------ Utilidades de cajas

    private enum class Cls { ORD, OP, BIN, REL, OPEN, CLOSE, PUNCT, INNER }

    private fun shift(item: PageItem, dx: Float, dy: Float): PageItem = when (item) {
        is TextItem -> TextItem(item.x + dx, item.baseline + dy, item.text, item.face, item.sizePt, item.color, item.width, item.letterSpacing, item.scaleY)
        is LineItem -> LineItem(item.x1 + dx, item.y1 + dy, item.x2 + dx, item.y2 + dy, item.thickness, item.color, item.style)
        else -> item
    }

    private class Builder {
        val items = ArrayList<PageItem>()
        val stops = ArrayList<MathStop>()
        var ascent = 0f
        var descent = 0f
        var width = 0f
    }

    private fun Builder.place(b: MathBox, x: Float, y: Float) {
        for (it in b.items) items += shift(it, x, y)
        for (st in b.stops) stops += st.copy(x = st.x + x, right = st.right + x, top = st.top + y, bottom = st.bottom + y)
        ascent = maxOf(ascent, b.ascent - y)
        descent = maxOf(descent, b.descent + y)
        width = maxOf(width, x + b.width)
    }

    private fun Builder.box() = MathBox(width, ascent, descent, items, stops)

    /** Altura del cursor para el tamaño de [st]. */
    private fun caretTop(st: St) = -0.78f * size(st)
    private fun caretBottom(st: St) = 0.24f * size(st)

    private fun MathBox.plusStops(extra: List<MathStop>) = if (extra.isEmpty()) this else MathBox(width, ascent, descent, items, stops + extra)

    /** Cursor antes y después de un carácter que sale de [src] (posición en el texto lineal). */
    private fun MathBox.aroundChar(src: Int, st: St) =
        if (src < 0) this else plusStops(listOf(MathStop(src, 0f, caretTop(st), caretBottom(st)), MathStop(src + 1, width, caretTop(st), caretBottom(st))))

    /** Fila sin nada más que un hueco (también el de edición, MText vacío con posición). */
    private fun MathRow?.isBlank() = this == null || isEmpty() || all { it is MText && it.text.isEmpty() }

    private fun hbox(parts: List<Pair<MathBox, Float>>): MathBox {
        val b = Builder()
        var x = 0f
        for ((box, gap) in parts) {
            x += gap
            b.place(box, x, 0f)
            x += box.width
        }
        b.width = x
        return b.box()
    }

    private fun strOf(cp: Int): String = if (cp <= 0xFFFF) cp.toChar().toString() else {
        val v = cp - 0x10000
        charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
    }

    private fun codePoints(s: String): List<Int> {
        val out = ArrayList<Int>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
                out += 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
                i += 2
            } else {
                out += c.code
                i++
            }
        }
        return out
    }

    /** Texto con la fuente de ecuaciones: ancho por avances y alto por la tinta de los glifos. */
    private fun glyphs(text: String, st: St, scaleY: Float = 1f, dy: Float = 0f): MathBox {
        val sz = size(st)
        var w = 0f
        var asc = 0f
        var desc = 0f
        for (cp in codePoints(text)) {
            w += font.advancePt(cp, sz)
            val b = font.glyphBounds(cp)
            if (b != null) {
                asc = maxOf(asc, b[3] * sz / upm * scaleY - dy)
                desc = maxOf(desc, -b[1] * sz / upm * scaleY + dy)
            } else {
                asc = maxOf(asc, face.ascentPt(sz) * 0.7f)
            }
        }
        return MathBox(w, asc, desc, listOf(TextItem(0f, dy, text, face, sz, color, w, 0f, scaleY)))
    }

    /** Letras en cursiva matemática (como Cambria Math en Word): x → 𝑥. */
    private fun mathChar(cp: Int, t: MText): Int {
        if (t.normalText || t.upright) {
            if (t.bold) return when (cp) {
                in 'A'.code..'Z'.code -> 0x1D400 + cp - 'A'.code
                in 'a'.code..'z'.code -> 0x1D41A + cp - 'a'.code
                in '0'.code..'9'.code -> 0x1D7CE + cp - '0'.code
                else -> cp
            }
            return cp
        }
        if (t.bold) return when (cp) {
            in 'A'.code..'Z'.code -> 0x1D468 + cp - 'A'.code
            in 'a'.code..'z'.code -> 0x1D482 + cp - 'a'.code
            in '0'.code..'9'.code -> 0x1D7CE + cp - '0'.code
            else -> cp
        }
        return when (cp) {
            'h'.code -> 0x210E
            in 'a'.code..'z'.code -> 0x1D44E + cp - 'a'.code
            in 'A'.code..'Z'.code -> 0x1D434 + cp - 'A'.code
            in 0x3B1..0x3C9 -> 0x1D6FC + cp - 0x3B1
            '-'.code -> 0x2212
            else -> cp
        }
    }

    private fun classOf(cp: Int): Cls {
        if (cp > 0xFFFF) return Cls.ORD
        val c = cp.toChar()
        return when {
            c in MathChars.RELATIONS -> Cls.REL
            c in MathChars.BINARY || c == '-' -> Cls.BIN
            c in ",;" -> Cls.PUNCT
            c in MathChars.OPEN -> Cls.OPEN
            c in MathChars.CLOSE -> Cls.CLOSE
            else -> Cls.ORD
        }
    }

    // ------------------------------------------------------------ Filas

    private fun placeholder(st: St): MathBox = glyphs(LinearMath.PLACEHOLDER, st).let { b ->
        MathBox(b.width, b.ascent, b.descent, b.items.map { (it as TextItem).let { t -> TextItem(t.x, t.baseline, t.text, t.face, t.sizePt, PLACEHOLDER_COLOR, t.width) } })
    }

    private fun row(r: MathRow, st: St): MathBox {
        if (r.isEmpty() || r.all { it is MMark }) return placeholder(st)
        val atoms = ArrayList<Pair<MathBox, Cls>>()
        for (n in r) {
            if (n is MMark) {
                // Sitio del cursor detrás de lo anterior (no es un átomo: no cambia los espacios).
                val last = atoms.lastOrNull() ?: continue
                atoms[atoms.size - 1] = last.first.plusStops(listOf(MathStop(n.offset, last.first.width, caretTop(st), caretBottom(st)))) to last.second
            } else if (n is MText) {
                atoms += textAtoms(n, st)
            } else {
                val cls = when (n) {
                    is MNary -> Cls.OP
                    is MFunc -> Cls.ORD
                    is MFrac, is MDelim -> Cls.INNER
                    else -> Cls.ORD
                }
                atoms += node(n, st) to cls
            }
        }
        // Signo unario: "−x" al principio o tras otro operador no lleva espacios.
        val classes = atoms.map { it.second }.toMutableList()
        for (k in classes.indices) {
            if (classes[k] == Cls.BIN) {
                val prev = classes.getOrNull(k - 1)
                if (prev == null || prev == Cls.BIN || prev == Cls.REL || prev == Cls.OPEN || prev == Cls.PUNCT || prev == Cls.OP) classes[k] = Cls.ORD
            }
        }
        val em = size(st)
        val parts = ArrayList<Pair<MathBox, Float>>()
        for (k in atoms.indices) {
            val prev = classes.getOrNull(k - 1)
            val cur = classes[k]
            val gap = if (prev == null) 0f else space(prev, cur, st) * em
            parts += atoms[k].first to gap
        }
        return hbox(parts)
    }

    /** Espacios entre átomos, en em (tabla de TeX, que es la que sigue Word). */
    private fun space(a: Cls, b: Cls, st: St): Float {
        val tight = st.level > 0
        return when {
            a == Cls.REL && b != Cls.REL && b != Cls.CLOSE && b != Cls.PUNCT || b == Cls.REL && a != Cls.REL && a != Cls.OPEN -> if (tight) 0f else 5f / 18f
            a == Cls.BIN || b == Cls.BIN -> if (tight) 0f else 4f / 18f
            a == Cls.PUNCT -> if (tight) 0f else 3f / 18f
            a == Cls.OP && (b == Cls.ORD || b == Cls.OP) || b == Cls.OP && (a == Cls.ORD || a == Cls.CLOSE) -> 3f / 18f
            else -> 0f
        }
    }

    private fun textAtoms(t: MText, st: St): List<Pair<MathBox, Cls>> {
        val src = t.src
        if (t.text.isEmpty()) {
            val ph = placeholder(st)
            if (src == null || src.size < 2) return listOf(ph to Cls.ORD)
            return listOf(ph.plusStops(listOf(MathStop(src[0], 0f, caretTop(st), caretBottom(st), placeholderEnd = src[1], right = ph.width))) to Cls.ORD)
        }
        val cps = codePoints(t.text)
        /** Cursor a los lados de cada carácter de [from] a [to] de [box]. */
        fun withStops(box: MathBox, from: Int, to: Int, shown: List<Int>): MathBox {
            if (src == null || src.size < to * 2) return box
            val sz = size(st)
            val extra = ArrayList<MathStop>()
            var x = 0f
            for (k in from until to) {
                val w = font.advancePt(shown[k - from], sz)
                extra += MathStop(src[2 * k], x, caretTop(st), caretBottom(st))
                x += w
                extra += MathStop(src[2 * k + 1], x, caretTop(st), caretBottom(st))
            }
            return box.plusStops(extra)
        }
        if (t.normalText) return listOf(withStops(glyphs(t.text, st), 0, cps.size, cps) to Cls.ORD)
        val out = ArrayList<Pair<MathBox, Cls>>()
        val sb = StringBuilder()
        val shown = ArrayList<Int>()
        var runStart = 0
        fun flush(at: Int) {
            if (sb.isNotEmpty()) out += withStops(glyphs(sb.toString(), st), runStart, at, shown.toList()) to Cls.ORD
            sb.clear()
            shown.clear()
            runStart = at
        }
        for ((k, cp) in cps.withIndex()) {
            val cls = classOf(cp)
            val m = mathChar(cp, t)
            if (cls == Cls.ORD) {
                if (sb.isEmpty()) runStart = k
                sb.append(strOf(m))
                shown += m
            } else {
                flush(k)
                out += withStops(glyphs(strOf(m), st), k, k + 1, listOf(m)) to cls
                runStart = k + 1
            }
        }
        flush(cps.size)
        return out
    }

    private fun node(n: MathNode, st: St): MathBox = when (n) {
        is MText -> row(listOf(n), st)
        is MFrac -> fraction(n, st)
        is MScript -> scripts(row(n.base, st), n.sub, n.sup, st, n.base.singleOrNull().let { it is MText && codePoints(it.text).size == 1 })
        is MPre -> prescripts(n, st)
        is MRad -> radical(n, st)
        is MNary -> nary(n, st)
        is MDelim -> delimited(n, st)
        is MMatrix -> matrix(n.rows, st, center = true)
        is MEqArr -> eqArray(n, st)
        is MFunc -> {
            val name = row(n.name, st)
            val base = row(n.base, st)
            val startsWithDelim = n.base.firstOrNull() is MDelim
            hbox(listOf(name to 0f, base to if (startsWithDelim) 0f else 3f / 18f * size(st)))
        }
        is MAcc -> accent(n, st)
        is MBar -> bar(n.top, row(n.base, if (n.top) st.cramp() else st), st)
        is MLim -> limit(n, st)
        is MGroupChr -> groupChr(n, st)
        is MBox -> if (n.border) border(row(n.base, st), st) else row(n.base, st)
        is MMark -> MathBox(0f, 0f, 0f, emptyList())
    }

    // ------------------------------------------------------------ Estructuras

    private fun fraction(n: MFrac, st: St): MathBox {
        val child = st.fracChild()
        val num = row(n.num, child)
        val den = row(n.den.ifEmpty { emptyList() }, child.cramp())
        if (n.type == "lin" || n.type == "skw") {
            return hbox(listOf(num to 0f, glyphs("/", st) to 0f, den to 0f))
        }
        val m = mc
        val axis = u(m?.axisHeight, st, 0.25f)
        val th = if (n.type == "noBar") 0f else u(m?.fractionRuleThickness, st, 0.066f)
        var up: Float
        var down: Float
        val gapN: Float
        val gapD: Float
        if (st.display) {
            up = u(m?.fractionNumeratorDisplayStyleShiftUp, st, 0.677f)
            down = u(m?.fractionDenominatorDisplayStyleShiftDown, st, 0.686f)
            gapN = u(m?.fractionNumDisplayStyleGapMin, st, 0.2f)
            gapD = u(m?.fractionDenomDisplayStyleGapMin, st, 0.2f)
        } else {
            up = u(m?.fractionNumeratorShiftUp, st, 0.394f)
            down = u(m?.fractionDenominatorShiftDown, st, 0.345f)
            gapN = u(m?.fractionNumeratorGapMin, st, 0.066f)
            gapD = u(m?.fractionDenominatorGapMin, st, 0.066f)
        }
        up = maxOf(up, axis + th / 2 + gapN + num.descent)
        down = maxOf(down, den.ascent + gapD + th / 2 - axis)
        val pad = 0.1f * size(st)
        val inner = maxOf(num.width, den.width)
        val b = Builder()
        b.place(num, pad + (inner - num.width) / 2, -up)
        b.place(den, pad + (inner - den.width) / 2, down)
        if (th > 0f) b.items += LineItem(pad, -axis, pad + inner, -axis, th, color)
        b.width = inner + 2 * pad
        return b.box()
    }

    private fun scripts(base: MathBox, subRow: MathRow?, supRow: MathRow?, st: St, baseIsChar: Boolean, supKern: Float = 0f, subKern: Float = 0f): MathBox {
        val m = mc
        val sup = supRow?.let { row(it, st.script()) }
        val sub = subRow?.let { row(it, st.sub()) }
        var supShift = 0f
        var subShift = 0f
        if (sup != null) {
            supShift = u(if (st.cramped) m?.superscriptShiftUpCramped else m?.superscriptShiftUp, st, 0.363f)
            if (!baseIsChar) supShift = maxOf(supShift, base.ascent - u(m?.superscriptBaselineDropMax, st.script(), 0.25f))
            supShift = maxOf(supShift, sup.descent + u(m?.superscriptBottomMin, st, 0.108f))
        }
        if (sub != null) {
            subShift = u(m?.subscriptShiftDown, st, 0.247f)
            if (!baseIsChar) subShift = maxOf(subShift, base.descent + u(m?.subscriptBaselineDropMin, st.script(), 0.05f))
            subShift = maxOf(subShift, sub.ascent - u(m?.subscriptTopMax, st, 0.344f))
        }
        if (sup != null && sub != null) {
            val gap = (supShift - sup.descent) - (sub.ascent - subShift)
            val minGap = u(m?.subSuperscriptGapMin, st, 0.264f)
            if (gap < minGap) subShift += minGap - gap
        }
        val b = Builder()
        b.place(base, 0f, 0f)
        var w = base.width
        if (sup != null) {
            b.place(sup, base.width + supKern, -supShift)
            w = maxOf(w, base.width + supKern + sup.width)
        }
        if (sub != null) {
            b.place(sub, base.width + subKern, subShift)
            w = maxOf(w, base.width + subKern + sub.width)
        }
        b.width = w + u(m?.spaceAfterScript, st, 0.05f)
        return b.box()
    }

    private fun prescripts(n: MPre, st: St): MathBox {
        val sup = row(n.sup, st.script())
        val sub = row(n.sub, st.sub())
        val base = row(n.base, st)
        val supShift = maxOf(u(mc?.superscriptShiftUp, st, 0.363f), sup.descent + u(mc?.superscriptBottomMin, st, 0.108f))
        val subShift = maxOf(u(mc?.subscriptShiftDown, st, 0.247f), sub.ascent - u(mc?.subscriptTopMax, st, 0.344f))
        val w = maxOf(sup.width, sub.width)
        val b = Builder()
        b.place(sup, w - sup.width, -supShift)
        b.place(sub, w - sub.width, subShift)
        b.place(base, w, 0f)
        return b.box()
    }

    /** Glifo estirado en vertical para cubrir de -[descent] a [ascent] (paréntesis grandes). */
    private fun stretched(chr: String, st: St, ascent: Float, descent: Float, centerOnAxis: Boolean = true): MathBox {
        val cp = codePoints(chr).firstOrNull() ?: return MathBox(0f, 0f, 0f, emptyList())
        val sz = size(st)
        val bounds = font.glyphBounds(cp) ?: return glyphs(chr, st)
        val yMax = bounds[3] * sz / upm
        val yMin = bounds[1] * sz / upm
        val ink = yMax - yMin
        val axis = u(mc?.axisHeight, st, 0.25f)
        val needed = if (centerOnAxis) 2f * maxOf(ascent - axis, descent + axis) else ascent + descent
        if (ink <= 0f || needed <= ink * 1.02f) return glyphs(chr, st)
        val s = needed / ink
        // Centro de la tinta en el eje matemático: y de la línea base del glifo estirado.
        val dy = if (centerOnAxis) s * (yMax + yMin) / 2 - axis else s * yMax - ascent
        return glyphs(chr, st, s, dy)
    }

    private fun delimited(n: MDelim, st: St): MathBox {
        val items = n.items.ifEmpty { listOf(emptyList()) }.map { row(it, st) }
        val asc = items.maxOf { it.ascent }
        val desc = items.maxOf { it.descent }
        val parts = ArrayList<Pair<MathBox, Float>>()
        if (n.beg.isNotEmpty()) parts += stretched(n.beg, st, asc, desc).aroundChar(n.begSrc, st) to 0f
        for ((k, it) in items.withIndex()) {
            if (k > 0) parts += stretched(n.sep, st, asc, desc) to 0f
            parts += it to 0f
        }
        if (n.end.isNotEmpty()) parts += stretched(n.end, st, asc, desc).aroundChar(n.endSrc, st) to 0f
        return hbox(parts)
    }

    private fun radical(n: MRad, st: St): MathBox {
        val m = mc
        val base = row(n.base, st.cramp())
        val gap = u(if (st.display) m?.radicalDisplayStyleVerticalGap else m?.radicalVerticalGap, st, if (st.display) 0.17f else 0.085f)
        val th = u(m?.radicalRuleThickness, st, 0.068f)
        val extra = u(m?.radicalExtraAscender, st, 0.068f)
        val sz = size(st)
        var top = base.ascent + gap + th
        val bottom = base.descent
        val signW = font.advancePt('√'.code, sz)
        val bounds = font.glyphBounds('√'.code)
        val inkTop = (bounds?.get(3) ?: 900) * sz / upm
        val inkBottom = (bounds?.get(1) ?: -250) * sz / upm
        val needed = top + bottom
        val s = needed / (inkTop - inkBottom)
        // Contenido bajo (x, a, n…): el √ de la fuente es más alto de lo que hace falta. Como TeX y
        // Word, lo que sobra se reparte arriba y abajo; antes se subía la barra hasta el contenido y
        // el signo bajaba, de modo que la letra quedaba alta respecto al signo (Ocram, 2026-12-11).
        if (s < 1f) top += ((inkTop - inkBottom) - needed) / 2
        val b = Builder()
        var x0 = 0f
        if (!n.degree.isBlank()) {
            val deg = row(n.degree!!, St(2, false))
            val raise = (m?.radicalDegreeBottomRaisePercent ?: 60) / 100f * (top + bottom) - bottom
            val before = u(m?.radicalKernBeforeDegree, st, 0.27f)
            val after = u(m?.radicalKernAfterDegree, st, -0.5f)
            b.place(deg, before, -raise - deg.descent)
            x0 = maxOf(0f, before + deg.width + after)
        }
        if (s <= 1.15f) {
            // Glifo √ de la fuente, con la parte de arriba a la altura de la barra.
            val scale = maxOf(1f, s)
            val dy = scale * inkTop - top
            b.place(glyphs("√", st, scale, dy), x0, 0f)
        } else {
            // Raíz grande: trazo dibujado (como los glifos de tamaño variable de Word).
            val w = signW
            val em = sz
            val yb = bottom
            val thin = th
            b.items += LineItem(x0 + 0.05f * w, yb - 0.38f * em, x0 + 0.28f * w, yb - 0.48f * em, thin, color)
            b.items += LineItem(x0 + 0.28f * w, yb - 0.48f * em, x0 + 0.55f * w, yb, thin * 2.2f, color)
            b.items += LineItem(x0 + 0.55f * w, yb, x0 + w, -top + th / 2, thin, color)
            b.descent = maxOf(b.descent, yb)
            b.ascent = maxOf(b.ascent, top)
        }
        val barX = x0 + signW
        b.items += LineItem(barX - th / 2, -top + th / 2, barX + base.width + 0.05f * sz, -top + th / 2, th, color)
        b.place(base, barX, 0f)
        if (n.src >= 0) b.stops += MathStop(n.src, 0f, caretTop(st), caretBottom(st))
        b.ascent = maxOf(b.ascent, top + extra)
        b.width = barX + base.width + 0.05f * sz
        return b.box()
    }

    private fun nary(n: MNary, st: St): MathBox {
        val integral = n.chr in MathChars.INTEGRALS
        val sz = size(st)
        val cp = codePoints(n.chr).firstOrNull() ?: '∑'.code
        val bounds = font.glyphBounds(cp)
        val scale = if (st.display && st.level == 0) (if (integral) 2.0f else 1.3f) else 1f
        val axis = u(mc?.axisHeight, st, 0.25f)
        val op = if (bounds != null) {
            val yMax = bounds[3] * sz / upm
            val yMin = bounds[1] * sz / upm
            glyphs(n.chr, st, scale, scale * (yMax + yMin) / 2 - axis)
        } else {
            glyphs(n.chr, st)
        }
        val limits = n.limLoc == "undOvr" && st.display
        val withLimits = if (limits) {
            val sup = n.sup?.let { row(it, st.script()) }
            val sub = n.sub?.let { row(it, st.sub()) }
            val w = maxOf(op.width, sup?.width ?: 0f, sub?.width ?: 0f)
            val b = Builder()
            b.place(op, (w - op.width) / 2, 0f)
            if (sup != null) {
                val rise = maxOf(op.ascent + u(mc?.upperLimitGapMin, st, 0.111f) + sup.descent, u(mc?.upperLimitBaselineRiseMin, st, 0.2f) + op.ascent)
                b.place(sup, (w - sup.width) / 2, -rise)
            }
            if (sub != null) {
                val drop = maxOf(op.descent + u(mc?.lowerLimitGapMin, st, 0.167f) + sub.ascent, u(mc?.lowerLimitBaselineDropMin, st, 0.6f))
                b.place(sub, (w - sub.width) / 2, drop)
            }
            b.width = w
            b.box()
        } else if (n.sub != null || n.sup != null) {
            // Límites a la derecha; en la integral el de arriba se separa por la inclinación.
            val kern = if (integral) 0.15f * sz * scale else 0f
            scripts(op, n.sub, n.sup, st, false, supKern = kern, subKern = if (integral) -0.1f * sz else 0f)
        } else {
            op
        }
        val base = row(n.base, st)
        val opX = (withLimits.width - op.width).coerceAtLeast(0f) / 2
        val marked = if (n.src < 0) withLimits else withLimits.plusStops(
            listOf(MathStop(n.src, if (limits) opX else 0f, caretTop(st), caretBottom(st)), MathStop(n.src + 1, if (limits) opX + op.width else op.width, caretTop(st), caretBottom(st))),
        )
        return hbox(listOf(marked to 0f, base to 3f / 18f * sz))
    }

    private fun matrix(rows: List<List<MathRow>>, st: St, center: Boolean): MathBox {
        val cellSt = if (st.display) St(st.level, false, st.cramped) else st
        val boxes = rows.map { r -> r.map { row(it, cellSt) } }
        val cols = boxes.maxOfOrNull { it.size } ?: 0
        if (cols == 0) return placeholder(st)
        val sz = size(st)
        val colGap = 1.0f * sz
        val rowGap = 0.3f * sz
        val colW = FloatArray(cols) { c -> boxes.maxOf { it.getOrNull(c)?.width ?: 0f } }
        val b = Builder()
        var y = 0f
        val baselines = ArrayList<Float>()
        for ((k, r) in boxes.withIndex()) {
            val asc = maxOf(r.maxOfOrNull { it.ascent } ?: 0f, 0.7f * sz)
            val desc = maxOf(r.maxOfOrNull { it.descent } ?: 0f, 0.25f * sz)
            if (k > 0) y += rowGap
            y += asc
            baselines += y
            var x = 0f
            for (c in 0 until cols) {
                val cell = r.getOrNull(c)
                if (cell != null) b.place(cell, x + if (center) (colW[c] - cell.width) / 2 else 0f, y)
                x += colW[c] + colGap
            }
            y += desc
        }
        // Centrada en el eje matemático.
        val axis = u(mc?.axisHeight, st, 0.25f)
        val shift = -(y / 2) - axis
        val out = Builder()
        out.place(b.box(), 0f, shift)
        out.width = colW.sum() + colGap * (cols - 1)
        return out.box()
    }

    private fun eqArray(n: MEqArr, st: St): MathBox {
        // Alineación en "&" (como Word): la parte izquierda a la derecha y la derecha a la izquierda.
        val split = n.rows.map { r ->
            val at = r.indexOfFirst { it is MText && it.text == "&" }
            if (at < 0) null to r else r.subList(0, at) to r.subList(at + 1, r.size)
        }
        if (split.none { it.first != null }) return matrix(n.rows.map { listOf(it) }, st, center = true)
        val sz = size(st)
        val lefts = split.map { (l, _) -> l?.let { row(it, st) } }
        val rights = split.map { (_, r) -> row(r, st) }
        val lw = lefts.maxOf { it?.width ?: 0f }
        val b = Builder()
        var y = 0f
        for (k in split.indices) {
            val l = lefts[k]
            val r = rights[k]
            val asc = maxOf(l?.ascent ?: 0f, r.ascent, 0.7f * sz)
            val desc = maxOf(l?.descent ?: 0f, r.descent, 0.25f * sz)
            if (k > 0) y += 0.3f * sz
            y += asc
            if (l != null) b.place(l, lw - l.width, y)
            b.place(r, if (l != null) lw else (lw - r.width / 2).coerceAtLeast(0f), y)
            y += desc
        }
        val axis = u(mc?.axisHeight, st, 0.25f)
        val out = Builder()
        out.place(b.box(), 0f, -(y / 2) - axis)
        return out.box()
    }

    private fun accent(n: MAcc, st: St): MathBox {
        val base = row(n.base, st.cramp())
        val cp = codePoints(n.chr).firstOrNull() ?: return base
        if (cp == 0x305 || cp == 0xAF || cp == 0x203E) return bar(true, base, st)
        val sz = size(st)
        val bounds = font.glyphBounds(cp)
        val b = Builder()
        b.place(base, 0f, 0f)
        val accentBase = u(mc?.accentBaseHeight, st, 0.45f)
        val raise = maxOf(0f, base.ascent - accentBase)
        val acc = glyphs(n.chr, st)
        val inkCenter = if (bounds != null) (bounds[0] + bounds[2]) / 2f * sz / upm else acc.width / 2
        // Las letras en cursiva llevan el acento algo a la derecha.
        val slant = if (n.base.singleOrNull().let { it is MText && !it.upright && !it.normalText && it.text.firstOrNull()?.isLetter() == true }) 0.06f * sz else 0f
        b.place(acc, base.width / 2 - inkCenter + slant, -raise)
        b.width = base.width
        return b.box()
    }

    private fun bar(top: Boolean, base: MathBox, st: St): MathBox {
        val m = mc
        val b = Builder()
        b.place(base, 0f, 0f)
        if (top) {
            val th = u(m?.overbarRuleThickness, st, 0.066f)
            val y = base.ascent + u(m?.overbarVerticalGap, st, 0.2f) + th / 2
            b.items += LineItem(0f, -y, base.width, -y, th, color)
            b.ascent = maxOf(b.ascent, y + th / 2 + u(m?.overbarExtraAscender, st, 0.066f))
        } else {
            val th = u(m?.underbarRuleThickness, st, 0.066f)
            val y = base.descent + u(m?.underbarVerticalGap, st, 0.2f) + th / 2
            b.items += LineItem(0f, y, base.width, y, th, color)
            b.descent = maxOf(b.descent, y + th)
        }
        return b.box()
    }

    private fun limit(n: MLim, st: St): MathBox {
        val base = row(n.base, st)
        val lim = row(n.lim, st.sub())
        val w = maxOf(base.width, lim.width)
        val b = Builder()
        b.place(base, (w - base.width) / 2, 0f)
        if (n.lower) {
            val drop = maxOf(base.descent + u(mc?.lowerLimitGapMin, st, 0.167f) + lim.ascent, u(mc?.lowerLimitBaselineDropMin, st, 0.6f) * 0.6f)
            b.place(lim, (w - lim.width) / 2, drop)
        } else {
            val rise = base.ascent + u(mc?.upperLimitGapMin, st, 0.111f) + lim.descent
            b.place(lim, (w - lim.width) / 2, -rise)
        }
        b.width = w
        return b.box()
    }

    private fun groupChr(n: MGroupChr, st: St): MathBox {
        val base = row(n.base, st)
        val sz = size(st)
        val th = 0.06f * sz
        val h = 0.22f * sz
        val gap = 0.12f * sz
        val b = Builder()
        b.place(base, 0f, 0f)
        val w = base.width
        val brace = n.chr in "⏞⏟"
        if (n.top) {
            val yEdge = -(base.ascent + gap)
            val yMid = yEdge - h
            drawGroup(b, w, yEdge, yMid, brace, th)
            b.ascent = maxOf(b.ascent, -yMid + (if (brace) h * 0.6f else 0f) + th)
        } else {
            val yEdge = base.descent + gap
            val yMid = yEdge + h
            drawGroup(b, w, yEdge, yMid, brace, th)
            b.descent = maxOf(b.descent, yMid + (if (brace) h * 0.6f else 0f) + th)
        }
        return b.box()
    }

    private fun drawGroup(b: Builder, w: Float, yEdge: Float, yMid: Float, brace: Boolean, th: Float) {
        b.items += LineItem(0f, yEdge, 0f, yMid, th, color)
        b.items += LineItem(w, yEdge, w, yMid, th, color)
        b.items += LineItem(0f, yMid, w, yMid, th, color)
        if (brace) {
            val tip = yMid + (yMid - yEdge) * 0.6f
            b.items += LineItem(w / 2, yMid, w / 2, tip, th, color)
        }
    }

    private fun border(base: MathBox, st: St): MathBox {
        val sz = size(st)
        val pad = 0.15f * sz
        val th = 0.05f * sz
        val b = Builder()
        b.place(base, pad, 0f)
        val top = -(base.ascent + pad)
        val bottom = base.descent + pad
        val right = base.width + 2 * pad
        b.items += LineItem(0f, top, right, top, th, color)
        b.items += LineItem(0f, bottom, right, bottom, th, color)
        b.items += LineItem(0f, top, 0f, bottom, th, color)
        b.items += LineItem(right, top, right, bottom, th, color)
        b.ascent = -top + th
        b.descent = bottom + th
        b.width = right
        return b.box()
    }

    companion object {
        /** Color de los huecos por rellenar (como el recuadro punteado de Word). */
        const val PLACEHOLDER_COLOR = 0xFF8A8A8AL
    }
}
