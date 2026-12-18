package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pegar HTML de otras apps (RF-005): párrafos, títulos, listas, tablas, vínculos e imágenes. */
class PegarHtmlTest {
    private fun blank() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
    private fun DocxEditor.xml() = document.mainDocument!!.root.toXmlString()
    private fun DocxEditor.texts() = paragraphs.map { it.source!!.text }

    @Test
    fun leeHtmlMalFormadoComoUnNavegador() {
        val blocks = HtmlImport.convert(
            "<html><head><style>p{color:red}</style></head><body><!--StartFragment-->" +
                "<p>Uno <b>negrita<i> y cursiva</b></i><p>Dos&nbsp;&amp; tres<br>cuatro" +
                "<ul><li>a<li>b<ul><li>b1</ul></ul><!--EndFragment--></body></html>",
        )
        val paras = blocks.filterIsInstance<HtmlImport.Paragraph>()
        assertEquals(5, paras.size, blocks.toString())
        val first = paras[0].inlines.filterIsInstance<HtmlImport.Text>()
        assertEquals("Uno ", first[0].text)
        assertTrue(first[1].format.bold && !first[1].format.italic)
        assertTrue(first[2].format.bold && first[2].format.italic)
        assertTrue(paras[1].inlines.any { it is HtmlImport.Break })
        assertEquals("Dos\u00A0& tres", (paras[1].inlines[0] as HtmlImport.Text).text)
        assertEquals(listOf(0, 0, 1), paras.drop(2).map { it.list!!.level })
        assertEquals(1, paras.drop(2).map { it.list!!.id }.distinct().size)
    }

    @Test
    fun estilosEnLinea() {
        val p = HtmlImport.convert("<p style=\"text-align:center\"><span style=\"font-weight:700;color:rgb(255,0,0);font-size:16px;font-family:Arial,sans-serif\">rojo</span></p>")
            .single() as HtmlImport.Paragraph
        assertEquals("center", p.align)
        val f = (p.inlines.single() as HtmlImport.Text).format
        assertTrue(f.bold)
        assertEquals("FF0000", f.color)
        assertEquals(12f, f.size)
        assertEquals("Arial", f.font)
    }

    @Test
    fun pegaTitulosListasVinculosYTablasConElementosDeWord() {
        val e = blank()
        e.type("Antes  después")
        e.select(Selection(DocPos(0, 6)))
        val html = "<h1>Título</h1><p>Ver <a href=\"https://ejemplo.org\">la web</a> ya</p>" +
            "<ol><li>uno</li><li>dos</li></ol>" +
            "<table><tr><th>A</th><th>B</th></tr><tr><td colspan=2>junta</td></tr></table><p>fin</p>"
        assertTrue(e.pasteHtml(HtmlImport.convert(html)))
        val xml = e.xml()
        assertTrue("<w:hyperlink" in xml && "r:id=" in xml, xml)
        assertTrue("<w:numPr>" in xml, xml)
        assertTrue("<w:tbl>" in xml && "<w:gridSpan w:val=\"2\"/>" in xml, xml)
        assertTrue("<w:b/>" in xml)
        val texts = e.texts()
        assertEquals("Antes Título", texts[0])
        assertTrue("Ver la web ya" in texts && "uno" in texts && "dos" in texts && "junta" in texts, texts.toString())
        assertEquals("fin después", texts.last())
        // El título lleva el estilo Título 1 y la lista es numerada.
        val heading = e.paragraphs[0].props.styleId
        assertTrue(heading != null && heading.lowercase().contains("1"), heading)
        assertTrue(e.paragraphs.any { it.props.listNumId != null })
        // Un solo paso de deshacer.
        e.undo()
        assertEquals(listOf("Antes  después"), e.texts())
        // Guardar y abrir: sigue igual.
        val again = DocxEditor(DocxDocument.open(blank().let { e.redo(); e.document.save() }), PruebaFuentes.catalogo)
        assertTrue(again.texts().contains("junta"))
    }

    @Test
    fun unSoloParrafoSePegaDentroDeLaLineaYCombinarFormatoQuitaColores() {
        val e = blank()
        e.type("ab")
        e.select(Selection(DocPos(0, 1)))
        assertTrue(e.pasteHtml(HtmlImport.convert("<p><span style=\"color:#00ff00\">X</span><b>Y</b></p>"), keepSource = false))
        assertEquals(listOf("aXYb"), e.texts())
        val xml = e.xml()
        assertFalse("00FF00" in xml, xml)
        assertTrue("<w:b/>" in xml)
    }

    @Test
    fun imagenesEnDataUriYDescargadas() {
        val out = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "png", out)
        val png = out.toByteArray()
        val b64 = java.util.Base64.getEncoder().encodeToString(png)
        val e = blank()
        val blocks = HtmlImport.convert("<p><img src=\"data:image/png;base64,$b64\"><img src=\"https://x.org/a.png\" width=80><img src=\"https://x.org/falta.png\"></p>")
        assertEquals(listOf("https://x.org/a.png", "https://x.org/falta.png"), HtmlImport.imageSources(blocks).filter { it.startsWith("http") })
        assertTrue(e.pasteHtml(blocks, mapOf("https://x.org/a.png" to png)))
        val xml = e.xml()
        assertEquals(2, Regex("<wp:docPr ").findAll(xml).count(), xml)
        // Números de dibujo distintos.
        val ids = Regex("<wp:docPr id=\"(\\d+)\"").findAll(xml).map { it.groupValues[1] }.toList()
        assertEquals(ids.size, ids.distinct().size)
        assertEquals("\uFFFC\uFFFC", e.texts()[0])
    }
}
