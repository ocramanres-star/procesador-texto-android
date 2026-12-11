package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.DocxDePrueba
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.TextRun
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Copiar y pegar con formato y Pegado especial (RF-005, RF-039). */
class PegadoEspecialTest {
    private val w = DocxDePrueba.W

    private fun editor(body: String): DocxEditor {
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n" +
            "<w:document xmlns:w=\"$w\"><w:body>$body" +
            "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/></w:sectPr></w:body></w:document>"
        return DocxEditor(DocxDocument.open(DocxDePrueba.minimo(documento = xml)), PruebaFuentes.catalogo)
    }

    private fun DocxEditor.body(): String =
        document.mainDocument!!.root.toXmlString().substringAfter("<w:body>").substringBefore("<w:sectPr>")

    private fun DocxEditor.range(p1: Int, o1: Int, p2: Int, o2: Int) = select(Selection(DocPos(p1, o1), DocPos(p2, o2)))
    private fun DocxEditor.at(p: Int, o: Int) = select(Selection(DocPos(p, o)))

    private val origen =
        "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:t xml:space=\"preserve\">Hola </w:t></w:r>" +
            "<w:r><w:rPr><w:b/><w:color w:val=\"FF0000\"/></w:rPr><w:t>mundo</w:t></w:r></w:p>" +
            "<w:p><w:r><w:rPr><w:i/></w:rPr><w:t>Fin</w:t></w:r></w:p>" +
            "<w:p><w:r><w:rPr><w:sz w:val=\"40\"/></w:rPr><w:t>Destino</w:t></w:r></w:p>"

    @Test
    fun mantenerFormatoDeOrigen() {
        val e = editor(origen)
        e.range(0, 5, 0, 10)
        val clip = e.copyRich()!!
        assertEquals("mundo", clip.text)
        e.at(2, 7)
        assertTrue(e.pasteRich(clip, keepSource = true))
        assertEquals("Destinomundo", e.source(2).text)
        val r = e.paragraphs[2].inlines.filterIsInstance<TextRun>().first { it.text == "mundo" }
        assertTrue(r.props.bold)
        assertEquals(0xFFFF0000, r.props.color)
        // El cursor queda detrás de lo pegado.
        assertEquals(DocPos(2, 12), e.selection.focus)
        // Deshacer lo quita en un paso.
        assertTrue(e.undo())
        assertEquals("Destino", e.source(2).text)
    }

    @Test
    fun combinarFormatoConservaNegritaYCursiva() {
        val e = editor(origen)
        e.range(0, 5, 0, 10)
        val clip = e.copyRich()!!
        e.at(2, 7)
        assertTrue(e.pasteRich(clip, keepSource = false))
        val r = e.paragraphs[2].inlines.filterIsInstance<TextRun>().first { it.text == "mundo" }
        // Toma el tamaño del destino (20 pt), sin el color rojo, pero sigue en negrita.
        assertTrue(r.props.bold)
        assertEquals(20f, r.props.sizePt)
        assertTrue(r.props.color == null || r.props.color != 0xFFFF0000)
    }

    @Test
    fun variosParrafosLlevanSuFormatoDeParrafo() {
        val e = editor(origen)
        // De "Hola" hasta "Fi": el primer párrafo va entero (con su marca), el segundo no.
        e.range(0, 0, 1, 2)
        val clip = e.copyRich()!!
        assertEquals(2, clip.paragraphs.size)
        e.at(2, 0)
        assertTrue(e.pasteRich(clip, keepSource = true))
        assertEquals(listOf("Hola mundo", "Fin", "Hola mundo", "FiDestino"), e.paragraphs.map { it.source!!.text })
        // El párrafo copiado entero se pega centrado (su w:pPr); el último conserva el del destino.
        assertEquals(com.procesadortexto.shared.model.Alignment.CENTER, e.paragraphs[2].props.alignment)
        assertEquals(com.procesadortexto.shared.model.Alignment.LEFT, e.paragraphs[3].props.alignment)
        val fi = e.paragraphs[3].inlines.filterIsInstance<TextRun>().first { it.text == "Fi" }
        assertTrue(fi.props.italic)
    }
}
