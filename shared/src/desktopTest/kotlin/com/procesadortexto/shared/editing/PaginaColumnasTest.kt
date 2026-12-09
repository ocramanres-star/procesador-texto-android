package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.CaretLine
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.SectionStart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Configurar página, saltos de sección y de columna y columnas (RF-029, RF-030, DOCX-007). */
class PaginaColumnasTest {
    private fun editor() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
    private fun DocxEditor.body() = document.mainDocument!!.root.toXmlString().substringAfter("<w:body>")
    private val cm = 72f / 2.54f

    private fun DocxEditor.lines(paragraph: Int) =
        pages.flatMapIndexed { i, p -> p.items.filterIsInstance<CaretLine>().filter { it.paragraph == paragraph }.map { i to it } }

    @Test
    fun margenesEscribenPgMarComoWord() {
        val e = editor()
        val before = e.currentSection()
        assertTrue(e.setMargins(2.5f * cm, 2.5f * cm, 3f * cm, 3f * cm))
        val mar = Regex("<w:pgMar [^>]*/>").find(e.body())!!.value
        assertTrue("w:top=\"1417\"" in mar && "w:bottom=\"1417\"" in mar, mar)
        assertTrue("w:left=\"1701\"" in mar && "w:right=\"1701\"" in mar, mar)
        assertTrue("w:header=" in mar && "w:footer=" in mar && "w:gutter=" in mar, mar)
        assertEquals(3f * cm, e.currentSection().marginLeft, 0.1f)
        assertTrue(e.undo())
        assertEquals(before, e.currentSection())
    }

    @Test
    fun orientacionHorizontalIntercambiaAnchoYAlto() {
        val e = editor()
        val before = e.currentSection()
        assertTrue(e.setLandscape(true))
        val sz = Regex("<w:pgSz [^>]*/>").find(e.body())!!.value
        assertTrue("w:w=\"16838\"" in sz && "w:h=\"11906\"" in sz && "w:orient=\"landscape\"" in sz, sz)
        val after = e.currentSection()
        assertEquals(before.marginLeft, after.marginTop, 0.1f)
        assertEquals(before.marginTop, after.marginRight, 0.1f)
        assertFalse(e.setLandscape(true))   // ya está en horizontal
        assertTrue(e.setLandscape(false))
        val back = Regex("<w:pgSz [^>]*/>").find(e.body())!!.value
        assertFalse("orient" in back, back)
        assertEquals(before, e.currentSection())
    }

    @Test
    fun tamanoDePapelRespetaLaOrientacion() {
        val e = editor()
        e.setLandscape(true)
        assertTrue(e.setPaperSize(612f, 792f))   // Carta
        val s = e.currentSection()
        assertEquals(792f, s.pageWidth, 0.1f)
        assertEquals(612f, s.pageHeight, 0.1f)
    }

    @Test
    fun saltoDeSeccionCopiaElSectPrEnElPrimerParrafo() {
        val e = editor()
        e.type("antesdespues")
        e.select(Selection(DocPos(0, 5)))
        assertTrue(e.insertSectionBreak(continuous = true))
        val body = e.body()
        // El primer párrafo cierra una sección con su propio w:sectPr.
        assertTrue(Regex("<w:p><w:pPr><w:sectPr>.*?</w:sectPr></w:pPr><w:r><w:t>antes</w:t>").containsMatchIn(body), body)
        // La sección final es continua.
        assertTrue(body.substringAfterLast("<w:sectPr>").contains("<w:type w:val=\"continuous\"/>"), body)
        assertEquals(Selection(DocPos(1, 0)), e.selection)
        assertEquals(SectionStart.CONTINUOUS, e.model.finalSection.start)
        assertEquals(1, e.pages.size)

        // Salto de página siguiente: el texto de después empieza en la página 2.
        val f = editor()
        f.type("unodos")
        f.select(Selection(DocPos(0, 3)))
        assertTrue(f.insertSectionBreak(continuous = false))
        assertFalse("w:type" in f.body().substringAfterLast("<w:sectPr>"))
        assertEquals(2, f.pages.size)
        assertEquals(1, f.lines(1).single().first)
    }

    @Test
    fun saltoDeSeccionNoSePermiteEnTablas() {
        val e = editor()
        e.insertTable(2, 2)
        e.select(Selection(DocPos(0, 0)))
        assertFalse(e.insertSectionBreak(continuous = true))
    }

    @Test
    fun dosColumnasSinSeleccionYSaltoDeColumna() {
        val e = editor()
        repeat(6) { i ->
            if (i > 0) e.newParagraph()
            e.type("Párrafo $i")
        }
        assertTrue(e.setColumns(2))
        assertTrue("<w:cols w:space=\"708\" w:num=\"2\"/>" in e.body(), e.body())
        assertEquals(2, e.currentColumns())
        val s = e.currentSection()
        val x0 = e.lines(0).single().second.xs.first()
        assertEquals(s.marginLeft, x0, 0.5f)
        // Una sola sección de dos columnas sin salto: todo cabe en la primera columna.
        assertEquals(x0, e.lines(5).single().second.xs.first(), 0.5f)

        // Un salto de columna lleva lo que sigue a la segunda.
        e.select(Selection(DocPos(2, 0)))
        assertTrue(e.insertColumnBreak())
        assertTrue("<w:br w:type=\"column\"/>" in e.body(), e.body())
        val second = s.marginLeft + s.columnWidth + s.columnSpace
        val after = e.lines(3).single().second
        assertEquals(second, after.xs.first(), 0.5f)
        assertEquals(e.lines(0).single().second.top, after.top, 0.5f)

        assertTrue(e.setColumns(1))
        assertFalse("w:num" in e.body())
    }

    @Test
    fun columnasDeUnaSeleccionSeEquilibran() {
        val e = editor()
        repeat(8) { i ->
            if (i > 0) e.newParagraph()
            e.type("Línea $i")
        }
        e.select(Selection(DocPos(2, 0), DocPos(5, 3)))
        assertTrue(e.setColumns(2))
        val body = e.body()
        // Tres w:sectPr: antes (una columna), la selección (dos, continua) y el final (continua).
        assertEquals(3, Regex("<w:sectPr>").findAll(body).count(), body)
        assertEquals(1, Regex("w:num=\"2\"").findAll(body).count(), body)
        assertEquals(2, Regex("<w:type w:val=\"continuous\"/>").findAll(body).count(), body)

        val s = e.currentSection()
        val second = s.marginLeft + (s.contentWidth - 36f) / 2 + 36f   // separación 708 twips ≈ 35,4 pt
        // Párrafos 2-5 repartidos en dos columnas de dos líneas cada una.
        val l2 = e.lines(2).single().second
        val l3 = e.lines(3).single().second
        val l4 = e.lines(4).single().second
        val l5 = e.lines(5).single().second
        assertEquals(s.marginLeft, l2.xs.first(), 0.5f)
        assertEquals(s.marginLeft, l3.xs.first(), 0.5f)
        assertTrue(l4.xs.first() > second - 2f, "${l4.xs.first()} vs $second")
        assertEquals(l2.top, l4.top, 0.5f)
        assertEquals(l3.top, l5.top, 0.5f)
        // Lo que sigue vuelve a una columna, debajo del bloque y en la misma página.
        val l6 = e.lines(6).single()
        assertEquals(0, l6.first)
        assertEquals(s.marginLeft, l6.second.xs.first(), 0.5f)
        assertTrue(l6.second.top >= l3.top + l3.height - 0.5f)

        assertTrue(e.undo())
        assertEquals(1, Regex("<w:sectPr>").findAll(e.body()).count())
    }
}
