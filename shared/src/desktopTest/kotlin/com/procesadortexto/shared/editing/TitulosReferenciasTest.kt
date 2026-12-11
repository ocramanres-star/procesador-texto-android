package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.DocxModelReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pies de figura y tabla numerados y referencias cruzadas (RF-043), con campos nativos de Word. */
class TitulosReferenciasTest {
    private fun blank() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
    private fun DocxEditor.body() = document.mainDocument!!.root.toXmlString()
    private fun DocxEditor.texts() = paragraphs.map { it.source!!.text }

    @Test
    fun titulosNumeradosConCampoSeq() {
        val e = blank()
        e.type("Primera figura\nSegunda figura")
        e.select(Selection(DocPos(1, 3)))
        assertTrue(e.insertCaption("Ilustración", ": segunda", above = false))
        assertEquals(listOf("Primera figura", "Segunda figura", "Ilustración 1: segunda"), e.texts())
        // Un título antes renumera los siguientes, como Word al actualizar los campos.
        e.select(Selection(DocPos(0, 0)))
        assertEquals(1, e.nextCaptionNumber("Ilustración"))
        assertTrue(e.insertCaption("Ilustración", "", above = false))
        assertEquals(listOf("Primera figura", "Ilustración 1", "Segunda figura", "Ilustración 2: segunda"), e.texts())
        // Rótulos distintos se cuentan aparte.
        e.select(Selection(DocPos(3, 0)))
        e.insertCaption("Tabla", "", above = true)
        assertTrue(e.texts().contains("Tabla 1"))
        val xml = e.body()
        assertTrue("<w:instrText xml:space=\"preserve\"> SEQ Ilustración \\* ARABIC </w:instrText>" in xml || " SEQ Ilustración \\* ARABIC " in xml, xml)
        assertTrue("caption" in e.document.pkg.part("/word/styles.xml")!!.xml!!.toXmlString())
        // Estilo Descripción en el párrafo del título.
        assertEquals("caption", e.styleList().first { it.id == e.paragraphs[1].props.styleId }.wordName)
        // Deshacer quita el título y vuelve a numerar como estaba.
        e.undo()
        e.undo()
        assertEquals(listOf("Primera figura", "Segunda figura", "Ilustración 1: segunda"), e.texts())
    }

    @Test
    fun referenciaCruzadaAlRotuloYNumero() {
        val e = blank()
        e.type("Figura\nTexto: ")
        e.select(Selection(DocPos(0, 6)))
        e.insertCaption("Ilustración", " Gráfico", above = false)
        val targets = e.crossRefTargets("Ilustración")
        assertEquals(listOf("Ilustración 1 Gráfico"), targets.map { it.text })
        e.select(Selection(DocPos(2, 7)))
        assertTrue(e.insertCrossReference("Ilustración", targets[0], DocxEditor.RefContent.LABEL_NUMBER))
        assertEquals("Texto: Ilustración 1", e.texts()[2])
        assertEquals(DocPos(2, 20), e.selection.focus)
        val xml = e.body()
        val name = Regex("w:name=\"(_Ref\\d+)\"").find(xml)!!.groupValues[1]
        assertTrue(" REF $name \\h " in xml, xml)
        // El marcador abarca solo "Ilustración 1": termina justo tras el campo SEQ.
        val caption = xml.substringAfter("<w:bookmarkStart").substringBefore("</w:p>")
        assertTrue(caption.substringBefore("<w:bookmarkEnd").contains("w:fldCharType=\"end\""))
        assertTrue(caption.substringAfter("<w:bookmarkEnd").contains("Gráfico"))
        // Página y título completo.
        e.insertCrossReference("Ilustración", targets[0], DocxEditor.RefContent.PAGE)
        assertTrue(e.texts()[2].endsWith("Ilustración 11"))
        assertTrue(" PAGEREF $name \\h " in e.body() || " PAGEREF " in e.body())
        // El documento se puede volver a abrir y se ve igual.
        val again = DocxModelReader.read(DocxDocument.open(e.document.save()))
        assertTrue(again.blocks.isNotEmpty())
    }

    @Test
    fun referenciaCruzadaAUnTitulo() {
        val e = blank()
        e.type("Introducción\nVer ")
        e.select(Selection(DocPos(0, 0)))
        e.applyStyle("heading 1")
        val t = e.crossRefTargets(DocxEditor.HEADING_KIND)
        assertEquals("Introducción", t.single().text)
        e.select(Selection(DocPos(1, 4)))
        e.insertCrossReference(DocxEditor.HEADING_KIND, t[0], DocxEditor.RefContent.TEXT)
        assertEquals("Ver Introducción", e.texts()[1])
    }
}
