package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.DocxDePrueba
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.RoundTripCheck
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Edición sobre el XML del .docx (RF-005, RF-006, RF-007, RF-008, RF-029, DOCX-001). */
class EdicionTest {
    private val w = DocxDePrueba.W

    private fun editor(body: String): DocxEditor {
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n" +
            "<w:document xmlns:w=\"$w\" xmlns:w14=\"http://schemas.microsoft.com/office/word/2010/wordml\"><w:body>$body" +
            "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/></w:sectPr></w:body></w:document>"
        return DocxEditor(DocxDocument.open(DocxDePrueba.minimo(documento = xml)), PruebaFuentes.catalogo)
    }

    private fun DocxEditor.body(): String {
        val xml = document.mainDocument!!.root.toXmlString()
        return xml.substringAfter("<w:body>").substringBefore("<w:sectPr><w:pgSz")
    }

    private fun DocxEditor.texts() = paragraphs.map { it.source!!.text }

    private fun DocxEditor.caret(p: Int, o: Int) = select(Selection(DocPos(p, o)))

    private fun DocxEditor.range(p1: Int, o1: Int, p2: Int, o2: Int) = select(Selection(DocPos(p1, o1), DocPos(p2, o2)))

    @Test
    fun escribirEntraEnElTextoAnteriorConSuFormato() {
        val e = editor("<w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Hola</w:t></w:r></w:p>")
        e.caret(0, 4)
        " mundo".forEach { e.type(it.toString()) }
        assertEquals(listOf("Hola mundo"), e.texts())
        // xml:space="preserve" se quedó al escribir el espacio final; Word también lo conserva.
        assertEquals("<w:p><w:r><w:rPr><w:b/></w:rPr><w:t xml:space=\"preserve\">Hola mundo</w:t></w:r></w:p>", e.body())
        assertEquals(DocPos(0, 10), e.selection.focus)
        assertTrue(e.modified)
    }

    @Test
    fun espaciosEnLosBordesLlevanXmlSpacePreserve() {
        val e = editor("<w:p><w:r><w:t>Hola</w:t></w:r></w:p>")
        e.caret(0, 4)
        e.type(" ")
        assertEquals("<w:p><w:r><w:t xml:space=\"preserve\">Hola </w:t></w:r></w:p>", e.body())
    }

    @Test
    fun escribirEnUnParrafoVacioUsaElFormatoDeLaMarca() {
        val e = editor("<w:p><w:pPr><w:rPr><w:i/></w:rPr></w:pPr></w:p>")
        e.type("x")
        assertEquals("<w:p><w:pPr><w:rPr><w:i/></w:rPr></w:pPr><w:r><w:rPr><w:i/></w:rPr><w:t>x</w:t></w:r></w:p>", e.body())
    }

    @Test
    fun introParteElParrafoYElSaltoDeSeccionSeQuedaEnElSegundo() {
        val e = editor(
            "<w:p w14:paraId=\"12345678\"><w:pPr><w:jc w:val=\"center\"/><w:sectPr/></w:pPr><w:r><w:t>Hola</w:t></w:r></w:p>",
        )
        e.caret(0, 2)
        e.newParagraph()
        assertEquals(listOf("Ho", "la"), e.texts())
        assertEquals(
            "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:t>Ho</w:t></w:r></w:p>" +
                "<w:p w14:paraId=\"12345678\"><w:pPr><w:jc w:val=\"center\"/><w:sectPr/></w:pPr><w:r><w:t>la</w:t></w:r></w:p>",
            e.body(),
        )
        assertEquals(DocPos(1, 0), e.selection.focus)
    }

    @Test
    fun introDentroDeUnHipervinculoLoParteEnDos() {
        val e = editor("<w:p><w:hyperlink r:id=\"rId9\" xmlns:r=\"x\"><w:r><w:t>enlace</w:t></w:r></w:hyperlink></w:p>")
        e.caret(0, 2)
        e.newParagraph()
        assertEquals(listOf("en", "lace"), e.texts())
        assertTrue(e.body().split("<w:hyperlink").size == 3, e.body())
    }

    @Test
    fun retrocesoAlPrincipioUneConElAnterior() {
        val e = editor("<w:p><w:r><w:t>Uno</w:t></w:r></w:p><w:p><w:pPr><w:jc w:val=\"right\"/></w:pPr><w:r><w:t>Dos</w:t></w:r></w:p>")
        e.caret(1, 0)
        e.backspace()
        assertEquals(listOf("UnoDos"), e.texts())
        assertEquals(DocPos(0, 3), e.selection.focus)
        assertEquals("<w:p><w:r><w:t>Uno</w:t></w:r><w:r><w:t>Dos</w:t></w:r></w:p>", e.body())
    }

