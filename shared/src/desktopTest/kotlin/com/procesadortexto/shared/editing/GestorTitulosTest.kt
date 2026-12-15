package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** RF-043 (Ocram, 2026-12-14): modificar títulos y referencias, gestores y errores de Actualizar campos. */
class GestorTitulosTest {
    private fun DocxEditor.texts() = paragraphs.map { it.source!!.text }

    /** A, [Ilustración 1 uno], B, [Ilustración 2 dos], "Ver Ilustración 2" (rótulo y número), "Y Ilustración 1 uno" (texto). */
    private fun doc(): DocxEditor {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.type("A\nB\nVer \nY ")
        e.select(Selection(DocPos(0, 1))); e.insertCaption("Ilustración", " uno", above = false)
        e.select(Selection(DocPos(2, 1))); e.insertCaption("Ilustración", " dos", above = false)
        e.select(Selection(DocPos(4, 4)))
        e.insertCrossReference("Ilustración", e.crossRefTargets("Ilustración")[1], DocxEditor.RefContent.LABEL_NUMBER)
        e.select(Selection(DocPos(5, 2)))
        e.insertCrossReference("Ilustración", e.crossRefTargets("Ilustración")[0], DocxEditor.RefContent.TEXT)
        assertEquals(listOf("A", "Ilustración 1 uno", "B", "Ilustración 2 dos", "Ver Ilustración 2", "Y Ilustración 1 uno"), e.texts())
        return e
    }

    @Test
    fun listasDeTitulosYReferencias() {
        val e = doc()
        val c = e.captions()
        assertEquals(listOf("Ilustración 1 uno", "Ilustración 2 dos"), c.map { it.display })
        assertEquals(listOf(1, 3), c.map { it.paragraph })
        val r = e.crossReferences()
        assertEquals(listOf("Ilustración 2", "Ilustración 1 uno"), r.map { it.shown })
        assertEquals(listOf(DocxEditor.RefContent.LABEL_NUMBER, DocxEditor.RefContent.TEXT), r.map { it.content })
        assertEquals(listOf(3, 1), r.map { it.targetParagraph })
        assertEquals("Ilustración", r[0].targetKind)
        // Clic derecho: en el título y en la referencia.
        assertNotNull(e.captionAt(DocPos(1, 5)))
        assertNull(e.captionAt(DocPos(0, 0)))
        assertEquals(r[0], e.crossRefAt(DocPos(4, 6)))
        assertNull(e.crossRefAt(DocPos(4, 1)))
        assertTrue(e.fieldProblems().isEmpty())
    }

    @Test
    fun modificarTituloActualizaReferencias() {
        val e = doc()
        assertTrue(e.editCaption(e.captions()[0], "Ilustración", " primera"))
        assertEquals("Ilustración 1 primera", e.texts()[1])
        assertEquals("Y Ilustración 1 primera", e.texts()[5])
        // Cambiar el rótulo de un solo título: Tabla 1, y la otra ilustración pasa a ser la 1.
        assertTrue(e.editCaption(e.captions()[0], "Tabla", " primera"))
        assertEquals("Tabla 1 primera", e.texts()[1])
        assertEquals("Ilustración 1 dos", e.texts()[3])
        assertEquals("Ver Ilustración 1", e.texts()[4])
        assertEquals("Y Tabla 1 primera", e.texts()[5])
        // Se deshace de una vez cada modificación.
        e.undo()
        assertEquals("Ilustración 1 primera", e.texts()[1])
        e.undo()
        assertEquals("Ilustración 1 uno", e.texts()[1])
    }

    @Test
    fun modificarYEliminarReferencia() {
        val e = doc()
        val r = e.crossReferences()[0]
        val t = e.crossRefTargets("Ilustración")[0]
        assertTrue(e.replaceCrossReference(r, "Ilustración", t, DocxEditor.RefContent.TEXT))
        assertEquals("Ver Ilustración 1 uno", e.texts()[4])
        assertEquals(2, e.crossReferences().size)
        assertTrue(e.deleteCrossReference(e.crossReferences()[0]))
        assertEquals("Ver ", e.texts()[4])
        assertEquals(1, e.crossReferences().size)
        e.undo()
        assertEquals("Ver Ilustración 1 uno", e.texts()[4])
    }

    @Test
    fun eliminarTituloYErroresConVinculo() {
        val e = doc()
        assertTrue(e.deleteCaption(e.captions()[1]))
        assertEquals(listOf("A", "Ilustración 1 uno", "B", "Ver ¡Error! No se encuentra el origen de la referencia.", "Y Ilustración 1 uno"), e.texts())
        val problems = e.fieldProblems()
        assertEquals(1, problems.size)
        assertEquals(3, problems[0].paragraph)
        assertEquals(4, problems[0].offset)
        assertTrue(e.crossReferences()[0].broken)
    }

    /** Revisión 8 de la 0.30.0: borrar el título a mano deja la referencia con el error, en rojo y negrita. */
    @Test
    fun borrarTituloAManoDejaErrorEnRojo() {
        val e = doc()
        // Se borra todo el párrafo del título 2 (su marcador se queda, vacío).
        e.select(Selection(DocPos(3, 0), DocPos(3, e.paragraphLength(3)))); e.deleteSelection()
        e.updateFields()
        assertEquals("Ver " + DocxEditor.REF_ERROR, e.texts()[4])
        val xml = e.document.mainDocument!!.root.toXmlString()
        val run = xml.substringBefore(DocxEditor.REF_ERROR).substringAfterLast("<w:r>")
        assertTrue("<w:b/>" in run && "FF0000" in run, run)
        assertTrue(e.crossReferences()[0].broken)
        assertEquals(1, e.fieldProblems().count { it.paragraph == 4 })
        // Al apuntarla a otro título vuelve a su formato.
        e.replaceCrossReference(e.crossReferences()[0], "Ilustración", e.crossRefTargets("Ilustración")[0], DocxEditor.RefContent.LABEL_NUMBER)
        assertEquals("Ver Ilustración 1", e.texts()[4])
        val after = e.document.mainDocument!!.root.toXmlString()
        assertTrue("FF0000" !in after, after)
    }
}
