package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.Alignment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Ajustes de títulos tras la 0.32.0 (RF-043, Ocram 2026-12-18). */
class TituloFormatoTest {
    private fun blank() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
    private fun DocxEditor.texts() = paragraphs.map { it.source!!.text }

    @Test
    fun hayUnEspacioEntreElRotuloYElTexto() {
        assertEquals(" Gato", DocxEditor.captionTail("Gato"))
        assertEquals(" Gato", DocxEditor.captionTail(" Gato"))
        assertEquals(": Gato", DocxEditor.captionTail(": Gato"))
        assertEquals(". Gato", DocxEditor.captionTail(". Gato"))
        assertEquals("", DocxEditor.captionTail(""))
        val e = blank()
        e.type("Figura")
        assertTrue(e.insertCaption("Ilustración", "Gato", above = false))
        assertEquals("Ilustración 1 Gato", e.texts()[1])
    }

    @Test
    fun estiloYAlineacionEnTodosLosTitulosDelRotulo() {
        val e = blank()
        e.type("Uno\nDos\nTres")
        e.select(Selection(DocPos(0, 1))); e.insertCaption("Ilustración", "uno", above = false)
        e.select(Selection(DocPos(2, 1))); e.insertCaption("Ilustración", "dos", above = false)
        e.select(Selection(DocPos(4, 1))); e.insertCaption("Tabla", "tres", above = false)
        val c = e.captions().first()
        assertEquals("left", e.captionFormat(c)!!.second)
        val normal = e.styleList().first { !it.character && it.wordName.equals("Normal", ignoreCase = true) }
        assertTrue(e.editCaption(c, "Ilustración", " uno", styleId = normal.id, align = "center"))
        val caps = e.captions()
        // Los dos de Ilustración cambian; el de Tabla no.
        for (k in listOf(0, 1)) {
            val p = e.paragraphs[caps[k].paragraph]
            assertEquals(Alignment.CENTER, p.props.alignment)
            assertEquals(normal.id, p.props.styleId)
        }
        assertEquals(Alignment.LEFT, e.paragraphs[caps[2].paragraph].props.alignment)
        assertTrue("<w:jc w:val=\"center\"/>" in e.document.mainDocument!!.root.toXmlString())
        // Un solo paso de deshacer.
        e.undo()
        assertEquals(Alignment.LEFT, e.paragraphs[e.captions()[1].paragraph].props.alignment)
    }
}