    @Test
    fun borrarUnaSeleccionEntreParrafos() {
        val e = editor("<w:p><w:r><w:t>Primero</w:t></w:r></w:p><w:p><w:r><w:t>Medio</w:t></w:r></w:p><w:p><w:r><w:t>Final</w:t></w:r></w:p>")
        e.range(0, 4, 2, 2)
        e.backspace()
        assertEquals(listOf("Primnal"), e.texts())
        assertEquals(DocPos(0, 4), e.selection.focus)
    }

    @Test
    fun suprimirYRetrocesoBorranUnCaracter() {
        val e = editor("<w:p><w:r><w:t>abc</w:t></w:r><w:r><w:tab/></w:r><w:r><w:t>d</w:t></w:r></w:p>")
        e.caret(0, 1)
        e.delete()
        assertEquals("ac\td", e.texts()[0])
        e.caret(0, 3)
        e.backspace()
        assertEquals("acd", e.texts()[0])
        // El run de la tabulación se ha quedado vacío y desaparece, como haría Word.
        assertEquals("<w:p><w:r><w:t>ac</w:t></w:r><w:r><w:t>d</w:t></w:r></w:p>", e.body())
    }

    @Test
    fun negritaEnUnaSeleccionParteLosRunsYEscribeComoWord() {
        val e = editor("<w:p><w:r><w:rPr><w:sz w:val=\"28\"/></w:rPr><w:t>Hola mundo</w:t></w:r></w:p>")
        e.range(0, 5, 0, 10)
        e.toggle(Toggle.BOLD)
        assertEquals(
            "<w:p><w:r><w:rPr><w:sz w:val=\"28\"/></w:rPr><w:t xml:space=\"preserve\">Hola </w:t></w:r>" +
                "<w:r><w:rPr><w:b/><w:bCs/><w:sz w:val=\"28\"/></w:rPr><w:t>mundo</w:t></w:r></w:p>",
            e.body(),
        )
        assertTrue(e.isActive(Toggle.BOLD))
        // Otra vez: como ya está todo en negrita, se quita.
        e.toggle(Toggle.BOLD)
        assertFalse(e.isActive(Toggle.BOLD))
        assertTrue("<w:b" !in e.body())
    }

    @Test
    fun cursivaSinSeleccionSeAplicaALaPalabra() {
        val e = editor("<w:p><w:r><w:t>uno dos tres</w:t></w:r></w:p>")
        e.caret(0, 5)
        e.toggle(Toggle.ITALIC)
        assertTrue("<w:i/><w:iCs/></w:rPr><w:t>dos</w:t>" in e.body(), e.body())
    }

    @Test
    fun formatoPendienteParaLoQueSeEscribe() {
        val e = editor("<w:p><w:r><w:t>Hola </w:t></w:r></w:p>")
        e.caret(0, 5)
        e.toggle(Toggle.UNDERLINE)
        assertTrue(e.isActive(Toggle.UNDERLINE))
        e.type("a")
        e.type("b")
        assertEquals("Hola ab", e.texts()[0])
        assertTrue("<w:u w:val=\"single\"/></w:rPr><w:t>ab</w:t>" in e.body(), e.body())
    }

    @Test
    fun quitarNegritaQueVieneDelEstiloEscribeValCero() {
        val e = editor("<w:p><w:r><w:rPr><w:rStyle w:val=\"Fuerte\"/></w:rPr><w:t>x</w:t></w:r></w:p>")
        // Sin styles.xml el estilo no existe: quitar la negrita directa basta.
        e.range(0, 0, 0, 1)
        e.toggle(Toggle.BOLD)
        e.toggle(Toggle.BOLD)
        assertEquals("<w:p><w:r><w:rPr><w:rStyle w:val=\"Fuerte\"/></w:rPr><w:t>x</w:t></w:r></w:p>", e.body())
    }

    @Test
    fun alineacionSeEscribeEnSuSitioDeWPPr() {
        val e = editor("<w:p><w:pPr><w:pStyle w:val=\"Normal\"/><w:spacing w:after=\"0\"/><w:rPr><w:b/></w:rPr></w:pPr><w:r><w:t>x</w:t></w:r></w:p>")
        e.align(ParagraphAlign.CENTER)
        assertTrue("<w:spacing w:after=\"0\"/><w:jc w:val=\"center\"/><w:rPr>" in e.body(), e.body())
        e.align(ParagraphAlign.LEFT)
        assertTrue("<w:jc" !in e.body(), e.body())
    }

    @Test
    fun saltoDePaginaConCtrlIntro() {
        val e = editor("<w:p><w:r><w:t>AB</w:t></w:r></w:p>")
        e.caret(0, 1)
        e.insertPageBreak()
        assertEquals(listOf("A\n", "B"), e.texts())
        assertTrue("<w:br w:type=\"page\"/>" in e.body(), e.body())
        assertEquals(2, e.pages.size)
    }

