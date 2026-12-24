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
                onNode(hasText(t.label) and hasClickAction()).performScrollTo().performClick()
                waitForIdle()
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
