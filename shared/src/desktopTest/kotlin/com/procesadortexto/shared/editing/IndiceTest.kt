package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Índice como el de Word (RF-018, DOCX-012). */
class IndiceTest {
    private fun editor() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
    private fun DocxEditor.body() = document.mainDocument!!.root.toXmlString().substringAfter("<w:body>")
    private fun DocxEditor.styles() = document.pkg.part("/word/styles.xml")!!.xml!!.root.toXmlString()

    /** Documento con un párrafo vacío al principio y tres títulos en páginas 1, 2 y 3. */
    private fun documento(): DocxEditor {
        val e = editor()
        e.newParagraph()
        e.type("Introducción")
        e.applyStyle("heading 1")
        e.newParagraph()
        e.type("texto")
        e.insertPageBreak()
        e.type("Detalles")
        e.applyStyle("heading 2")
        e.newParagraph()
        e.type("más texto")
        e.insertPageBreak()
        e.type("Final")
        e.applyStyle("heading 1")
        e.select(Selection(DocPos(0, 0)))
        return e
    }

    private fun DocxEditor.entries(): List<Pair<String, String>> {
        val texts = paragraphs.map { it.source!!.text }
        return texts.filter { '\t' in it }.map { it.substringBefore('\t') to it.substringAfter('\t') }
    }

    @Test
    fun insertarIndiceComoWord() {
        val e = documento()
        assertFalse(e.hasTableOfContents())
        val depth = e.undoDepth
        assertTrue(e.insertTableOfContents())
        assertEquals(depth + 1, e.undoDepth)
        val body = e.body()
        assertTrue(body.startsWith("<w:sdt><w:sdtPr>"), body.take(120))
        assertTrue("<w:docPartGallery w:val=\"Table of Contents\"/>" in body)
        assertTrue("<w:instrText xml:space=\"preserve\"> TOC \\o \"1-3\" \\h \\z \\u </w:instrText>" in body, body)
        assertTrue(Regex("<w:hyperlink w:anchor=\"_Toc\\d+\" w:history=\"1\">").containsMatchIn(body))
        assertTrue(Regex("PAGEREF _Toc\\d+ \\\\h ").containsMatchIn(body))
        assertTrue("<w:tab w:val=\"right\" w:leader=\"dot\"" in body)
        // Cada título lleva su marcador.
        assertEquals(3, Regex("<w:bookmarkStart w:id=\"\\d+\" w:name=\"_Toc\\d+\"/>").findAll(body).count())
        assertTrue("<w:name w:val=\"TOC Heading\"/>" in e.styles() && "<w:name w:val=\"toc 2\"/>" in e.styles())
        // Entradas y números de página (el índice ocupa parte de la página 1).
        assertEquals(listOf("Introducción" to "1", "Detalles" to "2", "Final" to "3"), e.entries())
        assertTrue(e.hasTableOfContents())
        assertEquals("Contenido", e.paragraphs[0].source!!.text)
        assertTrue(e.undo())
        assertFalse(e.hasTableOfContents())
        assertFalse("bookmarkStart" in e.body())
    }

    @Test
    fun actualizarIndiceRecogeCambios() {
        val e = documento()
        e.insertTableOfContents()
        val bookmarks = Regex("w:name=\"(_Toc\\d+)\"").findAll(e.body()).map { it.groupValues[1] }.toList()
        // Un título nuevo y otro salto de página antes de "Final".
        val final = e.paragraphs.indexOfLast { it.source!!.text == "Final" }
        e.select(Selection(DocPos(final, 0)))
        e.type("Nuevo")
        e.newParagraph()   // "Nuevo" conserva el estilo Título 1 de "Final"
        e.insertPageBreak()
        assertTrue(e.updateTableOfContents())
        assertEquals(listOf("Introducción" to "1", "Detalles" to "2", "Nuevo" to "3", "Final" to "4"), e.entries())
        // Los marcadores que ya había se reutilizan.
        val after = Regex("w:name=\"(_Toc\\d+)\"").findAll(e.body()).map { it.groupValues[1] }.toList()
        assertTrue(after.containsAll(bookmarks))
        assertEquals(4, after.size)
        assertEquals(1, Regex("<w:sdt>").findAll(e.body()).count())
        // El vínculo de la entrada lleva al título.
        val entry = e.paragraphs.indexOfFirst { it.source!!.text.startsWith("Nuevo\t") }
        val link = e.hyperlinkAt(DocPos(entry, 1))!!
        assertEquals(e.paragraphs.indexOfLast { it.source!!.text == "Nuevo" }, e.bookmarkPosition(link.address.removePrefix("#"))!!.paragraph)
    }

    @Test
    fun indiceSinTitulos() {
        val e = editor()
        e.type("Sin títulos")
        e.select(Selection(DocPos(0, 0)))
        assertTrue(e.insertTableOfContents())
        assertTrue("No se encontraron entradas de tabla de contenido." in e.body())
    }
}
