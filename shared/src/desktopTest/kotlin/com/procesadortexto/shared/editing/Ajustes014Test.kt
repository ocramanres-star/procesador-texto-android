package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.UiConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Cambios pedidos tras probar la 0.14.0 (RF-031, RF-059, RF-060). */
class Ajustes014Test {
    @Test
    fun laEtiquetaDelSaltoDeColumnaLlegaAlBordeDeSuColumna() {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.type("Primera columna")
        e.setColumns(2)
        assertTrue(e.insertColumnBreak())
        val sec = e.model.finalSection
        val label = FormattingMarks.forPage(e, e.pages[0]).filterIsInstance<FormattingMark.Label>().single { it.text == "Salto de columna" }
        assertEquals(sec.marginLeft + sec.gutter + sec.columnWidth, label.x1, 0.5f)
    }

    @Test
    fun tamanoDeLaCinta() {
        val ui = UiConfig.parse(Json.parse("""{ "tamanoCinta": 150 }"""))
        assertEquals(150f, ui.ribbonScale)
        assertEquals(100f, UiConfig.parse(Json.parse("{}")).ribbonScale)
        assertEquals(150f, UiConfig.parse(Json.parse(ui.toJson())).ribbonScale)
        assertEquals(100f, ui.withDefaultOptions().ribbonScale)
    }

    @Test
    fun arrancaEnPantallaCompleta() {
        assertTrue(UiConfig().fullScreen)
        assertTrue(UiConfig.parse(Json.parse("{}")).fullScreen)
        assertEquals(false, UiConfig.parse(Json.parse("""{ "pantallaCompleta": false }""")).fullScreen)
    }
}
