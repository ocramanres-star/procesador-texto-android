package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.RoundTripCheck
import com.procesadortexto.shared.export.PdfExport
import com.procesadortexto.shared.layout.ImageItem
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.layout.ShapeItem
import com.procesadortexto.shared.layout.TextItem
import com.procesadortexto.shared.layout.TurnedItem
import com.procesadortexto.shared.model.FloatingImage
import com.procesadortexto.shared.model.Paragraph
import com.procesadortexto.shared.model.PathCommand
import java.util.zip.Inflater
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Formas de dibujo de Word (DOCX-013): se ven en su sitio con su relleno, contorno, giro y texto,
 * en pantalla y en el PDF, y el XML no cambia al guardar (DOCX-001).
 */
class FormasTest {
    private val ns = "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" " +
        "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
        "xmlns:wps=\"http://schemas.microsoft.com/office/word/2010/wordprocessingShape\" " +
        "xmlns:wpg=\"http://schemas.microsoft.com/office/word/2010/wordprocessingGroup\""

    /** Ancla flotante de 2 × 1 pulgadas a 1 pulgada del margen y del párrafo, con [graphic] dentro. */
    private fun anchor(graphic: String, uri: String = "http://schemas.microsoft.com/office/word/2010/wordprocessingShape", cx: Long = 1828800, cy: Long = 914400) =
        "<w:p><w:r><w:drawing><wp:anchor $ns distT=\"0\" distB=\"0\" distL=\"114300\" distR=\"114300\" simplePos=\"0\" relativeHeight=\"1\" behindDoc=\"0\" locked=\"0\" layoutInCell=\"1\" allowOverlap=\"1\">" +
            "<wp:simplePos x=\"0\" y=\"0\"/><wp:positionH relativeFrom=\"margin\"><wp:posOffset>914400</wp:posOffset></wp:positionH>" +
            "<wp:positionV relativeFrom=\"paragraph\"><wp:posOffset>914400</wp:posOffset></wp:positionV>" +
            "<wp:extent cx=\"$cx\" cy=\"$cy\"/><wp:effectExtent l=\"0\" t=\"0\" r=\"0\" b=\"0\"/><wp:wrapNone/><wp:docPr id=\"1\" name=\"Forma 1\"/>" +
            "<wp:cNvGraphicFramePr/><a:graphic><a:graphicData uri=\"$uri\">$graphic</a:graphicData></a:graphic></wp:anchor></w:drawing></w:r>" +
            "<w:r><w:t>Ancla</w:t></w:r></w:p>"

    private fun wsp(prst: String, spPrExtra: String = "", style: String = "", text: String? = null, xfrm: String = "<a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"1828800\" cy=\"914400\"/></a:xfrm>") =
        "<wps:wsp><wps:cNvSpPr/><wps:spPr>$xfrm<a:prstGeom prst=\"$prst\"><a:avLst/></a:prstGeom>$spPrExtra</wps:spPr>" +
            style +
            (text?.let { "<wps:txbx><w:txbxContent><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:t>$it</w:t></w:r></w:p></w:txbxContent></wps:txbx>" } ?: "") +
            "<wps:bodyPr anchor=\"ctr\"/></wps:wsp>"

    private fun editor(body: String) = DocxEditor(DocxDocument.open(BlankDocument.create(body = body)), PruebaFuentes.catalogo)

    private fun DocxEditor.shapes() = pages[0].items.filterIsInstance<ShapeItem>()

    private fun points(s: ShapeItem) = s.outlines.flatMap { o ->
        o.commands.mapNotNull {
            when (it) {
                is PathCommand.MoveTo -> it.x to it.y
                is PathCommand.LineTo -> it.x to it.y
                is PathCommand.CubicTo -> it.x to it.y
                else -> null
            }
        }
    }

