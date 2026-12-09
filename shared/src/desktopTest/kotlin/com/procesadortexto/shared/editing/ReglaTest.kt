package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.RibbonConfig
import com.procesadortexto.shared.config.UiConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.ui.RulerMarker
import com.procesadortexto.shared.ui.rulerIndents
import com.procesadortexto.shared.ui.snapRuler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Regla con sangría interactiva (RF-054) y botones nuevos en un cinta.json antiguo (RF-015). */
class ReglaTest {
    private val cm = 72f / 2.54f

    private fun doc(): DocxEditor {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.type("Un párrafo bastante largo para que ocupe varias líneas y se vea bien la sangría de primera línea y la francesa.")
        return e
    }

    private fun DocxEditor.ppr(): String =
        document.mainDocument!!.root.toXmlString().substringAfter("<w:body>").substringBefore("<w:r>")

    @Test
    fun sangriaIzquierdaDeDosCentimetros() {
        val e = doc()
        // Arrastrar el rectángulo de la sangría izquierda hasta 2 cm.
        val (l, f, r) = rulerIndents(RulerMarker.LEFT, snapRuler(2 * cm), 0f, 0f, 425f)
        assertTrue(e.setIndents(l, f, r))
        assertEquals("<w:p><w:pPr><w:ind w:left=\"1134\"/></w:pPr>", e.ppr())
        assertEquals(2 * cm, e.paragraphs[0].props.indentLeft, 0.1f)
        // Un solo paso de deshacer.
        assertTrue(e.undo())
        assertFalse("w:ind" in e.ppr())
    }

    @Test
    fun primeraLineaYFrancesa() {
        val e = doc()
        // Primera línea a 1 cm: solo la primera línea (w:firstLine).
        var (l, f, r) = rulerIndents(RulerMarker.FIRST_LINE, snapRuler(1 * cm), 0f, 0f, 425f)
        e.setIndents(l, f, r)
        assertEquals("<w:p><w:pPr><w:ind w:firstLine=\"567\"/></w:pPr>", e.ppr())
        // Francesa a 1,5 cm con la primera línea en 1 cm: izquierda 1,5 cm y w:hanging de 0,5 cm.
        val p = e.paragraphs[0].props
        val t = rulerIndents(RulerMarker.HANGING, snapRuler(1.5f * cm), p.indentLeft, p.indentFirstLine, 425f)
        e.setIndents(t.first, t.second, t.third)
        assertEquals("<w:p><w:pPr><w:ind w:left=\"850\" w:hanging=\"283\"/></w:pPr>", e.ppr())
        // Las líneas siguientes empiezan más a la derecha que la primera.
        val lines = e.pages[0].lines.filter { it.paragraph == 0 }
        assertTrue(lines.size >= 2 && lines[1].left > lines[0].left + 10f, lines.map { it.left }.toString())
        // Derecha a 2 cm del margen.
        val rr = rulerIndents(RulerMarker.RIGHT, 425.2f - 2 * cm, 0f, 0f, 425.2f)
        e.setIndents(rr.first, rr.second, rr.third)
        assertTrue("w:right=\"1134\"" in e.ppr(), e.ppr())
        // Volver a 0 quita los atributos, como Word.
        e.setIndents(0f, 0f, 0f)
        assertFalse("w:ind" in e.ppr(), e.ppr())
    }

    @Test
    fun laReglaAjustaACuartosDeCentimetro() {
        assertEquals(cm * 1.25f, snapRuler(cm * 1.3f), 0.01f)
        assertEquals(0f, snapRuler(cm * 0.1f), 0.01f)
    }

    @Test
    fun reglaEnInterfazJson() {
        assertFalse(UiConfig.parse(Json.parse("{}")).ruler)
        val ui = UiConfig(ruler = true)
        assertTrue(UiConfig.parse(Json.parse(ui.toJson())).ruler)
    }

    @Test
    fun cintaAntiguaRecibeLosBotonesNuevos() {
        val old = RibbonConfig.parse(
            Json.parse(
                """
                { "pestanas": [
                  { "nombre": "Vista", "grupos": [ { "nombre": "Mostrar", "botones": ["mostrarTodo"] } ] },
                  { "nombre": "Tabla", "contexto": "tabla", "grupos": [ { "nombre": "Bordes", "botones": ["bordesTabla"] } ] }
                ] }
                """,
            ),
        ).withNewButtons()
        assertEquals(listOf("mostrarTodo", "regla"), old.tabs[0].groups[0].commands)
        assertEquals(listOf("estiloBorde", "grosorBorde", "colorBorde", "bordesTabla"), old.tabs[1].groups[0].commands)
        // Con "version" al día no se toca nada: el usuario manda.
        val current = RibbonConfig.parse(
            Json.parse("""{ "version": 3, "pestanas": [ { "nombre": "Vista", "grupos": [ { "nombre": "Mostrar", "botones": [] } ] } ] }"""),
        ).withNewButtons()
        assertEquals(emptyList(), current.tabs[0].groups[0].commands)
    }
}
