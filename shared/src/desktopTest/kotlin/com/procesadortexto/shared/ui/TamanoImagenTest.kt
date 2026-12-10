package com.procesadortexto.shared.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Cuadro Tamaño de imagen (RF-027): proporción bloqueada, ▲▼, Restablecer y vista previa. */
@OptIn(ExperimentalTestApi::class)
class TamanoImagenTest {
    private val cm = 72f / 2.54f

    @Test
    fun proporcionFlechasYRestablecer() = runComposeUiTest {
        val previews = ArrayList<Pair<Float, Float>?>()
        var accepted = false
        // 4 × 2 cm; original 10 × 5 cm.
        setContent {
            ImageSizeDialog(AppState.ImageSizeInit(4 * cm, 2 * cm, 10 * cm, 5 * cm), { previews += it }, { accepted = true }, {})
        }
        waitForIdle()
        // Sin cambios no hay vista previa.
        assertNull(previews.last())
        // Con la proporción bloqueada, el alto sigue al ancho.
        onNode(hasSetTextAction() and hasText("Ancho (cm)")).performTextReplacement("6")
        waitForIdle()
        onNode(hasSetTextAction() and hasText("3")).assertExists()
        assertEquals(6 * cm, previews.last()!!.first, 0.01f)
        assertEquals(3 * cm, previews.last()!!.second, 0.01f)
        // ▲ del ancho: 6,1 cm (y el alto 3,05).
        onAllNodesWithText("▲")[0].performClick()
        waitForIdle()
        assertEquals(6.1f * cm, previews.last()!!.first, 0.01f)
        assertEquals(3.05f * cm, previews.last()!!.second, 0.01f)
        // Sin bloquear, el alto no cambia.
        onNodeWithText("Bloquear relación de aspecto").performClick()
        onNode(hasSetTextAction() and hasText("Ancho (cm)")).performTextReplacement("8")
        waitForIdle()
        assertEquals(3.05f * cm, previews.last()!!.second, 0.01f)
        // Restablecer: tamaño original.
        onNodeWithText("Restablecer").performClick()
        waitForIdle()
        assertEquals(10 * cm, previews.last()!!.first, 0.01f)
        assertEquals(5 * cm, previews.last()!!.second, 0.01f)
        onNodeWithText("Aceptar").performClick()
        assertEquals(true, accepted)
    }
}
