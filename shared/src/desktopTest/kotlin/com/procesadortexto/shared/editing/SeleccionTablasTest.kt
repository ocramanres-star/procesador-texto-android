package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.CellBox
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.Paragraph
import com.procesadortexto.shared.model.Table
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Selección y movimiento en tablas (RF-011, requisitos v0.16): tabla, filas, columnas, rectángulo y flechas. */
class SeleccionTablasTest {
    /** Párrafo "Antes", tabla de 3 × 3 con "Ff Cc" en cada celda y párrafo "Después". */
    private fun doc(): DocxEditor {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.type("Antes\nDespués")
        e.select(Selection(DocPos(0, 5)))
        e.type("\n")
        // Ahora: 0 "Antes", 1 "", 2 "Después". La tabla va en el párrafo vacío.
        e.select(Selection(DocPos(1, 0)))
        e.insertTable(3, 3)
        for (r in 0 until 3) for (c in 0 until 3) {
            e.select(Selection(DocPos(1 + r * 3 + c, 0)))
            e.type("F${r + 1}C${c + 1}")
        }
        return e
    }

    private fun DocxEditor.table(): Table = model.blocks.filterIsInstance<Table>().first()

    private fun DocxEditor.texts(r: Int, c: Int): List<String> =
        table().rows[r].cells[c].blocks.filterIsInstance<Paragraph>().map { it.source!!.text }

    /** Índice del párrafo de la celda (fila, columna) en la tabla de 3 × 3. */
    private fun cell(r: Int, c: Int) = 1 + r * 3 + c

    @Test
    fun seleccionarTablaFilaYColumna() {
        val e = doc()
        e.select(e.tableSelection(cell(1, 1))!!)
        assertEquals((1..9).toSet(), e.selectedCellParagraphs())
        e.select(e.rowSelection(cell(1, 2))!!)
        assertEquals(setOf(cell(1, 0), cell(1, 1), cell(1, 2)), e.selectedCellParagraphs())
        e.select(e.columnSelection(cell(0, 2))!!)
        assertEquals(setOf(cell(0, 2), cell(1, 2), cell(2, 2)), e.selectedCellParagraphs())
        // Arrastrando: varias filas (también hacia arriba) o varias columnas.
        e.select(e.rowSelection(cell(2, 0), cell(1, 0))!!)
        assertEquals(setOf(cell(1, 0), cell(1, 1), cell(1, 2), cell(2, 0), cell(2, 1), cell(2, 2)), e.selectedCellParagraphs())
        e.select(e.columnSelection(cell(0, 0), cell(0, 1))!!)
        assertEquals(6, e.selectedCellParagraphs()!!.size)
        // Dentro de una sola celda no es selección de celdas.
        e.select(Selection(DocPos(cell(0, 0), 0), DocPos(cell(0, 0), 2)))
        assertNull(e.selectedCellParagraphs())
    }

    @Test
    fun combinarUnaColumnaSeleccionada() {
        val e = doc()
        e.select(e.columnSelection(cell(0, 2))!!)
        assertTrue(e.mergeCells())
        assertEquals(listOf("F1C3", "F2C3", "F3C3"), e.texts(0, 2))
        assertEquals(listOf("F1C1"), e.texts(0, 0))
    }

    @Test
    fun formatoYBorradoSoloEnLasCeldasSeleccionadas() {
        val e = doc()
        e.select(e.columnSelection(cell(0, 1))!!)
        assertTrue(e.toggle(Toggle.BOLD))
        val t = e.table()
        fun bold(r: Int, c: Int) = (t.rows[r].cells[c].blocks.first() as Paragraph).inlines
            .filterIsInstance<com.procesadortexto.shared.model.TextRun>().all { it.props.bold }
        assertTrue(bold(0, 1) && bold(2, 1))
        assertTrue(!bold(0, 2) && !bold(1, 0), "Las celdas de fuera de la columna no cambian")
        // Pulsar otra vez N con la misma columna la quita (antes se volvía a poner).
        e.select(e.columnSelection(cell(0, 1))!!)
        assertTrue(e.toggle(Toggle.BOLD))
        val t2 = e.table()
        fun bold2(r: Int, c: Int) = (t2.rows[r].cells[c].blocks.first() as Paragraph).inlines
            .filterIsInstance<com.procesadortexto.shared.model.TextRun>().all { it.props.bold }
        assertTrue(!bold2(0, 1) && !bold2(2, 1), "Se quita la negrita de la columna")
        // Supr vacía las celdas seleccionadas y nada más.
        e.select(e.columnSelection(cell(0, 1))!!)
        assertTrue(e.deleteSelection())
        assertEquals(listOf(""), e.texts(1, 1))
        assertEquals(listOf("F2C1"), e.texts(1, 0))
        assertEquals(listOf("F2C3"), e.texts(1, 2))
        assertTrue(e.undo())
        assertEquals(listOf("F2C2"), e.texts(1, 1))
    }

