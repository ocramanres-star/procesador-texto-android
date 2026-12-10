package com.procesadortexto.shared.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Barra de ecuación (RF-019, RF-020): atajos al escribir, vista previa en el documento, Aceptar y Cancelar. */
@OptIn(ExperimentalTestApi::class)
class EditorEcuacionesTest {
    private object SinArchivos : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private fun estado(): AppState {
        val state = AppState(SinArchivos, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        state.doc = OpenDocument("prueba.docx", null, DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo), null, emptyList())
        return state
    }

    private fun AppState.body() = editor!!.document.mainDocument!!.root.toXmlString()

    @Test
    fun escribirConAtajosVerLaVistaPreviaYAceptar() = runComposeUiTest {
        val state = estado()
        val depth = state.editor!!.undoDepth
        state.openEquation()
        assertNotNull(state.equationEdit)
        setContent { EquationBar(state) }
        waitForIdle()
        // Letra a letra, como en el teclado: "\alpha" + espacio se convierte en α.
        for (c in "x^2+\\alpha ") onNode(hasSetTextAction()).performTextInput(c.toString())
        mainClock.advanceTimeBy(500)
        waitForIdle()
        assertEquals("x^2+α", state.equationText)
        // Vista previa: la ecuación ya está en el documento.
        assertTrue("<m:sSup>" in state.body() && "α" in state.body(), state.body())
        onNodeWithText("Aceptar").performClick()
        waitForIdle()
        assertNull(state.equationEdit)
        assertTrue("<m:oMathPara>" in state.body(), "en un párrafo vacío va en su propia línea")
        assertEquals(depth + 1, state.editor!!.undoDepth, "un solo paso de deshacer")
    }

    @Test
    fun cancelarDejaLaEcuacionComoEstaba() = runComposeUiTest {
        val state = estado()
        state.openEquation("a/b")
        setContent { EquationBar(state) }
        mainClock.advanceTimeBy(500)
        waitForIdle()
        onNodeWithText("Aceptar").performClick()
        waitForIdle()
        val before = state.body()
        assertTrue("<m:f>" in before, before)
        // Abrir la misma ecuación (seleccionada), cambiarla y cancelar.
        state.editor!!.select(state.editor!!.equationSelection(0, 0)!!)
        state.openEquation()
        assertEquals("a/b", state.equationText)
        onNode(hasSetTextAction()).performTextInput("+c")
        mainClock.advanceTimeBy(500)
        waitForIdle()
        assertTrue(state.body() != before)
        onNodeWithText("Cancelar").performClick()
        waitForIdle()
        assertEquals(before, state.body())
    }

    @Test
    fun seEscribeEnElPropioDocumento() = runComposeUiTest {
        val state = estado()
        state.openEquation()
        setContent { EquationBar(state) }
        // Lo que llega al documento (teclado en pantalla o físico) entra en la ecuación, como en Word.
        for (c in "x^2+\\alpha ") state.softKeyboard.commitText(c.toString())
        assertEquals("x^2+α", state.equationText)
        state.softKeyboard.deleteBefore(1)
        assertEquals("x^2+", state.equationText)
        mainClock.advanceTimeBy(500)
        waitForIdle()
        assertTrue("<m:sSup>" in state.body(), state.body())
        assertNotNull(state.editingEquationFrame())
        state.softKeyboard.enter()
        assertNull(state.equationEdit)
        assertTrue("<m:oMathPara>" in state.body())
    }

    @Test
    fun verTodosLosAtajosNoCierraElDocumento() {
        val state = estado()
        val doc = state.doc
        state.run("referenciaEcuaciones")
        assertTrue(state.equationShortcutsOpen)
        assertTrue(doc === state.doc)
    }
}
