package com.procesadortexto.shared.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.IntSize
import com.procesadortexto.shared.App
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.BarSide
import com.procesadortexto.shared.config.ConfigException
import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.config.UiConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocPos
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.editing.Selection
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Panel de navegación como una barra más (RF-017), con Buscar y reemplazar dentro (RF-013), y sitio de cada barrita (RF-063). */
@OptIn(ExperimentalTestApi::class)
class PanelNavegacionTest {
    private val files = object : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private fun documento(): ByteArray {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        val frase = "El barco salió del puerto al amanecer y, después de tres días de viento, la tripulación vio por fin el faro de la isla número"
        e.type("Primera parte\n" + (1..60).joinToString("\n") { "$frase $it." } + "\nSegunda parte\nTexto final con un FARO en mayúsculas")
        for (p in listOf(0, 61)) {
            e.select(Selection(DocPos(p, 0)))
            e.applyStyle("heading 1")
        }
        e.select(Selection(DocPos(0, 0)))
        return e.document.save()
    }

    private fun ComposeUiTest.abrir(name: String, ui: UiConfig): DocxEditor {
        val bytes = documento()
        storage = MemoryConfigStorage().also { it.files["interfaz.json"] = ui.toJson() }
        setContent { App(files, PickedFile(name) { bytes }, storage) }
        waitUntil(timeoutMillis = 10_000) { InstanceRegistry.allDocuments().any { it.name == name } }
        waitForIdle()
        return InstanceRegistry.allDocuments().first { it.name == name }.editor
    }

    private lateinit var storage: MemoryConfigStorage

