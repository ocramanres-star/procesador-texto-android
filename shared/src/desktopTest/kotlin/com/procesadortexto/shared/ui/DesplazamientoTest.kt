package com.procesadortexto.shared.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** Zoom centrado, desplazamiento horizontal con el dedo y barras de desplazamiento (revisión de la 0.23.0). */
@OptIn(ExperimentalTestApi::class)
class DesplazamientoTest {
    private val pages = DxPages.pages

    private object DxPages {
        val pages = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo).also { it.type("Hola\nmundo") }.pages
    }

    @Test
    fun zoomCentradoYDesplazamientoHorizontal() = runComposeUiTest {
        val h = ScrollState(0)
        val list = LazyListState()
        var zoom by mutableStateOf(1f)
        setContent {
            DocumentView(pages, zoom, { zoom = it }, list, Modifier.size(400.dp, 500.dp), hScroll = h, verticalScrollbar = true, horizontalScrollbar = true)
        }
        waitForIdle()
        zoom = 3f
        waitForIdle()
        assertTrue(h.maxValue > 0)
        // Al hacer zoom, el documento queda centrado.
        assertTrue(abs(h.value - h.maxValue / 2) <= 1, "${h.value} de ${h.maxValue}")
        // Arrastrar el dedo hacia la izquierda desplaza a la derecha.
        val before = h.value
        onRoot().performTouchInput { swipe(Offset(300f, 250f), Offset(100f, 255f), 300) }
        waitForIdle()
        assertTrue(h.value > before, "dedo: ${h.value} <= $before")
        // Barra horizontal: arrastrar su tirador hacia la izquierda vuelve al principio.
        onRoot().performTouchInput { swipe(Offset(200f, 494f), Offset(0f, 494f), 300) }
        waitForIdle()
        assertTrue(h.value < before, "barra: ${h.value}")
        // Mayús + rueda: desplazamiento horizontal con el ratón.
        val atWheel = h.value
        onRoot().performMouseInput {
            moveTo(Offset(200f, 200f))
            // La rueda con Mayús se simula como rueda horizontal.
            scroll(3f, ScrollWheel.Horizontal)
        }
        waitForIdle()
        assertTrue(h.value > atWheel, "rueda: ${h.value} <= $atWheel")
    }

    /** RF-052: pellizco con dos dedos en modo táctil, dentro de los límites de RF-036; sin modo táctil no hace nada. */
    @Test
    fun zoomConPellizco() = runComposeUiTest {
        val list = LazyListState()
        var zoom by mutableStateOf(1f)
        var touch by mutableStateOf(true)
        setContent {
            DocumentView(pages, zoom, { zoom = it }, list, Modifier.size(400.dp, 500.dp), pinchZoom = touch)
        }
        waitForIdle()
        fun pinch(from: Float, to: Float) = onRoot().performTouchInput {
            pinch(Offset(200f - from, 250f), Offset(200f - to, 250f), Offset(200f + from, 250f), Offset(200f + to, 250f), 400)
        }
        pinch(20f, 120f)
        waitForIdle()
        assertTrue(zoom > 2f, "separar: $zoom")
        pinch(20f, 190f); pinch(20f, 190f); pinch(20f, 190f)
        waitForIdle()
        assertTrue(zoom <= 5f && zoom > 4.9f, "máximo: $zoom")
        repeat(4) { pinch(190f, 5f) }
        waitForIdle()
        assertTrue(zoom >= 0.1f && zoom < 0.11f, "mínimo: $zoom")
        touch = false
        waitForIdle()
        pinch(20f, 150f)
        waitForIdle()
        assertTrue(zoom < 0.11f, "sin modo táctil: $zoom")
    }
}
