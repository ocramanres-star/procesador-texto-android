package com.procesadortexto.shared.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.IntSize
import com.procesadortexto.shared.App
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.BarSide
import com.procesadortexto.shared.config.ButtonPlace
import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.config.RibbonConfig
import com.procesadortexto.shared.config.RibbonEdit
import com.procesadortexto.shared.config.RibbonGroup
import com.procesadortexto.shared.config.RibbonTab
import com.procesadortexto.shared.config.TextSide
import com.procesadortexto.shared.config.UiConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Personalizar la cinta y colocar las barras (RF-061, RF-059, RF-063). */
@OptIn(ExperimentalTestApi::class)
class PersonalizarCintaTest {
    private val files = object : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private fun documento(texto: String) = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo).let {
        it.type(texto)
        it.document.save()
    }

    private fun ComposeUiTest.abrir(name: String, storage: MemoryConfigStorage) {
        val bytes = documento((1..60).joinToString("\n") { "Línea $it del documento" })
        setContent { App(files, PickedFile(name) { bytes }, storage) }
        waitUntil(timeoutMillis = 10_000) { InstanceRegistry.allDocuments().any { it.name == name } }
        waitForIdle()
    }

    private fun interfaz(ui: UiConfig) = MemoryConfigStorage().also { it.files["interfaz.json"] = ui.toJson() }

    private fun cinta(storage: MemoryConfigStorage) = RibbonConfig.parse(Json.parse(storage.files["cinta.json"]!!)).withNewButtons()

    @Test
    fun clicDerechoMueveQuitaYPoneEnLaBarraRapida() = runDesktopComposeUiTest(1200, 800) {
        val storage = MemoryConfigStorage()
        abrir("clic.docx", storage)
        fun menu(boton: String, opcion: String) {
            onAllNodesWithContentDescription(boton, substring = true).onLast().performMouseInput { rightClick() }
            waitForIdle()
            onNodeWithText(opcion).performClick()
            waitForIdle()
        }
        menu("Negrita", "Mover a la izquierda")
        val fuente = cinta(storage).tabs.first { it.name == "Inicio" }.groups.first { it.name == "Fuente" }.commands
        assertEquals(fuente.indexOf("reducirTamano") - 1, fuente.indexOf("negrita"))
        menu("Negrita", "Añadir a la barra rápida")
        assertEquals("negrita", cinta(storage).quickAccess.last())
        menu("Negrita", "Quitar de la cinta")
        assertFalse("negrita" in cinta(storage).tabs.first { it.name == "Inicio" }.groups.flatMap { it.commands })
        onAllNodesWithContentDescription("Negrita", substring = true).assertCountEquals(1)
        menu("Negrita", "Quitar de la barra rápida")
        onAllNodesWithContentDescription("Negrita", substring = true).assertCountEquals(0)
    }

    @Test
    fun opcionesCinta() = runDesktopComposeUiTest(1200, 900) {
        val storage = MemoryConfigStorage()
        abrir("opciones.docx", storage)
        // Siempre se puede llegar a Opciones por el menú ☰.
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Opciones…").performClick()
        opciones(OptionsTab.TOOLS)
        waitForIdle()
        onNodeWithText("Pestaña nueva").performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("Cambiar nombre…").performClick()
        waitForIdle()
        onNodeWithTag("nombreCinta").performTextReplacement("Mis cosas")
        onAllNodesWithText("Aceptar").onLast().performClick()
        waitForIdle()
        onNodeWithTag("buscarHerramienta").performScrollTo().performTextInput("ortografia")
        waitForIdle()
        val lista = onNodeWithTag("todasLasHerramientas")
        lista.onChildren().assertCountEquals(1)
        lista.onChildAt(0).performClick()
        onNodeWithText("Añadir").performScrollTo().performClick()
        waitForIdle()
        var mia = cinta(storage).tabs.first { it.name == "Mis cosas" }
        assertEquals(listOf("revisarOrtografia"), mia.groups.single().commands)
        captura("cinta")
        // La barra rápida se personaliza en la página de la barra superior: arrastrar otra herramienta a ella.
        onNodeWithTag("listaCinta").onChildren().filter(hasText("Barra rápida")).assertCountEquals(0)
        opciones(OptionsTab.TOP)
        onNodeWithTag("buscarHerramienta").performScrollTo().performTextReplacement("salto de página")
        waitForIdle()
        onNodeWithTag("todasLasHerramientas").performScrollTo()
        onAllNodesWithText("Pestaña nueva").assertCountEquals(0)
        onNodeWithTag("listaCinta").performScrollToIndex(0)
        waitForIdle()
        val origen = lista.onChildAt(0).fetchSemanticsNode().boundsInRoot.center
        val destino = onNodeWithTag("listaCinta").onChildAt(0).fetchSemanticsNode().boundsInRoot.center
        onAllNodes(isRoot()).onLast().performMouseInput {
            moveTo(origen)
            press()
            moveTo(origen + Offset(30f, 0f))
            moveTo(destino)
        }
        mainClock.advanceTimeBy(200)
        captura("arrastre")
        onAllNodes(isRoot()).onLast().performMouseInput { release() }
        waitForIdle()
        assertTrue("saltoPagina" in cinta(storage).quickAccess)
        // Cancelar deja la cinta como estaba al abrir el cuadro.
        onNodeWithText("Cancelar").performClick()
        waitForIdle()
        assertTrue(RibbonEdit.sameButtons(RibbonEdit.factory(), cinta(storage)))
    }

    @Test
    fun soltarEnLaLista() {
        val r = RibbonConfig(listOf("guardar"), listOf(
            RibbonTab("Uno", listOf(RibbonGroup("A", listOf("a", "b")), RibbonGroup("B", listOf("c")))),
            RibbonTab("Dos", listOf(RibbonGroup("C", emptyList()))),
        ))
        assertEquals(8, ribbonItems(r, 0).size)
        val b = RibbonLoad.Item(RibbonItem.Button(ButtonPlace(0, 0, 1)))
        assertEquals(listOf("b", "c"), dropOnRibbon(r, b, RibbonItem.Group(0, 1), true, 0)!!.tabs[0].groups[1].commands)
        assertEquals(listOf("b"), dropOnRibbon(r, b, RibbonItem.Tab(1), true, 0)!!.tabs[1].groups[0].commands)
        assertNull(dropOnRibbon(r, b, RibbonItem.Button(ButtonPlace(0, 0, 0)), true, 0), "ya está ahí")
        val grupo = RibbonLoad.Item(RibbonItem.Group(0, 0))
        assertEquals(listOf("B", "A"), dropOnRibbon(r, grupo, RibbonItem.Button(ButtonPlace(0, 1, 0)), true, 0)!!.tabs[0].groups.map { it.name })
        assertNull(dropOnRibbon(r, grupo, RibbonItem.Tab(ButtonPlace.QUICK), true, 0))
        assertEquals(listOf("Dos", "Uno"), dropOnRibbon(r, RibbonLoad.Item(RibbonItem.Tab(0)), RibbonItem.Tab(1), true, 0)!!.tabs.map { it.name })
        assertEquals(listOf("guardar", "x"), dropOnRibbon(r, RibbonLoad.Command("x"), RibbonItem.Button(ButtonPlace.quick(0)), true, -1)!!.quickAccess)
        val (sitio, movida) = step(r, RibbonItem.Group(0, 0), true)!!
        assertEquals(RibbonItem.Group(0, 1), sitio)
        assertEquals(listOf("B", "A"), movida.tabs[0].groups.map { it.name })
    }

    /** Las pestañas de la cinta con solo iconos (Ocram, 2026-12-24): se dicen, se pulsan y se cambia su icono. */
    @Test
    fun pestanasConSoloIconos() = runDesktopComposeUiTest(1200, 800) {
        val storage = interfaz(UiConfig(tabMode = "icono"))
        abrir("iconos.docx", storage)
        onNodeWithText("Insertar").assertDoesNotExist()
        onNodeWithContentDescription("Insertar").performClick()
        waitForIdle()
        onNodeWithContentDescription("Tabla", substring = true).assertExists()
        onNodeWithContentDescription("Vista").performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText("Cambiar icono…").performClick()
        waitForIdle()
        onNodeWithText("Icono de Pestaña Vista").assertExists()
        onNodeWithText("Escribe o pega uno").performTextInput("★")
        onNodeWithText("Usar").performClick()
        waitForIdle()
        assertEquals("★", cinta(storage).icons["pestana-Vista"])
        onNodeWithText("★").assertExists()
    }

    /** Los grupos se reparten por igual y ocupan todo el alto de las filas. */
    @Test
    fun lasHerramientasLlenanLasFilas() = runDesktopComposeUiTest(1200, 800) {
        abrir("filas.docx", interfaz(UiConfig(ribbonRows = 2, groupNames = true, groupNameSize = 14f)))
        fun en(name: String) = onAllNodesWithContentDescription(name, substring = true).onLast().fetchSemanticsNode().boundsInRoot
        assertEquals(en("Pegar (").top, en("Negrita").top)
        assertEquals(en("Copiar (").top, en("Tachado").top)
        assertTrue(en("Copiar (").top >= en("Pegar (").bottom - 1)
        onNodeWithText("Portapapeles").assertExists()
    }

    @Test
    fun lasBarrasVanAlLadoElegido() = runDesktopComposeUiTest(1200, 800) {
        val storage = interfaz(UiConfig(topBarSide = BarSide.LEFT, toolBarSide = BarSide.RIGHT, bottomBarSide = BarSide.TOP, ribbonRows = 2))
        abrir("lados.docx", storage)
        val inicio = onNodeWithText("Inicio").fetchSemanticsNode().boundsInRoot
        val insertar = onNodeWithText("Insertar").fetchSemanticsNode().boundsInRoot
        assertTrue(inicio.right < 200 && insertar.top >= inicio.bottom - 1, "pestañas de la cinta a la izquierda, una debajo de otra")
        val negrita = onNodeWithContentDescription("Negrita", substring = true).fetchSemanticsNode().boundsInRoot
        assertTrue(negrita.left > 1000, "herramientas a la derecha")
        assertTrue(onNodeWithContentDescription("Menú").fetchSemanticsNode().boundsInRoot.top < 60, "la inferior, arriba")
        captura("lados")
    }

    /** Una barra oculta a la izquierda sale al llevar el ratón a ese borde. */
    @Test
    fun laBarraOcultaSalePorSuLado() = runDesktopComposeUiTest(1200, 800) {
        val storage = interfaz(UiConfig(toolBarSide = BarSide.LEFT, toolBarPinned = false))
        abrir("borde.docx", storage)
        fun negrita() = onAllNodesWithContentDescription("Negrita", substring = true)
        negrita().assertCountEquals(0)
        val root = onAllNodes(isRoot()).onFirst()
        root.performMouseInput { moveTo(Offset(1f, 400f)) }
        waitForIdle()
        negrita().assertCountEquals(1)
        root.performMouseInput { moveTo(Offset(700f, 400f)) }
        waitForIdle()
        negrita().assertCountEquals(0)
        // Un clic en una pestaña de la cinta, que está arriba, también la saca, y no se va al salir de la pestaña.
        onNodeWithText("Inicio").performMouseInput { click() }
        waitForIdle()
        root.performMouseInput { moveTo(Offset(600f, 300f)) }
        waitForIdle()
        negrita().assertCountEquals(1)
        root.performMouseInput { moveTo(Offset(10f, 300f)); moveTo(Offset(700f, 300f)) }
        waitForIdle()
        negrita().assertCountEquals(0)
    }

    @Test
    fun cadaLadoTieneSuBorde() {
        val b = EdgeBars()
        val todos = BarSide.entries.toSet()
        fun en(x: Float, y: Float) = b.pointerAt(Offset(x, y), IntSize(1000, 600), { 4f }, false, todos)
        for ((p, lado) in listOf(Offset(500f, 1f) to BarSide.TOP, Offset(500f, 599f) to BarSide.BOTTOM, Offset(1f, 300f) to BarSide.LEFT, Offset(998f, 300f) to BarSide.RIGHT)) {
            en(p.x, p.y)
            assertEquals(setOf(lado), b.shown)
            en(500f, 300f)
            assertEquals(emptySet(), b.shown)
        }
    }

    /** Capturas de cada reparto y posición, con CAPTURAR_OPCIONES=<carpeta>. */
    @Test
    fun capturas() {
        if (System.getenv("CAPTURAR_OPCIONES") == null) return
        val lados = BarSide.entries
        val casos = buildMap {
            put("filas2", UiConfig(ribbonRows = 2))
            put("filas3texto", UiConfig(ribbonRows = 3, buttonMode = "iconoTexto"))
            put("linea4", UiConfig(ribbonPerLine = 4))
            for (l in lados) put("todo-${l.id}", UiConfig(topBarSide = l, toolBarSide = l, documentTabsSide = l, bottomBarSide = l, ribbonRows = 2, ribbonColumns = 2))
            put("solo-iconos", UiConfig(tabMode = "icono", ribbonRows = 2, groupNames = true))
            put("solo-iconos-izq", UiConfig(tabMode = "icono", topBarSide = BarSide.LEFT, toolBarSide = BarSide.LEFT, ribbonColumns = 2, groupNames = true, groupNameSize = 8f))
            put("texto-al-lado", UiConfig(tabMode = "iconoTexto", topTextSide = TextSide.RIGHT, buttonMode = "iconoTexto", textSide = TextSide.RIGHT, ribbonRows = 3))
            put("texto-al-lado-izq", UiConfig(tabMode = "iconoTexto", topTextSide = TextSide.RIGHT, topBarSide = BarSide.LEFT, toolBarSide = BarSide.LEFT, buttonMode = "iconoTexto", textSide = TextSide.RIGHT, groupNames = true))
            put("icono-a-la-derecha", UiConfig(tabMode = "iconoTexto", topTextSide = TextSide.LEFT, topBarSide = BarSide.LEFT, toolBarSide = BarSide.LEFT, buttonMode = "iconoTexto", textSide = TextSide.LEFT))
            put("tamanos", UiConfig(topScale = 150f, topFont = "Caladea", groupNames = true, groupNameSize = 16f, groupFont = "Liberation Serif", ribbonRows = 2))
            put("izq-texto", UiConfig(topBarSide = BarSide.LEFT, toolBarSide = BarSide.LEFT, buttonMode = "iconoTexto"))
            put("der-solotexto", UiConfig(toolBarSide = BarSide.RIGHT, buttonMode = "texto", ribbonPerLine = 3))
            put("tactil-izq", UiConfig(topBarSide = BarSide.LEFT, toolBarSide = BarSide.LEFT, bottomBarSide = BarSide.RIGHT, touchMode = true))
        }
        for ((nombre, ui) in casos) for ((w, h) in listOf(1280 to 800, 800 to 1280)) runDesktopComposeUiTest(w, h) {
            abrir("$nombre$w.docx", interfaz(ui))
            captura("$nombre-$w")
        }
        for ((w, h) in listOf(1280 to 800, 480 to 900)) runDesktopComposeUiTest(w, h) {
            abrir("op$w.docx", MemoryConfigStorage())
            onNodeWithContentDescription("Menú").performClick()
            onNodeWithText("Opciones…").performClick()
            waitForIdle()
            for (t in OptionsTab.entries) {
                opciones(t)
                captura("opc-$t-$w")
            }
        }
    }

    private fun ComposeUiTest.captura(name: String) {
        val dir = System.getenv("CAPTURAR_OPCIONES") ?: return
        javax.imageio.ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", java.io.File(dir, "$name.png"))
    }

    /** «Personalizar…» lleva a la barra de la herramienta, con su Personalización a la vista (Ocram, 2026-12-27). */
    @Test
    fun personalizarAbreLaPaginaDeSuBarra() = runDesktopComposeUiTest(1200, 900) {
        abrir("ir.docx", MemoryConfigStorage())
        onAllNodesWithContentDescription("Negrita", substring = true).onLast().performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText("Personalizar la cinta…").performClick()
        waitForIdle()
        onNodeWithText("Personalización").assertIsDisplayed()
        onNodeWithText("Pestañas y grupos").assertIsDisplayed()
        captura("ir-herramientas")
        onNodeWithText("Cancelar").performClick()
        waitForIdle()
        onAllNodesWithContentDescription("Guardar", substring = true).onFirst().performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText("Personalizar la barra rápida…").performClick()
        waitForIdle()
        onNodeWithTag("listaCinta").assertIsDisplayed()
        onAllNodesWithText("Pestañas y grupos").assertCountEquals(0)
        captura("ir-superior")
    }
}
