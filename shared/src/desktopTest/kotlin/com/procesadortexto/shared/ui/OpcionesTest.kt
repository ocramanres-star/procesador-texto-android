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
        onNodeWithText("Caladea").assertDoesNotExist()
        captura("opciones")
        onNodeWithText("Sistema  ▾").performClick()
        waitForIdle()
        captura("fuentes")
        onNodeWithText("Caladea").performClick()
        waitForIdle()
        onNodeWithText("Caladea  ▾").assertExists()
        // Cada barra tiene su pestaña y sus propios valores (Ocram, 2026-12-24).
        onNodeWithText("Barra superior").performClick()
        waitForIdle()
        for (g in listOf("Qué muestra", "Tamaño", "Texto", "Posición")) onNodeWithText(g).assertExists()
        onNodeWithContentDescription("Pestañas (Archivo, Inicio…): solo icono").performClick()
        onNodeWithText("Herramientas").performClick()
        waitForIdle()
        for (g in listOf("Qué muestra", "Nombres de los grupos", "Tamaño", "Texto de las herramientas", "Reparto", "Posición")) onNodeWithText(g).assertExists()
        onNodeWithText("Mostrar el nombre de cada grupo").performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("Tamaño de los nombres: 10").assertExists()
        onNodeWithText("Otras barras").performClick()
        waitForIdle()
        onNodeWithText("Barras de desplazamiento").assertExists()
        onNodeWithText("Aceptar").performClick()
        waitForIdle()
        val ui = com.procesadortexto.shared.config.UiConfig.parse(com.procesadortexto.shared.config.Json.parse(storage.files["interfaz.json"]!!))
        assertEquals(com.procesadortexto.shared.config.UiConfig(font = "Caladea", tabMode = "icono", groupNames = true), ui)
    }

    /** Con CAPTURAR_OPCIONES=<carpeta>, guarda la imagen del cuadro. */
    private fun ComposeUiTest.captura(name: String) {
        val dir = System.getenv("CAPTURAR_OPCIONES") ?: return
        val img = onAllNodes(isRoot()).onLast().captureToImage()
        javax.imageio.ImageIO.write(img.toAwtImage(), "png", java.io.File(dir, "$name.png"))
    }
}