    @Test
    fun rectanguloConRellenoContornoYTextoCentrado() {
        val e = editor(
            anchor(
                wsp(
                    "rect",
                    "<a:solidFill><a:srgbClr val=\"FF0000\"/></a:solidFill><a:ln w=\"25400\"><a:solidFill><a:schemeClr val=\"accent1\"/></a:solidFill><a:prstDash val=\"dash\"/></a:ln>",
                    text = "Hola",
                ),
            ),
        )
        assertTrue(e.model.notices.none { "dibujan" in it }, e.model.notices.toString())
        val shape = e.shapes().single()
        val o = shape.outlines.single()
        assertEquals(0xFFFF0000L, o.fill)
        val stroke = assertNotNull(o.stroke)
        assertEquals(2f, stroke.width, 0.01f)
        assertEquals(0xFF4472C4L, stroke.color)
        assertEquals("dash", stroke.dash)
        // En su sitio: 1 pulgada a la derecha del margen izquierdo (1701 twips) y 2 × 1 pulgadas.
        val pts = points(shape)
        val left = 1701 / 20f + 72f
        assertEquals(left, pts.minOf { it.first }, 0.5f)
        assertEquals(left + 144f, pts.maxOf { it.first }, 0.5f)
        val top = pts.minOf { it.second }
        assertEquals(72f, pts.maxOf { it.second } - top, 0.5f)
        // El marco del dibujo no pinta el recuadro gris de "imagen que no se puede mostrar".
        val img = e.pages[0].items.filterIsInstance<ImageItem>().single()
        assertFalse(img.drawsPicture)
        assertTrue(img.hasText)
        // El texto va dentro, centrado en horizontal y en vertical.
        val hola = e.pages[0].items.filterIsInstance<TextItem>().first { it.text == "Hola" }
        assertTrue(hola.x > left + 40f && hola.x + hola.width < left + 104f, "${hola.x}")
        assertTrue(hola.baseline > top + 30f && hola.baseline < top + 50f, "${hola.baseline} $top")
    }

    @Test
    fun estiloPorOmisionDeWordAzulConTextoBlanco() {
        val style = "<wps:style><a:lnRef idx=\"2\"><a:schemeClr val=\"accent1\"><a:shade val=\"50000\"/></a:schemeClr></a:lnRef>" +
            "<a:fillRef idx=\"1\"><a:schemeClr val=\"accent1\"/></a:fillRef><a:effectRef idx=\"0\"><a:schemeClr val=\"accent1\"/></a:effectRef>" +
            "<a:fontRef idx=\"minor\"><a:schemeClr val=\"lt1\"/></a:fontRef></wps:style>"
        val e = editor(anchor(wsp("ellipse", style = style, text = "Blanco")))
        val o = e.shapes().single().outlines.single()
        assertEquals(0xFF4472C4L, o.fill)
        val stroke = assertNotNull(o.stroke)
        assertEquals(1f, stroke.width, 0.01f)
        // accent1 oscurecido al 50 %: 0x4472C4 → 0x223962.
        assertEquals(0xFF223962L, stroke.color)
        // Elipse: curvas, no un rectángulo.
        assertTrue(o.commands.any { it is PathCommand.CubicTo })
        val text = e.pages[0].items.filterIsInstance<TextItem>().first { it.text == "Blanco" }
        assertEquals(0xFFFFFFFFL, text.color)
    }

    @Test
    fun lineaConPuntaDeFlechaYGiro() {
        val ln = "<a:ln w=\"19050\"><a:solidFill><a:srgbClr val=\"000000\"/></a:solidFill><a:tailEnd type=\"triangle\"/></a:ln>"
        val e = editor(anchor(wsp("straightConnector1", ln)))
        val s = e.shapes().single()
        assertEquals(2, s.outlines.size)
        val line = s.outlines[0]
        assertNull(line.fill)
        assertNotNull(line.stroke)
        val head = s.outlines[1]
        assertEquals(0xFF000000L, head.fill)
        // La punta está en el extremo (abajo a la derecha del marco) y la línea acaba dentro de ella:
        // si llegara al extremo, la punta saldría roma (revisión 27 de Ocram, 2026-12-23).
        val frame = e.pages[0].items.filterIsInstance<ImageItem>().single()
        val tip = points(ShapeItem(listOf(head))).first()
        assertEquals(frame.x + frame.width, tip.first, 0.05f)
        assertEquals(frame.y + frame.height, tip.second, 0.05f)
        val end = points(ShapeItem(listOf(line))).last()
        assertEquals(4.05f, kotlin.math.hypot(tip.first - end.first, tip.second - end.second), 0.1f)

        // Un rectángulo girado 90° ocupa el marco girado: 72 de ancho y 144 de alto.
        val rot = editor(anchor(wsp("rect", "<a:solidFill><a:srgbClr val=\"00FF00\"/></a:solidFill>", xfrm = "<a:xfrm rot=\"5400000\"><a:off x=\"0\" y=\"0\"/><a:ext cx=\"1828800\" cy=\"914400\"/></a:xfrm>")))
        val pts = points(rot.shapes().single())
        assertEquals(72f, pts.maxOf { it.first } - pts.minOf { it.first }, 0.5f)
        assertEquals(144f, pts.maxOf { it.second } - pts.minOf { it.second }, 0.5f)
    }

