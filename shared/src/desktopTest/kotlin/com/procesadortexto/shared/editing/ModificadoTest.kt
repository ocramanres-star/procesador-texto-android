package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** RF-044: el • de la pestaña desaparece al deshacer hasta lo guardado, como en Word. */
class ModificadoTest {
    @Test
    fun deshacerHastaLoGuardado() {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        assertFalse(e.modified)
        e.type("Hola")
        assertTrue(e.modified)
        e.undo()
        assertFalse(e.modified)
        e.redo()
        assertTrue(e.modified)
        e.modified = false // guardado
        e.type(" mundo")
        assertTrue(e.modified)
        e.undo()
        assertFalse(e.modified, "vuelve a lo guardado: «Hola»")
        e.undo()
        assertTrue(e.modified)
        e.modified = true // documento recuperado
        e.redo()
        assertTrue(e.modified)
    }
}
