package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.RoundTripCheck
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.layout.TextItem
import com.procesadortexto.shared.model.Paragraph
import com.procesadortexto.shared.model.Table
import com.procesadortexto.shared.model.VerticalAlign
import com.procesadortexto.shared.model.VerticalMerge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pestaña Tabla completa (RF-011, DOCX-005): combinar, dividir, alineación, sombreado, bordes, tamaño y encabezado. */
class TablasAvanzadasTest {
    /** Documento nuevo con una tabla de [rows] × [cols] y "Ff Cc" escrito en cada celda (fila f, columna c). */
    private fun table(rows: Int = 2, cols: Int = 3, fill: Boolean = true): DocxEditor {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.insertTable(rows, cols)
        if (fill) {
            for (r in 0 until rows) for (c in 0 until cols) {
                e.select(Selection(DocPos(r * cols + c, 0)))
                e.type("F${r + 1}C${c + 1}")
            }
        }
        e.select(Selection(DocPos(0, 0)))
        return e
    }

    private fun DocxEditor.body(): String =
        document.mainDocument!!.root.toXmlString().substringAfter("<w:body>").substringBefore("<w:sectPr>")

    private fun DocxEditor.table(): Table = model.blocks.filterIsInstance<Table>().first()

    private fun DocxEditor.shape(): List<List<Int>> = table().rows.map { r -> r.cells.map { it.gridSpan } }

    private fun DocxEditor.texts(r: Int, c: Int): List<String> =
        table().rows[r].cells[c].blocks.filterIsInstance<Paragraph>().map { it.source!!.text }

    private fun DocxEditor.cells(a: Int, b: Int) = select(Selection(DocPos(a, 0), DocPos(b, 0)))

    @Test
    fun combinarEnUnaFila() {
        val e = table()
        e.cells(0, 1)
        assertTrue(e.canMergeCells())
        assertTrue(e.mergeCells())
        assertEquals(listOf(listOf(2, 1), listOf(1, 1, 1)), e.shape())
        // Como Word: el texto de cada celda queda en su propio párrafo.
        assertEquals(listOf("F1C1", "F1C2"), e.texts(0, 0))
        assertTrue("<w:tcW w:w=\"5668\" w:type=\"dxa\"/><w:gridSpan w:val=\"2\"/>" in e.body(), e.body())
        assertTrue(e.undo())
        assertEquals(listOf(listOf(1, 1, 1), listOf(1, 1, 1)), e.shape())
    }

    @Test
    fun combinarUnBloqueDeDosPorDos() {
        val e = table()
        e.cells(0, 4)
        assertTrue(e.mergeCells())
        val t = e.table()
        assertEquals(VerticalMerge.RESTART, t.rows[0].cells[0].verticalMerge)
        assertEquals(VerticalMerge.CONTINUE, t.rows[1].cells[0].verticalMerge)
        assertEquals(2, t.rows[1].cells[0].gridSpan)
        assertEquals(listOf("F1C1", "F1C2", "F2C1", "F2C2"), e.texts(0, 0))
        assertEquals(listOf(""), e.texts(1, 0))
        // Una celda sola no se combina.
        e.select(Selection(DocPos(0, 0)))
        assertFalse(e.canMergeCells())
    }

    @Test
    fun dividirEnColumnasRehaceLaRejilla() {
        val e = table()
        e.select(Selection(DocPos(1, 0)))
        assertEquals(2 to 1, e.splitCellsDefaults())
        assertTrue(e.splitCells(2, 1))
        // La rejilla pasa a 4 columnas; la celda de abajo ocupa las dos mitades.
        assertEquals(listOf(listOf(1, 1, 1, 1), listOf(1, 2, 1)), e.shape())
        assertEquals(4, e.table().gridColumns.size)
        assertEquals(listOf("F1C2"), e.texts(0, 1))
        assertEquals(listOf(""), e.texts(0, 2))
        assertTrue(e.undo())
        assertEquals(listOf(listOf(1, 1, 1), listOf(1, 1, 1)), e.shape())
    }

