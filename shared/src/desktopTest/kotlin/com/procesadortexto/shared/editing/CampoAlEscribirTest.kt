package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.test.Test
import kotlin.test.assertEquals

/** RF-043: lo escrito detrás de una referencia cruzada queda fuera del campo y sobrevive al cambiar el rótulo. */
class CampoAlEscribirTest {
    @Test
    fun escribirTrasReferenciasYRenombrarRotulo() {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.type("A\nB\nVer ")
        e.select(Selection(DocPos(0, 1)))
        e.insertCaption("Ilustración", " uno", above = false)
        e.select(Selection(DocPos(2, 1)))
        e.insertCaption("Ilustración", " dos", above = false)
        val p = e.paragraphs.size - 1
        for (c in DocxEditor.RefContent.entries) for (t in e.crossRefTargets("Ilustración")) {
            e.select(Selection(DocPos(p, e.paragraphLength(p))))
            e.insertCrossReference("Ilustración", t, c)
            e.type(", ")
        }
        e.renameCaptionLabel("Ilustración", "Figura")
        assertEquals("Ver Figura 1 uno, Figura 2 dos, Figura 1, Figura 2, 1, 1, ", e.paragraphs[p].source!!.text)
        e.undo()
        assertEquals("Ver Ilustración 1 uno, Ilustración 2 dos, Ilustración 1, Ilustración 2, 1, 1, ", e.paragraphs[p].source!!.text)
    }

    @Test
    fun escribirTrasElNumeroDelTitulo() {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.type("A")
        e.insertCaption("Tabla", "", above = false)
        e.type(": datos")
        e.select(Selection(DocPos(0, 0)))
        e.insertCaption("Tabla", "", above = true)
        assertEquals("Tabla 2: datos", e.paragraphs[2].source!!.text)
    }
}