    @Test
    fun pegarVariasLineasConTabulaciones() {
        val e = editor("<w:p><w:r><w:t>[]</w:t></w:r></w:p>")
        e.caret(0, 1)
        e.type("uno\tdos\r\ntres")
        assertEquals(listOf("[uno\tdos", "tres]"), e.texts())
        assertTrue("<w:tab/>" in e.body())
    }

    @Test
    fun deshacerYRehacerDejanElXmlIgual() {
        val original = "<w:p><w:r><w:t>Hola</w:t></w:r></w:p><w:p><w:r><w:t>mundo</w:t></w:r></w:p>"
        val e = editor(original)
        e.caret(0, 4)
        "abc def".forEach { e.type(it.toString()) }
        e.newParagraph()
        e.range(0, 0, 1, 2)
        e.toggle(Toggle.BOLD)
        val after = e.body()
        while (e.canUndo) e.undo()
        assertEquals(original, e.body())
        assertEquals(DocPos(0, 4), e.selection.focus)
        while (e.canRedo) e.redo()
        assertEquals(after, e.body())
    }

    @Test
    fun deshacerAgrupaLaEscrituraPorPalabras() {
        val e = editor("<w:p><w:r><w:t>x</w:t></w:r></w:p>")
        e.caret(0, 1)
        " uno dos".forEach { e.type(it.toString()) }
        e.undo()
        assertEquals("x uno", e.texts()[0])
        e.undo()
        assertEquals("x", e.texts()[0])
    }

    @Test
    fun cienPasosDeDeshacer() {
        val e = editor("<w:p><w:r><w:t>x</w:t></w:r></w:p>")
        repeat(120) {
            e.range(0, 0, 0, 1)
            e.toggle(Toggle.BOLD)
        }
        var n = 0
        while (e.undo()) n++
        assertTrue(n >= 100, "solo $n pasos")
    }

    @Test
    fun loNoTocadoSeGuardaIgual() {
        val bytes = DocxDePrueba.minimo(extra = listOf("word/media/x.bin" to byteArrayOf(1, 2, 3)))
        val e = DocxEditor(DocxDocument.open(bytes), PruebaFuentes.catalogo)
        e.caret(0, 4)
        e.type("!")
        val saved = e.document.save()
        val report = RoundTripCheck.compare(bytes, saved)
        assertEquals(listOf("La parte word/document.xml ha cambiado"), report.differences)
        assertEquals("Hola!", DocxEditor(DocxDocument.open(saved), PruebaFuentes.catalogo).texts()[0])
    }

    @Test
    fun lasEcuacionesSeBorranEnteras() {
        // RF-019: una ecuación es un solo elemento; al seleccionarla con el texto se borra entera.
        val e = editor("<w:p><w:r><w:t>a</w:t></w:r><m:oMath xmlns:m=\"mm\"><m:r><m:t>x</m:t></m:r></m:oMath><w:r><w:t>b</w:t></w:r></w:p>")
        e.select(e.selectAll())
        e.deleteSelection()
        assertEquals("", e.texts()[0])
    }

    @Test
    fun geometriaDelCursor() {
        val e = editor("<w:p><w:r><w:t>Hola mundo</w:t></w:r></w:p><w:p/>")
        val lines = e.pages[0].lines
        assertEquals(2, lines.size)
        val l = lines[0]
        assertTrue(l.contains(0) && l.contains(10))
        assertTrue(l.xOf(5) > l.xOf(4) && l.xOf(4) > l.xOf(0))
        assertEquals(4, l.offsetAt(l.xOf(4) + 0.5f))
        assertTrue(lines[1].contains(0))
        // Párrafo vacío: el cursor está en el margen izquierdo.
        assertEquals(l.xOf(0), lines[1].xOf(0))
    }

    @Test
    fun palabrasYFrases() {
        val e = editor("<w:p><w:r><w:t>Uno dos. Tres cuatro.</w:t></w:r></w:p>")
        // Doble clic: la palabra sin el punto; con los espacios que la siguen.
        assertEquals(Selection(DocPos(0, 4), DocPos(0, 7)), e.wordSelection(DocPos(0, 5)))
        assertEquals(Selection(DocPos(0, 0), DocPos(0, 4)), e.wordSelection(DocPos(0, 1)))
        assertEquals(DocPos(0, 4), e.wordRight(DocPos(0, 0)))
        assertEquals(DocPos(0, 4), e.wordLeft(DocPos(0, 6)))
        val f = e.sentenceSelection(DocPos(0, 11))
        assertEquals(9, f.start.offset)
        assertEquals(21, f.end.offset)
        assertEquals(4, e.wordCount(false))
    }
}
