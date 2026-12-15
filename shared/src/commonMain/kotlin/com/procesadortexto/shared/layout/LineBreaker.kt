package com.procesadortexto.shared.layout

import com.procesadortexto.shared.fonts.FontCatalog
import com.procesadortexto.shared.fonts.FontFace
import com.procesadortexto.shared.fonts.FontGenericFamily
import com.procesadortexto.shared.model.Alignment
import com.procesadortexto.shared.math.MathBox
import com.procesadortexto.shared.math.MathEquation
import com.procesadortexto.shared.math.MathLayout
import com.procesadortexto.shared.model.ColumnBreak
import com.procesadortexto.shared.model.EquationInline
import com.procesadortexto.shared.model.FloatingImage
import com.procesadortexto.shared.model.InlineImage
import com.procesadortexto.shared.model.LineBreak
import com.procesadortexto.shared.model.LineRule
import com.procesadortexto.shared.model.ListSuffix
import com.procesadortexto.shared.model.PageBreak
import com.procesadortexto.shared.model.Paragraph
import com.procesadortexto.shared.model.RunProps
import com.procesadortexto.shared.model.TabChar
import com.procesadortexto.shared.model.TabKind
import com.procesadortexto.shared.model.TabLeader
import com.procesadortexto.shared.model.TabStop
import com.procesadortexto.shared.model.TextRun
import com.procesadortexto.shared.model.VerticalPosition

internal const val EPS = 0.01f

/** Hueco mínimo junto a una imagen flotante para poner texto; si no, el texto pasa por debajo (RF-027). */
internal const val MIN_WRAP_WIDTH = 36f

/** Formato ya resuelto de un trozo de texto: fuente concreta, tamaño efectivo y desplazamiento vertical. */
internal data class TextStyle(
    val props: RunProps,
    val face: FontFace,
    /** Tamaño real dibujado (menor en superíndice, subíndice y versalitas). */
    val size: Float,
    /** Desplazamiento de la línea base hacia arriba (superíndice, w:position). */
    val raise: Float,
) {
    val color: Long get() = props.color ?: 0xFF000000
    val ascent: Float get() = face.ascentPt(size) + raise
    val descent: Float get() = maxOf(0f, face.descentPt(size) - raise)
}

internal enum class TokenKind { TEXT, SPACE, TAB, LINE_BREAK, PAGE_BREAK, COLUMN_BREAK, IMAGE, ANCHOR, EQUATION }

/** Pieza mínima que el partidor de líneas coloca: una palabra (o parte), espacios, tabulación, salto o imagen. */
internal class Token(
    val kind: TokenKind,
    val text: String,
    val style: TextStyle,
    val width: Float,
    /** Se puede partir la línea justo después de esta pieza. */
    var breakAfter: Boolean = false,
    val image: InlineImage? = null,
    /** Posición en el texto del párrafo (ParagraphSource) del primer carácter; -1 = no es texto del párrafo (número de lista). */
    val srcStart: Int = -1,
    /**
     * Para texto y espacios: x acumulada (desde el inicio de la pieza) de cada frontera entre
     * caracteres del texto original, incluidos los invisibles; tamaño = caracteres + 1.
     */
    val adv: FloatArray? = null,
    /** Imagen flotante anclada aquí (ANCHOR): no ocupa sitio en la línea. */
    val floating: FloatingImage? = null,
    /** Ecuación ya colocada (EQUATION, RF-019) y la ecuación de la que sale. */
    val math: MathBox? = null,
    val equation: MathEquation? = null,
) {
    /** Cuántas posiciones del texto del párrafo ocupa la pieza. */
    val srcLen: Int get() = adv?.let { it.size - 1 } ?: if (srcStart >= 0) 1 else 0

    val ascent: Float get() = when (kind) {
        TokenKind.IMAGE -> image!!.height + style.raise
        TokenKind.EQUATION -> maxOf(math?.ascent ?: 0f, style.ascent)
        else -> style.ascent
    }
    val descent: Float get() = when (kind) {
        TokenKind.IMAGE -> 0f
        TokenKind.EQUATION -> maxOf(math?.descent ?: 0f, style.descent)
        else -> style.descent
    }
}

