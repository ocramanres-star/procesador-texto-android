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

    /** Revisión 2 de la 0.29.0: borrar el texto de un título no deja un campo SEQ fantasma. */
    @Test
    fun borrarElTextoDeUnTituloNoDejaCampoFantasma() {
        val e = blank()
        e.type("A\nB\nVer ")
        e.select(Selection(DocPos(0, 1))); e.insertCaption("Ilustración", " uno", above = false)
        e.select(Selection(DocPos(2, 1))); e.insertCaption("Ilustración", " dos", above = false)
        val p = e.paragraphs.size - 1
        e.select(Selection(DocPos(p, e.paragraphLength(p))))
        e.insertCrossReference("Ilustración", e.crossRefTargets("Ilustración")[1], DocxEditor.RefContent.LABEL_NUMBER)
        assertEquals("Ver Ilustración 2", e.texts().last())
        // Borra todo el texto del primer título (queda el párrafo vacío).
        e.select(Selection(DocPos(1, 0), DocPos(1, e.paragraphLength(1)))); e.deleteSelection()
        assertEquals("", e.texts()[1])
        assertEquals(1, Regex("SEQ Ilustración").findAll(e.body()).count())
        assertEquals(listOf("Ilustración 2 dos"), e.crossRefTargets("Ilustración").map { it.text })
        assertTrue(e.updateFields())
        assertEquals("Ilustración 1 dos", e.texts()[3])
        assertEquals("Ver Ilustración 1", e.texts().last())
        // Y borrar un título entero (párrafo incluido) también renumera.
        e.undo(); e.undo()
        e.select(Selection(DocPos(1, 0), DocPos(2, 0))); e.deleteSelection()
        e.updateFields()
        assertEquals(listOf("A", "B", "Ilustración 1 dos", "Ver Ilustración 1"), e.texts())
    }

    /** Revisión 6 de la 0.29.0: cambiar el rótulo no borra el texto que versiones anteriores dejaron dentro del campo. */
    @Test
    fun cambiarRotuloConservaTextoDentroDelCampo() {
        val e = blank()
        e.type("A\nVer ")
        e.select(Selection(DocPos(0, 1))); e.insertCaption("Ilustración", "", above = false)
        e.select(Selection(DocPos(2, 4)))
        e.insertCrossReference("Ilustración", e.crossRefTargets("Ilustración")[0], DocxEditor.RefContent.LABEL_NUMBER)
        // Como lo escribía la 0.28.0: " Gráfico" dentro del resultado del campo SEQ.
        val root = e.document.mainDocument!!.root
        val one = root.descendantsAndSelf().first { it.localName == "t" && OoxmlEdit.textOf(it) == "1" }
        OoxmlEdit.setText(one, "1 Gráfico")
        assertTrue(e.renameCaptionLabel("Ilustración", "Figura"))
        assertEquals("Figura 1 Gráfico", e.texts()[1])
        assertEquals("Ver Figura 1", e.texts()[2])
        assertEquals(listOf("Figura 1 Gráfico"), e.crossRefTargets("Figura").map { it.text })
    }
}
