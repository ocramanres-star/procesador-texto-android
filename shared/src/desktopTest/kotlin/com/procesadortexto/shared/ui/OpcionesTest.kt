package com.procesadortexto.shared.ui

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import com.procesadortexto.shared.App
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Cuadro Opciones por grupos y con la fuente en un desplegable (RF-059, Ocram 2026-12-23). */
@OptIn(ExperimentalTestApi::class)
class OpcionesTest {
    private val files = object : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    @Test
    fun laFuenteSeEligeEnUnDesplegable() = runDesktopComposeUiTest(1200, 1300) {
        val storage = MemoryConfigStorage()
        setContent { App(files, null, storage) }
        waitForIdle()
        onNodeWithText("Archivo").performClick()
        waitForIdle()
        onNodeWithContentDescription("Opciones").performClick()
        waitForIdle()
        // Se abre en el grupo Interfaz; la fuente está en Apariencia (Ocram, 2026-12-27).
        onNodeWithText("Cuándo se ve la barra superior").assertExists()
        opciones(OptionsTab.APPEARANCE)
        onNodeWithText("Caladea").assertDoesNotExist()
        captura("opciones")
        onNodeWithText("Sistema  ▾").performClick()
        waitForIdle()
        captura("fuentes")
        onNodeWithText("Caladea").performClick()
        waitForIdle()
        onNodeWithText("Caladea  ▾").assertExists()
        // Cada barra tiene su pestaña y sus propios valores (Ocram, 2026-12-24).
        opciones(OptionsTab.TOP)
        for (g in listOf("Qué muestra", "Tamaño", "Texto", "Posición", "Personalización")) onNodeWithText(g).assertExists()
        onNodeWithContentDescription("Pestañas (Archivo, Inicio…): solo icono").performClick()
        opciones(OptionsTab.TOOLS)
        for (g in listOf("Qué muestra", "Nombres de los grupos", "Tamaño", "Texto de las herramientas", "Reparto", "Posición", "Personalización")) onNodeWithText(g).assertExists()
        onNodeWithText("Mostrar el nombre de cada grupo").performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("Tamaño de los nombres: 10").assertExists()
        opciones(OptionsTab.DOCUMENT_TABS)
        onNodeWithText("Pestañas de los documentos abiertos").assertExists()
        opciones(OptionsTab.SCROLLBARS)
        onNodeWithText("Barras de desplazamiento").assertExists()
        onNodeWithText("Aceptar").performClick()
        waitForIdle()
        val ui = com.procesadortexto.shared.config.UiConfig.parse(com.procesadortexto.shared.config.Json.parse(storage.files["interfaz.json"]!!))
        assertEquals(com.procesadortexto.shared.config.UiConfig(font = "Caladea", tabMode = "icono", groupNames = true), ui)
    }