    @Test
    fun dividirEnFilasCombinaLasDemasHaciaAbajo() {
        val e = table()
        e.select(Selection(DocPos(1, 0)))
        assertTrue(e.splitCells(1, 2))
        val t = e.table()
        assertEquals(3, t.rows.size)
        assertEquals(VerticalMerge.RESTART, t.rows[0].cells[0].verticalMerge)
        assertEquals(VerticalMerge.NONE, t.rows[0].cells[1].verticalMerge)
        assertEquals(VerticalMerge.CONTINUE, t.rows[1].cells[0].verticalMerge)
        assertEquals(VerticalMerge.NONE, t.rows[1].cells[1].verticalMerge)
    }

    @Test
    fun combinarYDividirVuelveAlPrincipio() {
        val e = table()
        e.cells(0, 4)
        assertTrue(e.mergeCells())
        assertEquals(2 to 2, e.splitCellsDefaults())
        assertTrue(e.splitCells(2, 2))
        assertEquals(listOf(listOf(1, 1, 1), listOf(1, 1, 1)), e.shape())
        assertTrue(e.table().rows.all { r -> r.cells.all { it.verticalMerge == VerticalMerge.NONE } })
        assertEquals(3, e.table().gridColumns.size)
    }

    @Test
    fun alineacionYSombreado() {
        val e = table()
        e.cells(0, 1)
        assertTrue(e.setCellAlignment("center", "right"))
        assertTrue(e.setCellShading("D9D9D9"))
        val c = e.table().rows[0].cells[0]
        assertEquals(VerticalAlign.CENTER, c.verticalAlign)
        assertEquals(0xFFD9D9D9, c.fill)
        assertEquals("center" to "right", e.cellAlignment())
        assertEquals("D9D9D9", e.cellShading())
        assertTrue("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"D9D9D9\"/><w:vAlign w:val=\"center\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"right\"/></w:pPr>" in e.body(), e.body())
        assertNull(e.table().rows[0].cells[2].fill)
        assertTrue(e.setCellShading(null))
        assertTrue(e.setCellAlignment("top", "left"))
        assertFalse("w:shd" in e.body() || "w:vAlign" in e.body() || "w:jc" in e.body(), e.body())
    }

    @Test
    fun bordesDeCeldaYDeTabla() {
        val e = table()
        e.select(Selection(DocPos(4, 0)))
        val pen = DocxEditor.BorderPen("double", 12, "FF0000")
        assertTrue(e.applyCellBorders(DocxEditor.BorderTarget.TOP, pen))
        val t = e.table()
        assertTrue(t.rows[1].cells[1].borders.top!!.double)
        // La celda de encima comparte el borde, como en Word.
        assertEquals(1.5f, t.rows[0].cells[1].borders.bottom!!.width)
        assertTrue("<w:tcBorders><w:top w:val=\"double\" w:sz=\"12\" w:space=\"0\" w:color=\"FF0000\"/></w:tcBorders>" in e.body(), e.body())
        assertTrue(e.applyCellBorders(DocxEditor.BorderTarget.NONE, pen))
        assertTrue(e.table().rows[1].cells[1].borders.left!!.none)
        assertTrue(e.applyTableBorders(null))
        assertFalse("tcBorders" in e.body())
        assertTrue(e.table().props.borders.insideH!!.none)
        // Un borde quitado no se dibuja: la tabla sin bordes no tiene líneas.
        assertTrue(e.pages.first().items.none { it is com.procesadortexto.shared.layout.LineItem })
    }

    @Test
    fun anchoAltoYDistribuir() {
        val e = table()
        e.select(Selection(DocPos(0, 0)))
        assertTrue(e.setColumnWidth(2f))
        assertEquals(listOf(1134, 2834, 2834), e.table().gridColumns.map { kotlin.math.round(it * 20).toInt() })
        assertTrue(e.body().contains("<w:tcW w:w=\"1134\" w:type=\"dxa\"/>"))
        assertTrue(e.distributeColumns())
        assertEquals(listOf(2267, 2267, 2268), e.table().gridColumns.map { kotlin.math.round(it * 20).toInt() })
        assertTrue(e.setRowHeight(1.5f))
        assertTrue("<w:trPr><w:trHeight w:val=\"850\"/></w:trPr>" in e.body(), e.body())
        assertEquals(42.5f, e.table().rows[0].height)
        assertTrue(e.setRowHeight(0f))
        assertFalse("trPr" in e.body())
    }