    private fun ComposeUiTest.captura(name: String) {
        System.getenv("CAPTURAR_OPCIONES")?.let { javax.imageio.ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", java.io.File(it, "$name.png")) }
    }

    private fun ComposeUiTest.root() = onAllNodes(isRoot()).onFirst()

    /** Ctrl + [key] en el documento, cuando ya tiene el foco. */
    private fun ComposeUiTest.control(key: Key) {
        waitUntil(timeoutMillis = 10_000) { onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        root().performKeyInput { keyDown(Key.CtrlLeft); pressKey(key); keyUp(Key.CtrlLeft) }
    }

    private fun SemanticsNodeInteraction.sitio(): Rect = fetchSemanticsNode().boundsInRoot
    private fun ComposeUiTest.barrita(name: String) = onNodeWithContentDescription("Mostrar: $name")
    private fun ComposeUiTest.cerca(a: Float, b: Float, margen: Float = 24f) = assertTrue(abs(a - b) <= margen, "$a y $b")

    /** Solo oculta la de herramientas: su barrita está bajo la barra superior, y la barra sale justo ahí (Ocram, 2026-12-27). */
    @Test
    fun laBarritaDeHerramientasEstaDondeSaleLaBarra() = runDesktopComposeUiTest(1280, 800) {
        abrir("sitio.docx", UiConfig(toolBarPinned = false))
        val pestana = onNodeWithText("Insertar").sitio()
        val barrita = barrita("barra de herramientas").sitio()
        captura("barrita-herramientas")
        assertTrue(barrita.top >= pestana.bottom, "$barrita bajo $pestana")
        // En el borde de la ventana, sobre la barra superior, no sale.
        root().performMouseInput { moveTo(Offset(900f, 2f)) }
        waitForIdle()
        onAllNodesWithContentDescription("Negrita", substring = true).assertCountEquals(0)
        root().performMouseInput { moveTo(barrita.center) }
        waitForIdle()
        captura("barrita-herramientas-fuera")
        val negrita = onAllNodesWithContentDescription("Negrita", substring = true).onFirst().sitio()
        assertTrue(negrita.top >= pestana.bottom - 1f && negrita.top - barrita.top < 40f, "$negrita junto a $barrita")
        // La superior sigue a la vista, una sola vez, y se puede ir a ella sin que se vaya la otra.
        onAllNodesWithText("Insertar").assertCountEquals(1)
        root().performMouseInput { moveTo(pestana.center) }
        waitForIdle()
        onAllNodesWithContentDescription("Negrita", substring = true).assertCountEquals(1)
        root().performMouseInput { moveTo(Offset(600f, 600f)) }
        waitForIdle()
        onAllNodesWithContentDescription("Negrita", substring = true).assertCountEquals(0)
    }

    /** Lo mismo con las dos a la izquierda y con la inferior fija por debajo. */
    @Test
    fun laBarritaTambienVaTrasLaBarraFijaEnLosOtrosLados() {
        runDesktopComposeUiTest(1280, 800) {
            abrir("lado.docx", UiConfig(topBarSide = BarSide.LEFT, toolBarSide = BarSide.LEFT, toolBarPinned = false))
            assertTrue(barrita("barra de herramientas").sitio().left >= onNodeWithText("Insertar").sitio().right)
        }
        runDesktopComposeUiTest(1280, 800) {
            abrir("abajo.docx", UiConfig(toolBarSide = BarSide.BOTTOM, toolBarPinned = false))
            assertTrue(barrita("barra de herramientas").sitio().bottom <= onNodeWithContentDescription("Menú").sitio().top + 1f)
        }
    }

    @Test
    fun elPunteroCuentaDesdeElSitioDeLasBarras() {
        val b = EdgeBars()
        b.places[BarSide.TOP] = Rect(0f, 40f, 1000f, 58f)
        b.thickness[BarSide.TOP.ordinal] = 100
        fun at(y: Float) = b.pointerAt(Offset(500f, y), IntSize(1000, 600), { 18f }, false, setOf(BarSide.TOP))
        at(5f)
        assertEquals(emptySet(), b.shown)
        at(50f)
        assertEquals(setOf(BarSide.TOP), b.shown)
        at(135f)
        assertEquals(setOf(BarSide.TOP), b.shown)
        at(145f)
        assertEquals(emptySet(), b.shown)
    }

    @Test
    fun elPanelLlevaAlTituloYTienePin() = runDesktopComposeUiTest(1280, 800) {
        val e = abrir("titulos.docx", UiConfig(navigationPane = true))
        onNodeWithText("Navegación").assertExists()
        captura("panel-titulos")
        onNode(hasText("Segunda parte") and hasClickAction()).performClick()
        waitForIdle()
        assertEquals(61, e.selection.focus.paragraph)
        // Sin pin se esconde, con su barrita a la izquierda, y sale al llevar el ratón a ella.
        onNodeWithContentDescription("Pin del panel de navegación: fijo").performClick()
        root().performMouseInput { moveTo(Offset(700f, 500f)) }
        waitForIdle()
        onNodeWithText("Navegación").assertDoesNotExist()
        assertTrue(Regex("\"panelNavegacionFijo\"\\s*:\\s*false").containsMatchIn(storage.files["interfaz.json"]!!))
        val barrita = barrita("panel de navegación").sitio()
        assertTrue(barrita.height > barrita.width && barrita.left < 18f, "$barrita")
        root().performMouseInput { moveTo(barrita.center) }
        waitForIdle()
        captura("panel-sale")
        onNodeWithText("Navegación").assertExists()
        // Por debajo de las barras de arriba, no encima de ellas.
        assertTrue(onNodeWithText("Navegación").sitio().top > onNodeWithText("Insertar").sitio().bottom)
        root().performMouseInput { moveTo(Offset(700f, 500f)) }
        waitForIdle()
        onNodeWithText("Navegación").assertDoesNotExist()
    }

    @Test
    fun elMenuTieneElPanelConSuPin() = runDesktopComposeUiTest(1280, 800) {
        abrir("menu.docx", UiConfig())
        onNodeWithText("Navegación").assertDoesNotExist()
        onNodeWithContentDescription("Menú").performClick()
        waitForIdle()
        captura("menu-panel")
        onNodeWithText("Ver panel de navegación").performClick()
        waitForIdle()
        onNodeWithText("Navegación").assertExists()
        onNodeWithContentDescription("Ocultar el panel de navegación").performClick()
        waitForIdle()
        onNodeWithText("Navegación").assertDoesNotExist()
    }

    @Test
    fun ladoYGrosor() {
        for (side in BarSide.entries) runDesktopComposeUiTest(1280, 800) {
            abrir("lado-$side.docx", UiConfig(navigationPane = true, navigationSide = side, navigationSize = 300f, navigationTextSize = 18f, navigationFont = "Caladea"))
            captura("panel-$side")
            val r = onNodeWithText("Navegación").sitio()
            when (side) {
                BarSide.LEFT -> cerca(r.left, 12f)
                BarSide.RIGHT -> cerca(r.left, 1280f - 300f + 12f)
                BarSide.TOP -> assertTrue(r.top < 250f)
                BarSide.BOTTOM -> assertTrue(r.top > 400f)
            }
        }
    }

    @Test
    fun buscarEnElPanelYVolverALosTitulos() = runDesktopComposeUiTest(1280, 800) {
        // Oculto: buscar lo abre y al cerrar se queda con los títulos, hasta pulsar ✕ (Ocram, 2026-12-27).
        val e = abrir("buscar.docx", UiConfig())
        control(Key.F)
        waitForIdle()
        onNode(hasSetTextAction() and hasText("Buscar")).assertIsFocused().performTextInput("faro")
        waitForIdle()
        onNodeWithText("61 resultados").assertExists()
        onAllNodesWithText("Segunda parte").assertCountEquals(0)
        val frases = onAllNodes(hasText("faro de la isla", substring = true) and hasClickAction())
        val texto = frases.onFirst().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].single().text
        assertTrue(texto.startsWith("…") && texto.endsWith("…"), texto)
        // Intro va a la primera y su frase queda marcada; un clic en otra lleva a ella.
        onNode(hasSetTextAction() and hasText("faro")).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        onNodeWithText("1 de 61").assertExists()
        frases[0].assertIsSelected()
        frases[3].performClick()
        waitForIdle()
        captura("buscar-panel")
        onNodeWithText("4 de 61").assertExists()
        assertEquals(4, e.selection.start.paragraph)
        assertEquals("faro", e.selectedText())
        // La anterior a la primera es la última del documento, y la lista va hasta ella.
        repeat(4) { onNodeWithContentDescription("Anterior").performClick() }
        waitForIdle()
        onNodeWithText("61 de 61").assertExists()
        onNode(hasText("Texto final con un FARO", substring = true) and hasClickAction()).assertIsSelected()
        onNodeWithContentDescription("Cerrar la búsqueda").performClick()
        waitForIdle()
        onNodeWithText("Navegación").assertExists()
        onNode(hasText("Segunda parte") and hasClickAction()).assertExists()
        onNode(hasSetTextAction() and hasText("Buscar")).assertDoesNotExist()
        onNodeWithContentDescription("Ocultar el panel de navegación").performClick()
        waitForIdle()
        onNodeWithText("Navegación").assertDoesNotExist()
        assertFalse(Regex("\"panelNavegacion\"\\s*:\\s*true").containsMatchIn(storage.files["interfaz.json"] ?: ""), "buscar no cambia cuándo se ve")
    }

    @Test
    fun reemplazarEnElPanel() = runDesktopComposeUiTest(1280, 800) {
        val e = abrir("reemplazar.docx", UiConfig(navigationPane = true))
        control(Key.H)
        waitForIdle()
        onNodeWithText("Navegación").assertDoesNotExist()
        onNode(hasSetTextAction() and hasText("Buscar")).performTextInput("faro")
        onNode(hasSetTextAction() and hasText("faro")).performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
        onNode(hasSetTextAction() and hasText("Reemplazar con")).assertIsFocused().performTextInput("castillo")
        captura("reemplazar-panel")
        onNodeWithText("Reemplazar todo").performClick()
        waitForIdle()
        onNodeWithText("Sin resultados").assertExists()
        assertTrue("castillo de la isla" in e.source(1).text)
        // Al cerrar vuelven los títulos.
        onNodeWithContentDescription("Cerrar la búsqueda").performClick()
        waitForIdle()
        onNodeWithText("Navegación").assertExists()
        onNode(hasText("Segunda parte") and hasClickAction()).assertExists()
    }

    /** Al buscar y al cerrar la búsqueda, el panel sigue en su sitio y con su tamaño (Ocram, 2026-12-27). */
    @Test
    fun buscarNoMueveElPanel() {
        for ((w, h) in listOf(1280 to 800, 800 to 1280, 590 to 900, 360 to 740)) for (side in BarSide.entries) runDesktopComposeUiTest(w, h) {
            abrir("sitio$w$side.docx", UiConfig(navigationPane = true, navigationSide = side))
            fun panel(cerrar: String) = onNodeWithContentDescription(cerrar).sitio().let { Offset(it.right, it.top) }
            val antes = panel("Ocultar el panel de navegación")
            onNodeWithContentDescription("Buscar en el documento").performClick()
            waitForIdle()
            onNode(hasSetTextAction() and hasText("Buscar")).performTextInput("faro")
            waitForIdle()
            if (side == BarSide.LEFT) captura("buscar-sitio-$w")
            assertEquals(antes, panel("Cerrar la búsqueda"), "buscando, $side en $w")
            onNodeWithContentDescription("Cerrar la búsqueda").performClick()
            waitForIdle()
            assertEquals(antes, panel("Ocultar el panel de navegación"), "al cerrar, $side en $w")
        }
    }

    /** En un teléfono, se busca en el panel, en su lado, y se llega a los resultados. */
    @Test
    fun buscarEnUnTelefono() {
        for ((w, h) in listOf(360 to 740, 740 to 340)) runDesktopComposeUiTest(w, h) {
            abrir("movil$w.docx", UiConfig(navigationPane = true, touchMode = true))
            captura("movil-titulos-$w")
            control(Key.H)
            waitForIdle()
            onNode(hasSetTextAction() and hasText("Buscar")).performTextInput("faro")
            waitForIdle()
            captura("movil-buscar-$w")
            val campo = onNode(hasSetTextAction() and hasText("faro")).sitio()
            assertTrue(campo.right <= w && campo.bottom <= h, "$campo")
            onAllNodes(hasText("faro de la isla", substring = true) and hasClickAction()).let { frases ->
                // Si no caben todos los botones y los resultados, el panel se desplaza con el dedo.
                repeat(3) { root().performTouchInput { swipe(campo.topLeft + Offset(100f, 20f), Offset(campo.left + 100f, 0f), 200) } }
                waitForIdle()
                captura("movil-resultados-$w")
                frases.onFirst().assertIsDisplayed()
                // Al pulsar un resultado, la coincidencia queda a la vista también a lo ancho.
                val eje = androidx.compose.ui.semantics.SemanticsProperties.HorizontalScrollAxisRange
                fun desplazado() = onAllNodes(SemanticsMatcher.keyIsDefined(eje)).fetchSemanticsNodes().map { it.config[eje].value() }
                val antes = desplazado()
                frases.onFirst().performClick()
                waitForIdle()
                captura("movil-coincidencia-$w")
                // Al 100 % está más a la derecha de lo que se ve; ajustado al ancho de la ventana, más a la izquierda. En los dos casos, el documento se mueve hasta ella.
                if (w == 360) assertTrue(desplazado().any { abs(it - 110f) < 3f || abs(it - 25f) < 3f }, "$antes ${desplazado()}")
            }
        }
    }

    @Test
    fun lasFrasesNoPartenPalabras() {
        val text = "Uno dos tres cuatro cinco seis siete ocho nueve diez once doce trece catorce quince dieciséis diecisiete dieciocho diecinueve veinte"
        val k = text.indexOf("once")
        val s = FindSnippet.of(text, k, k + 4)
        assertEquals("once", s.match)
        assertTrue(text.contains(" " + s.before + s.match + s.after + " "), "$s")
        // Corto: entero. Con tabulaciones e imágenes, en una sola línea.
        assertEquals(FindSnippet("a ", "b", " c"), FindSnippet.of("a\tb\uFFFC\nc", 2, 3))
        val largo = "x".repeat(300)
        assertEquals(32, FindSnippet.of(largo, 100, 101).before.length)
    }

    @Test
    fun ajustesEnInterfazJson() {
        val ui = UiConfig(navigationPane = true, navigationPinned = false, navigationSide = BarSide.RIGHT, navigationSize = 350f, navigationTextSize = 16f, navigationFont = "Carlito")
        assertEquals(ui, UiConfig.parse(Json.parse(ui.toJson())))
        // Un archivo de antes: el panel oculto sigue oculto y el que se veía, fijo.
        assertEquals(false to true, UiConfig.parse(Json.parse("{ \"panelNavegacion\": false }")).let { it.navigationPane to it.navigationPinned })
        assertFailsWith<ConfigException> { UiConfig.parse(Json.parse("{ \"grosorPanelNavegacion\": 5 }")) }
        assertEquals(UiConfig(), ui.withDefaultOptions())
    }
}
