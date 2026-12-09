package com.procesadortexto.shared.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.runComposeUiTest
import com.procesadortexto.shared.editing.SymbolSets
import kotlin.test.Test
import kotlin.test.assertEquals

/** Cuadro Símbolo (RF-042): cambiar de categoría no debe cerrar la app (fallo de la 0.14.0 en Android). */
@OptIn(ExperimentalTestApi::class)
class SimboloTest {
    @Test
    fun cambiarACaracteresEspecialesConLaRejillaDesplazada() = runComposeUiTest {
        val inserted = ArrayList<String>()
        setContent { SymbolDialog(emptyList(), { inserted += it }, {}) }
        // Una categoría larga, desplazada hasta el final, y luego Caracteres especiales.
        val big = SymbolSets.GROUPS.indices.maxBy { SymbolSets.GROUPS[it].symbols.size }
        onNodeWithText(SymbolSets.GROUPS[big].name).performScrollTo().performClick()
        onNode(hasScrollToIndexAction()).performScrollToIndex(SymbolSets.GROUPS[big].symbols.size - 1)
        onNodeWithText("Caracteres especiales").performScrollTo().performClick()
        waitForIdle()
        // Elegir un carácter especial e insertarlo.
        val (s, name) = SymbolSets.SPECIAL.first()
        onNodeWithText(name).performScrollTo().performClick()
        // Un clic solo cuenta pasado el tiempo de doble clic.
        mainClock.advanceTimeBy(1000)
        onNodeWithText("Insertar").performClick()
        assertEquals(listOf(s), inserted)
        // Volver a cada categoría y otra vez a Caracteres especiales.
        for (g in SymbolSets.GROUPS) {
            onNodeWithText(g.name).performScrollTo().performClick()
            onNodeWithText("Caracteres especiales").performScrollTo().performClick()
        }
        waitForIdle()
    }
}
