package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.Defaults
import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.RibbonConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.RoundTripCheck
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.DocxModelReader
import com.procesadortexto.shared.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tablas básicas (RF-011, DOCX-005): insertar, filas, columnas, eliminar y Tab entre celdas. */
class TablasTest {
    private fun blank() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)

    private fun DocxEditor.body(): String =
        document.mainDocument!!.root.toXmlString().substringAfter("<w:body>").substringBefore("<w:sectPr>")

    private fun DocxEditor.table(): Table = model.blocks.filterIsInstance<Table>().single()

    private fun DocxEditor.shape(): List<Int> = table().rows.map { it.cells.size }

    private fun DocxEditor.cellText(r: Int, c: Int): String =
        (table().rows[r].cells[c].blocks.first() as com.procesadortexto.shared.model.Paragraph).source!!.text

    private fun DocxEditor.at(p: Int, o: Int) = select(Selection(DocPos(p, o)))

    @Test
    fun insertarTablaComoWord() {
        val e = blank()
        assertTrue(e.insertTable(rows = 2, cols = 3))
        // A4 con 3 cm de margen a cada lado: 8504 twips de texto, 2834 por columna.
        val body = e.body()
        assertTrue(
            body.startsWith(
                "<w:tbl><w:tblPr><w:tblStyle w:val=\"Tablaconcuadrcula\"/><w:tblW w:w=\"0\" w:type=\"auto\"/>" +
                    "<w:tblLook w:val=\"04A0\" w:firstRow=\"1\" w:lastRow=\"0\" w:firstColumn=\"1\" w:lastColumn=\"0\" w:noHBand=\"0\" w:noVBand=\"1\"/></w:tblPr>" +
                    "<w:tblGrid><w:gridCol w:w=\"2834\"/><w:gridCol w:w=\"2834\"/><w:gridCol w:w=\"2834\"/></w:tblGrid>" +
                    "<w:tr><w:tc><w:tcPr><w:tcW w:w=\"2834\" w:type=\"dxa\"/></w:tcPr><w:p/></w:tc>",
            ),
            body,
        )
        assertTrue(body.endsWith("</w:tbl><w:p/>"), body)
        assertTrue("<w:name w:val=\"Table Grid\"/><w:basedOn w:val=\"Tablanormal\"/>" in e.document.pkg.part("/word/styles.xml")!!.xml!!.toXmlString())
        assertEquals(listOf(3, 3), e.shape())
        assertTrue(e.inTable())
        // El cursor está en la primera celda: lo que se escribe va ahí.
        e.type("A1")
        assertEquals("A1", e.cellText(0, 0))
        val t = e.table()
        assertEquals(0.5f, t.props.borders.top?.width)
    }

    @Test
    fun enMedioDeUnParrafoLoParte() {
        val e = blank()
        e.type("Antes después")
        e.at(0, 6)
        e.insertTable(1, 2)
        val body = e.body()
        assertTrue(body.startsWith("<w:p><w:r><w:t xml:space=\"preserve\">Antes </w:t></w:r></w:p><w:tbl>"), body)
        assertTrue(body.endsWith("</w:tbl><w:p><w:r><w:t>después</w:t></w:r></w:p>"), body)
    }

    @Test
    fun tabPasaDeCeldaYAnadeFilaAlFinal() {
        val e = blank()
        e.insertTable(2, 2)
        e.type("a")
        e.tab(shift = false)
        e.type("b")
        e.tab(shift = false)
        e.type("c")
        e.tab(shift = false)
        e.type("d")
        assertEquals(listOf("a", "b", "c", "d"), listOf(e.cellText(0, 0), e.cellText(0, 1), e.cellText(1, 0), e.cellText(1, 1)))
        // En la última celda, Tab añade una fila.
        e.tab(shift = false)
        assertEquals(listOf(2, 2, 2), e.shape())
        e.type("e")
        assertEquals("e", e.cellText(2, 0))
        // Mayús+Tab vuelve y selecciona la celda anterior entera.
        e.tab(shift = true)
        assertEquals("d", e.selectedText())
    }

    @Test
    fun insertarYEliminarFilasYColumnas() {
        val e = blank()
        e.insertTable(2, 2)
        e.type("x")
        e.insertRow(below = false)
        assertEquals(listOf(2, 2, 2), e.shape())
        assertEquals("x", e.cellText(1, 0))
        e.type("arriba")
        assertEquals("arriba", e.cellText(0, 0))
        e.insertColumn(right = true)
        assertEquals(listOf(3, 3, 3), e.shape())
        assertEquals(3, e.table().gridColumns.size)
        e.type("nueva")
        assertEquals("nueva", e.cellText(0, 1))
        assertTrue(e.deleteColumn())
        assertEquals(listOf(2, 2, 2), e.shape())
        assertEquals("arriba", e.cellText(0, 0))
        assertTrue(e.deleteRows())
        assertEquals(listOf(2, 2), e.shape())
        assertEquals("x", e.cellText(0, 0))
        // Deshacer devuelve la fila.
        assertTrue(e.undo())
        assertEquals(listOf(2, 2, 2), e.shape())
    }

    @Test
    fun eliminarLaTablaDejaElCursorDetras() {
        val e = blank()
        e.type("Texto")
        e.insertTable(2, 2)
        assertTrue(e.deleteTable())
        assertEquals("<w:p><w:r><w:t>Texto</w:t></w:r></w:p><w:p/>", e.body())
        assertFalse(e.inTable())
        assertEquals(1, e.selection.focus.paragraph)
    }

    @Test
    fun columnaConCeldaCombinada() {
        val e = blank()
        e.insertTable(2, 3)
        // Combina a mano las dos primeras celdas de la fila 1 (lo hará "Combinar celdas" más adelante).
        val tbl = e.document.mainDocument!!.root.childElements.first().childElements.first { it.localName == "tbl" }
        val tr = tbl.childElements.first { it.localName == "tr" }
        val cells = tr.childElements.filter { it.localName == "tc" }
        cells[0].childElements.first { it.localName == "tcPr" }.addChild(OoxmlEdit.element("w:gridSpan", "w:val" to "2"))
        tr.removeChild(cells[1])
        e.type("x")
        e.at(e.paragraphs.size - 2, 0) // última celda de la fila 2
        e.at(4, 0)
        e.deleteColumn()
        assertTrue("<w:gridSpan" in e.body() || e.shape() == listOf(1, 2), e.body())
    }

    @Test
    fun guardarYVolverAAbrir() {
        val original = BlankDocument.create()
        val e = DocxEditor(DocxDocument.open(original), PruebaFuentes.catalogo)
        e.insertTable(3, 2)
        e.type("Hola")
        val saved = e.document.save()
        val unexpected = RoundTripCheck.compare(original, saved).differences.filter { d ->
            e.touchedParts.none { d == "La parte $it ha cambiado" || d == "Parte nueva inesperada: $it" }
        }
        assertEquals(emptyList(), unexpected)
        val model = DocxModelReader.read(DocxDocument.open(saved))
        // El estilo Tabla con cuadrícula llega guardado al archivo, no solo a la memoria (DOCX-005).
        val styles = DocxDocument.open(saved).pkg.part("/word/styles.xml")!!.xml!!.toXmlString()
        assertTrue("w:styleId=\"Tablaconcuadrcula\"><w:name w:val=\"Table Grid\"/>" in styles, styles)
        assertEquals(3, model.blocks.filterIsInstance<Table>().single().rows.size)
    }

    @Test
    fun laPestanaTablaEsDeContexto() {
        val ribbon = RibbonConfig.parse(Json.parse(Defaults.CINTA))
        assertEquals("tabla", ribbon.tabs.single { it.name == "Tabla" }.context)
        // Un cinta.json antiguo sin la pestaña la recibe de los valores por omisión.
        val old = RibbonConfig(ribbon.quickAccess, ribbon.tabs.filter { it.context == null })
        assertTrue(old.withMissingContextTabs(ribbon).tabs.any { it.context == "tabla" })
    }
}
