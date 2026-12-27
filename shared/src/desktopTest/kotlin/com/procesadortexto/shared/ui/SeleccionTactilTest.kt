package com.procesadortexto.shared.ui

import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocPos
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.editing.Selection
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Modo táctil (RF-048): pulsación larga, arrastrar sin levantar el dedo, tiradores y toque fuera. */
class SeleccionTactilTest {
    private object SinArchivos : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private fun estado(touch: Boolean): AppState {
        val state = AppState(SinArchivos, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        state.loadConfig()
        state.saveUi(state.ui.copy(touchMode = touch))
        state.doc = OpenDocument("prueba.docx", null, DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo), null, emptyList())
        state.editor!!.type("Primera línea de prueba\nSegunda línea con más palabras")
        state.editor!!.select(Selection(DocPos(0, 0)))
        return state
    }

    /** Puntero con el dedo en el carácter [pos] (en su línea, a media altura o [dy] puntos más abajo). */
    private fun AppState.at(pos: DocPos, kind: PagePointer.Kind, dy: Float = 0f): PagePointer {
        val placed = caretMap!!.find(pos)!!
        val l = placed.line
        val x = l.xOf(pos.offset) + 1f
        val y = l.baseline - l.ascent / 2 + dy
        return PagePointer(placed.page, x, y, kind, 1, shift = false, ctrl = false, gapPt = 10f, touch = true)
    }

    /** Cada toque en el texto pide el teclado en pantalla, que puede haberse escondido (Ocram, 2026-12-27). */
    @Test
    fun cadaToqueEnElTextoPideElTeclado() {
        val s = estado(touch = true)
        fun toque(kind: PagePointer.Kind): Int {
            val antes = s.keyboardRequests
            val p = s.at(DocPos(0, 3), kind)
            s.onPointer(p)
            s.askKeyboard(p)
            return s.keyboardRequests - antes
        }
        assertEquals(listOf(1, 1, 1), List(3) { toque(PagePointer.Kind.TAP) })
        // Seleccionar, arrastrar o levantar el dedo no lo saca.
        assertEquals(listOf(0, 0, 0), listOf(PagePointer.Kind.LONG_PRESS, PagePointer.Kind.DRAG, PagePointer.Kind.RELEASE).map { toque(it) })
        // Con ratón y teclado, nunca.
        s.saveUi(s.ui.copy(touchMode = false))
        assertEquals(0, toque(PagePointer.Kind.TAP))
    }

    @Test
    fun pulsacionLargaArrastreYTiradores() {
        val s = estado(touch = true)
        val e = s.editor!!
        // Pulsación larga sobre "línea": la selecciona.
        val p = s.at(DocPos(0, 10), PagePointer.Kind.LONG_PRESS)
        s.onPointer(p)
        assertEquals("línea", e.selectedText().trim())
        // Sin levantar el dedo, arrastrar hasta la segunda línea amplía por palabras.
        s.onPointer(s.at(DocPos(1, 9), PagePointer.Kind.DRAG))
        s.onPointer(s.at(DocPos(1, 9), PagePointer.Kind.RELEASE))
        assertEquals(DocPos(0, 8), e.selection.start)
        assertEquals(DocPos(1, 14), e.selection.end) // con el espacio de detrás, como Word
        // Tirador del final: cuelga bajo la línea; se arrastra hasta "más".
        val r = TOUCH_HANDLE_DP / (s.zoom * PT_TO_DP)
        val endLine = s.caretMap!!.find(e.selection.end)!!.line
        val hx = endLine.xOf(e.selection.end.offset) + r
        val hy = endLine.baseline + endLine.descent + r
        val grab = PagePointer(0, hx, hy, PagePointer.Kind.PRESS, 1, shift = false, ctrl = false, gapPt = 10f, touch = true)
        assertTrue(s.capturesTouch(grab))
        s.onPointer(grab)
        val target = s.at(DocPos(1, 22), PagePointer.Kind.DRAG)
        val up = (TOUCH_HANDLE_DP + 10f) / (s.zoom * PT_TO_DP)
        s.onPointer(PagePointer(target.page, target.x, target.y + up, PagePointer.Kind.DRAG, 1, shift = false, ctrl = false, gapPt = 10f, touch = true))
        s.onPointer(PagePointer(target.page, target.x, target.y + up, PagePointer.Kind.RELEASE, 1, shift = false, ctrl = false, gapPt = 10f, touch = true))
        assertEquals(DocPos(0, 8), e.selection.start)
        assertEquals(DocPos(1, 22), e.selection.end)
        // Un toque fuera de la selección la quita y coloca el cursor.
        s.onPointer(s.at(DocPos(0, 2), PagePointer.Kind.TAP))
        assertTrue(e.selection.isCollapsed)
        assertEquals(DocPos(0, 2), e.selection.focus)
    }

}