    @Test
    fun grupoConFormasAnidadas() {
        val fill = "<a:solidFill><a:srgbClr val=\"0000FF\"/></a:solidFill>"
        val group = "<wpg:wgp><wpg:cNvGrpSpPr/><wpg:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"1828800\" cy=\"914400\"/>" +
            "<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"200\" cy=\"100\"/></a:xfrm></wpg:grpSpPr>" +
            wsp("ellipse", fill, xfrm = "<a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"100\" cy=\"100\"/></a:xfrm>") +
            "<wpg:grpSp><wpg:cNvGrpSpPr/><wpg:grpSpPr><a:xfrm><a:off x=\"100\" y=\"0\"/><a:ext cx=\"100\" cy=\"100\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"10\" cy=\"10\"/></a:xfrm></wpg:grpSpPr>" +
            wsp("rightArrow", fill, xfrm = "<a:xfrm><a:off x=\"0\" y=\"5\"/><a:ext cx=\"10\" cy=\"5\"/></a:xfrm>") +
            "</wpg:grpSp></wpg:wgp>"
        val e = editor(anchor(group, "http://schemas.microsoft.com/office/word/2010/wordprocessingGroup"))
        val (ellipse, arrow) = e.shapes()
        val left = 1701 / 20f + 72f
        val pe = points(ellipse)
        assertEquals(left, pe.minOf { it.first }, 0.5f)
        assertEquals(left + 72f, pe.maxOf { it.first }, 0.5f)
        // La flecha: mitad derecha del grupo, mitad inferior.
        val pa = points(arrow)
        assertEquals(left + 72f, pa.minOf { it.first }, 0.5f)
        assertEquals(left + 144f, pa.maxOf { it.first }, 0.5f)
        assertEquals(36f, pa.maxOf { it.second } - pa.minOf { it.second }, 0.5f)
        assertEquals(7, arrow.outlines.single().commands.count { it is PathCommand.LineTo } + 1)
    }

    @Test
    fun guardarSinTocarNadaNoCambiaElXmlYElTextoSeEdita() {
        val body = anchor(wsp("roundRect", "<a:solidFill><a:srgbClr val=\"FFC000\"/></a:solidFill>", text = "Caja"))
        val original = BlankDocument.create(body = body)
        val e = DocxEditor(DocxDocument.open(original), PruebaFuentes.catalogo)
        assertTrue(RoundTripCheck.compare(original, e.document.save()).isLossless)
        // El texto de la forma es un párrafo más, que se edita en su sitio.
        val boxed = e.paragraphs.indexOfFirst { it.source?.text == "Caja" }
        assertTrue(boxed >= 0)
        e.select(Selection(DocPos(boxed, 4)))
        e.type("s")
        val xml = e.document.mainDocument!!.root.toXmlString()
        assertTrue("<w:t>Cajas</w:t>" in xml, xml)
        val f = e.model.blocks.filterIsInstance<Paragraph>().flatMap { it.inlines }.filterIsInstance<FloatingImage>().single()
        assertEquals("roundRect", f.shapes.single().preset)
        assertEquals(1, f.textBoxes.size)
    }

    @Test
    fun elPdfDibujaLasFormasConSuTransparencia() {
        val fill = "<a:solidFill><a:srgbClr val=\"FF0000\"><a:alpha val=\"50000\"/></a:srgbClr></a:solidFill>"
        val e = editor(anchor(wsp("star5", fill)))
        val pdf = PdfExport.create(e.pages, "formas")
        val text = pdf.decodeToString()
        assertTrue("/ExtGState << /GS1" in text && "/ca 0.502" in text, text.take(3000))
        val content = inflatedStreams(pdf).joinToString("\n")
        assertTrue(Regex("/GS1 gs 1 0 0 rg [^Q]* f Q").containsMatchIn(content), content.take(2000))
    }

    @Test
    fun graficosYSmartArtSiguenAvisando() {
        val e = editor(anchor("<c:chart xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\"/>", "http://schemas.openxmlformats.org/drawingml/2006/chart"))
        assertTrue(e.model.notices.any { "gráfico" in it }, e.model.notices.toString())
        assertTrue(e.shapes().isEmpty())
    }

