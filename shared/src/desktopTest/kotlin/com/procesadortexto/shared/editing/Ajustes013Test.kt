package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.RibbonConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.SectionStart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Cambios pedidos tras probar la 0.13.0 (RF-030, RF-015, RF-018). */
class Ajustes013Test {
    private fun editor() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
    private fun DocxEditor.body() = document.mainDocument!!.root.toXmlString().substringAfter("<w:body>")
    private fun DocxEditor.breaks() = Regex("<w:sectPr>").findAll(body()).count()

    private fun cuatro(): DocxEditor {
        val e = editor()
        repeat(4) { i -> if (i > 0) e.newParagraph(); e.type("Párrafo $i") }
        return e
    }

    @Test
    fun volverAUnaColumnaQuitaLosSaltos() {
        val e = cuatro()
        e.select(Selection(DocPos(1, 0), DocPos(2, 3)))
        e.setColumns(2)
        assertEquals(3, e.breaks())
        // Con la misma selección, Una columna: no queda ningún salto de sección.
        e.select(Selection(DocPos(1, 0), DocPos(2, 3)))
        assertTrue(e.setColumns(1))
        assertEquals(1, e.breaks(), e.body())
        assertEquals(SectionStart.NEXT_PAGE, e.model.finalSection.start)
        assertEquals(1, e.pages.size)
    }

    @Test
    fun unaColumnaConElCursorDentroQuitaLosSaltos() {
        val e = cuatro()
        e.select(Selection(DocPos(1, 0), DocPos(2, 3)))
        e.setColumns(2)
        e.select(Selection(DocPos(1, 2)))
        assertTrue(e.setColumns(1))
        assertEquals(1, e.breaks(), e.body())
        assertTrue(e.undo())
        assertEquals(3, e.breaks())
    }

    @Test
    fun suprimirBorraElSaltoDeSeccion() {
        val e = cuatro()
        e.select(Selection(DocPos(1, 0), DocPos(2, 3)))
        e.setColumns(2)
        // Al final del párrafo 2 está el salto continuo: Suprimir lo quita, como en Word.
        e.select(Selection(DocPos(2, e.paragraphLength(2))))
        assertTrue(e.delete())
        assertEquals(2, e.breaks(), e.body())
        assertEquals("Párrafo 2Párrafo 3", e.paragraphs[2].source!!.text)
        // Lo de antes se une a la sección siguiente (una columna).
        assertEquals(1, e.currentSection().columns)
        // Y Retroceso al principio del párrafo que sigue al otro salto, también.
        e.select(Selection(DocPos(1, 0)))
        assertTrue(e.backspace())
        assertEquals(1, e.breaks(), e.body())
    }

    @Test
    fun inicioYaNoLlevaElGrupoInsertar() {
        val old = RibbonConfig.parse(Json.parse("""{ "version": 3, "pestanas": [
            { "nombre": "Inicio", "grupos": [ { "nombre": "Edición", "botones": ["buscar"] },
              { "nombre": "Insertar", "botones": ["imagen", "tabla", "indice", "saltoPagina"] } ] },
            { "nombre": "Insertar", "grupos": [ { "nombre": "Páginas", "botones": ["saltoPagina"] } ] } ] }"""))
        val now = old.withNewButtons()
        assertEquals(listOf("Edición"), now.tabs.first { it.name == "Inicio" }.groups.map { it.name })
        assertEquals(listOf("saltoPagina"), now.tabs.first { it.name == "Insertar" }.groups.first().commands)
        val defaults = RibbonConfig.parse(Json.parse(com.procesadortexto.shared.config.Defaults.CINTA))
        assertFalse(defaults.tabs.first { it.name == "Inicio" }.groups.any { it.name == "Insertar" })
        // Índice se queda solo en Referencias (Ocram, revisión de la 0.14.0).
        assertFalse("indice" in defaults.tabs.first { it.name == "Insertar" }.groups.flatMap { it.commands })
    }

    @Test
    fun clicEnElIndice() {
        val e = editor()
        e.newParagraph(); e.type("Título"); e.applyStyle("heading 1")
        e.select(Selection(DocPos(0, 0)))
        e.insertTableOfContents()
        assertTrue(e.isInTableOfContents(0))   // "Contenido"
        assertTrue(e.isInTableOfContents(1))   // la entrada
        assertFalse(e.isInTableOfContents(e.paragraphs.size - 1))
    }

    @Test
    fun segundosDeLosAvisosYValoresPredeterminados() {
        val ui = com.procesadortexto.shared.config.UiConfig.parse(Json.parse("""{ "segundosAviso": 8, "tema": "oscuro", "regla": true }"""))
        assertEquals(8f, ui.noticeSeconds)
        assertEquals(5f, com.procesadortexto.shared.config.UiConfig().noticeSeconds)
        assertTrue("\"segundosAviso\"" in ui.toJson())
        val d = ui.withDefaultOptions()
        assertFalse(d.dark)
        assertEquals(5f, d.noticeSeconds)
        assertTrue(d.ruler)   // lo que no es del cuadro Opciones se conserva
    }
}
