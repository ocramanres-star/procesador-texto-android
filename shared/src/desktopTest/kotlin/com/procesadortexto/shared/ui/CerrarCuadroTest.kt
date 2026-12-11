package com.procesadortexto.shared.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Los cuadros (paneles) se cierran con Esc y también con un clic fuera de ellos (revisión de la 0.22.0). */
@OptIn(ExperimentalTestApi::class)
class CerrarCuadroTest {
    @Test
    fun clicFueraCierraYDentroNo() = runComposeUiTest {
        var closed = 0
        setContent {
            Box(Modifier.fillMaxSize()) {
                MovableDialog("Estilos", onDismiss = { closed++ }, buttons = { Text("Cerrar") }) { Text("Contenido del cuadro") }
            }
        }
        waitForIdle()
        // Un clic en el texto del cuadro no lo cierra.
        onNodeWithText("Contenido del cuadro").performClick()
        waitForIdle()
        assertEquals(0, closed)
        // Un clic en la esquina de la ventana, fuera del cuadro, lo cierra.
        val roots = onAllNodes(isRoot()).fetchSemanticsNodes()
        val popupIndex = roots.indices.last()
        onAllNodes(isRoot())[popupIndex].performTouchInput { click(Offset(4f, 4f)) }
        waitForIdle()
        assertEquals(1, closed)
    }
}