/** Franja libre para una línea junto a imágenes flotantes: de [left] a [right], o bajar hasta [skipTo]. */
internal class Band(val left: Float, val right: Float, val skipTo: Float? = null)

/** Dice qué parte del ancho puede usar una línea que empieza en [y] (desde el inicio del párrafo) y mide [height]. */
internal fun interface Avoider {
    fun band(y: Float, height: Float): Band?
}

/** Una pieza colocada en una línea; [x] es relativa al borde izquierdo del área de texto. */
internal class Placed(val token: Token, var x: Float, var width: Float, val leader: TabLeader = TabLeader.NONE)

internal enum class LineEnd { WRAP, LINE_BREAK, PAGE_BREAK, COLUMN_BREAK, PARAGRAPH_END }

/** Una línea ya partida y alineada. */
internal class LineBox(
    val items: List<Placed>,
    /** Alto que ocupa la línea con el interlineado aplicado. */
    val height: Float,
    /** Distancia desde la parte superior de la línea hasta la línea base. */
    val baseline: Float,
    val end: LineEnd,
    /** Número del párrafo (ParagraphSource.index) y tramo de su texto que ocupa la línea (para el cursor). */
    val paragraph: Int = -1,
    val srcFrom: Int = 0,
    val srcTo: Int = 0,
    /** Alto del texto por encima y por debajo de la línea base (alto del cursor). */
    val ascent: Float = 0f,
    val descent: Float = 0f,
    /** x del cursor en una línea vacía (con sangría y alineación), relativa al área de texto. */
    val emptyX: Float = 0f,
)

/**
 * Convierte un párrafo en piezas medidas con las fuentes del documento y lo parte en
 * líneas como Word (DT-003): ajuste voraz por palabras, espacios finales colgando fuera
 * del margen, tabulaciones (izquierda, centro, derecha, decimal, con relleno de puntos),
 * alineación y justificación, e interlineado sencillo, múltiple, exacto y mínimo (RF-008).
 */