    @Test
    fun ajustarAlContenido() {
        val e = table(fill = false)
        e.select(Selection(DocPos(0, 0)))
        e.type("Una frase bastante más larga que las demás")
        e.select(Selection(DocPos(1, 0)))
        e.type("x")
        assertTrue(e.autofitContents())
        val cols = e.table().gridColumns
        // La primera columna crece hasta su texto; las cortas se estrechan y la tabla no pasa del margen.
        assertTrue(cols[0] > cols[1] && cols[1] < 60f && cols[2] < 60f, cols.toString())
        assertTrue(cols.sum() <= 425.2f + 0.1f, cols.toString())
        assertEquals(1, e.pages.first().lines.count { it.paragraph == 0 }, "El texto largo cabe en una línea")
    }

    @Test
    fun alineacionYSangriaDeLaTabla() {
        val e = table()
        assertTrue(e.setTableAlignment("center"))
        assertEquals("center", e.tableAlignment())
        assertTrue("<w:tblW w:w=\"0\" w:type=\"auto\"/><w:jc w:val=\"center\"/>" in e.body(), e.body())
        assertTrue(e.setTableAlignment("left"))
        assertTrue(e.setTableIndent(1f))
        assertTrue("<w:jc" !in e.body() && "<w:tblInd w:w=\"567\" w:type=\"dxa\"/>" in e.body(), e.body())
        assertEquals(1f, e.tableIndentCm(), 0.01f)
    }

    @Test
    fun filaDeEncabezadoSeRepiteEnCadaPagina() {
        val e = table(rows = 2, cols = 2)
        e.select(Selection(DocPos(0, 0)))
        assertTrue(e.toggleHeaderRows())
        assertTrue(e.isHeaderRow())
        assertTrue("<w:trPr><w:tblHeader/></w:trPr>" in e.body(), e.body())
        // Muchas filas: la tabla pasa a la página 2 y allí vuelve a salir el encabezado.
        e.select(Selection(DocPos(3, 0)))
        repeat(60) { e.insertRow(below = true) }
        assertTrue(e.pages.size >= 2)
        val page2 = e.pages[1].items.filterIsInstance<TextItem>().joinToString(" ") { it.text }
        assertTrue("F1C1" in page2, page2)
        // La copia no lleva cursor: el párrafo 0 solo está en la página 1.
        assertTrue(e.pages[1].lines.none { it.paragraph == 0 })
        e.select(Selection(DocPos(0, 0)))
        assertTrue(e.toggleHeaderRows())
        assertFalse(e.isHeaderRow())
    }

    @Test
    fun guardarSoloCambiaLoTocado() {
        val original = BlankDocument.create()
        val e = DocxEditor(DocxDocument.open(original), PruebaFuentes.catalogo)
        e.insertTable(3, 3)
        e.select(Selection(DocPos(0, 0), DocPos(4, 0)))
        e.mergeCells()
        e.applyCellBorders(DocxEditor.BorderTarget.OUTSIDE, DocxEditor.BorderPen())
        e.setCellShading("FFC000")
        e.toggleHeaderRows()
        val saved = e.document.save()
        val unexpected = RoundTripCheck.compare(original, saved).differences.filter { d ->
            e.touchedParts.none { d == "La parte $it ha cambiado" || d == "Parte nueva inesperada: $it" }
        }
        assertEquals(emptyList(), unexpected)
        val reopened = DocxEditor(DocxDocument.open(saved), PruebaFuentes.catalogo)
        assertEquals(VerticalMerge.RESTART, reopened.table().rows[0].cells[0].verticalMerge)
        assertTrue(reopened.table().rows[0].header)
    }
}