    /** El texto de una forma girada gira con ella, como en Word, y se puede señalar donde se ve. */
    @Test
    fun elTextoGiraConSuForma() {
        fun turned(rot: String, body: String = "") = editor(
            anchor(
                wsp("rect", text = "Girado", xfrm = "<a:xfrm $rot><a:off x=\"0\" y=\"0\"/><a:ext cx=\"1828800\" cy=\"914400\"/></a:xfrm>")
                    .replace("<wps:bodyPr anchor=\"ctr\"/>", "<wps:bodyPr anchor=\"ctr\" $body/>"),
            ),
        )
        val e = turned("rot=\"5400000\"")
        val item = e.pages[0].items.filterIsInstance<TurnedItem>().single { it.item is TextItem }
        assertEquals(90f, item.turn.degrees, 0.01f)
        val left = 1701 / 20f + 72f
        assertEquals(left + 72f, item.turn.cx, 0.5f)
        // El texto, centrado en la forma, se ve en vertical: su mitad cae en el centro de la forma.
        val text = item.item as TextItem
        val (sx, sy) = item.turn.apply(text.x, text.baseline)
        assertTrue(sy < item.turn.cy - 10f && kotlin.math.abs(sx - item.turn.cx) < 8f, "$sx $sy")
        // Un clic en el principio (arriba) y en el final (abajo) del texto girado.
        val map = CaretMap(e.caretPages)
        val boxed = e.paragraphs.indexOfFirst { it.source?.text == "Girado" }
        assertEquals(DocPos(boxed, 0), map.hit(0, sx, sy))
        val (ex, ey) = item.turn.apply(text.x + text.width, text.baseline)
        assertEquals(DocPos(boxed, 6), map.hit(0, ex, ey))
        assertEquals(90f, CaretMap.turnOf(map.selectionRects(0, Selection(DocPos(boxed, 0), DocPos(boxed, 6))).single(), 4)!!.degrees, 0.01f)
        // En el PDF, el mismo giro.
        assertTrue("0 -1 1 0 0 0 cm" in inflatedStreams(PdfExport.create(e.pages, "giro")).joinToString("\n"))
        // Volteada en vertical, del revés; con upright, el texto no gira.
        assertEquals(180f, turned("flipV=\"1\"").pages[0].items.filterIsInstance<TurnedItem>().first().turn.degrees, 0.01f)
        assertTrue(turned("rot=\"5400000\"", "upright=\"1\"").pages[0].items.none { it is TurnedItem })
    }

    /** Una forma flotante se selecciona, se mueve, cambia de tamaño y admite un título (DOCX-013, RF-043). */
    @Test
    fun unaFormaSeSeleccionaYAdmiteTitulo() {
        val e = editor(anchor(wsp("ellipse", "<a:solidFill><a:srgbClr val=\"0000FF\"/></a:solidFill>")))
        val sel = assertNotNull(e.imageSelection(0, 0))
        e.select(sel)
        assertTrue(e.resizeImage(100f, 50f))
        assertEquals(100f, points(e.shapes().single()).let { p -> p.maxOf { it.first } - p.minOf { it.first } }, 0.5f)
        e.select(assertNotNull(e.imageSelection(0, 0)))
        assertTrue(e.insertCaption("Figura", ": Elipse", above = false))
        assertEquals(": Elipse", e.captions().single().text)
        assertEquals(1, e.shapes().filter { it.outlines.any { o -> o.fill != null } }.size)
        val again = DocxEditor(DocxDocument.open(e.document.save()), PruebaFuentes.catalogo)
        assertEquals(1, again.captions().size)
        assertTrue(again.deleteCaption(again.captions().single()))
        val xml = again.document.mainDocument!!.root.toXmlString()
        assertTrue("wps:wsp" in xml && "wgp" !in xml, xml)
        assertEquals(50f, points(again.shapes().single()).let { p -> p.maxOf { it.second } - p.minOf { it.second } }, 0.5f)
    }

    private fun inflatedStreams(pdf: ByteArray): List<String> {
        val s = String(pdf, Charsets.ISO_8859_1)
        val out = ArrayList<String>()
        var i = s.indexOf("stream\n")
        while (i >= 0) {
            val start = i + "stream\n".length
            val end = s.indexOf("endstream", start)
            if (end < 0) break
            val bytes = pdf.copyOfRange(start, end)
            runCatching {
                val inf = Inflater()
                inf.setInput(bytes)
                val buf = ByteArray(1 shl 20)
                val n = inf.inflate(buf)
                out += String(buf, 0, n, Charsets.ISO_8859_1)
            }
            i = s.indexOf("stream\n", end + 9)
        }
        return out
    }

    /** Con la forma o el grupo seleccionado, Retroceso lo borra entero, con su texto (Ocram, 2026-12-27). */
    @Test
    fun retrocesoBorraLaFormaSeleccionada() {
        val grupo = "<wpg:wgp><wpg:cNvGrpSpPr/><wpg:grpSpPr/>${wsp("rect", text = "Dentro")}${wsp("ellipse")}</wpg:wgp>"
        for (g in listOf(wsp("rect", text = "Hola"), grupo)) {
            val e = editor(anchor(g, uri = if (g == grupo) "http://schemas.microsoft.com/office/word/2010/wordprocessingGroup" else "http://schemas.microsoft.com/office/word/2010/wordprocessingShape"))
            e.select(assertNotNull(e.imageSelection(0, 0)))
            assertTrue(e.backspace())
            val xml = e.document.mainDocument!!.root.toXmlString()
            assertFalse("w:drawing" in xml)
            assertTrue("Ancla" in xml)
        }
    }
}
