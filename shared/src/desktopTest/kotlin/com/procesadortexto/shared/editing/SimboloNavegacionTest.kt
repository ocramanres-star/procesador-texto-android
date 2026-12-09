package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.UiConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Panel de navegación (RF-017) e Insertar símbolo (RF-042). */
class SimboloNavegacionTest {
    private fun editor() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)

    @Test
    fun titulosConSuNivelYActualizadosAlEditar() {
        val e = editor()
        e.type("Introducción"); e.applyStyle("heading 1")
        e.newParagraph(); e.applyStyle("Normal"); e.type("Texto normal")
        e.newParagraph(); e.type("Detalle"); e.applyStyle("heading 2")
        e.newParagraph(); e.applyStyle("heading 1")   // título vacío: no sale
        assertEquals(
            listOf(DocxEditor.Heading(0, 1, "Introducción"), DocxEditor.Heading(2, 2, "Detalle")),
            e.headings(),
        )
        // El cursor en el texto normal pertenece a "Introducción".
        e.select(Selection(DocPos(1, 3)))
        assertEquals(0, e.currentHeading()!!.paragraph)
        // Editar un título cambia el panel.
        e.select(Selection(DocPos(2, 7)))
        e.type(" final")
        assertEquals("Detalle final", e.headings()[1].text)
        // Quitar el estilo de título lo quita del panel.
        e.applyStyle("Normal")
        assertEquals(1, e.headings().size)
    }

    @Test
    fun nivelDeEsquemaDirectoComoWord() {
        val e = editor()
        e.type("Párrafo con nivel")
        // w:outlineLvl directo (Formato > Párrafo > Nivel de esquema en Word): nivel 3.
        val p = e.document.mainDocument!!.root.descendantsAndSelf().first { it.localName == "p" }
        val pPr = OoxmlEdit.ensurePPr(p)
        pPr.addChild(OoxmlEdit.element("w:outlineLvl", "w:val" to "2"))
        val e2 = DocxEditor(e.document, PruebaFuentes.catalogo)
        assertEquals(listOf(DocxEditor.Heading(0, 3, "Párrafo con nivel")), e2.headings())
    }

    @Test
    fun insertarSimboloComoTextoNormal() {
        val e = editor()
        e.type("Precio: 10 ")
        assertTrue(e.insertSymbol("€"))
        assertEquals("Precio: 10 €", e.source(0).text)
        assertTrue("<w:t xml:space=\"preserve\">Precio: 10 €</w:t>" in e.document.mainDocument!!.root.toXmlString())
        assertTrue(e.undo())
        assertEquals("Precio: 10 ", e.source(0).text)
    }

    @Test
    fun codigoDeCaracterYFuentes() {
        assertEquals("€", SymbolSets.fromHex("20AC"))
        assertEquals("Ω", SymbolSets.fromHex("U+03A9"))
        assertNull(SymbolSets.fromHex("zz"))
        assertNull(SymbolSets.fromHex("0009"))
        assertEquals("03B1", SymbolSets.hexOf("α"))
        // Todo símbolo del cuadro se puede dibujar con alguna fuente incluida.
        val missing = (SymbolSets.GROUPS.flatMap { it.symbols } + SymbolSets.SPECIAL.map { it.first })
            .filter { s -> s != " " && PruebaFuentes.catalogo.fallbackFor(s[0].code, false, false) == null }
        assertTrue(missing.isEmpty(), "Sin glifo: $missing")
    }

    @Test
    fun recientesYPanelEnInterfazJson() {
        val ui = UiConfig(navigationPane = true, recentSymbols = listOf("€", "α"))
        val back = UiConfig.parse(Json.parse(ui.toJson()))
        assertEquals(ui, back)
        // Un interfaz.json antiguo sigue valiendo.
        assertEquals(UiConfig(), UiConfig.parse(Json.parse("{}")))
    }
}