    /** La letra del propio cuadro: su tamaño y su fuente se ven al momento y Cancelar los deshace (RF-059, Ocram 2026-12-31). */
    @Test
    fun laLetraDelCuadroOpciones() = runDesktopComposeUiTest(1200, 1000) {
        val storage = MemoryConfigStorage()
        fun guardado() = com.procesadortexto.shared.config.UiConfig.parse(com.procesadortexto.shared.config.Json.parse(storage.files["interfaz.json"]!!))
        setContent { App(files, null, storage) }
        waitForIdle()
        fun abrir() {
            onNodeWithText("Archivo").performClick()
            waitForIdle()
            onNodeWithContentDescription("Opciones").performClick()
            waitForIdle()
            opciones(OptionsTab.APPEARANCE)
        }
        // El título, una pestaña, una opción y un botón.
        fun altos() = listOf(hasText("Opciones"), hasText("Apariencia"), hasText("Fuente de la interfaz"), hasText("Cancelar"))
            .map { onAllNodes(it, useUnmergedTree = true).onLast().fetchSemanticsNode().size.height }
        fun tamano(valor: Float) {
            onNodeWithText("Tamaño del texto: ", substring = true).performScrollTo()
            onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.SetProgress)).onLast()
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(valor) }
            waitForIdle()
        }
        abrir()
        val cinta = onNodeWithText("Archivo").fetchSemanticsNode().size
        val antes = altos()
        tamano(24f)
        onNodeWithText("Tamaño del texto: 24").assertExists()
        for ((a, b) in antes.zip(altos())) assertEquals(1.5f, b.toFloat() / a, 0.12f, "$antes ${altos()}")
        assertEquals(cinta, onNodeWithText("Archivo").fetchSemanticsNode().size, "la cinta no cambia")
        onNodeWithText("La de la interfaz  ▾").performScrollTo().performClick()
        waitForIdle()
        captura("letra-menu")
        onNodeWithText("Caladea").performClick()
        waitForIdle()
        captura("letra-24")
        onNodeWithText("Cancelar").performClick()
        waitForIdle()
        abrir()
        assertEquals(antes, altos(), "Cancelar lo deshace")
        tamano(28f)
        captura("letra-28")
        for (t in listOf(OptionsTab.TOOLS, OptionsTab.TOUCH, OptionsTab.THEMES)) { opciones(t); captura("letra-28-$t") }
        onNodeWithText("Aceptar").performClick()
        waitForIdle()
        assertEquals(com.procesadortexto.shared.config.UiConfig(optionsTextSize = 28f), guardado())
        assertEquals(com.procesadortexto.shared.config.UiConfig(), guardado().withDefaultOptions())
    }

    /** Los elementos de la barra inferior se ordenan con las flechas y arrastrando (RF-059, Ocram 2026-12-27). */
    @Test
    fun ordenarLaBarraInferior() = runDesktopComposeUiTest(1280, 1100) {
        val storage = MemoryConfigStorage()
        val bytes = com.procesadortexto.shared.docx.BlankDocument.create()
        setContent { App(files, PickedFile("orden.docx") { bytes }, storage) }
        waitUntil(timeoutMillis = 10_000) { InstanceRegistry.allDocuments().any { it.name == "orden.docx" } }
        waitForIdle()
        fun x(text: String) = onAllNodesWithText(text).onFirst().fetchSemanticsNode().boundsInRoot.left
        assertTrue(x("Página 1 de 1") < x("0 palabras"))
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Opciones…").performClick()
        opciones(OptionsTab.BOTTOM)
        onNodeWithContentDescription("Bajar Página actual").performScrollTo().performClick()
        waitForIdle()
        assertTrue(x("Página 1 de 1") > x("0 palabras"), "se ve al momento")
        // El porcentaje, arrastrado hasta la primera línea.
        val origen = onNodeWithText("Porcentaje del zoom").performScrollTo().fetchSemanticsNode().boundsInRoot.center
        val destino = onNodeWithText("Número de palabras").fetchSemanticsNode().boundsInRoot.center
        val raiz = onAllNodes(isRoot()).onLast()
        raiz.performMouseInput {
            moveTo(origen)
            press()
            moveTo(origen - androidx.compose.ui.geometry.Offset(0f, 30f))
            moveTo(destino)
        }
        captura("orden-barra")
        raiz.performMouseInput { release() }
        waitForIdle()
        onNodeWithText("Aceptar").performClick()
        waitForIdle()
        assertTrue(onNode(hasText("%", substring = true) and hasClickAction()).fetchSemanticsNode().boundsInRoot.left < x("0 palabras"))
        val ui = com.procesadortexto.shared.config.UiConfig.parse(com.procesadortexto.shared.config.Json.parse(storage.files["interfaz.json"]!!))
        assertEquals(listOf("porcentajeZoom", "palabras", "pagina", "idioma"), ui.statusOrder.take(4).map { it.id })
        assertEquals(com.procesadortexto.shared.config.StatusItem.entries.toSet(), ui.statusOrder.toSet())
    }

    /** Un orden a medias se completa, y un nombre desconocido se avisa. */
    @Test
    fun ordenDeLaBarraInferiorEnInterfazJson() {
        fun leer(t: String) = com.procesadortexto.shared.config.UiConfig.parse(com.procesadortexto.shared.config.Json.parse(t))
        val order = leer("{ \"ordenBarraInferior\": [\"acercar\", \"pagina\"] }").statusOrder
        assertEquals(listOf("acercar", "pagina", "palabras"), order.take(3).map { it.id })
        assertEquals(com.procesadortexto.shared.config.StatusItem.entries.size, order.size)
        kotlin.test.assertFailsWith<com.procesadortexto.shared.config.ConfigException> { leer("{ \"ordenBarraInferior\": [\"reloj\"] }") }
    }

    /** En un teléfono, en vertical y en horizontal y con la letra grande, se ven enteros los tres botones (Ocram, 2026-12-24). */
    @Test
    fun losBotonesSeVenEnUnTelefono() {
        for ((w, h) in listOf(360 to 740, 740 to 340)) for (letra in listOf(1f, 1.3f)) runDesktopComposeUiTest(w, h) {
            val storage = MemoryConfigStorage()
            setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1f, letra),
                ) { App(files, null, storage) }
            }
            waitForIdle()
            onNodeWithContentDescription("Menú").performClick()
            onNodeWithText("Opciones…").performClick()
            waitForIdle()
            captura("telefono-$w-$letra")
            for (t in OptionsTab.entries) {
                opciones(t)
                for (b in listOf("Restaurar predeterminados", "Cancelar", "Aceptar")) {
                    val n = onNodeWithText(b).fetchSemanticsNode()
                    val r = n.boundsInRoot
                    assertTrue(r.width >= n.size.width - 1 && r.height >= n.size.height - 1 && r.height > 14 && r.width > 40, "$t, $b en $w x $h: $r de ${n.size}")
                }
            }
            onNodeWithText("Aceptar").performClick()
            waitForIdle()
            onNodeWithText("Aceptar").assertDoesNotExist()
        }
    }

    /** Con CAPTURAR_OPCIONES=<carpeta>, guarda la imagen del cuadro. */
    private fun ComposeUiTest.captura(name: String) {
        val dir = System.getenv("CAPTURAR_OPCIONES") ?: return
        val img = onAllNodes(isRoot()).onLast().captureToImage()
        javax.imageio.ImageIO.write(img.toAwtImage(), "png", java.io.File(dir, "$name.png"))
    }
}
