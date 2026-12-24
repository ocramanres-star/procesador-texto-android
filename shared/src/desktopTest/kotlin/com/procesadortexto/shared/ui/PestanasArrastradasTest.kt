package com.procesadortexto.shared.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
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

    private fun AppState.vistas() = listOf(0, 1).map { side -> tabsOf(side).map { it.name.removeSuffix(".docx") } }

    @Test
    fun cadaVistaTieneSusPestanas() {
        val s = ventana("uno.docx", "dos.docx", "tres.docx")
        val (uno, dos, tres) = s.docs.toList()
        // El activo se queda a la izquierda, con las demás; a la derecha va el que se veía antes.
        s.run("vistaDoble")
        assertEquals(listOf(listOf("uno", "tres"), listOf("dos")), s.vistas())
        assertEquals(tres to dos, s.split)
        // Cada pestaña se enseña en su vista, sin tocar la otra.
        s.switchTo(0)
        assertEquals(uno to dos, s.split)
        // Lo que se abre va a la vista activa.
        s.switchTo(1)
        s.open(archivo("cuatro.docx"))
        val end = System.currentTimeMillis() + 10_000
        while ((s.doc?.name != "cuatro.docx" || s.busy) && System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals(listOf(listOf("uno", "tres"), listOf("dos", "cuatro")), s.vistas())
        val cuatro = s.doc!!
        // De una vista a la otra; en la suya se ve la de al lado.
        s.moveToOtherView(cuatro)
        assertEquals(listOf(listOf("uno", "tres", "cuatro"), listOf("dos")), s.vistas())
        assertEquals(cuatro to dos, s.split)
        assertSame(cuatro, s.doc)
        // Al cerrar una pestaña se ve otra de la misma vista.
        s.closeDocument(cuatro)
        assertSame(0, s.doc!!.side)
        assertNotNull(s.split)
        // Sin pestañas en una vista, se acaba la vista doble.
        s.closeDocument(dos)
        assertNull(s.split)
        assertEquals(listOf(listOf("uno", "tres"), emptyList()), s.vistas())
        s.addToSplit(tres)
        assertEquals(uno to tres, s.split)
        s.moveToOtherView(tres)
        assertNull(s.split)
        assertSame(tres, s.doc)
    }

    @Test
    fun elDocumentoPasaAOtraVentanaYaAbierta() {
        val a = ventana("uno.docx", "dos.docx")
        val b = ventana("tres.docx")
        var cerrada = false
        var alFrente = false
        InstanceRegistry.register(a, close = { cerrada = true }) {}
        InstanceRegistry.register(b) { alFrente = true }
        val uno = a.docs[0]
        uno.editor.type("sin guardar")
        assertEquals(listOf("tres.docx"), a.otherWindows.map { it.first })
        assertEquals(listOf("dos.docx y 1 más"), b.otherWindows.map { it.first })
        a.moveToWindow(uno, b)
        assertEquals(listOf("dos.docx"), a.docs.map { it.name })
        assertEquals(listOf("tres.docx", "uno.docx"), b.docs.map { it.name })
        assertSame(uno, b.doc)
        assertTrue(uno.editor.modified && alFrente && !cerrada)
        // El único que queda también se puede pasar, con el botón de la cinta: la ventana vacía se cierra.
        assertNotNull(a.shownHandlers["pasarAVentana"]?.menu).invoke().single().action()
        assertEquals(listOf("tres.docx", "uno.docx", "dos.docx"), b.docs.map { it.name })
        assertTrue(a.docs.isEmpty() && a.doc == null && cerrada)
    }

    private fun ComposeUiTest.app(storage: MemoryConfigStorage = MemoryConfigStorage()) {
        shown = archivo("uno.docx")
        setContent { App(files, shown, storage) }
        waitUntil(timeoutMillis = 10_000) { InstanceRegistry.allDocuments().any { it.name == "uno.docx" } }
        waitForIdle()
    }

    private fun ComposeUiTest.dosPestanas(storage: MemoryConfigStorage = MemoryConfigStorage()) {
        app(storage)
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
        onNodeWithText("Pasar a la otra vista").assertIsNotEnabled()
        onNodeWithText("Cerrar la vista doble").performClick()
        waitForIdle()
        onNodeWithTag("separadorVistaDoble").assertDoesNotExist()
    }

    @Test
    fun arrastrarUnaPestanaALaOtraVista() = runDesktopComposeUiTest(1200, 800) {
        dosPestanas()
        shown = archivo("tres.docx")
        waitUntil(timeoutMillis = 10_000) { InstanceRegistry.allDocuments().size == 3 }
        waitForIdle()
        fun tab(name: String) = onAllNodes(hasText(name) and hasClickAction()).onFirst()
        tab("dos.docx").performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText("Añadir a vista doble").performClick()
        waitForIdle()
        val docs = InstanceRegistry.allDocuments()
        assertEquals(listOf(0, 1, 0), docs.map { it.side })
        capturar("vista-doble")
        tab("tres.docx").performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(100f, 0f))
            moveBy(Offset(700f, 0f))
        }
        waitForIdle()
        onNodeWithText("Suelta para pasarlo a esta vista").assertExists()
        capturar("vista-doble-arrastre")
        tab("tres.docx").performMouseInput { release() }
        waitForIdle()
        assertEquals(listOf(0, 1, 1), docs.map { it.side })
        assertEquals(emptyList(), opened)
        capturar("vista-doble-despues")
    }

    /** Las pestañas a la izquierda (RF-061): una debajo de otra, también en cada vista, y se siguen arrastrando. */
    @Test
    fun pestanasEnVertical() = runDesktopComposeUiTest(1200, 800) {
        dosPestanas(MemoryConfigStorage().also { it.files["interfaz.json"] = "{ \"posicionPestanasDocumentos\": \"izquierda\" }" })
        fun tab(name: String) = onAllNodes(hasText(name) and hasClickAction()).onFirst()
        val uno = tab("• uno.docx").fetchSemanticsNode().boundsInRoot
        val dos = tab("dos.docx").fetchSemanticsNode().boundsInRoot
        assertTrue(uno.left == 0f && dos.left == 0f && dos.top >= uno.bottom, "$uno $dos")
        capturar("pestanas-vertical")
        // Hacia el documento, lejos de la barra: ventana nueva.
        tab("dos.docx").performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(20f, 0f))
            moveBy(Offset(400f, 0f))
        }
        waitForIdle()
        onNodeWithText("Suelta para abrirlo en una ventana nueva").assertExists()
        tab("dos.docx").performMouseInput { moveBy(Offset(-420f, 0f)); release() }
        waitForIdle()
        assertEquals(emptyList(), opened)
        tab("dos.docx").performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText("Añadir a vista doble").performClick()
        waitForIdle()
        assertTrue(tab("dos.docx").fetchSemanticsNode().boundsInRoot.left > 550f)
        capturar("pestanas-vertical-doble")
    }

    @Test
    fun conIconoYTextoElTextoVaDebajo() = runDesktopComposeUiTest(1600, 700) {
        val storage = MemoryConfigStorage()
        storage.files["interfaz.json"] = com.procesadortexto.shared.config.UiConfig(buttonMode = "iconoTexto").toJson()
        app(storage)
        val button = onNode(hasText("Pegar") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        val text = onNode(hasText("Pegar") and !hasClickAction(), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(text.top - button.top >= 16f, "el icono queda encima: $button $text")
        assertTrue(kotlin.math.abs(text.center.x - button.center.x) < 6f, "$button $text")
        capturar("icono-y-texto")
    }

    /** Con CAPTURAR_PESTANAS=<carpeta>, guarda la imagen de la ventana. */
    private fun ComposeUiTest.capturar(name: String) {
        val dir = System.getenv("CAPTURAR_PESTANAS") ?: return
        val img = onAllNodes(isRoot()).onFirst().captureToImage()
        javax.imageio.ImageIO.write(img.toAwtImage(), "png", java.io.File(dir, "$name.png"))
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
