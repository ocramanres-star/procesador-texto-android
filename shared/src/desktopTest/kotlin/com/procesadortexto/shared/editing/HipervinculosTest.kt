package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.layout.TextItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Hipervínculos (RF-037, DOCX-008). */
class HipervinculosTest {
    private fun editor() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
    private fun DocxEditor.body() = document.mainDocument!!.root.toXmlString().substringAfter("<w:body>")
    private fun DocxEditor.rels() = document.pkg.part("/word/_rels/document.xml.rels")!!.xml!!.root.toXmlString()
    private fun DocxEditor.styles() = document.pkg.part("/word/styles.xml")!!.xml!!.root.toXmlString()

    @Test
    fun direccionesComoWord() {
        assertEquals("http://www.ejemplo.com", DocxEditor.normalizeAddress(" www.ejemplo.com "))
        assertEquals("mailto:ana@ejemplo.es", DocxEditor.normalizeAddress("ana@ejemplo.es"))
        assertEquals("https://x.org/a", DocxEditor.normalizeAddress("https://x.org/a"))
        assertEquals("#capitulo1", DocxEditor.normalizeAddress("#capitulo1"))
    }

    @Test
    fun convertirLaSeleccionEnVinculo() {
        val e = editor()
        e.type("Visita mi web hoy")
        e.select(Selection(DocPos(0, 7), DocPos(0, 13)))
        e.toggle(Toggle.BOLD)
        assertTrue(e.setHyperlink("mi web", "www.ejemplo.com"))
        val body = e.body()
        val link = Regex("<w:hyperlink [^>]*>.*?</w:hyperlink>").find(body)!!.value
        assertTrue(Regex("r:id=\"rId\\d+\" w:history=\"1\"").containsMatchIn(link), link)
        assertTrue("<w:rStyle w:val=\"Hipervnculo\"/>" in link && "<w:b/>" in link, link)   // conserva la negrita
        assertTrue(">mi web</w:t>" in link, link)
        assertTrue("Target=\"http://www.ejemplo.com\" TargetMode=\"External\"" in e.rels(), e.rels())
        assertTrue("<w:name w:val=\"Hyperlink\"/>" in e.styles() && "w:themeColor=\"hyperlink\"" in e.styles())
        assertTrue("word/_rels/document.xml.rels" in e.touchedParts)

        val info = assertNotNull(e.hyperlinkAt(DocPos(0, 9)))
        assertEquals("mi web", info.text)
        assertEquals("http://www.ejemplo.com", info.address)
        assertEquals(Selection(DocPos(0, 7), DocPos(0, 13)), info.range)
        assertNull(e.hyperlinkAt(DocPos(0, 2)))
        // Se ve azul y subrayado.
        val item = e.pages[0].items.filterIsInstance<TextItem>().first { "web" in it.text }
        assertEquals(0xFF0563C1, item.color)
        assertTrue(e.undo())
        assertFalse("hyperlink" in e.body())
    }

    @Test
    fun insertarVinculoNuevoYEscribirDetras() {
        val e = editor()
        e.type("Escribe a ")
        assertTrue(e.setHyperlink("", "ana@ejemplo.es"))
        assertEquals(Selection(DocPos(0, 24)), e.selection)
        assertEquals("mailto:ana@ejemplo.es", e.hyperlinkAt(DocPos(0, 12))!!.address)
        // Lo que se escribe después ya no es parte del vínculo.
        e.type(" ya")
        assertEquals("ana@ejemplo.es", e.hyperlinkAt(DocPos(0, 12))!!.text)
        assertTrue(Regex("</w:hyperlink><w:r><w:t xml:space=\"preserve\"> ya</w:t></w:r>").containsMatchIn(e.body()), e.body())
    }

    @Test
    fun modificarYQuitarVinculo() {
        val e = editor()
        e.type("ver aquí")
        e.select(Selection(DocPos(0, 4), DocPos(0, 8)))
        e.setHyperlink("aquí", "https://a.es")
        e.select(Selection(DocPos(0, 5)))
        assertTrue(e.setHyperlink("allí", "https://b.es"))
        val info = e.hyperlinkAt(DocPos(0, 5))!!
        assertEquals("allí", info.text)
        assertEquals("https://b.es", info.address)
        assertEquals(1, Regex("<w:hyperlink").findAll(e.body()).count())

        assertTrue(e.removeHyperlink())
        assertFalse("hyperlink" in e.body(), e.body())
        assertFalse("rStyle" in e.body(), e.body())
        assertTrue(">allí</w:t>" in e.body())
    }

    @Test
    fun vinculoAUnMarcador() {
        val e = editor()
        e.type("Inicio")
        e.newParagraph()
        e.type("Capítulo")
        // Marcador en el segundo párrafo, como los que pone Word.
        val p2 = e.document.mainDocument!!.root.descendantsAndSelf().filter { it.localName == "p" }.toList()[1]
        p2.addChild(com.procesadortexto.shared.editing.OoxmlEdit.element("w:bookmarkStart", "w:id" to "0", "w:name" to "cap1"), 0)
        e.select(Selection(DocPos(0, 0), DocPos(0, 6)))
        assertTrue(e.setHyperlink("Inicio", "#cap1"))
        assertTrue("w:anchor=\"cap1\"" in e.body(), e.body())
        assertEquals("#cap1", e.hyperlinkAt(DocPos(0, 1))!!.address)
        assertEquals(DocPos(1, 0), e.bookmarkPosition("cap1"))
    }
}
