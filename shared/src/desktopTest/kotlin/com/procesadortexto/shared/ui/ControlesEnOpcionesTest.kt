package com.procesadortexto.shared.ui

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import com.procesadortexto.shared.App
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.ConfigPackage
import com.procesadortexto.shared.config.GestureAction
import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.config.UiConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Opciones > Controles (RF-065) y exportar o importar la configuración (RF-066). */
@OptIn(ExperimentalTestApi::class)
class ControlesEnOpcionesTest {
    private var saved: ByteArray? = null
    private var toOpen: ByteArray? = null
    private val files = object : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickFile(mimeTypes: List<String>, onPicked: (PickedFile?) -> Unit) = onPicked(toOpen?.let { b -> PickedFile("conf.zip") { b } })
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
        override fun pickZipTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(SaveTarget(suggestedName, write = { saved = it }))
    }

    private fun ComposeUiTest.abrirOpciones(storage: MemoryConfigStorage) {
        setContent { App(files, null, storage) }
        waitForIdle()
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Opciones…").performClick()
        waitForIdle()
    }

    private fun MemoryConfigStorage.ui() = UiConfig.parse(Json.parse(files["interfaz.json"]!!))

    @Test
    fun cambiarUnGesto() = runDesktopComposeUiTest(1200, 1000) {
        val storage = MemoryConfigStorage()
        abrirOpciones(storage)
        for (t in OptionsGroup.CONTROLS.tabs) { opciones(t); captura("controles-$t") }
        opciones(OptionsTab.MOUSE)
        // Botón derecho y botón central: el segundo "Pegar" es el del central.
        onAllNodes(hasText("Pegar") and hasClickAction()).onLast().performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("Aceptar").performClick()
        waitForIdle()
        assertEquals(GestureAction.PASTE, storage.ui().controls.mouse.middle)
        assertEquals(GestureAction.MENU, storage.ui().controls.mouse.right)
    }

    @Test
    fun quitarUnAtajoYCancelarLoDevuelve() = runDesktopComposeUiTest(1200, 1000) {
        val storage = MemoryConfigStorage()
        abrirOpciones(storage)
        val before = storage.files["atajos.json"]
        opciones(OptionsTab.KEYBOARD)
        onNodeWithTag("buscarAtajo").performTextInput("Negrita")
        waitForIdle()
        captura("atajos")
        onAllNodesWithText("✕").onFirst().performClick()
        waitForIdle()
        assertTrue(storage.files["atajos.json"] != before)
        onNodeWithText("Cancelar").performClick()
        waitForIdle()
        assertEquals(before?.let(Json::parse), storage.files["atajos.json"]?.let(Json::parse))
    }

    @Test
    fun exportarEImportarDesdeOpciones() = runDesktopComposeUiTest(1200, 1000) {
        val storage = MemoryConfigStorage()
        abrirOpciones(storage)
        // Un cambio de Opciones aún sin aceptar también se exporta.
        opciones(OptionsTab.APPEARANCE)
        onNodeWithText("Sistema  ▾").performClick()
        waitForIdle()
        onNodeWithText("Caladea").performClick()
        waitForIdle()
        opciones(OptionsTab.FILES)
        captura("archivos")
        onNode(hasText("Exportar configuración", substring = true) and hasClickAction()).performScrollTo().performClick()
        waitForIdle()
        captura("exportar")
        onNodeWithText("No elegir ninguno").performClick()
        onNodeWithText("interfaz.json").performClick()
        onNodeWithText("atajos.json").performClick()
        onNodeWithText("Exportar…").performClick()
        waitUntil(timeoutMillis = 5000) { saved != null }
        waitForIdle()
        assertEquals(setOf("interfaz.json", "atajos.json"), ConfigPackage.read(assertNotNull(saved)).map { it.name }.toSet())
        assertTrue(storage.files["interfaz.json"]?.contains("Caladea") != true)
        onNodeWithText("Cancelar").performClick()
        waitForIdle()

        // Importar solo la interfaz: se aplica al momento.
        toOpen = saved
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Opciones…").performClick()
        waitForIdle()
        opciones(OptionsTab.FILES)
        onNode(hasText("Importar configuración", substring = true) and hasClickAction()).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Importar").fetchSemanticsNodes().isNotEmpty() }
        captura("importar")
        onNodeWithText("atajos.json").performClick()
        onNodeWithText("Importar").performClick()
        waitForIdle()
        assertEquals("Caladea", storage.ui().font)
        opciones(OptionsTab.APPEARANCE)
        onNodeWithText("Caladea  ▾").assertExists()
        // Cancelar Opciones no deshace lo importado.
        onNodeWithText("Cancelar").performClick()
        waitForIdle()
        assertEquals("Caladea", storage.ui().font)
    }

    private fun ComposeUiTest.captura(name: String) {
        val dir = System.getenv("CAPTURAR_OPCIONES") ?: return
        javax.imageio.ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", java.io.File(dir, "$name.png"))
    }
}
