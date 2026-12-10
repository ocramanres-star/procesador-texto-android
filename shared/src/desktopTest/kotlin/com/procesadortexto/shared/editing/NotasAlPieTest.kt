package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.RoundTripCheck
import com.procesadortexto.shared.layout.CaretLine
import com.procesadortexto.shared.layout.LineItem
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.layout.TextItem
import com.procesadortexto.shared.model.DocxModelReader
import com.procesadortexto.shared.model.TextRun
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Notas al pie (RF-038, DOCX-011): insertar, escribir en su sitio, renumerar, borrar y maquetar como Word. */
class NotasAlPieTest {
    private fun blank() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)

    private fun DocxEditor.body(): String = document.mainDocument!!.root.toXmlString()

    private fun DocxEditor.part(name: String): String = document.pkg.part(name)!!.xml!!.toXmlString()

    private fun DocxEditor.noteTexts(page: Int = 0): String =
        pages[page].notes?.items?.filterIsInstance<TextItem>()?.joinToString("") { it.text } ?: ""

    /** Los números de las llamadas del párrafo [i], en orden. */
    private fun DocxEditor.marks(i: Int): List<String> = paragraphs[i].inlines.filterIsInstance<TextRun>().filter { it.single }.map { it.text }

    @Test
    fun insertarNotaComoWord() {
        val e = blank()
        e.type("Hola mundo")
        e.select(Selection(DocPos(0, 4)))
        val depth = e.undoDepth
        assertTrue(e.insertFootnote())
        assertTrue(e.editingNotes, "el cursor pasa a la nota")
        e.type("Primera nota")
        e.exitStory()
        assertFalse(e.editingNotes)
        // Llamada en el texto con el estilo de Word, y la nota en footnotes.xml con sus separadores.
        assertTrue("<w:r><w:rPr><w:rStyle w:val=\"Refdenotaalpie\"/></w:rPr><w:footnoteReference w:id=\"1\"/></w:r>" in e.body(), e.body())
        val notes = e.part("/word/footnotes.xml")
        assertTrue("w:type=\"separator\" w:id=\"-1\"" in notes && "w:type=\"continuationSeparator\" w:id=\"0\"" in notes, notes)
        assertTrue("<w:footnote w:id=\"1\"><w:p><w:pPr><w:pStyle w:val=\"Textonotapie\"/></w:pPr>" in notes, notes)
        assertTrue("<w:footnoteRef/>" in notes && "Primera nota" in notes, notes)
        assertTrue("<w:footnotePr><w:footnote w:id=\"-1\"/><w:footnote w:id=\"0\"/></w:footnotePr>" in e.part("/word/settings.xml"))
        val styles = e.part("/word/styles.xml")
        assertTrue("<w:name w:val=\"footnote text\"/>" in styles && "<w:name w:val=\"footnote reference\"/>" in styles, styles)
        // Se ve al pie de la página, con el número y la raya de 2 pulgadas encima.
        val area = assertNotNull(e.pages[0].notes)
        assertTrue("1Primeranota" in e.noteTexts().replace(" ", ""), e.noteTexts())
        val sep = area.items.filterIsInstance<LineItem>().first()
        assertEquals(144f, sep.x2 - sep.x1)
        assertTrue(area.bottom <= e.pages[0].bodyBottom + 0.01f && area.top > e.pages[0].lines.last().top)
        assertEquals(listOf("1"), e.marks(0))
        // Ctrl+Z quita lo escrito en la nota y, el siguiente, la llamada y la nota juntas.
        e.undo()
        e.undo()
        assertEquals(depth, e.undoDepth)
        assertFalse("footnoteReference" in e.body())
        assertNull(e.pages[0].notes)
    }

    @Test
    fun seRenumeranSolasYSeOrdenanPorSuLlamada() {
        val e = blank()
        e.type("Uno dos")
        e.select(Selection(DocPos(0, 7)))
        e.insertFootnote()
        e.type("Nota de dos")
        e.exitStory()
        e.select(Selection(DocPos(0, 3)))
        e.insertFootnote()
        e.type("Nota de uno")
        e.exitStory()
        // La nueva va antes en el texto: pasa a ser la 1 y la otra la 2.
        assertEquals(listOf("1", "2"), e.marks(0))
        val shown = e.noteTexts().replace(" ", "")
        assertTrue(shown.indexOf("1Notadeuno") in 0 until shown.indexOf("2Notadedos"), shown)
        // Al borrar la llamada (como un carácter), su nota desaparece y la otra vuelve a ser la 1.
        e.select(Selection(DocPos(0, 4)))
        e.backspace()
        assertEquals(listOf("1"), e.marks(0))
        assertFalse("Nota de uno" in e.part("/word/footnotes.xml"))
        assertEquals("1Notadedos", e.noteTexts().replace(" ", ""))
        e.undo()
        assertTrue("Nota de uno" in e.part("/word/footnotes.xml"))
        assertEquals(listOf("1", "2"), e.marks(0))
    }

    @Test
    fun laNotaVaEnLaPaginaDeSuLlamada() {
        val e = blank()
        // Texto de algo más de una página.
        repeat(45) { k ->
            if (k > 0) e.newParagraph()
            e.type("Párrafo número $k con algo de texto para llenar la línea")
        }
        val p = e.paragraphs.size - 1
        // La llamada en el último párrafo de la primera página.
        val lastOnFirst = e.pages[0].lines.last().paragraph
        e.select(Selection(DocPos(lastOnFirst, 3)))
        e.insertFootnote()
        e.type("Nota larga que ocupa sitio al pie de la página")
        e.exitStory()
        val pageOfRef = e.pages.indexOfFirst { pg -> pg.lines.any { it.paragraph == lastOnFirst && it.start <= 3 && 3 <= it.end } }
        assertTrue(pageOfRef >= 0)
        assertTrue("Notalarga" in e.noteTexts(pageOfRef).replace(" ", ""), "la nota está en la página de su llamada")
        // El texto no se mete en la zona de las notas.
        val area = e.pages[pageOfRef].notes!!
        assertTrue(e.pages[pageOfRef].lines.all { it.top + it.height <= area.top + 0.5f })
        assertTrue(p > 0)
    }

    @Test
    fun seEscribeEnLaNotaEnSuSitio() {
        val e = blank()
        e.type("Texto")
        e.insertFootnote()
        e.type("abc")
        // Las líneas del cursor son las de las notas.
        val lines = e.caretPages[0].items.filterIsInstance<CaretLine>()
        assertEquals(1, lines.size)
        e.backspace()
        e.exitStory()
        assertTrue("ab" in e.part("/word/footnotes.xml") && "abc" !in e.part("/word/footnotes.xml"))
        // Volver a entrar en la nota 1 deja el cursor al final de su texto.
        assertTrue(e.enterNotes("1"))
        e.type("d")
        e.exitStory()
        assertTrue("abd" in e.part("/word/footnotes.xml").replace("</w:t></w:r><w:r><w:t>", ""), e.part("/word/footnotes.xml"))
    }

    @Test
    fun guardarYVolverAAbrirConservaLasNotas() {
        val original = BlankDocument.create()
        val e = DocxEditor(DocxDocument.open(original), PruebaFuentes.catalogo)
        e.type("Texto")
        e.insertFootnote()
        e.type("Mi nota")
        e.exitStory()
        val saved = e.document.save()
        val report = RoundTripCheck.compare(original, saved)
        val allowed = e.touchedParts
        val unexpected = report.differences.filter { d -> allowed.none { d == "La parte $it ha cambiado" || d == "Parte nueva inesperada: $it" } }
        assertEquals(emptyList(), unexpected)
        val model = DocxModelReader.read(DocxDocument.open(saved))
        assertEquals(setOf("1"), model.footnotes!!.notes.keys)
        val again = DocxEditor(DocxDocument.open(saved), PruebaFuentes.catalogo)
        assertTrue("Minota" in again.noteTexts().replace(" ", ""))
    }
}
