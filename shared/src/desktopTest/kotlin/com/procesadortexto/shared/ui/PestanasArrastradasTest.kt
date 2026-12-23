package com.procesadortexto.shared.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import com.procesadortexto.shared.App
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.docx.BlankDocument
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Pestañas que pasan a otra ventana (RF-051), vista doble (RF-044), tamaño de los cuadros (RF-056) y "solo iconos" (RF-061). */
@OptIn(ExperimentalTestApi::class)
class PestanasArrastradasTest {
    private val files = object : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }
    private var shown by androidx.compose.runtime.mutableStateOf<PickedFile?>(null)
    private val created = ArrayList<AppState>()
    private val opened = ArrayList<Int?>()

    init {
        InstanceRegistry.openWindow = { _, ticket -> opened += ticket }
    }

    @AfterTest
    fun limpiar() {
        InstanceRegistry.openWindow = null
        opened.forEach { t -> t?.let { InstanceRegistry.take(it) } }
        created.forEach { InstanceRegistry.unregister(it) }
    }

    private fun texto(d: OpenDocument): String {
        d.editor.select(d.editor.selectAll())
        return d.editor.selectedText()
    }

    private fun archivo(name: String): PickedFile {
        val bytes = BlankDocument.create()
        return PickedFile(name, location = "/docs/$name", place = "docs") { bytes }
    }

    private fun ventana(vararg names: String): AppState {
        val s = AppState(files, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        s.loadConfig()
        InstanceRegistry.register(s) {}
        created += s
        for (n in names) {
            s.open(archivo(n))
            val end = System.currentTimeMillis() + 10_000
            while ((s.doc?.name != n || s.busy) && System.currentTimeMillis() < end) Thread.sleep(20)
        }
        assertEquals(names.toList(), s.docs.map { it.name })
        return s
    }

    @Test
    fun laPestanaPasaAOtraVentanaConSusCambios() {
        val a = ventana("uno.docx", "dos.docx")
        val d = a.docs[0]
        d.editor.type("sin guardar")
        a.moveToNewWindow(d)
        assertEquals(listOf("dos.docx"), a.docs.map { it.name })
        // Mientras va de camino sigue contando como abierto.
        assertTrue(InstanceRegistry.allDocuments().any { it === d })
        val b = ventana()
        b.adopt(assertNotNull(opened.single()))
        assertSame(d, b.doc)
        assertTrue(b.doc!!.editor.modified)
        b.doc!!.editor.undo()
        assertEquals("", texto(b.doc!!))
        // La última pestaña no se saca: la ventana quedaría vacía.
        a.moveToNewWindow(a.docs[0])
        assertEquals(1, a.docs.size)
        assertEquals(1, opened.size)
    }

    @Test
    fun vistaDobleConDosDocumentos() {
        val s = ventana("uno.docx", "dos.docx", "tres.docx")
        s.run("vistaDoble")
        assertEquals("dos.docx" to "tres.docx", s.split!!.let { it.first.name to it.second.name })
        // Otro documento ocupa el lado que no está activo.
        s.addToSplit(s.docs[0])
        assertEquals("uno.docx" to "tres.docx", s.split!!.let { it.first.name to it.second.name })
        s.hideFromSplit(s.docs[2])
        assertNull(s.split)
        assertEquals("uno.docx", s.doc!!.name)
        s.addToSplit(s.docs[1])
        s.closeDocument(s.docs[1])
        assertNull(s.split)
    }

    private fun ComposeUiTest.app(storage: MemoryConfigStorage = MemoryConfigStorage()) {
        shown = archivo("uno.docx")
        setContent { App(files, shown, storage) }
        waitUntil(timeoutMillis = 10_000) { InstanceRegistry.allDocuments().any { it.name == "uno.docx" } }
        waitForIdle()
    }

    private fun ComposeUiTest.dosPestanas() {
        app()
        InstanceRegistry.allDocuments().first { it.name == "uno.docx" }.editor.type("texto")
        shown = archivo("dos.docx")
        waitUntil(timeoutMillis = 10_000) { InstanceRegistry.allDocuments().size == 2 }
        waitForIdle()
    }

    @Test
    fun arrastrarLaPestanaConElRatonFueraDeLaBarra() = runComposeUiTest {
        dosPestanas()
        val tab = onAllNodes(hasText("• uno.docx") and hasClickAction()).onFirst()
        tab.performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(10f, 0f))
            moveBy(Offset(30f, 0f))
            release()
        }
        waitForIdle()
        assertEquals(emptyList(), opened, "dentro de la barra no se saca")
        tab.performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(0f, 20f))
            moveBy(Offset(0f, 200f))
        }
        waitForIdle()
        onNodeWithText("Suelta para abrirlo en una ventana nueva").assertExists()
        tab.performMouseInput { release() }
        waitForIdle()
        assertEquals(1, opened.size)
        onNodeWithText("Suelta para abrirlo en una ventana nueva").assertDoesNotExist()
    }

    @Test
    fun arrastrarLaPestanaConElDedoTrasMantenerla() = runComposeUiTest {
        dosPestanas()
        val tab = onAllNodes(hasText("• uno.docx") and hasClickAction()).onFirst()
        tab.performTouchInput {
            down(center)
            advanceEventTime(1_000)
            moveBy(Offset(0f, 40f))
            moveBy(Offset(0f, 200f))
            up()
        }
        waitForIdle()
        assertEquals(1, opened.size)
    }

    @Test
    fun menuDeLaPestanaYVistaDoble() = runComposeUiTest {
        dosPestanas()
        val tab = onAllNodes(hasText("• uno.docx") and hasClickAction()).onFirst()
        tab.performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText("Abrir en ventana nueva").assertExists()
        onNodeWithText("Añadir a vista doble").performClick()
        waitForIdle()
        onNodeWithTag("separadorVistaDoble").assertExists()
        // Pulsar en las páginas del otro lado lo activa.
        val root = onAllNodes(isRoot()).onFirst()
        root.performMouseInput { click(Offset(width * 0.25f, height * 0.7f)) }
        waitForIdle()
        onNodeWithTag("separadorVistaDoble").assertExists()
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.X) }
        waitForIdle()
        assertTrue("x" in texto(InstanceRegistry.allDocuments().first { it.name == "uno.docx" }))
        tab.performTouchInput { longClick(durationMillis = 1_000) }
        waitForIdle()
        onNodeWithText("Quitar de la vista doble").performClick()
        waitForIdle()
        onNodeWithTag("separadorVistaDoble").assertDoesNotExist()
    }

    @Test
    fun losCuadrosCambianDeTamanoPorLasEsquinas() = runComposeUiTest {
        var closed = false
        setContent { MovableDialog("Prueba", onDismiss = { closed = true }, buttons = {}) { androidx.compose.material3.Text("contenido") } }
        waitForIdle()
        fun esquina(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow.center
        val a = esquina("esquina-1-1")
        val b = esquina("esquina11")
        onNodeWithTag("esquina11", useUnmergedTree = true).performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(30f, 30f))
            moveBy(Offset(60f, 50f))
            release()
        }
        waitForIdle()
        val a2 = esquina("esquina-1-1")
        val b2 = esquina("esquina11")
        assertEquals(a.x, a2.x, 3f)
        assertEquals(a.y, a2.y, 3f)
        assertTrue(b2.x - b.x > 50f && b2.y - b.y > 40f, "$b → $b2")
        assertEquals(false, closed)
    }

    @Test
    fun soloIconosNoDejaTextosEnLaCinta() = runComposeUiTest {
        app(MemoryConfigStorage().also { it.files["interfaz.json"] = "{ \"modoBotones\": \"icono\" }" })
        for (t in listOf("Portapapeles", "Fuente", "Pegar", "Calibri", "Símbolos", "Página completa", "Ancho de página")) onNodeWithText(t).assertDoesNotExist()
        onNodeWithText("Insertar").assertExists()
    }
}
