package com.procesadortexto.shared.export

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocPos
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.editing.Selection
import com.procesadortexto.shared.layout.PruebaFuentes
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Documento en HTML del modo visualización (RF-063). */
class HtmlExportTest {
    private fun editor(bytes: ByteArray = BlankDocument.create()) = DocxEditor(DocxDocument.open(bytes), PruebaFuentes.catalogo)
    private fun DocxEditor.html(): HtmlPage =
        HtmlExport(model, document, PruebaFuentes.catalogo, headings().associate { it.paragraph to it.level }, "prueba <1>.docx").build()

    @Test
    fun titulosConAnclaYTextoEscapado() {
        val e = editor()
        e.type("Capítulo\nSi a < b & c > d")
        e.select(Selection(DocPos(0, 0)))
        e.applyStyle("heading 1")
        val html = e.html().html
        assertTrue(Regex("<h1 id=\"p0\"[^>]*>.*Capítulo.*</h1>").containsMatchIn(html), html)
        assertTrue("Si a &lt; b &amp; c &gt; d" in html)
        assertTrue("<title>prueba &lt;1&gt;.docx</title>" in html)
        assertFalse("<script" in html)
    }

    @Test
    fun vinculoExternoSoloEnSuTexto() {
        val e = editor()
        e.type("Visita mi web hoy")
        e.select(Selection(DocPos(0, 7), DocPos(0, 13)))
        assertTrue(e.setHyperlink("mi web", "www.ejemplo.com"))
        val html = e.html().html
        val link = Regex("<a href=\"http://www.ejemplo.com\">(.*?)</a>").find(html)
        assertEquals("mi web", link?.groupValues?.get(1)?.replace(Regex("<[^>]*>"), ""), html)
    }

    @Test
    fun indiceLlevaASusTitulos() {
        val e = editor()
        e.type("Uno\ntexto\nDos")
        for (p in listOf(0, 2)) {
            e.select(Selection(DocPos(p, 0)))
            e.applyStyle("heading 1")
        }
        e.select(Selection(DocPos(0, 0)))
        assertTrue(e.insertTableOfContents())
        val html = e.html().html
        val targets = Regex("<a href=\"#(m\\d+)\"").findAll(html).map { it.groupValues[1] }.toSet()
        assertEquals(2, targets.size, html)
        // Cada destino está dentro de un título.
        for (t in targets) assertTrue(Regex("<h1[^>]*>(<a id=\"m\\d+\"></a>)*<a id=\"$t\"></a>").containsMatchIn(html), t)
    }

    @Test
    fun soloSeAbrenFueraDireccionesSeguras() {
        assertEquals("https://x.org/a", HtmlPage.externalAddress("https://x.org/a"))
        assertEquals("mailto:ana@ejemplo.es", HtmlPage.externalAddress("mailto:ana@ejemplo.es"))
        for (a in listOf("javascript:alert(1)", "file:///sdcard/x", "intent://x", "content://x/1", "otro.docx")) assertNull(HtmlPage.externalAddress(a), a)
    }

    @Test
    fun leerNoCambiaElDocumento() {
        for (f in File("src/desktopTest/resources").walk().filter { it.extension == "docx" }) {
            val e = editor(f.readBytes())
            val before = e.document.save()
            val page = e.html()
            assertTrue("</html>" in page.html, f.name)
            // Toda ruta que usa la página está en sus archivos.
            for (m in Regex("(?:src=\"|url\\(')([^\"']+)").findAll(page.html)) assertTrue(m.groupValues[1] in page.files, m.value)
            assertContentEquals(before, e.document.save(), f.name)
        }
    }

    /** Herramienta de desarrollo: HTML_DOCX=<carpeta> escribe cada .docx como carpeta HTML en HTML_SALIDA. */
    @Test
    fun volcar() {
        val dir = System.getenv("HTML_DOCX")?.let(::File) ?: return
        val out = File(System.getenv("HTML_SALIDA") ?: return)
        for (f in dir.walk().filter { it.extension == "docx" }) {
            val page = editor(f.readBytes()).html()
            val to = File(out, f.nameWithoutExtension)
            for ((path, bytes) in page.files) File(to, path).apply { parentFile.mkdirs() }.writeBytes(bytes)
            File(to, "index.html").apply { parentFile.mkdirs() }.writeText(page.html)
        }
    }
}
