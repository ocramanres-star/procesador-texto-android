package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.EquationSymbolsConfig
import com.procesadortexto.shared.config.StylesConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.xml.XmlEscaping
import com.procesadortexto.shared.math.LinearMath
import com.procesadortexto.shared.math.MathEquation
import com.procesadortexto.shared.math.OmmlWriter

/**
 * Documento de referencia de las ecuaciones (RF-022): una tabla por grupo de simbolos.json con
 * cada símbolo (como ecuación nativa, igual que en el documento), su atajo y su nombre. Sale
 * del mismo archivo que el panel y la autocorrección, así que los tres coinciden siempre.
 */
object EquationReference {
    fun create(symbols: EquationSymbolsConfig, styles: StylesConfig = StylesConfig.DEFAULT): ByteArray =
        BlankDocument.create(styles, body(symbols))

    private fun esc(s: String) = XmlEscaping.escapeText(s)

    private fun para(text: String, bold: Boolean = false, sizeHalfPt: Int? = null, after: Int? = null): String {
        val rPr = buildString {
            if (bold) append("<w:b/>")
            if (sizeHalfPt != null) append("<w:sz w:val=\"$sizeHalfPt\"/><w:szCs w:val=\"$sizeHalfPt\"/>")
        }
        val pPr = if (after != null) "<w:pPr><w:spacing w:before=\"240\" w:after=\"$after\"/><w:keepNext/></w:pPr>" else ""
        return "<w:p>$pPr<w:r>${if (rPr.isNotEmpty()) "<w:rPr>$rPr</w:rPr>" else ""}<w:t xml:space=\"preserve\">${esc(text)}</w:t></w:r></w:p>"
    }

    private fun cell(width: Int, content: String, header: Boolean = false): String {
        val shade = if (header) "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"D9E2F3\"/>" else ""
        return "<w:tc><w:tcPr><w:tcW w:w=\"$width\" w:type=\"dxa\"/>$shade</w:tcPr>$content</w:tc>"
    }

    private fun textCell(width: Int, text: String, header: Boolean = false): String =
        cell(width, "<w:p><w:pPr><w:spacing w:after=\"0\"/></w:pPr><w:r>${if (header) "<w:rPr><w:b/></w:rPr>" else ""}<w:t xml:space=\"preserve\">${esc(text)}</w:t></w:r></w:p>", header)

    /** El símbolo o la estructura como ecuación (OMML), para que se vea como en el documento. */
    private fun equationCell(width: Int, linear: String): String {
        val math = runCatching {
            val row = LinearMath.parse(linear)
            OmmlWriter("m", "w").equation(MathEquation(row)).toXmlString()
        }.getOrElse { "<w:r><w:t>${esc(linear)}</w:t></w:r>" }
        return cell(width, "<w:p><w:pPr><w:spacing w:after=\"0\"/><w:jc w:val=\"center\"/></w:pPr>$math</w:p>")
    }

    private fun body(symbols: EquationSymbolsConfig): String = buildString {
        append(para("Atajos de ecuaciones", bold = true, sizeHalfPt = 36))
        append(
            para(
                "En el editor de ecuaciones (Insertar > Ecuación), escribe el atajo y pulsa la barra espaciadora " +
                    "para que se convierta en su símbolo o estructura, como en Word. Los huecos punteados se rellenan " +
                    "escribiendo. Esta lista sale de simbolos.json: si cambias un atajo allí, cambia aquí, en el panel " +
                    "de ecuaciones y en sus tooltips.",
            ),
        )
        val widths = intArrayOf(1800, 2600, 4100)
        for (g in symbols.groups) {
            append(para(g.name, bold = true, sizeHalfPt = 26, after = 120))
            append("<w:tbl><w:tblPr><w:tblW w:w=\"${widths.sum()}\" w:type=\"dxa\"/><w:tblBorders>")
            for (side in listOf("top", "left", "bottom", "right", "insideH", "insideV")) append("<w:$side w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"A6A6A6\"/>")
            append("</w:tblBorders><w:tblLayout w:type=\"fixed\"/><w:tblLook w:val=\"04A0\" w:firstRow=\"1\"/></w:tblPr><w:tblGrid>")
            for (w in widths) append("<w:gridCol w:w=\"$w\"/>")
            append("</w:tblGrid>")
            append("<w:tr><w:trPr><w:tblHeader/></w:trPr>")
            append(textCell(widths[0], "Símbolo", true))
            append(textCell(widths[1], "Atajo", true))
            append(textCell(widths[2], "Nombre", true))
            append("</w:tr>")
            for (s in g.symbols) {
                append("<w:tr><w:trPr><w:cantSplit/></w:trPr>")
                append(equationCell(widths[0], s.text))
                append(textCell(widths[1], s.shortcut.ifEmpty { "—" }))
                append(textCell(widths[2], s.name))
                append("</w:tr>")
            }
            append("</w:tbl>")
        }
        append("<w:p/>")
    }
}
