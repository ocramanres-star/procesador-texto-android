package com.procesadortexto.shared.ui

import androidx.compose.ui.test.*
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.editing.DocPos
import com.procesadortexto.shared.editing.Selection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
/** RF-043, revisión 6 de la 0.29.0: Cambiar nombre… del cuadro Título renombra el rótulo sin perder títulos ni referencias. */
class RotuloEnElCuadroTest {
    private class Archivos : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }
    @Test
    fun cambiarNombreDesdeElCuadro() = runComposeUiTest {
        val w = AppState(Archivos(), MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined)).also { it.loadConfig(); InstanceRegistry.register(it) {} }
        try {
            w.newDocument()
            val end = System.currentTimeMillis() + 10000
            while (w.doc == null && System.currentTimeMillis() < end) Thread.sleep(20)
            val e = w.editor!!
            e.type("A\nVer ")
            e.select(Selection(DocPos(0, 1))); w.insertCaption("Ilustración", " uno", false)
            val p = e.paragraphs.size - 1
            e.select(Selection(DocPos(p, e.paragraphLength(p))))
            w.insertCrossReference("Ilustración", e.crossRefTargets("Ilustración")[0], com.procesadortexto.shared.editing.DocxEditor.RefContent.LABEL_NUMBER)
            // Selección en el título, como al hacer clic en él.
            e.select(Selection(DocPos(1, 3)))
            w.captionDialog = true
            setContent { CaptionDialog(w) }
            // Rótulo y número a la vista nada más abrir (revisión de la 0.30.1).
            onNodeWithText("Ilustración 2").assertExists()
            onNodeWithText("Cambiar nombre…").performClick()
            val field = onNode(hasSetTextAction() and hasText("Nuevo nombre", substring = true))
            field.performTextClearance(); field.performTextInput("Figura")
            onAllNodesWithText("Aceptar")[0].performClick()
            waitForIdle()
            kotlin.test.assertEquals(listOf("A", "Figura 1 uno", "Ver Figura 1"), e.paragraphs.map { it.source!!.text })
            kotlin.test.assertEquals("Figura", w.captionLabels().first())
            onNodeWithText("Figura 2").assertExists()
            // Renombrar a un rótulo que ya existe (Tabla) se permite: se unen.
            onNodeWithText("Cambiar nombre…").performClick()
            val f2 = onNode(hasSetTextAction() and hasText("Nuevo nombre", substring = true))
            f2.performTextClearance(); f2.performTextInput("Tabla")
            onNodeWithText("se unirán", substring = true).assertExists()
            onAllNodesWithText("Aceptar")[0].performClick()
            kotlin.test.assertEquals("Tabla 1 uno", e.paragraphs[1].source!!.text)
        } finally { InstanceRegistry.unregister(w) }
    }
}
