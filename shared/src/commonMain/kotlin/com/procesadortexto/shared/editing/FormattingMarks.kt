package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.layout.PageLayout
import com.procesadortexto.shared.model.SectionStart

/**
 * Marcas de formato de "Mostrar todo" (RF-031), como Word: ¶ al final de cada párrafo,
 * · en los espacios, ° en los espacios de no separación, → en las tabulaciones, ↵ en los
 * saltos de línea y etiquetas punteadas para los saltos de página, de columna y de sección.
 * Solo se dibujan en pantalla: no forman parte de la maquetación ni del PDF.
 */
sealed interface FormattingMark {
    /** Un símbolo centrado en [x] (o que empieza en [x] si [centered] es false), en la línea base. */
    class Glyph(val text: String, val x: Float, val baseline: Float, val sizePt: Float, val centered: Boolean) : FormattingMark

    /** Línea punteada de [x0] a [x1] con un texto en medio; [double] para los saltos de sección. */
    class Label(val text: String, val x0: Float, val x1: Float, val centerY: Float, val sizePt: Float, val double: Boolean) : FormattingMark
}

object FormattingMarks {
    fun forPage(editor: DocxEditor, page: PageLayout): List<FormattingMark> {
        val out = ArrayList<FormattingMark>()
        for (line in page.lines) {
            val para = editor.paragraphs.getOrNull(line.paragraph) ?: continue
            val src = para.source ?: continue
            val size = ((line.ascent + line.descent) / 1.25f).coerceIn(4f, 72f)
            val centerY = line.baseline - line.ascent * 0.35f
            fun x(o: Int) = line.xOf(o)
            for (o in line.start until minOf(line.end, src.text.length)) {
                when (src.text[o]) {
                    ' ' -> out += FormattingMark.Glyph("·", (x(o) + x(o + 1)) / 2, line.baseline, size, true)
                    ' ' -> out += FormattingMark.Glyph("°", (x(o) + x(o + 1)) / 2, line.baseline, size * 0.8f, true)
                    '\t' -> out += FormattingMark.Glyph("→", (x(o) + x(o + 1)) / 2, line.baseline, size, true)
                    '\n' -> {
                        val node = src.pieces.firstOrNull { it.start == o }?.node as? XmlElement
                        val type = if (node?.localName == "br") node.attributes.firstOrNull { it.name.substringAfter(':') == "type" }?.value else null
                        when (type) {
                            "page" -> out += FormattingMark.Label("Salto de página", x(o), page.contentRight, centerY, size * 0.75f, false)
                            "column" -> out += FormattingMark.Label("Salto de columna", x(o), page.contentRight, centerY, size * 0.75f, false)
                            else -> out += FormattingMark.Glyph("↵", x(o), line.baseline, size, false)
                        }
                    }
                }
            }
            if (line.lastOfParagraph) {
                val end = x(line.end)
                if (para.sectionEnd != null && line.paragraph < editor.paragraphs.size - 1) {
                    // El tipo de salto es el de la sección que empieza después (w:type de su w:sectPr).
                    val next = editor.paragraphs.drop(line.paragraph + 1).firstNotNullOfOrNull { it.sectionEnd }
                        ?: editor.model.finalSection
                    val kind = when (next.start) {
                        SectionStart.CONTINUOUS -> "continuo"
                        SectionStart.EVEN_PAGE -> "página par"
                        SectionStart.ODD_PAGE -> "página impar"
                        SectionStart.NEXT_COLUMN -> "columna nueva"
                        SectionStart.NEXT_PAGE -> "página siguiente"
                    }
                    out += FormattingMark.Label("Salto de sección ($kind)", end, page.contentRight, centerY, size * 0.75f, true)
                } else {
                    out += FormattingMark.Glyph("¶", end, line.baseline, size, false)
                }
            }
        }
        return out
    }
}
