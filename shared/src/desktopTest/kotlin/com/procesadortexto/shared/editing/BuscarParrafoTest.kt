package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Buscar y reemplazar (RF-013), cuadro Párrafo (RF-008) y copiar formato (RF-039). */
class BuscarParrafoTest {
    private fun doc(vararg paras: String): DocxEditor {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        paras.forEachIndexed { i, t ->
            if (i > 0) e.newParagraph()
            e.type(t)
        }
        return e
    }

    private fun DocxEditor.body(): String =
        document.mainDocument!!.root.toXmlString().substringAfter("<w:body>").substringBefore("<w:sectPr")

    private fun DocxEditor.text(i: Int) = source(i).text

    @Test
    fun buscarRespetaMayusculasYPalabrasCompletas() {
        val e = doc("El gato y los gatos.", "GATO grande")
        assertEquals(3, e.findAll("gato").size)
        assertEquals(1, e.findAll("gato", matchCase = true, wholeWord = true).size)
        assertEquals(2, e.findAll("gato", wholeWord = true).size)
        // Siguiente da la vuelta al final del documento.
        e.select(Selection(DocPos(1, 4)))
        assertEquals(DocPos(0, 3), e.findNext("gato")!!.start)
        assertEquals(DocPos(0, 14), e.findNext("gato")!!.start)
        assertEquals(DocPos(0, 3), e.findNext("gato", backward = true)!!.start)
    }

    @Test
    fun reemplazarTodoEsUnPasoDeDeshacerYConservaFormato() {
        val e = doc("uno dos uno", "tres uno")
        // "uno" del principio en negrita: el reemplazo hereda la negrita.
        e.select(Selection(DocPos(0, 0), DocPos(0, 3)))
        e.toggle(Toggle.BOLD)
        assertEquals(3, e.replaceAll("uno", "UNO"))
        assertEquals("UNO dos UNO", e.text(0))
        assertEquals("tres UNO", e.text(1))
        assertTrue(e.body().contains("<w:b/><w:bCs/></w:rPr><w:t>UNO</w:t>"), e.body())
        assertTrue(e.undo())
        assertEquals("uno dos uno", e.text(0))
        assertEquals("tres uno", e.text(1))
    }

    @Test
    fun reemplazarUnaYPasarALaSiguiente() {
        val e = doc("a-b a-b")
        e.select(Selection(DocPos(0, 0)))
        assertFalse(e.replaceCurrent("a-b", "x"))   // primero solo la busca
        assertEquals(Selection(DocPos(0, 0), DocPos(0, 3)), e.selection)
        assertTrue(e.replaceCurrent("a-b", "x"))
        assertEquals("x a-b", e.text(0))
        assertEquals(Selection(DocPos(0, 2), DocPos(0, 5)), e.selection)
        // Reemplazar por vacío borra.
        assertTrue(e.replaceCurrent("a-b", ""))
        assertEquals("x ", e.text(0))
    }

    @Test
    fun cuadroParrafoEscribeElXmlDeWord() {
        val e = doc("Texto del párrafo")
        assertTrue(
            e.applyParagraphFormat(
                DocxEditor.ParagraphFormat(
                    alignment = ParagraphAlign.CENTER, left = 72f / 2.54f, firstLine = -36f / 2.54f,
                    before = 12f, after = 6f, lineRule = "auto", lineValue = 1.5f,
                ),
            ),
        )
        val ppr = e.body().substringBefore("<w:r>")
        assertTrue("<w:spacing" in ppr && "w:before=\"240\"" in ppr && "w:after=\"120\"" in ppr, ppr)
        assertTrue("w:line=\"360\"" in ppr && "w:lineRule=\"auto\"" in ppr, ppr)
        assertTrue("<w:ind w:left=\"567\" w:hanging=\"283\"/>" in ppr, ppr)
        assertTrue("<w:jc w:val=\"center\"/>" in ppr, ppr)
        // El orden de pPr es el del esquema: spacing, ind, jc.
        assertTrue(ppr.indexOf("w:spacing") < ppr.indexOf("w:ind") && ppr.indexOf("w:ind") < ppr.indexOf("w:jc"), ppr)
        val f = e.currentParagraphFormat()!!
        assertEquals(12f, f.before!!, 0.01f)
        assertEquals(1.5f, f.lineValue!!, 0.01f)
        // Exacto en twips.
        e.applyParagraphFormat(DocxEditor.ParagraphFormat(lineRule = "exact", lineValue = 18f))
        assertTrue("w:line=\"360\" w:lineRule=\"exact\"" in e.body(), e.body())
        // Todo en un paso de deshacer.
        e.undo(); e.undo()
        assertFalse("<w:pPr>" in e.body(), e.body())
    }

    @Test
    fun copiarYPegarFormato() {
        val e = doc("origen", "destino")
        e.select(Selection(DocPos(0, 0), DocPos(0, 6)))
        e.toggle(Toggle.ITALIC)
        e.align(ParagraphAlign.RIGHT)
        // Cursor dentro de "origen": copia carácter y párrafo.
        e.select(Selection(DocPos(0, 3)))
        assertTrue(e.copyFormat())
        assertTrue(e.hasCopiedFormat)
        // Pegar con el cursor en "destino" afecta a la palabra y al párrafo.
        e.select(Selection(DocPos(1, 2)))
        assertTrue(e.pasteFormat())
        val p1 = e.body().substringAfter("</w:p>")
        assertTrue("<w:jc w:val=\"right\"/>" in p1 && "<w:i/>" in p1, p1)
        assertTrue(e.undo())
        val after = e.body().substringAfter("</w:p>")
        assertFalse("<w:i/>" in after || "w:jc" in after, after)
    }
}
