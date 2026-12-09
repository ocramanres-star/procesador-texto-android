package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.RibbonConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.CellBox
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.ui.RulerMarker
import com.procesadortexto.shared.ui.rulerIndents
import com.procesadortexto.shared.ui.rulerLabel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Cambios pedidos tras probar la 0.9.1: tablas (RF-011), regla (RF-054), Párrafo (RF-008) y Copiar estilo (RF-055). */
class AjustesPruebasTest {
    private fun editor() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
    private fun DocxEditor.body() = document.mainDocument!!.root.toXmlString().substringAfter("<w:body>")

    @Test
    fun clicEnLaParteDerechaDeUnaCeldaSeQuedaEnElla() {
        val e = editor()
        e.insertTable(2, 3)
        e.select(Selection(DocPos(0, 0)))
        e.type("a")
        val box = e.pages[0].items.filterIsInstance<CellBox>().first { 0 in it.firstParagraph..it.lastParagraph }
        val map = CaretMap(e.pages)
        // Casi en el borde derecho de la primera celda (antes saltaba a la segunda).
        val pos = map.hit(0, box.x + box.width - 3f, box.y + box.height / 2)
        assertEquals(0, pos!!.paragraph)
        // Y en la segunda celda, su propio párrafo.
        assertEquals(1, map.hit(0, box.x + box.width + 3f, box.y + box.height / 2)!!.paragraph)
    }

    @Test
    fun introAlPrincipioDeUnaTablaInicialAbreUnParrafoEncima() {
        val e = editor()
        e.insertTable(2, 2)
        assertTrue(e.body().startsWith("<w:tbl>"), e.body())
        e.select(Selection(DocPos(0, 0)))
        assertNotNull(e.tableToOpenAbove())
        assertTrue(e.newParagraph())
        assertTrue(e.body().startsWith("<w:p/><w:tbl>"), e.body().take(80))
        assertEquals(Selection(DocPos(0, 0)), e.selection)
        assertNull(e.tableToOpenAbove())   // ahora el cursor está en el párrafo de encima
        assertTrue(e.undo())
        assertTrue(e.body().startsWith("<w:tbl>"))
        // En medio de la celda Intro sigue partiendo el párrafo.
        e.select(Selection(DocPos(0, 0)))
        e.type("xy")
        e.select(Selection(DocPos(0, 1)))
        assertNull(e.tableToOpenAbove())
    }

    @Test
    fun medidaDeLaRegla() {
        val cm = 72f / 2.54f
        assertEquals("Sangría izquierda: 2,25 cm", rulerLabel(RulerMarker.LEFT, rulerIndents(RulerMarker.LEFT, 2.25f * cm, 0f, 0f, 400f)))
        assertEquals("Primera línea: 1 cm", rulerLabel(RulerMarker.FIRST_LINE, rulerIndents(RulerMarker.FIRST_LINE, 1f * cm, 0f, 0f, 400f)))
        assertEquals(
            "Sangría izquierda: 1,5 cm · francesa 1,5 cm",
            rulerLabel(RulerMarker.HANGING, rulerIndents(RulerMarker.HANGING, 1.5f * cm, 0f, 0f, 400f)),
        )
        assertEquals("Sangría derecha: 2 cm", rulerLabel(RulerMarker.RIGHT, rulerIndents(RulerMarker.RIGHT, 400f - 2 * cm, 0f, 0f, 400f)))
    }

    @Test
    fun vistaPreviaDelParrafoDejaUnSoloPasoDeDeshacer() {
        val e = editor()
        e.type("Texto")
        val depth = e.undoDepth
        // Como hace el cuadro: cada cambio deshace la vista previa anterior y aplica la nueva.
        e.applyParagraphFormat(DocxEditor.ParagraphFormat(before = 6f))
        assertEquals(depth + 1, e.undoDepth)
        e.undo()
        e.applyParagraphFormat(DocxEditor.ParagraphFormat(before = 12f))
        assertEquals(depth + 1, e.undoDepth)
        assertTrue("w:before=\"240\"" in e.body())
        // Cancelar: se deshace la vista previa y no queda nada.
        e.undo()
        assertFalse("w:spacing" in e.body())
        assertEquals(depth, e.undoDepth)
    }

    @Test
    fun copiarEstiloPegaLosEstilosConNombre() {
        val e = editor()
        e.type("Título del capítulo")
        e.applyStyle("heading 1")
        e.newParagraph()
        e.applyStyle("Normal")
        e.type("Otro texto en negrita")
        e.select(Selection(DocPos(1, 0), DocPos(1, 4)))
        e.toggle(Toggle.BOLD)
        // Copiar el estilo del título y pegarlo con el cursor en el segundo párrafo.
        e.select(Selection(DocPos(0, 3)))
        assertTrue(e.copyStyle())
        assertEquals("heading 1", e.copiedStyleName)
        e.select(Selection(DocPos(1, 6)))
        assertTrue(e.pasteStyle())
        val second = e.body().substringAfter("</w:p>")
        assertTrue(second.startsWith("<w:p><w:pPr><w:pStyle w:val=\"Ttulo1\"/>"), second.take(120))
        // El formato directo (la negrita) se conserva, como en Word.
        assertTrue("<w:b/>" in second, second)
        assertEquals(listOf(0, 1), e.headings().map { it.paragraph })
    }

    @Test
    fun copiarEstiloLlegaAUnaCintaAntigua() {
        val old = RibbonConfig.parse(
            Json.parse("""{ "version": 2, "pestanas": [ { "nombre": "Inicio", "grupos": [ { "nombre": "Portapapeles", "botones": ["pegar", "copiarFormato"] } ] } ] }"""),
        ).withNewButtons()
        assertEquals(listOf("pegar", "copiarFormato", "copiarEstilo"), old.tabs[0].groups[0].commands)
    }
}