    @Test
    fun flechasArribaYAbajoEntreCeldas() {
        val e = doc()
        // Desde la celda central, la línea siguiente en orden de lectura sería la de la derecha.
        assertEquals(cell(2, 1), e.verticalCellTarget(cell(1, 1), cell(1, 2), down = true))
        assertEquals(cell(0, 1), e.verticalCellTarget(cell(1, 1), cell(1, 0), down = false))
        // Desde la primera y la última fila se sale de la tabla.
        assertEquals(0, e.verticalCellTarget(cell(0, 1), cell(0, 0), down = false))
        assertEquals(10, e.verticalCellTarget(cell(2, 1), cell(2, 2), down = true))
        // Dentro de la misma celda no cambia nada.
        assertNull(e.verticalCellTarget(cell(1, 1), cell(1, 1), down = true))
        assertNull(e.verticalCellTarget(0, 1, down = true))
    }

    @Test
    fun laMaquetacionMarcaLasCeldas() {
        val e = doc()
        val boxes = e.pages.first().items.filterIsInstance<CellBox>()
        assertEquals(9, boxes.size)
        assertTrue(boxes.all { it.table == 1 })
        assertEquals(listOf(0, 0, 0, 1, 1, 1, 2, 2, 2), boxes.map { it.row })
        assertEquals(e.tableKeyOf(cell(2, 2)), 1)
    }

    /** Retroceso con la tabla entera seleccionada la quita, y Suprimir solo la vacía, como en Word (Ocram, 2026-12-27). */
    @Test
    fun retrocesoBorraLaTablaEntera() {
        val e = doc()
        e.select(e.tableSelection(cell(1, 1))!!)
        assertTrue(e.backspace())
        assertTrue(e.model.blocks.none { it is Table })
        assertEquals(listOf("Antes", "", "Después"), e.model.blocks.filterIsInstance<Paragraph>().map { it.source!!.text })
        assertTrue(e.undo())
        e.select(e.tableSelection(cell(0, 0))!!)
        assertTrue(e.delete())
        assertEquals(listOf(""), e.texts(1, 1))
        assertTrue(e.undo())
        // Con solo una fila, se vacían sus celdas.
        e.select(e.rowSelection(cell(0, 0))!!)
        assertTrue(e.backspace())
        assertEquals(listOf(listOf(""), listOf("F2C1")), listOf(e.texts(0, 0), e.texts(1, 0)))
    }

    /** En una tabla de una celda, su icono la selecciona entera; su texto seleccionado a mano solo se borra. */
    @Test
    fun retrocesoEnUnaTablaDeUnaCelda() {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.insertTable(1, 1)
        e.select(Selection(DocPos(0, 0)))
        e.type("Sola")
        e.select(Selection(DocPos(0, 0), DocPos(0, 4)))
        assertTrue(e.backspace())
        assertEquals(listOf(""), e.texts(0, 0))
        assertTrue(e.undo())
        e.select(e.tableSelection(0)!!)
        assertTrue(e.backspace())
        assertTrue(e.model.blocks.none { it is Table })
    }

    /** Seleccionar desde el texto de antes hasta el de después se lleva la tabla de en medio. */
    @Test
    fun borrarTextoConUnaTablaEnMedio() {
        val e = doc()
        e.select(Selection(DocPos(0, 3), DocPos(11, 3)))
        assertTrue(e.backspace())
        assertEquals(listOf("Antpués"), e.model.blocks.map { (it as Paragraph).source!!.text })
        assertTrue(e.undo())
        assertEquals(listOf("F2C2"), e.texts(1, 1))
        // Si acaba dentro de la tabla, la tabla se queda.
        e.select(Selection(DocPos(0, 3), DocPos(cell(0, 1), 2)))
        assertTrue(e.backspace())
        assertEquals(listOf(listOf(""), listOf("C2")), listOf(e.texts(0, 0), e.texts(0, 1)))
    }
}

/** Zonas del ratón sobre la tabla (RF-011): icono, selector de fila y de columna. */
class ZonasTablaTest {
    @Test
    fun zonasDeLaTabla() {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.insertTable(3, 3)
        val boxes = e.pages.first().items.filterIsInstance<CellBox>()
        val b = boxes.first { it.row == 1 && it.firstParagraph == 4 }
        val left = boxes.minOf { it.x }
        val top = boxes.minOf { it.y }
        assertTrue(com.procesadortexto.shared.ui.tableZoneAt(boxes, left - 6f, top - 6f) is com.procesadortexto.shared.ui.TableZone.Handle)
        assertEquals(3, (com.procesadortexto.shared.ui.tableZoneAt(boxes, left - 4f, b.y + 2f) as com.procesadortexto.shared.ui.TableZone.Row).paragraph)
        val col = boxes.first { it.row == 0 && it.firstParagraph == 2 }
        assertEquals(2, (com.procesadortexto.shared.ui.tableZoneAt(boxes, col.x + 5f, top - 3f) as com.procesadortexto.shared.ui.TableZone.Column).paragraph)
        assertNull(com.procesadortexto.shared.ui.tableZoneAt(boxes, b.x + 5f, b.y + 3f), "Dentro de la celda se escribe")
        assertEquals(0, com.procesadortexto.shared.ui.tableAtPoint(boxes, left - 6f, top - 6f))
    }
}