internal class LineBreaker(
    private val fonts: FontCatalog,
    private val defaultTabStop: Float,
    private val generics: Map<String, FontGenericFamily>,
) {
    private val faceCache = HashMap<Triple<String, Boolean, Boolean>, FontFace>()

    private fun faceFor(props: RunProps): FontFace = faceCache.getOrPut(Triple(props.fontName, props.bold, props.italic)) {
        fonts.resolve(props.fontName, props.bold, props.italic, generics[props.fontName.lowercase()] ?: FontGenericFamily.UNKNOWN)
    }

    fun styleFor(props: RunProps, face: FontFace = faceFor(props), sizeFactor: Float = 1f): TextStyle {
        // [SUP-L1] Superíndice y subíndice al 58 % del tamaño, subidos un 33 % o bajados un 8 %.
        val (size, shift) = when (props.verticalPosition) {
            VerticalPosition.SUPERSCRIPT -> props.sizePt * 0.58f to props.sizePt * 0.33f
            VerticalPosition.SUBSCRIPT -> props.sizePt * 0.58f to -props.sizePt * 0.08f
            VerticalPosition.BASELINE -> props.sizePt to 0f
        }
        return TextStyle(props, face, size * sizeFactor, shift + props.raise)
    }

    // ------------------------------------------------------------ Piezas

    fun tokens(p: Paragraph): List<Token> {
        val out = ArrayList<Token>()
        p.listLabel?.let { label ->
            addText(label.text, label.props, out)
            out.lastOrNull()?.breakAfter = false
            when (label.suffix) {
                ListSuffix.TAB -> out += Token(TokenKind.TAB, "", styleFor(label.props), 0f, breakAfter = false)
                ListSuffix.SPACE -> addText(" ", label.props, out)
                ListSuffix.NOTHING -> {}
            }
        }
        // Posición en el texto del párrafo: la misma cuenta que ParagraphSource (cada pieza no textual vale 1).
        var pos = 0
        for (inline in p.inlines) {
            when (inline) {
                is TextRun -> if (inline.pageField != null || inline.single) {
                    // Número de página (RF-033): ocupa una posición del texto, se dibuje con las cifras que se dibuje.
                    val from = out.size
                    addText(inline.text, inline.props, out, -1)
                    val added = out.subList(from, out.size)
                    if (added.size == 1) {
                        val t = added[0]
                        added[0] = Token(t.kind, t.text, t.style, t.width, t.breakAfter, srcStart = pos, adv = floatArrayOf(0f, t.width))
                    }
                    pos += 1
                } else {
                    addText(inline.text, inline.props, out, pos)
                    pos += inline.text.length
                }
                is TabChar -> {
                    out.lastOrNull()?.breakAfter = true
                    out += Token(TokenKind.TAB, "", styleFor(inline.props), 0f, breakAfter = true, srcStart = pos++)
                }
                is LineBreak -> out += Token(TokenKind.LINE_BREAK, "", styleFor(inline.props), 0f, srcStart = pos++)
                // [SUP-L2] Mientras no haya columnas (RF-030), el salto de columna actúa como salto de página.
                is PageBreak -> out += Token(TokenKind.PAGE_BREAK, "", styleFor(inline.props), 0f, srcStart = pos++)
                is ColumnBreak -> out += Token(TokenKind.COLUMN_BREAK, "", styleFor(inline.props), 0f, srcStart = pos++)
                is InlineImage -> {
                    out.lastOrNull()?.breakAfter = true
                    out += Token(TokenKind.IMAGE, "", styleFor(inline.props), inline.width, breakAfter = true, image = inline, srcStart = pos++)
                }
                is FloatingImage -> out += Token(TokenKind.ANCHOR, "", styleFor(inline.props), 0f, floating = inline, srcStart = pos++)
                is EquationInline -> {
                    out.lastOrNull()?.breakAfter = true
                    // Las ecuaciones se dibujan con STIX Two Math en lugar de Cambria Math (RF-019, DT-004).
                    val style = styleFor(inline.props.copy(fontName = "Cambria Math", bold = false, italic = false))
                    val box = fonts.mathFace?.let { MathLayout(it, style.size, style.color).layout(inline.equation) }
                    out += Token(TokenKind.EQUATION, "", style, box?.width ?: 0f, breakAfter = true, srcStart = pos++, math = box, equation = inline.equation)
                }
            }
        }
        return out
    }

    /** [srcBase] = posición del texto en el párrafo, o -1 si no forma parte de él (número de lista). */
    private fun addText(text: String, props: RunProps, out: MutableList<Token>, srcBase: Int = -1) {
        val baseFace = faceFor(props)
        val baseStyle = styleFor(props, baseFace)
        val sb = StringBuilder()
        var width = 0f
        var style: TextStyle? = null
        var kind = TokenKind.TEXT
        var tokenStart = 0
        val adv = ArrayList<Float>()

        fun flush(breakAfter: Boolean) {
            val s = style ?: return
            if (sb.isEmpty()) return
            out += Token(
                kind, sb.toString(), s, width, breakAfter || kind == TokenKind.SPACE,
                srcStart = if (srcBase < 0) -1 else srcBase + tokenStart,
                adv = if (srcBase < 0) null else adv.toFloatArray(),
            )
            sb.clear()
            adv.clear()
            width = 0f
        }

        var i = 0
        while (i < text.length) {
            val cp = codePointAt(text, i)
            val len = if (cp > 0xFFFF) 2 else 1
            val at = i
            i += len
            if (cp == 0xAD || cp == 0x200B) {
                // Guion opcional (invisible si no se parte ahí) y espacio de anchura cero (solo
                // marca un posible corte): no se dibujan, pero ocupan una posición del cursor.
                val zwsp = cp == 0x200B
                if (zwsp) out.lastOrNull()?.breakAfter = true
                flush(zwsp)
                if (srcBase >= 0) {
                    out += Token(TokenKind.TEXT, "", style ?: baseStyle, 0f, zwsp, srcStart = srcBase + at, adv = FloatArray(len + 1))
                }
                continue
            }
            var shown = cp
            var factor = 1f
            if (props.caps || props.smallCaps) {
                val upper = codePointToString(cp).uppercase()
                if (upper.length == 1 || (upper.length == 2 && upper[0].isHighSurrogate())) {
                    val u = codePointAt(upper, 0)
                    // [SUP-L3] Versalitas: minúsculas en mayúscula al 80 % del tamaño.
                    if (props.smallCaps && !props.caps && u != cp) factor = 0.8f
                    shown = u
                }
            }
            val isSpace = cp == 0x20 || cp == 0x3000
            var face = baseFace
            if (!isSpace && !face.font.hasGlyph(shown)) fonts.fallbackFor(shown, props.bold, props.italic)?.let { face = it }
            val s = if (face === baseFace && factor == 1f) baseStyle else styleFor(props, face, factor)
            val k = if (isSpace) TokenKind.SPACE else TokenKind.TEXT
            if (style != null && (k != kind || s != style)) flush(false)
            style = s
            kind = k
            if (sb.isEmpty()) {
                tokenStart = at
                adv.add(0f)
            }
            val shownText = codePointToString(shown)
            // Si cambiar a mayúsculas alterase la longitud, se deja el carácter original para no descuadrar el cursor.
            sb.append(if (shownText.length == len) shownText else codePointToString(cp))
            // El espacio duro mide lo mismo que el espacio normal si la fuente no lo trae.
            val measured = if (cp == 0xA0 && !s.face.font.hasGlyph(0xA0)) 0x20 else shown
            val before = width
            width += s.face.font.advancePt(measured, s.size) + props.charSpacing
            if (len == 2) adv.add(before)
            adv.add(width)
            // Se puede partir después de un guion (Word lo hace con "-", "‐", "–" y "—").
            if (k == TokenKind.TEXT && (cp == 0x2D || cp == 0x2010 || cp == 0x2013 || cp == 0x2014)) flush(true)
        }
        flush(false)
    }

    // ------------------------------------------------------------ Líneas

    /**
     * Parte el párrafo en líneas para un área de texto de ancho [areaWidth]. Las x son
     * relativas al borde izquierdo del área (el margen de la página o de la celda).
     */
    fun lines(p: Paragraph, tokens: List<Token>, areaWidth: Float, avoid: Avoider? = null): List<LineBox> {
        val props = p.props
        val work = ArrayList(tokens)
        val lines = ArrayList<LineBox>()
        val markStyle = styleFor(p.markProps)
        var right = areaWidth - props.indentRight
        // Imágenes flotantes (RF-027): cada línea se estrecha o baja para no pisarlas.
        var y = 0f
        var band = 0f
        val estimate = markStyle.ascent + markStyle.descent
        fun applyBand(first: Boolean) {
            band = 0f
            right = areaWidth - props.indentRight
            val a = avoid ?: return
            var guard = 0
            while (guard++ < 64) {
                val h = (lines.lastOrNull { it.paragraph >= 0 }?.height ?: estimate).coerceAtLeast(1f)
                val b = a.band(y, h) ?: return
                val skip = b.skipTo
                if (skip != null && skip > y) {
                    // Sin sitio al lado de la imagen: la línea baja hasta debajo de ella (hueco sin texto).
                    lines += LineBox(emptyList(), skip - y, 0f, LineEnd.WRAP)
                    y = skip
                    continue
                }
                band = b.left
                right = b.right - props.indentRight
                return
            }
        }

        var first = true
        applyBand(true)
        // Posición del texto del párrafo donde empieza la línea en curso.
        var srcCursor = 0
        var lineStart = band + props.indentLeft + props.indentFirstLine
        var x = lineStart
        var placed = ArrayList<Placed>()
        var hasContent = false
        // Una tabulación personalizada más allá del margen derecho deja escribir hasta ella (como Word).
        var lineRight = right

        fun finish(end: LineEnd) {
            val withSrc = placed.filter { it.token.srcStart >= 0 }
            val from = withSrc.firstOrNull()?.token?.srcStart ?: srcCursor
            var to = withSrc.lastOrNull()?.token?.let { it.srcStart + it.srcLen } ?: from
            if (end == LineEnd.PARAGRAPH_END) to = maxOf(to, p.source?.length ?: to)
            srcCursor = to
            lines += buildLine(p, placed, end, lineStart, right, markStyle, isLast = end == LineEnd.PARAGRAPH_END, srcFrom = from, srcTo = to)
            y += lines.last().height
            first = false
            if (end != LineEnd.PARAGRAPH_END) applyBand(false)
            lineStart = band + props.indentLeft
            x = lineStart
            placed = ArrayList()
            hasContent = false
            lineRight = right
        }

        var i = 0
        while (i < work.size) {
            val t = work[i]
            when (t.kind) {
                TokenKind.LINE_BREAK -> {
                    placed += Placed(t, x, 0f)
                    finish(LineEnd.LINE_BREAK)
                    i++
                }
                TokenKind.PAGE_BREAK, TokenKind.COLUMN_BREAK -> {
                    placed += Placed(t, x, 0f)
                    finish(if (t.kind == TokenKind.COLUMN_BREAK) LineEnd.COLUMN_BREAK else LineEnd.PAGE_BREAK)
                    i++
                }
                TokenKind.TAB -> {
                    val stop = nextTabStop(x, props.tabs, props.indentLeft, props.indentFirstLine < 0, right)
                    if (stop == null && hasContent) {
                        finish(LineEnd.WRAP)
                        continue
                    }
                    if (stop != null && stop.position > lineRight) lineRight = stop.position
                    val width = if (stop == null) 0f else tabWidth(stop, x, work, i + 1)
                    placed += Placed(t, x, width, stop?.leader ?: TabLeader.NONE)
                    x += width
                    hasContent = true
                    i++
                }
                else -> {
                    // Unidad: piezas hasta el siguiente punto de corte, más sus espacios finales.
                    var j = i
                    while (j < work.size - 1 && !work[j].breakAfter && work[j + 1].kind !in BREAKERS) j++
                    while (j < work.size - 1 && work[j + 1].kind == TokenKind.SPACE) j++
                    var contentEnd = j
                    while (contentEnd >= i && work[contentEnd].kind == TokenKind.SPACE) contentEnd--
                    var contentWidth = 0f
                    for (k in i..contentEnd) contentWidth += work[k].width
                    if (x + contentWidth <= lineRight + EPS) {
                        for (k in i..j) {
                            placed += Placed(work[k], x, work[k].width)
                            x += work[k].width
                            if (work[k].kind != TokenKind.SPACE) hasContent = true
                        }
                        i = j + 1
                    } else if (hasContent) {
                        finish(LineEnd.WRAP)
                    } else {
                        // Palabra más larga que la línea: se corta por caracteres, como Word.
                        var k = i
                        while (k <= j) {
                            val tk = work[k]
                            if (x + tk.width <= lineRight + EPS || tk.kind == TokenKind.SPACE) {
                                placed += Placed(tk, x, tk.width)
                                x += tk.width
                                hasContent = hasContent || tk.kind != TokenKind.SPACE
                                k++
                                continue
                            }
                            val (head, tail) = split(tk, lineRight - x, mustTakeOne = !hasContent)
                            if (head != null) {
                                placed += Placed(head, x, head.width)
                                x += head.width
                                hasContent = true
                            }
                            if (tail != null) work[k] = tail else k++
                            break
                        }
                        i = k
                        if (i <= j) finish(LineEnd.WRAP)
                    }
                }
            }
        }
        // La última línea; tras un salto de página final no queda una línea vacía en la página siguiente.
        if (placed.isNotEmpty() || lines.isEmpty() || (lines.last().end != LineEnd.PAGE_BREAK && lines.last().end != LineEnd.COLUMN_BREAK)) finish(LineEnd.PARAGRAPH_END)
        return lines
    }

    /** Parte una pieza para que su primera parte quepa en [room]. */
    private fun split(t: Token, room: Float, mustTakeOne: Boolean): Pair<Token?, Token?> {
        if (t.kind == TokenKind.TEXT && t.text.isEmpty()) return t to null
        if (t.kind != TokenKind.TEXT) return (if (mustTakeOne) t else null) to (if (mustTakeOne) null else t)
        var w = 0f
        var cut = 0
        var idx = 0
        while (idx < t.text.length) {
            val cp = codePointAt(t.text, idx)
            val len = if (cp > 0xFFFF) 2 else 1
            val cw = t.style.face.font.advancePt(cp, t.style.size) + t.style.props.charSpacing
            if (w + cw > room + EPS && !(mustTakeOne && cut == 0)) break
            w += cw
            idx += len
            cut = idx
        }
        if (cut == 0) return null to t
        if (cut >= t.text.length) return t to null
        // En las piezas de texto, cada carácter dibujado es un carácter del original (ver addText).
        val adv = t.adv
        val head = Token(
            TokenKind.TEXT, t.text.substring(0, cut), t.style, w, breakAfter = true,
            srcStart = t.srcStart, adv = adv?.copyOfRange(0, cut + 1),
        )
        val tail = Token(
            TokenKind.TEXT, t.text.substring(cut), t.style, t.width - w, t.breakAfter,
            srcStart = if (t.srcStart < 0) -1 else t.srcStart + cut,
            adv = adv?.let { a -> FloatArray(a.size - cut) { a[cut + it] - a[cut] } },
        )
        return head to tail
    }

    /**
     * Siguiente tabulación a partir de [x]: la primera personalizada; si hay sangría
     * francesa, la sangría izquierda también cuenta como tabulación (como en Word); si no,
     * las tabulaciones por omisión, que solo existen después de la última personalizada.
     */
    private fun nextTabStop(x: Float, tabs: List<TabStop>, indentLeft: Float, hanging: Boolean, right: Float): TabStop? {
        var best: TabStop? = tabs.firstOrNull { it.kind != TabKind.BAR && it.position > x + EPS }
        if (hanging && indentLeft > x + EPS && (best == null || indentLeft < best.position)) best = TabStop(indentLeft, TabKind.LEFT)
        if (best != null) return best
        val lastCustom = tabs.lastOrNull()?.position ?: Float.NEGATIVE_INFINITY
        if (defaultTabStop <= 0f) return null
        var n = kotlin.math.floor(maxOf(x, lastCustom) / defaultTabStop + 1e-4f).toInt() + 1
        var pos = n * defaultTabStop
        while (pos <= x + EPS) pos = (++n) * defaultTabStop
        return if (pos <= right + EPS) TabStop(pos, TabKind.LEFT) else null
    }

    private fun tabWidth(stop: TabStop, x: Float, work: List<Token>, from: Int): Float {
        if (stop.kind == TabKind.LEFT || stop.kind == TabKind.BAR) return maxOf(0f, stop.position - x)
        // Ancho del texto que sigue hasta la próxima tabulación o salto.
        var w = 0f
        var beforeDecimal = 0f
        var decimalFound = false
        var trailingSpaces = 0f
        for (k in from until work.size) {
            val t = work[k]
            if (t.kind in BREAKERS || t.kind == TokenKind.TAB) break
            if (t.kind == TokenKind.SPACE) trailingSpaces += t.width else trailingSpaces = 0f
            if (!decimalFound && t.kind == TokenKind.TEXT) {
                val d = t.text.indexOfFirst { it == '.' || it == ',' }
                if (d >= 0) {
                    decimalFound = true
                    for (c in t.text.substring(0, d)) beforeDecimal += t.style.face.font.advancePt(c.code, t.style.size)
                } else {
                    beforeDecimal += t.width
                }
            }
            w += t.width
        }
        w -= trailingSpaces
        val target = when (stop.kind) {
            TabKind.RIGHT -> stop.position - w
            TabKind.CENTER -> stop.position - w / 2
            TabKind.DECIMAL -> stop.position - (if (decimalFound) beforeDecimal else w)
            else -> stop.position
        }
        return maxOf(0f, target - x)
    }

    private fun buildLine(
        p: Paragraph,
        placed: List<Placed>,
        end: LineEnd,
        lineStart: Float,
        right: Float,
        markStyle: TextStyle,
        isLast: Boolean,
        srcFrom: Int,
        srcTo: Int,
    ): LineBox {
        val props = p.props
        var ascent = 0f
        var descent = 0f
        var hasMetrics = false
        for (pl in placed) {
            if (pl.token.kind == TokenKind.ANCHOR) continue
            ascent = maxOf(ascent, pl.token.ascent)
            descent = maxOf(descent, pl.token.descent)
            hasMetrics = true
        }
        // La marca de párrafo (¶) está en la última línea y también cuenta para su alto.
        if (isLast || !hasMetrics) {
            ascent = maxOf(ascent, markStyle.ascent)
            descent = maxOf(descent, markStyle.descent)
        }
        val natural = ascent + descent
        // [SUP-L4] Con interlineado múltiple el espacio extra va debajo del texto; con
        // exacto y mínimo, el texto se apoya en la parte de abajo de la línea.
        val (height, baseline) = when (props.lineRule) {
            LineRule.AUTO -> natural * props.lineValue to ascent
            LineRule.EXACT -> props.lineValue to props.lineValue - descent
            LineRule.AT_LEAST -> maxOf(props.lineValue, natural).let { h -> h to h - descent }
        }

        // Alineación.
        var lastContent = placed.size - 1
        while (lastContent >= 0 && placed[lastContent].token.kind == TokenKind.SPACE) lastContent--
        val contentEnd = if (lastContent >= 0) placed[lastContent].let { it.x + it.width } else lineStart
        val free = right - contentEnd
        // Ecuación en su propia línea: centrada (o como diga m:jc), como en Word.
        val display = placed.firstOrNull { it.token.kind == TokenKind.EQUATION && it.token.equation?.display == true }?.token?.equation
        val alignment = when (display?.justification) {
            null -> if (display != null) Alignment.CENTER else props.alignment
            "left" -> Alignment.LEFT
            "right" -> Alignment.RIGHT
            else -> Alignment.CENTER
        }
        val emptyX = lineStart + when (alignment) {
            Alignment.CENTER -> free / 2
            Alignment.RIGHT -> free
            else -> 0f
        }
        val justify = (alignment == Alignment.JUSTIFY && end != LineEnd.PARAGRAPH_END && end != LineEnd.PAGE_BREAK && end != LineEnd.COLUMN_BREAK) ||
            alignment == Alignment.DISTRIBUTE
        if (free > EPS || alignment == Alignment.CENTER || alignment == Alignment.RIGHT) {
            when {
                alignment == Alignment.CENTER -> placed.forEach { it.x += free / 2 }
                alignment == Alignment.RIGHT -> placed.forEach { it.x += free }
                justify && free > 0f -> {
                    val lastTab = placed.indexOfLast { it.token.kind == TokenKind.TAB }
                    var spaces = 0
                    for (k in (lastTab + 1)..lastContent) {
                        val t = placed[k].token
                        if (t.kind == TokenKind.SPACE) spaces += t.text.length
                    }
                    if (spaces > 0) {
                        val perSpace = free / spaces
                        var shift = 0f
                        for (k in placed.indices) {
                            val pl = placed[k]
                            pl.x += shift
                            if (k in (lastTab + 1)..lastContent && pl.token.kind == TokenKind.SPACE) {
                                val extra = perSpace * pl.token.text.length
                                pl.width += extra
                                shift += extra
                            }
                        }
                    }
                }
            }
        }
        // Párrafo de lista sin texto: el cursor va donde empieza el texto, detrás del número o la viñeta (como Word).
        val labelEnd = placed.filter { it.token.srcStart < 0 }.maxOfOrNull { it.x + it.width }
        val caretX = if (labelEnd != null && placed.none { it.token.srcStart >= 0 }) labelEnd else emptyX
        return LineBox(placed, height, baseline, end, p.source?.index ?: -1, srcFrom, srcTo, ascent, descent, caretX)
    }

    private companion object {
        val BREAKERS = setOf(TokenKind.LINE_BREAK, TokenKind.PAGE_BREAK, TokenKind.COLUMN_BREAK, TokenKind.TAB)
    }
}

internal fun codePointAt(s: String, i: Int): Int {
    val c = s[i]
    if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
        return 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
    }
    return c.code
}

internal fun codePointToString(cp: Int): String = if (cp <= 0xFFFF) {
    cp.toChar().toString()
} else {
    val v = cp - 0x10000
    charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
}
