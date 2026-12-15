package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** RF-043: actualizar títulos y referencias (F9), cambiar el nombre de un rótulo, Ctrl+clic y título entre imágenes. */
class ActualizarCamposTest {
    private fun blank() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
    private fun DocxEditor.texts() = paragraphs.map { it.source!!.text }
    private fun png(w: Int, h: Int): ByteArray {
        val out = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "png", out)
        return out.toByteArray()
    }

    /** "A", título 1, "B", título 2, "Ver " + referencia a la ilustración 2. */
    private fun conDosTitulos(): DocxEditor {
        val e = blank()
        e.type("A\nB\nVer ")
        e.select(Selection(DocPos(0, 1)))
        e.insertCaption("Ilustración", " uno", above = false)
        e.select(Selection(DocPos(2, 1)))
        e.insertCaption("Ilustración", " dos", above = false)
        assertEquals(listOf("A", "Ilustración 1 uno", "B", "Ilustración 2 dos", "Ver "), e.texts())
        val target = e.crossRefTargets("Ilustración")[1]
        e.select(Selection(DocPos(4, 4)))
        e.insertCrossReference("Ilustración", target, DocxEditor.RefContent.LABEL_NUMBER)
        assertEquals("Ver Ilustración 2", e.texts()[4])
        return e
    }

    @Test
    fun borrarUnaFiguraYActualizarRenumeraTitulosYReferencias() {
        val e = conDosTitulos()
        // Se borra la primera figura con su título.
        e.select(Selection(DocPos(0, 0), DocPos(2, 0)))
        assertTrue(e.deleteSelection())
        assertEquals(listOf("B", "Ilustración 2 dos", "Ver Ilustración 2"), e.texts())
        assertTrue(e.updateFields())
        assertEquals(listOf("B", "Ilustración 1 dos", "Ver Ilustración 1"), e.texts())
        // Ya al día: no cambia nada.
        assertFalse(e.updateFields())
        // Deshacer devuelve los números de antes en un solo paso.
        e.undo()
        assertEquals(listOf("B", "Ilustración 2 dos", "Ver Ilustración 2"), e.texts())
    }

    @Test
    fun referenciaSinOrigenDaElErrorDeWord() {
        val e = conDosTitulos()
        e.select(Selection(DocPos(2, 0), DocPos(4, 0)))
        e.deleteSelection()
        e.updateFields()
        assertTrue(e.texts().last().startsWith("Ver ¡Error! No se encuentra el origen de la referencia."), e.texts().last())
    }

    @Test
    fun cambiarNombreDelRotuloEnTodoElDocumento() {
        val e = conDosTitulos()
        assertTrue(e.renameCaptionLabel("Ilustración", "Figura"))
        assertEquals(listOf("A", "Figura 1 uno", "B", "Figura 2 dos", "Ver Figura 2"), e.texts())
        assertTrue(" SEQ Figura \\* ARABIC " in e.document.mainDocument!!.root.toXmlString())
        assertTrue("Figura" in e.captionLabels())
        e.select(Selection(DocPos(4, 0)))
        assertEquals(3, e.nextCaptionNumber("Figura"))
        // Un nombre con espacios no vale para el campo SEQ.
        assertFalse(e.renameCaptionLabel("Figura", "Mi figura"))
        e.undo()
        assertEquals(listOf("A", "Ilustración 1 uno", "B", "Ilustración 2 dos", "Ver Ilustración 2"), e.texts())
    }

    @Test
    fun ctrlClicEnLaReferenciaDaElMarcador() {
        val e = conDosTitulos()
        val name = e.fieldBookmarkAt(DocPos(4, 8))
        assertTrue(name != null && name.startsWith("_Ref"), name.toString())
        assertTrue(e.inUpdatableField(DocPos(4, 8)))
        assertNull(e.fieldBookmarkAt(DocPos(4, 1)))
        assertFalse(e.inUpdatableField(DocPos(4, 1)))
        // El marcador lleva al título 2.
        assertEquals(3, e.bookmarkPosition(name!!)!!.paragraph)
    }

    @Test
    fun tituloEntreDosImagenesDelMismoParrafo() {
        val e = blank()
        e.insertImage(png(40, 30))
        e.insertImage(png(40, 30))
        assertEquals("￼￼", e.texts()[0])
        e.select(Selection(DocPos(0, 0), DocPos(0, 1)))
        assertTrue(e.insertCaption("Ilustración", "", above = false))
        assertEquals(listOf("￼", "Ilustración 1", "￼"), e.texts())
        // Con salto de línea entre ellas, el salto sobra.
        val f = blank()
        f.insertImage(png(40, 30))
        f.insertLineBreak()
        f.insertImage(png(40, 30))
        f.select(Selection(DocPos(0, 2), DocPos(0, 3)))
        assertTrue(f.insertCaption("Ilustración", "", above = true))
        assertEquals(listOf("￼", "Ilustración 1", "￼"), f.texts())
    }
}
