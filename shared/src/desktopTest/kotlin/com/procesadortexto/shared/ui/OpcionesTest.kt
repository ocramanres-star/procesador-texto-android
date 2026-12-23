package com.procesadortexto.shared.ui

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import com.procesadortexto.shared.App
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import kotlin.test.Test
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
        for (g in listOf("General", "Cinta de herramientas", "Barra inferior", "Barras de desplazamiento")) onNodeWithText(g).assertExists()
        onNodeWithText("Caladea").assertDoesNotExist()
        captura("opciones")
        onNodeWithText("Sistema  ▾").performClick()
        waitForIdle()
        captura("fuentes")
        onNodeWithText("Caladea").performClick()
        waitForIdle()
        onNodeWithText("Caladea  ▾").assertExists()
        onNodeWithText("Aceptar").performClick()
        waitForIdle()
        assertTrue("Caladea" in storage.files["interfaz.json"]!!)
    }

    /** Con CAPTURAR_OPCIONES=<carpeta>, guarda la imagen del cuadro. */
    private fun ComposeUiTest.captura(name: String) {
        val dir = System.getenv("CAPTURAR_OPCIONES") ?: return
        val img = onAllNodes(isRoot()).onLast().captureToImage()
        javax.imageio.ImageIO.write(img.toAwtImage(), "png", java.io.File(dir, "$name.png"))
    }
}
