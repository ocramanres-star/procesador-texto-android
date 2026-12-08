package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.DocxDePrueba
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Fuente, tamaño, color, resaltado, borrar formato (RF-007, RF-016), sangría e interlineado (RF-008) y Mostrar todo (RF-031). */
class FormatoTest {
    private val w = DocxDePrueba.W

    private fun editor(body: String): DocxEditor {
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n" +
            "<w:document xmlns:w=\"$w\"><w:body>$body" +
            "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/></w:sectPr></w:body></w:document>"
        return DocxEditor(DocxDocument.open(DocxDePrueba.minimo(documento = xml)), PruebaFuentes.catalogo)
    }

    private fun DocxEditor.body(): String =
        document.mainDocument!!.root.toXmlString().substringAfter("<w:body>").substringBefore("<w:sectPr><w:pgSz")

    private fun DocxEditor.range(p1: Int, o1: Int, p2: Int, o2: Int) = select(Selection(DocPos(p1, o1), DocPos(p2, o2)))

    @Test
    fun fuenteYTamanoComoWord() {
        val e = editor("<w:p><w:r><w:t>Hola mundo</w:t></w:r></w:p>")
        e.range(0, 0, 0, 4)
        e.setFont("Arial")
        e.setSize(14f)
        assertEquals(
            "<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Arial\" w:hAnsi=\"Arial\" w:cs=\"Arial\"/><w:sz w:val=\"28\"/><w:szCs w:val=\"28\"/></w:rPr>" +
                "<w:t>Hola</w:t></w:r><w:r><w:t xml:space=\"preserve\"> mundo</w:t></w:r></w:p>",
            e.body(),
        )
        assertEquals("Arial", e.currentRunProps()?.fontName)
        assertEquals(14f, e.currentRunProps()?.sizePt)
    }

    @Test
    fun laFuenteDelTemaSeSustituye() {
        val e = editor("<w:p><w:r><w:rPr><w:rFonts w:asciiTheme=\"minorHAnsi\" w:hAnsiTheme=\"minorHAnsi\" w:eastAsia=\"X\"/></w:rPr><w:t>Hola</w:t></w:r></w:p>")
        e.range(0, 0, 0, 4)
        e.setFont("Cambria")
        assertEquals(
            "<w:p><w:r><w:rPr><w:rFonts w:eastAsia=\"X\" w:ascii=\"Cambria\" w:hAnsi=\"Cambria\" w:cs=\"Cambria\"/></w:rPr><w:t>Hola</w:t></w:r></w:p>",
            e.body(),
        )
    }

    @Test
    fun aumentarYReducirTamanoSiguenLaListaDeWord() {
        assertEquals(12f, nextFontSize(11f, true))
        assertEquals(14f, nextFontSize(12f, true))
        assertEquals(10f, nextFontSize(11f, false))
        assertEquals(80f, nextFontSize(72f, true))
        assertEquals(1f, nextFontSize(1f, false))
        val e = editor("<w:p><w:r><w:t>Hola</w:t></w:r></w:p>")
        e.range(0, 0, 0, 4)
        // Sin estilos, el tamaño por omisión de Word es 10 pt.
        assertEquals(10f, e.currentRunProps()?.sizePt)
        e.growFont(true)
        e.growFont(true)
        assertEquals(12f, e.currentRunProps()?.sizePt)
        e.growFont(false)
        assertEquals(11f, e.currentRunProps()?.sizePt)
    }

    @Test
    fun tamanoPendienteParaLoQueSeEscribe() {
        val e = editor("<w:p><w:r><w:t>Hola </w:t></w:r></w:p>")
        e.select(Selection(DocPos(0, 5)))
        e.setSize(20f)
        e.type("x")
        assertEquals(
            "<w:p><w:r><w:t>Hola </w:t></w:r><w:r><w:rPr><w:sz w:val=\"40\"/><w:szCs w:val=\"40\"/></w:rPr><w:t>x</w:t></w:r></w:p>",
            e.body(),
        )
    }

