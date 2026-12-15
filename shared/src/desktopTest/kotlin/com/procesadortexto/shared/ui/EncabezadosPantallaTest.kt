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
import com.procesadortexto.shared.math.LinearMath
import com.procesadortexto.shared.math.MathEquation
import com.procesadortexto.shared.math.MathLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertNull

/** Encabezados y pies con el ratón y la cinta (RF-033): doble clic para entrar y salir, Esc y comandos. */
class EncabezadosPantallaTest {
    private object SinArchivos : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private fun estado(): AppState {
        val state = AppState(SinArchivos, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        state.loadConfig()
        state.doc = OpenDocument("prueba.docx", null, DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo), null, emptyList())
        return state
    }

    private fun AppState.write(text: String) {
        for (c in text) softKeyboard.commitText(c.toString())
    }

    private fun press(y: Float, clicks: Int) = PagePointer(0, 100f, y, PagePointer.Kind.PRESS, clicks, shift = false, ctrl = false, gapPt = 10f)

    @Test
    fun dobleClicEnElMargenSuperiorAbreElEncabezado() {
        val s = estado()
        s.write("Cuerpo")
        s.onPointer(press(20f, 1))
        assertNull(s.editor!!.story)
        s.onPointer(press(20f, 2))
        assertEquals(true, s.editor!!.storyIsHeader)
        s.write("Arriba")
        assertEquals("Arriba", s.editor!!.source(0).text)
        // Un clic en el cuerpo no hace nada; doble clic vuelve a él.
        s.onPointer(press(300f, 1))
        assertEquals(true, s.editor!!.storyIsHeader)
        s.onPointer(press(300f, 2))
        assertNull(s.editor!!.story)
        assertEquals("Cuerpo", s.editor!!.source(0).text)
    }

    @Test
    fun escCierraYLosComandosAbrenElPie() {
        val s = estado()
        s.run("piePagina")
        assertEquals(false, s.editor!!.storyIsHeader)
        assertTrue(s.handlers["cerrarEncabezado"]!!.enabled())
        s.run("cerrarEncabezado")
        assertNull(s.editor!!.story)
        // Esc (o Atrás en Android) dentro del encabezado vuelve al texto y no pide salir de la app.
        s.run("encabezado")
        s.onBack()
        assertNull(s.editor!!.story)
        assertTrue(!s.confirmExit)
        assertTrue(!s.handlers["primeraPaginaDiferente"]!!.enabled())
    }
}
