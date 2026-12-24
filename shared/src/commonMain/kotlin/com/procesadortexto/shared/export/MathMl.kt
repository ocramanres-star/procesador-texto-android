package com.procesadortexto.shared.export

import com.procesadortexto.shared.math.*

/** Ecuaciones de Word (RF-019) en MathML, para la vista HTML (RF-063). */
internal object MathMl {
    fun write(eq: MathEquation, out: StringBuilder) {
        out.append(if (eq.display) "<math display=\"block\">" else "<math>")
        row(eq.row, out)
        out.append("</math>")
    }

    private fun row(r: MathRow?, out: StringBuilder) {
        out.append("<mrow>")
        r?.forEach { node(it, out) }
        out.append("</mrow>")
    }

    private fun op(s: String, out: StringBuilder, attrs: String = "") {
        out.append("<mo").append(attrs).append(">").append(HtmlExport.escape(s)).append("</mo>")
    }

    /** <[tag]> con cada fila de [parts] como un hijo. */
    private fun element(tag: String, out: StringBuilder, vararg parts: MathRow?, attrs: String = "") {
        out.append("<").append(tag).append(attrs).append(">")
        for (p in parts) row(p, out)
        out.append("</").append(tag).append(">")
    }

    private fun node(n: MathNode, out: StringBuilder) {
        when (n) {
            is MText -> text(n, out)
            is MFrac -> when (n.type) {
                "lin", "skw" -> { row(n.num, out); op("/", out); row(n.den, out) }
                "noBar" -> element("mfrac", out, n.num, n.den, attrs = " linethickness=\"0\"")
                else -> element("mfrac", out, n.num, n.den)
            }
            is MScript -> scripts(n.base, n.sub, n.sup, false, out)
            is MPre -> {
                out.append("<mmultiscripts>")
                row(n.base, out)
                out.append("<mprescripts/>")
                row(n.sub, out)
                row(n.sup, out)
                out.append("</mmultiscripts>")
            }
            is MRad -> if (n.degree.isNullOrEmpty()) element("msqrt", out, n.base) else element("mroot", out, n.base, n.degree)
            is MNary -> {
                val under = n.limLoc == "undOvr"
                val tag = tagFor(n.sub, n.sup, under)
                if (tag != null) out.append("<$tag>")
                op(n.chr, out, " largeop=\"true\" movablelimits=\"false\"")
                n.sub?.let { row(it, out) }
                n.sup?.let { row(it, out) }
                if (tag != null) out.append("</$tag>")
                row(n.base, out)
            }
            is MDelim -> {
                out.append("<mrow>")
                if (n.beg.isNotEmpty()) op(n.beg, out, " fence=\"true\" stretchy=\"true\"")
                n.items.forEachIndexed { i, item ->
                    if (i > 0) op(n.sep.ifEmpty { "|" }, out, " separator=\"true\"")
                    row(item, out)
                }
                if (n.end.isNotEmpty()) op(n.end, out, " fence=\"true\" stretchy=\"true\"")
                out.append("</mrow>")
            }
            is MMatrix -> table(n.rows, out)
            is MEqArr -> table(n.rows.map { listOf(it) }, out)
            is MFunc -> { row(n.name, out); op("\u2061", out); out.append("<mspace width=\"0.17em\"/>"); row(n.base, out) }
            is MAcc -> over(n.base, ACCENTS[n.chr] ?: n.chr, true, out, " stretchy=\"${n.chr in WIDE}\"")
            is MBar -> over(n.base, if (n.top) "‾" else "_", n.top, out, " stretchy=\"true\"")
            is MLim -> element(if (n.lower) "munder" else "mover", out, n.base, n.lim)
            is MGroupChr -> over(n.base, n.chr, n.top, out, " stretchy=\"true\"")
            is MBox -> {
                out.append(if (n.border) "<mrow style=\"border:1px solid;padding:.2em\">" else "<mrow>")
                row(n.base, out)
                out.append("</mrow>")
            }
            is MMark -> {}
        }
    }

    private fun over(base: MathRow, chr: String, top: Boolean, out: StringBuilder, attrs: String) {
        val tag = if (top) "mover accent=\"true\"" else "munder"
        out.append("<$tag>")
        row(base, out)
        op(chr, out, attrs)
        out.append("</${tag.substringBefore(' ')}>")
    }

    private fun tagFor(sub: MathRow?, sup: MathRow?, under: Boolean): String? = when {
        sub != null && sup != null -> if (under) "munderover" else "msubsup"
        sub != null -> if (under) "munder" else "msub"
        sup != null -> if (under) "mover" else "msup"
        else -> null
    }

    private fun scripts(base: MathRow, sub: MathRow?, sup: MathRow?, under: Boolean, out: StringBuilder) {
        val tag = tagFor(sub, sup, under) ?: return row(base, out)
        element(tag, out, *listOfNotNull(base, sub, sup).toTypedArray())
    }

    private fun table(rows: List<List<MathRow>>, out: StringBuilder) {
        out.append("<mtable>")
        for (r in rows) {
            out.append("<mtr>")
            for (c in r) element("mtd", out, c)
            out.append("</mtr>")
        }
        out.append("</mtable>")
    }

    /** Letras (mi), números (mn), operadores (mo) y texto normal (mtext). */
    private fun text(t: MText, out: StringBuilder) {
        val style = if (t.bold) " style=\"font-weight:bold\"" else ""
        fun tag(name: String, s: String, attrs: String = "") {
            out.append("<$name$attrs$style>").append(HtmlExport.escape(s)).append("</$name>")
        }
        if (t.normalText) return tag("mtext", t.text.replace(' ', '\u00A0'))
        var i = 0
        val s = t.text
        while (i < s.length) {
            val c = s[i]
            // Los caracteres fuera del plano básico ocupan dos unidades y no se parten.
            val pair = c.isHighSurrogate() && i + 1 < s.length
            var j = i + if (pair) 2 else 1
            when {
                c.isDigit() -> {
                    while (j < s.length && (s[j].isDigit() || (s[j] in ".," && j + 1 < s.length && s[j + 1].isDigit()))) j++
                    tag("mn", s.substring(i, j))
                }
                c.isWhitespace() -> tag("mtext", "\u00A0")
                pair -> tag("mi", s.substring(i, j))
                c.isLetter() && t.upright -> {
                    while (j < s.length && s[j].isLetter()) j++
                    tag("mi", s.substring(i, j), " mathvariant=\"normal\"")
                }
                c.isLetter() -> tag("mi", c.toString())
                else -> tag("mo", if (c == '-') "−" else c.toString(), if (c in "()[]{}|") " stretchy=\"false\"" else "")
            }
            i = j
        }
    }

    /** Acentos combinables de Word → el carácter suelto que usa MathML. */
    private val ACCENTS = mapOf(
        "\u0300" to "`", "\u0301" to "´", "\u0302" to "^", "\u0303" to "~", "\u0304" to "¯", "\u0305" to "‾", "\u0306" to "˘",
        "\u0307" to "˙", "\u0308" to "¨", "\u030C" to "ˇ", "\u20D7" to "→", "\u20D6" to "←", "\u20E1" to "↔",
    )
    private val WIDE = setOf("\u0305", "\u20D7", "\u20D6", "\u20E1")
}