    @Test
    fun colorYResaltado() {
        val e = editor("<w:p><w:r><w:t>Hola</w:t></w:r></w:p>")
        e.range(0, 0, 0, 4)
        e.setColor("FF0000")
        e.setHighlight("yellow")
        assertEquals(
            "<w:p><w:r><w:rPr><w:color w:val=\"FF0000\"/><w:highlight w:val=\"yellow\"/></w:rPr><w:t>Hola</w:t></w:r></w:p>",
            e.body(),
        )
        e.setColor(null)
        e.setHighlight(null)
        assertEquals("<w:p><w:r><w:t>Hola</w:t></w:r></w:p>", e.body())
    }

    @Test
    fun borrarFormatoQuitaElFormatoDirectoPeroNoLasRevisiones() {
        val e = editor(
            "<w:p><w:pPr><w:pStyle w:val=\"Ttulo1\"/><w:jc w:val=\"center\"/></w:pPr>" +
                "<w:r><w:rPr><w:b/><w:color w:val=\"FF0000\"/><w:rPrChange w:id=\"1\" w:author=\"A\"><w:rPr/></w:rPrChange></w:rPr><w:t>Hola</w:t></w:r></w:p>",
        )
        e.range(0, 0, 0, 4)
        e.clearFormatting()
        assertEquals(
            "<w:p><w:r><w:rPr><w:rPrChange w:id=\"1\" w:author=\"A\"><w:rPr/></w:rPrChange></w:rPr><w:t>Hola</w:t></w:r></w:p>",
            e.body(),
        )
        e.undo()
        assertTrue(e.body().contains("<w:jc w:val=\"center\"/>"))
    }

    @Test
    fun sangriaSaltaALaSiguienteTabulacion() {
        val e = editor("<w:p><w:r><w:t>Hola</w:t></w:r></w:p>")
        val step = e.model.defaultTabStop
        e.indent(true)
        assertEquals(step, e.paragraphs[0].props.indentLeft, 0.01f)
        assertEquals("<w:p><w:pPr><w:ind w:left=\"${(step * 20).toInt()}\"/></w:pPr><w:r><w:t>Hola</w:t></w:r></w:p>", e.body())
        e.indent(true)
        assertEquals(step * 2, e.paragraphs[0].props.indentLeft, 0.01f)
        e.indent(false)
        e.indent(false)
        e.indent(false)
        assertEquals(0f, e.paragraphs[0].props.indentLeft, 0.01f)
    }

    @Test
    fun interlineadoMultiple() {
        val e = editor("<w:p><w:pPr><w:spacing w:after=\"160\"/></w:pPr><w:r><w:t>Hola</w:t></w:r></w:p>")
        e.setLineSpacing(1.5f)
        assertEquals(
            "<w:p><w:pPr><w:spacing w:after=\"160\" w:line=\"360\" w:lineRule=\"auto\"/></w:pPr><w:r><w:t>Hola</w:t></w:r></w:p>",
            e.body(),
        )
        assertEquals(1.5f, e.currentLineSpacing())
    }

    @Test
    fun mostrarTodoMarcaEspaciosTabulacionesYSaltos() {
        val e = editor(
            "<w:p><w:r><w:t xml:space=\"preserve\">a b</w:t><w:tab/><w:t>c</w:t></w:r></w:p>" +
                "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>" +
                "<w:p><w:pPr><w:sectPr><w:type w:val=\"nextPage\"/></w:sectPr></w:pPr><w:r><w:t>fin</w:t></w:r></w:p>" +
                "<w:p/>",
        )
        val all = e.pages.flatMap { FormattingMarks.forPage(e, it) }
        val glyphs = all.filterIsInstance<FormattingMark.Glyph>().map { it.text }
        val labels = all.filterIsInstance<FormattingMark.Label>().map { it.text }
        assertEquals(1, glyphs.count { it == "·" })
        assertEquals(1, glyphs.count { it == "→" })
        assertTrue(glyphs.count { it == "¶" } >= 2)
        assertTrue("Salto de página" in labels)
        // El tipo es el de la sección siguiente (la final, sin w:type = página siguiente).
        assertTrue("Salto de sección (página siguiente)" in labels, labels.toString())
    }
}
