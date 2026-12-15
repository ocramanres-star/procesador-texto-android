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

/** Notas al final (RF-038, DOCX-011): como las notas al pie, pero detrás del último párrafo y numeradas i, ii, iii. */
class NotasAlFinalTest {
    private fun blank() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
    private fun DocxEditor.body(): String = document.mainDocument!!.root.toXmlString()
    private fun DocxEditor.part(name: String): String = document.pkg.part(name)!!.xml!!.toXmlString()
    private fun DocxEditor.endTexts(): String =
        pages.mapNotNull { it.endnotes }.flatMap { it.items }.filterIsInstance<TextItem>().joinToString("") { it.text }.replace(" ", "")
    private fun DocxEditor.marks(i: Int): List<String> = paragraphs[i].inlines.filterIsInstance<TextRun>().filter { it.single }.map { it.text }

    @Test
    fun insertarNotaAlFinalComoWord() {
        val e = blank()
        e.type("Hola mundo\nSegundo párrafo")
        e.select(Selection(DocPos(0, 4)))
        assertTrue(e.insertEndnote())
        assertTrue(e.editingNotes && e.editingEndnotes)
        e.type("Nota final")
        e.exitStory()
        assertFalse(e.editingNotes)
        assertTrue("<w:r><w:rPr><w:rStyle w:val=\"Refdenotaalfinal\"/></w:rPr><w:endnoteReference w:id=\"1\"/></w:r>" in e.body(), e.body())
        val notes = e.part("/word/endnotes.xml")
        assertTrue("<w:endnote w:type=\"separator\" w:id=\"-1\">" in notes && "<w:endnoteRef/>" in notes && "Nota final" in notes, notes)
        assertTrue("<w:endnotePr><w:endnote w:id=\"-1\"/><w:endnote w:id=\"0\"/></w:endnotePr>" in e.part("/word/settings.xml"))
        assertTrue("<w:name w:val=\"endnote text\"/>" in e.part("/word/styles.xml"))
        // Número en romanos, como Word.
        assertEquals(listOf("i"), e.marks(0))
        // Detrás del último párrafo, con la raya; no al pie de la página.
        val area = assertNotNull(e.pages.last().endnotes)
        assertNull(e.pages.last().notes)
        assertTrue(area.top >= e.pages.last().lines.last().top + e.pages.last().lines.last().height - 0.5f)
        assertTrue(area.items.any { it is LineItem })
        assertEquals("iNotafinal", e.endTexts())
        // El cuerpo no incluye las líneas de la nota.
        assertTrue(e.pages.flatMap { it.lines }.all { it.paragraph < e.paragraphs.size })
        e.undo()
        e.undo()
        assertFalse("endnoteReference" in e.body())
        assertTrue(e.pages.all { it.endnotes == null })
    }

    @Test
    fun ordenBorradoYEdicionEnSuSitio() {
        val e = blank()
        e.type("Uno dos")
        e.select(Selection(DocPos(0, 7)))
        e.insertEndnote()
        e.type("de dos")
        e.exitStory()
        e.select(Selection(DocPos(0, 3)))
        e.insertEndnote()
        e.type("de uno")
        e.exitStory()
        assertEquals(listOf("i", "ii"), e.marks(0))
        val shown = e.endTexts()
        assertTrue(shown.indexOf("ideuno") in 0 until shown.indexOf("iidedos"), shown)
        // Líneas del cursor: las de las notas al final.
        assertTrue(e.enterNotes("1", endnote = true))
        assertEquals(2, e.caretPages.flatMap { it.items }.filterIsInstance<CaretLine>().size)
        e.exitStory()
        // Borrar la llamada borra la nota.
        e.select(Selection(DocPos(0, 4)))
        e.backspace()
        assertFalse("de uno" in e.part("/word/endnotes.xml"))
        assertEquals(listOf("i"), e.marks(0))
    }

    @Test
    fun lasNotasLargasSiguenEnOtraPagina() {
        val e = blank()
        repeat(40) { k ->
            if (k > 0) e.newParagraph()
            e.type("Párrafo número $k con algo de texto para llenar la línea")
        }
        e.insertEndnote()
        repeat(90) { k -> if (k > 0) e.newParagraph(); e.type("Línea $k de la nota al final") }
        e.exitStory()
        val withNotes = e.pages.indices.filter { e.pages[it].endnotes != null }
        assertTrue(withNotes.size >= 2, withNotes.toString() + " páginas=" + e.pages.size + " líneas=" + e.pages.map { it.lines.size })
        assertTrue("Línea89" in e.endTexts())
    }

    @Test
    fun guardarYVolverAAbrir() {
        val original = BlankDocument.create()
        val e = DocxEditor(DocxDocument.open(original), PruebaFuentes.catalogo)
        e.type("Texto")
        e.insertEndnote()
        e.type("Mi nota")
        e.exitStory()
        val saved = e.document.save()
        val report = RoundTripCheck.compare(original, saved)
        val unexpected = report.differences.filter { d -> e.touchedParts.none { d == "La parte $it ha cambiado" || d == "Parte nueva inesperada: $it" } }
        assertEquals(emptyList(), unexpected)
        val model = DocxModelReader.read(DocxDocument.open(saved))
        assertEquals(setOf("1"), model.endnotes!!.notes.keys)
        assertTrue(model.notices.none { "notas al final" in it })
        val again = DocxEditor(DocxDocument.open(saved), PruebaFuentes.catalogo)
        assertEquals("iMinota", again.endTexts())
    }
}
