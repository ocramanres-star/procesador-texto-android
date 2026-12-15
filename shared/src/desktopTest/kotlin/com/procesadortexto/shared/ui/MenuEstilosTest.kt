package com.procesadortexto.shared.ui

import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocPos
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.editing.Selection
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Menú Estilos de la cinta (RF-009, RF-062): los estilos de carácter salen al final, tras una línea. */
class MenuEstilosTest {
    private object SinArchivos : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    @Test
    fun estilosDeCaracterAlFinalTrasUnaLinea() {
        val state = AppState(SinArchivos, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        state.loadConfig()
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        state.doc = OpenDocument("prueba.docx", null, e, null, emptyList())
        e.type("Hola mundo")
        val id = e.saveStyle(null, e.newStyleForm(character = true).copy(name = "Rojo", color = "FF0000"))!!
        val menu = state.handlers["estilos"]!!.menu!!()
        val k = menu.indexOfFirst { it.label == "Rojo" }
        assertTrue(k > 0, menu.map { it.label }.toString())
        assertTrue(menu[k].separatorBefore || menu.subList(0, k).any { it.separatorBefore })
        assertEquals(1, menu.count { it.separatorBefore })
        // Los de párrafo van antes de la línea.
        assertTrue(menu.subList(0, menu.indexOfFirst { it.separatorBefore }).any { it.label == "Normal" })
        // Elegirlo lo aplica a la palabra del cursor, y luego sale marcado.
        e.select(Selection(DocPos(0, 2)))
        menu[k].action()
        assertTrue("<w:rStyle w:val=\"$id\"/>" in e.document.mainDocument!!.root.toXmlString())
        assertTrue(state.handlers["estilos"]!!.menu!!().first { it.label == "Rojo" }.checked)
    }

    @Test
    fun nombreRepetidoPreguntaSiSobrescribir() {
        val state = AppState(SinArchivos, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        state.loadConfig()
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        state.doc = OpenDocument("prueba.docx", null, e, null, emptyList())
        e.type("Hola")
        val id = e.saveStyle(null, e.newStyleForm().copy(name = "Mío", sizePt = 15f))!!
        state.newStyle()
        val form = state.styleEdit!!.form.copy(name = "mío", sizePt = 22f)
        // Nombre repetido: no se guarda todavía; se pregunta.
        assertTrue(!state.acceptStyle(form, false))
        assertEquals("Mío", state.styleOverwrite!!.existing.name)
        // Cancelar vuelve al cuadro del estilo, sin cambios.
        state.cancelOverwrite()
        assertTrue(state.styleEdit != null)
        assertEquals(15f, e.styleForm(id)!!.sizePt)
        // Sobrescribir guarda el formato en el estilo que ya existía (no crea otro).
        state.acceptStyle(form, false)
        state.overwriteStyle()
        assertEquals(null, state.styleEdit)
        assertEquals(22f, e.styleForm(id)!!.sizePt)
        assertEquals(1, e.styleList().count { it.name.equals("Mío", ignoreCase = true) })
    }

    @Test
    fun sobrescribirConOtroTipoBorraElAnteriorYCreaElNuevo() {
        val state = AppState(SinArchivos, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        state.loadConfig()
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        state.doc = OpenDocument("prueba.docx", null, e, null, emptyList())
        e.type("Hola")
        val old = e.saveStyle(null, e.newStyleForm().copy(name = "Mío", sizePt = 15f))!!
        e.applyStyleById(old)
        state.newStyle()
        val form = state.styleEdit!!.form.copy(name = "Mío", character = true, color = "FF0000")
        assertTrue(!state.acceptStyle(form, false))
        state.overwriteStyle()
        val mine = e.styleList().filter { it.name.equals("Mío", ignoreCase = true) }
        assertEquals(1, mine.size)
        assertTrue(mine.single().character)
        // El párrafo que usaba el anterior pasa a Normal.
        assertTrue("w:pStyle w:val=\"$old\"" !in e.document.mainDocument!!.root.toXmlString())
        // Un solo Ctrl+Z lo devuelve todo.
        e.undo()
        assertEquals(false, e.styleList().single { it.name == "Mío" }.character)
        assertTrue("w:pStyle w:val=\"$old\"" in e.document.mainDocument!!.root.toXmlString())
    }
}
