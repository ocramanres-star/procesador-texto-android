package com.procesadortexto.shared.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.IntSize
import com.procesadortexto.shared.config.BarSide
import com.procesadortexto.shared.App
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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Menú ☰, barras ocultas y modo visualización (RF-063). */
@OptIn(ExperimentalTestApi::class)
class MenuVisualizacionTest {
    private val files = object : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private fun documento(): ByteArray {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.type("Primero\n" + (1..80).joinToString("\n") { "Línea $it" } + "\nSegundo")
        for (p in listOf(0, 81)) {
            e.select(Selection(DocPos(p, 0)))
            e.applyStyle("heading 1")
        }
        return e.document.save()
    }

    private fun ComposeUiTest.abrir(name: String, storage: MemoryConfigStorage) {
        val bytes = documento()
        setContent { App(files, PickedFile(name) { bytes }, storage) }
        waitUntil(timeoutMillis = 10_000) { InstanceRegistry.allDocuments().any { it.name == name } }
        waitForIdle()
    }

    @Test
    fun ocultarLaBarraSuperiorYSacarlaConElRaton() = runComposeUiTest {
        val storage = MemoryConfigStorage()
        abrir("barras.docx", storage)
        onNodeWithText("Insertar").assertExists()
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithContentDescription("Pin de la barra superior: fija").performClick()
        waitForIdle()
        onNodeWithText("Insertar").assertDoesNotExist()
        assertTrue(Regex("\"barraSuperior\"\\s*:\\s*true").containsMatchIn(storage.files["interfaz.json"]!!))
        assertTrue(Regex("\"barraSuperiorFija\"\\s*:\\s*false").containsMatchIn(storage.files["interfaz.json"]!!))
        // El pin no cierra el menú; se cierra pulsando fuera.
        System.getenv("CAPTURAR_OPCIONES")?.let { javax.imageio.ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", java.io.File(it, "menu.png")) }
        onNodeWithText("Ver barra superior").assertExists()
        val root = onAllNodes(isRoot()).onFirst()
        root.performMouseInput { click(Offset(width * 0.8f, height * 0.5f)) }
        waitForIdle()
        onNodeWithText("Ver barra superior").assertDoesNotExist()
        // El ratón en el borde de arriba la saca; al bajar al documento, se va.
        root.performMouseInput { moveTo(Offset(width / 2f, 1f)) }
        waitForIdle()
        onNodeWithText("Insertar").assertExists()
        root.performMouseInput { moveTo(Offset(width / 2f, height * 0.7f)) }
        waitForIdle()
        onNodeWithText("Insertar").assertDoesNotExist()
    }

    /** Cada lado con barras sin fijar tiene su barrita, y tocarla las saca (Ocram, 2026-12-27). */
    @Test
    fun laBarritaDiceDondePulsar() = runComposeUiTest {
        val storage = MemoryConfigStorage().also {
            it.files["interfaz.json"] = "{ \"modoTactil\": true, \"barraSuperiorFija\": false, \"barraHerramientasFija\": false, \"posicionBarraHerramientas\": \"izquierda\", \"barraInferior\": false, \"barraInferiorFija\": false }"
        }
        abrir("barrita.docx", storage)
        val arriba = onNodeWithContentDescription("Mostrar: barra superior").fetchSemanticsNode().boundsInRoot
        val lado = onNodeWithContentDescription("Mostrar: barra de herramientas").fetchSemanticsNode().boundsInRoot
        assertTrue(arriba.width > arriba.height && lado.height > lado.width, "$arriba $lado")
        // La inferior está oculta del todo: no hay barrita.
        onNodeWithContentDescription("barra inferior", substring = true).assertDoesNotExist()
        System.getenv("CAPTURAR_OPCIONES")?.let { javax.imageio.ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", java.io.File(it, "barrita.png")) }
        val root = onAllNodes(isRoot()).onFirst()
        root.performTouchInput { click(arriba.center) }
        waitForIdle()
        onNodeWithText("Insertar").assertExists()
        root.performTouchInput { click(Offset(width * 0.6f, height * 0.6f)) }
        waitForIdle()
        onNodeWithText("Insertar").assertDoesNotExist()
        root.performTouchInput { click(lado.center) }
        waitForIdle()
        onAllNodesWithContentDescription("Negrita", substring = true).assertCountEquals(1)
    }

    /** Quitarla con «Ver barra superior» la quita del todo: ya no sale por el borde (Ocram, 2026-12-27). */
    @Test
    fun laBarraOcultaDelTodoNoSale() = runComposeUiTest {
        abrir("oculta.docx", MemoryConfigStorage())
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Ver barra superior").performClick()
        waitForIdle()
        onAllNodes(isRoot()).onFirst().performMouseInput { moveTo(Offset(width / 2f, 1f)) }
        waitForIdle()
        onNodeWithText("Insertar").assertDoesNotExist()
    }

    /** Un interfaz.json de antes del pin: la barra que estaba oculta sigue saliendo por el borde. */
    @Test
    fun laConfiguracionAntiguaPasaASinFijar() {
        fun leer(t: String) = com.procesadortexto.shared.config.UiConfig.parse(com.procesadortexto.shared.config.Json.parse(t))
        val old = leer("{ \"barraSuperior\": false, \"barraInferior\": true }")
        assertEquals(listOf(true, false), listOf(old.topBar, old.topBarPinned))
        assertEquals(listOf(true, true), listOf(old.bottomBar, old.bottomBarPinned))
        val new = leer("{ \"barraSuperior\": false, \"barraSuperiorFija\": true }")
        assertEquals(listOf(false, true), listOf(new.topBar, new.topBarPinned))
    }

    @Test
    fun ocultarLaBarraInferiorYVolverAPonerla() = runComposeUiTest {
        val storage = MemoryConfigStorage()
        abrir("inferior.docx", storage)
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithContentDescription("Pin de la barra inferior: fija").performClick()
        waitForIdle()
        // El menú sigue abierto; se cierra pulsando fuera.
        onAllNodes(isRoot()).onFirst().performMouseInput { click(Offset(width * 0.8f, height * 0.5f)) }
        waitForIdle()
        // La barra se va, pero el botón ☰ sigue a la vista (Ocram, 2026-12-27).
        onNodeWithText("palabras", substring = true).assertDoesNotExist()
        onNodeWithContentDescription("Menú").assertIsDisplayed()
        onAllNodes(isRoot()).onFirst().performMouseInput { moveTo(Offset(width / 2f, height - 1f)) }
        waitForIdle()
        onNodeWithText("palabras", substring = true).assertExists()
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithContentDescription("Pin de la barra inferior: sale al pasar el ratón o pulsar").performClick()
        waitForIdle()
        onNodeWithContentDescription("Menú").assertExists()
        assertTrue(Regex("\"barraInferiorFija\"\\s*:\\s*true").containsMatchIn(storage.files["interfaz.json"]!!))
    }

    @Test
    fun elIndiceDelMenuLlevaAlTitulo() = runComposeUiTest {
        abrir("indice.docx", MemoryConfigStorage())
        val e = InstanceRegistry.allDocuments().first { it.name == "indice.docx" }.editor
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Segundo").performClick()
        waitForIdle()
        assertEquals(81, e.selection.focus.paragraph)
    }

    @Test
    fun conElDedoQuedaElBotonSuelto() = runComposeUiTest {
        val storage = MemoryConfigStorage().also { it.files["interfaz.json"] = "{ \"modoTactil\": true, \"barraInferior\": false }" }
        abrir("dedo.docx", storage)
        onNodeWithContentDescription("Menú").assertExists()
    }

    @Test
    fun unMenuAbiertoNoDejaQueSeVayanLasBarras() {
        val b = EdgeBars()
        fun at(y: Float, dragging: Boolean = false) = b.pointerAt(Offset(500f, y), IntSize(1000, 1000), { 4f }, dragging, setOf(BarSide.TOP, BarSide.BOTTOM))
        b.thickness[BarSide.TOP.ordinal] = 100
        at(2f, dragging = true)
        assertFalse((BarSide.TOP in b.shown), "arrastrando no salen")
        at(2f)
        assertTrue((BarSide.TOP in b.shown))
        at(90f)
        assertTrue((BarSide.TOP in b.shown))
        b.openMenus = 1
        at(500f)
        assertTrue((BarSide.TOP in b.shown))
        b.openMenus = 0
        at(500f)
        assertFalse((BarSide.TOP in b.shown))
        at(998f)
        assertTrue((BarSide.BOTTOM in b.shown))
    }

    /** Al entrar en la visualización no queda ninguna barra, y al volver están como antes. */
    @Test
    fun visualizarEscondeLasBarras() {
        val s = AppState(files, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        s.loadConfig()
        val bytes = documento()
        s.open(PickedFile("b.docx") { bytes })
        val end = System.currentTimeMillis() + 10_000
        while ((s.doc == null || s.busy) && System.currentTimeMillis() < end) Thread.sleep(20)
        s.run("verBarraHerramientas")
        val editing = ShownBars(top = true, tools = false, bottom = true)
        assertEquals(editing, s.shownBars)
        s.run("modoVisualizacion")
        assertEquals(NO_BARS, s.shownBars)
        // Ponerlas mientras se lee no cambia las de la edición, y la próxima vez se entra otra vez sin ellas.
        s.run("fijarBarraInferior")
        assertTrue(s.shownBars.bottom)
        s.run("modoVisualizacion")
        assertEquals(editing, s.shownBars)
        s.run("modoVisualizacion")
        assertEquals(NO_BARS, s.shownBars)
    }

    @Test
    fun visualizandoLasBarrasSalenAlTocarElBorde() = runComposeUiTest {
        val storage = MemoryConfigStorage().also { it.files["interfaz.json"] = "{ \"modoTactil\": true }" }
        abrir("leer.docx", storage)
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Modo visualización").performClick()
        waitForIdle()
        onNodeWithText("Insertar").assertDoesNotExist()
        onNodeWithContentDescription("Mostrar: barra superior", substring = true).assertExists()
        System.getenv("CAPTURAR_OPCIONES")?.let { javax.imageio.ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", java.io.File(it, "leyendo.png")) }
        // El ☰ se queda siempre a la vista (Ocram, 2026-12-23).
        onNodeWithContentDescription("Menú").assertExists()
        val root = onAllNodes(isRoot()).onFirst()
        root.performTouchInput { click(Offset(width / 2f, height - 10f)) }
        waitForIdle()
        onNodeWithContentDescription("Menú").assertExists()
        root.performTouchInput { click(Offset(width / 2f, 10f)) }
        waitForIdle()
        onNodeWithContentDescription("Menú").assertExists()
        onNodeWithText("Insertar").assertExists()
        root.performTouchInput { click(Offset(width / 2f, height * 0.7f)) }
        waitForIdle()
        onNodeWithText("Insertar").assertDoesNotExist()
    }

    @Test
    fun visualizarNoEditaYVuelveDondeEstaba() {
        val s = AppState(files, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        s.loadConfig()
        val bytes = documento()
        s.open(PickedFile("v.docx") { bytes })
        val end = System.currentTimeMillis() + 10_000
        while ((s.doc == null || s.busy) && System.currentTimeMillis() < end) Thread.sleep(20)
        val e = s.editor!!
        e.select(Selection(DocPos(3, 1)))
        s.run("modoVisualizacion")
        assertTrue(s.viewing)
        assertNull(s.viewTarget)
        // Nada edita; el índice mueve la página HTML y no el cursor.
        s.run("negrita")
        s.run("saltoPagina")
        assertFalse(e.modified)
        assertFalse(s.shownHandlers.getValue("negrita").enabled())
        s.goToHeading(s.headings().last())
        assertEquals("p81", s.viewTarget?.anchor)
        // El zoom de lectura no cambia el del documento.
        val zoom = s.zoom
        s.shownZoom = 2f
        assertEquals(zoom, s.zoom)
        s.onBack()
        assertFalse(s.viewing)
        assertFalse(s.confirmExit)
        assertEquals(DocPos(3, 1), e.selection.focus)
    }

    /** También con ratón: leyendo, el ☰ está a la vista y abre el menú, de donde se sale. */
    @Test
    fun leyendoConRatonElMenuEstaALaVista() = runComposeUiTest {
        abrir("raton.docx", MemoryConfigStorage())
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Modo visualización").performClick()
        waitForIdle()
        onNodeWithText("Insertar").assertDoesNotExist()
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Modo visualización").performClick()
        waitForIdle()
        onNodeWithText("Insertar").assertExists()
    }

    private fun estado(ui: String = "{}"): AppState =
        AppState(files, MemoryConfigStorage().also { it.files["interfaz.json"] = ui }, CoroutineScope(Dispatchers.Unconfined)).also { it.loadConfig() }

    /** El pin de una barra oculta la deja fija y a la vista (Ocram, 2026-12-27). */
    @Test
    fun elPinTambienEnsenaLaBarra() = runDesktopComposeUiTest(1280, 800) {
        abrir("pin.docx", MemoryConfigStorage().also { it.files["interfaz.json"] = "{ \"barraInferior\": false }" })
        onNodeWithText("palabras", substring = true).assertDoesNotExist()
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithContentDescription("Pin de la barra inferior: sale al pasar el ratón o pulsar").performClick()
        waitForIdle()
        onNodeWithText("palabras", substring = true).assertExists()
        // El menú sigue abierto aunque su botón haya cambiado de sitio.
        onNodeWithContentDescription("Pin de la barra inferior: fija").assertExists()
        // Girarla pasa por los cuatro lados en el sentido de las agujas del reloj, sin cerrar el menú.
        fun lado() = onNodeWithContentDescription("Menú").fetchSemanticsNode().boundsInRoot.center
        val abajo = lado()
        onNodeWithContentDescription("Girar la barra inferior").performClick()
        waitForIdle()
        assertTrue(lado().x < 640 && lado().y < 400, "a la izquierda: ${lado()}")
        repeat(3) {
            onNodeWithContentDescription("Girar la barra inferior").performClick()
            waitForIdle()
        }
        assertEquals(abajo, lado())
    }

    @Test
    fun girarCadaBarra() {
        assertEquals(listOf(BarSide.RIGHT, BarSide.BOTTOM, BarSide.LEFT, BarSide.TOP), generateSequence(BarSide.TOP) { it.clockwise }.drop(1).take(4).toList())
        val s = estado()
        for (c in listOf("girarBarraSuperior", "girarBarraHerramientas", "girarBarraInferior", "girarPanelNavegacion")) s.run(c)
        assertEquals(listOf(BarSide.RIGHT, BarSide.RIGHT, BarSide.LEFT, BarSide.TOP), listOf(s.ui.topBarSide, s.ui.toolBarSide, s.ui.bottomBarSide, s.ui.navigationSide))
    }

    /** Los botones del menú caben en un teléfono. */
    @Test
    fun elMenuCabeEnUnTelefono() {
        for ((w, h) in listOf(360 to 740, 740 to 340)) runDesktopComposeUiTest(w, h) {
            abrir("movil$w.docx", MemoryConfigStorage().also { it.files["interfaz.json"] = "{ \"modoTactil\": true, \"barraInferior\": false }" })
            onNodeWithContentDescription("Menú").assertIsDisplayed().performClick()
            waitForIdle()
            System.getenv("CAPTURAR_OPCIONES")?.let { javax.imageio.ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", java.io.File(it, "menu-movil-$w.png")) }
            for (b in listOf("superior", "de herramientas", "inferior")) {
                val r = onNodeWithContentDescription("Girar la barra $b").performScrollTo().fetchSemanticsNode().boundsInRoot
                assertTrue(r.width > 38 && r.right <= w, "$b en $w: $r")
            }
        }
    }

    /** Sin ratón ni teclado, modo táctil; con alguno, modo de ratón y teclado (RF-048, Ocram 2026-12-27). */
    @Test
    fun elModoTactilSiguePorLoQueHayConectado() {
        val s = estado()
        s.inputDevices(null)
        assertFalse(s.ui.touchMode, "sin saberlo, no cambia nada")
        s.inputDevices(true)
        assertFalse(s.ui.touchMode)
        s.inputDevices(false)
        assertTrue(s.ui.touchMode)
        s.inputDevices(true)
        assertFalse(s.ui.touchMode)
        // Al arrancar con ratón, fuera el modo táctil que quedó guardado.
        val t = estado("{ \"modoTactil\": true }")
        t.inputDevices(true)
        assertFalse(t.ui.touchMode)
        // Desactivado, manda lo elegido a mano.
        val m = estado("{ \"modoTactil\": true, \"modoTactilAutomatico\": false }")
        m.inputDevices(false)
        m.inputDevices(true)
        assertTrue(m.ui.touchMode)
    }

    private fun ComposeUiTest.sitioMenu() = onNodeWithContentDescription("Menú").fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.foto(name: String) {
        System.getenv("CAPTURAR_OPCIONES")?.let { javax.imageio.ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", java.io.File(it, "$name.png")) }
    }

    /** El botón ☰, al principio o al final de la barra, siempre a la vista aunque la barra no quepa (Ocram, 2026-12-27). */
    @Test
    fun elMenuAlPrincipioOAlFinalDeLaBarra() {
        for ((w, h) in listOf(1280 to 800, 360 to 740)) for (side in BarSide.entries) for (final in listOf(false, true)) runDesktopComposeUiTest(w, h) {
            val storage = MemoryConfigStorage().also { it.files["interfaz.json"] = "{ \"posicionBarraInferior\": \"${side.id}\", \"menuAlFinal\": $final, \"tamanoBarraInferior\": 150, \"tamanoTextoBarraInferior\": 24 }" }
            abrir("lado$w$side$final.docx", storage)
            val r = sitioMenu()
            foto("menu-barra-$w-$side-$final")
            assertTrue(r.left >= 0 && r.top >= 0 && r.right <= w && r.bottom <= h && r.width >= 32f, "$r")
            val corner = com.procesadortexto.shared.config.Corner.ofBar(side, final)
            // En el borde de la barra, sin contar las demás barras fijas del mismo lado.
            if (side.vertical) assertEquals(corner.bottom, r.center.y > h / 2, "$side $final $r")
            else assertEquals(corner.right, r.center.x > w / 2, "$side $final $r")
            // Al ocultar la barra, sigue en la misma esquina.
            onNodeWithContentDescription("Menú").performClick()
            onNodeWithText("Ver barra inferior").performScrollTo().performClick()
            waitForIdle()
            val suelto = sitioMenu()
            foto("menu-suelto-$w-$side-$final")
            assertEquals(corner.right to corner.bottom, (suelto.center.x > w / 2) to (suelto.center.y > h / 2), "$side $final $suelto")
        }
    }

    /** Con la pulsación larga, el botón suelto va a la esquina donde se suelta, y ahí sigue la próxima vez. */
    @Test
    fun arrastrarElBotonSuelto() = runDesktopComposeUiTest(1280, 800) {
        val storage = MemoryConfigStorage().also { it.files["interfaz.json"] = "{ \"modoTactil\": true, \"barraInferior\": false, \"barraInferiorFija\": true }" }
        abrir("arrastrar.docx", storage)
        val root = onAllNodes(isRoot()).onFirst()
        assertTrue(sitioMenu().center.let { it.x < 640 && it.y > 400 })
        // Un arrastre sin mantener pulsado no lo mueve.
        val abajo = sitioMenu()
        root.performTouchInput { swipe(abajo.center, Offset(1000f, 200f), 100) }
        waitForIdle()
        assertEquals(abajo, sitioMenu())
        for ((destino, id) in listOf(Offset(900f, 250f) to "arribaDerecha", Offset(1100f, 600f) to "abajoDerecha", Offset(300f, 200f) to "arribaIzquierda")) {
            val desde = sitioMenu().center
            root.performTouchInput {
                down(desde)
                advanceEventTime(800)
                moveTo(desde + (destino - desde) / 2f)
                moveTo(destino)
            }
            waitForIdle()
            foto("menu-arrastre-$id")
            root.performTouchInput { up() }
            waitForIdle()
            onNodeWithText("Ver barra inferior").assertDoesNotExist()
            val r = sitioMenu().center
            assertEquals(id, com.procesadortexto.shared.config.Corner.of(r.x > 640, r.y > 400).id)
            assertTrue(Regex("\"esquinaMenu\"\\s*:\\s*\"$id\"").containsMatchIn(storage.files["interfaz.json"]!!))
            foto("menu-$id")
        }
        // Después, un toque sigue abriendo el menú. Al enseñar la barra vuelve a ella, y al ocultarla, a su esquina.
        val esquina = sitioMenu()
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Ver barra inferior").performClick()
        waitForIdle()
        assertTrue(sitioMenu().center.y > 700)
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Ver barra inferior").performClick()
        waitForIdle()
        assertEquals(esquina, sitioMenu())
    }

    /** Una pulsación larga sin mover no abre el menú ni lo cambia de sitio. */
    @Test
    fun pulsacionLargaSinMover() = runDesktopComposeUiTest(1280, 800) {
        abrir("larga.docx", MemoryConfigStorage().also { it.files["interfaz.json"] = "{ \"barraInferior\": false, \"barraInferiorFija\": true }" })
        val antes = sitioMenu()
        onNodeWithContentDescription("Menú").performMouseInput { moveTo(center); press() }
        mainClock.advanceTimeBy(900)
        waitForIdle()
        onNodeWithContentDescription("Menú").performMouseInput { release() }
        waitForIdle()
        onNodeWithText("Ver barra inferior").assertDoesNotExist()
        assertEquals(antes, sitioMenu())
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Ver barra inferior").assertExists()
    }

    @Test
    fun esquinaMenuEnInterfazJson() {
        fun leer(t: String) = com.procesadortexto.shared.config.UiConfig.parse(com.procesadortexto.shared.config.Json.parse(t))
        assertNull(leer("{}").menuCorner)
        assertNull(leer("{ \"esquinaMenu\": \"barra\" }").menuCorner)
        assertEquals(com.procesadortexto.shared.config.Corner.TOP_RIGHT, leer("{ \"esquinaMenu\": \"arribaDerecha\" }").menuCorner)
        kotlin.test.assertFailsWith<com.procesadortexto.shared.config.ConfigException> { leer("{ \"esquinaMenu\": \"centro\" }") }
    }
}
