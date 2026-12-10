package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.CaretLine
import com.procesadortexto.shared.layout.ImageItem
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.DocxModelReader
import com.procesadortexto.shared.model.FloatingImage
import com.procesadortexto.shared.model.ImageBorder
import com.procesadortexto.shared.model.ImageCrop
import com.procesadortexto.shared.model.ImageWrap
import com.procesadortexto.shared.model.InlineImage
import com.procesadortexto.shared.model.Paragraph
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ajuste del texto, imágenes flotantes, moverlas y recortarlas (RF-027, DOCX-006). */
class ImagenesFlotantesTest {
    private fun png(w: Int, h: Int): ByteArray {
        val out = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "png", out)
        return out.toByteArray()
    }

    private val texto = "Texto de prueba que rodea la imagen flotante por un lado y sigue debajo de ella. ".repeat(12)

    /** Imagen de 2 × 2 pulgadas (144 pt) sola en el primer párrafo y un párrafo largo detrás, con la imagen seleccionada. */
    private fun documento(): DocxEditor {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.insertImage(png(192, 192))
        e.newParagraph()
        e.type(texto)
        e.select(e.imageSelection(0, 0)!!)
        return e
    }

    private fun DocxEditor.body() = document.mainDocument!!.root.toXmlString()
    private fun DocxEditor.lines(p: Int) = pages[0].items.filterIsInstance<CaretLine>().filter { it.paragraph == p }
    private fun DocxEditor.image() = pages[0].items.filterIsInstance<ImageItem>().single()

    @Test
    fun cuadradoEscribeUnAnclajeComoWordYElTextoLaRodea() {
        val e = documento()
        val margin = e.model.finalSection.marginLeft
        assertTrue(e.setImageWrap(ImageWrap.SQUARE))
        val xml = e.body()
        assertTrue("<wp:anchor distT=\"0\" distB=\"0\" distL=\"114300\" distR=\"114300\" simplePos=\"0\"" in xml, xml)
        val anchor = xml.substringAfter("<wp:anchor").substringBefore("</wp:anchor>")
        val order = listOf("<wp:simplePos", "<wp:positionH relativeFrom=\"column\"", "<wp:positionV relativeFrom=\"paragraph\"", "<wp:extent", "<wp:effectExtent", "<wp:wrapSquare wrapText=\"bothSides\"/>", "<wp:docPr", "<wp:cNvGraphicFramePr", "<a:graphic")
        assertEquals(order.map { anchor.indexOf(it) }.sorted(), order.map { anchor.indexOf(it) }, anchor)
        assertTrue(order.all { it in anchor }, anchor)
        assertEquals(ImageWrap.SQUARE, e.selectedImageWrap())
        // Se queda donde estaba y es flotante.
        val img = e.image()
        assertTrue(img.floating)
        assertEquals(margin, img.x, 0.5f)
        // Las líneas junto a la imagen empiezan a su derecha (más la distancia al texto); las de debajo, en el margen.
        val lines = e.lines(1)
        val beside = lines.filter { it.top < img.y + img.height }
        val below = lines.filter { it.top >= img.y + img.height + 1f }
        assertTrue(beside.isNotEmpty() && below.isNotEmpty())
        assertTrue(beside.all { it.xs.first() >= img.x + img.width + 9f - 0.5f }, beside.map { it.xs.first() }.toString())
        assertTrue(below.all { it.xs.first() < margin + 1f })
    }

    @Test
    fun arribaYAbajoDejaLaImagenSolaEnSuFranja() {
        val e = documento()
        assertTrue(e.setImageWrap(ImageWrap.TOP_AND_BOTTOM))
        assertTrue("<wp:wrapTopAndBottom/>" in e.body())
        val img = e.image()
        assertTrue(e.lines(1).all { it.top >= img.y + img.height - 0.5f })
    }

    @Test
    fun detrasDelTextoNoMueveElTexto() {
        val e = documento()
        assertTrue(e.setImageWrap(ImageWrap.BEHIND))
        val xml = e.body()
        assertTrue("behindDoc=\"1\"" in xml && "<wp:wrapNone/>" in xml, xml)
        val margin = e.model.finalSection.marginLeft
        assertTrue(e.lines(1).all { it.xs.first() < margin + 1f })
        // Detrás: se dibuja antes que el texto.
        val items = e.pages[0].items
        assertTrue(items.indexOfFirst { it is ImageItem } < items.indexOfFirst { it is com.procesadortexto.shared.layout.TextItem })
        // Delante: después del texto.
        assertTrue(e.setImageWrap(ImageWrap.IN_FRONT))
        assertTrue("behindDoc=\"0\"" in e.body())
        val items2 = e.pages[0].items
        assertTrue(items2.indexOfFirst { it is ImageItem } > items2.indexOfLast { it is com.procesadortexto.shared.layout.TextItem })
    }

    @Test
    fun volverEnLineaYDeshacer() {
        val e = documento()
        val before = e.body()
        assertTrue(e.setImageWrap(ImageWrap.TIGHT))
        assertTrue("<wp:wrapTight wrapText=\"bothSides\"><wp:wrapPolygon edited=\"0\">" in e.body())
        assertTrue(e.setImageWrap(ImageWrap.INLINE))
        val xml = e.body()
        assertTrue("<wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">" in xml && "wp:anchor" !in xml, xml)
        assertFalse(e.image().floating)
        assertTrue(e.undo())
        assertTrue(e.undo())
        assertEquals(before, e.body())
    }

    @Test
    fun moverUnaImagenFlotante() {
        val e = documento()
        e.setImageWrap(ImageWrap.SQUARE)
        val x0 = e.image().x
        val y0 = e.image().y
        assertTrue(e.moveFloatingImage(50f, 20f))
        assertEquals(x0 + 50f, e.image().x, 0.1f)
        assertEquals(y0 + 20f, e.image().y, 0.1f)
        assertTrue("<wp:posOffset>635000</wp:posOffset>" in e.body(), e.body())
        // Una imagen en línea no se mueve así.
        e.setImageWrap(ImageWrap.INLINE)
        assertFalse(e.moveFloatingImage(10f, 0f))
    }

    @Test
    fun recortarComoWord() {
        val e = documento()
        assertTrue(e.setImageCrop(ImageCrop(0.25f, 0f, 0.25f, 0.1f)))
        val xml = e.body()
        assertTrue("<a:blip r:embed=" in xml && "<a:srcRect l=\"25000\" t=\"0\" r=\"25000\" b=\"10000\"/>" in xml, xml)
        assertTrue(xml.indexOf("<a:srcRect") < xml.indexOf("<a:stretch>"))
        // Lo visible mide la mitad de ancho y el 90 % de alto; la escala no cambia.
        assertEquals(72f, e.image().width, 0.1f)
        assertEquals(129.6f, e.image().height, 0.1f)
        assertEquals(ImageCrop(0.25f, 0f, 0.25f, 0.1f), e.image().crop)
        // Quitar el recorte devuelve el tamaño original.
        assertTrue(e.setImageCrop(ImageCrop(0f, 0f, 0f, 0f)))
        assertFalse("srcRect" in e.body())
        assertEquals(144f, e.image().width, 0.1f)
        assertFalse(e.setImageCrop(ImageCrop(0.6f, 0f, 0.5f, 0f)))
    }

    @Test
    fun guardarYVolverAAbrir() {
        val e = documento()
        e.setImageWrap(ImageWrap.SQUARE)
        e.setImageCrop(ImageCrop(0.1f, 0.1f, 0.1f, 0.1f))
        val model = DocxModelReader.read(DocxDocument.open(e.document.save()))
        val f = (model.blocks[0] as Paragraph).inlines.filterIsInstance<FloatingImage>().single()
        assertEquals(ImageWrap.SQUARE, f.wrap)
        assertEquals("column", f.hRelative)
        assertEquals("paragraph", f.vRelative)
        assertEquals(0.1f, assertNotNull(f.crop).left, 0.0001f)
        assertNotNull(f.data)
        assertTrue((model.blocks[0] as Paragraph).inlines.none { it is InlineImage })
    }

    /** PNG con un círculo opaco sobre fondo transparente. */
    private fun circulo(size: Int): ByteArray {
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.color = java.awt.Color.RED
        g.fillOval(0, 0, size, size)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return out.toByteArray()
    }

    @Test
    fun moverAOtroParrafoCambiaElAnclaYSeConservaAlGuardar() {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.insertImage(png(96, 64))
        for (k in 1..6) { e.newParagraph(); e.type("Párrafo $k. " + texto.take(300)) }
        e.select(e.imageSelection(0, 0)!!)
        assertTrue(e.setImageWrap(ImageWrap.SQUARE))
        val img = e.image()
        // Se suelta a la altura del cuarto párrafo: el ancla pasa al principio de ese párrafo, como en Word.
        val target = e.lines(4).first()
        assertTrue(e.moveFloatingImageTo(0, img.x + 40f, target.top + 12f))
        val moved = e.image()
        assertEquals(img.x + 40f, moved.x, 0.1f)
        assertEquals(target.top + 12f, moved.y, 0.1f)
        assertEquals(4, moved.paragraph)
        assertEquals(0, moved.offset)
        assertEquals(DocPos(4, 0), e.selection.start)
        // Al guardar y volver a abrir (lo que hace Word), está en el mismo sitio.
        val again = DocxEditor(DocxDocument.open(e.document.save()), PruebaFuentes.catalogo)
        val reopened = again.pages[0].items.filterIsInstance<ImageItem>().single()
        assertEquals(moved.x, reopened.x, 0.1f)
        assertEquals(moved.y, reopened.y, 0.1f)
        // Un solo paso de deshacer.
        assertTrue(e.undo())
        assertEquals(img.y, e.image().y, 0.1f)
        assertEquals(0, e.image().paragraph)
    }

    @Test
    fun arrastrarUnaImagenEnLineaLaLlevaAOtroSitioDelTexto() {
        val e = documento()
        val before = e.body()
        assertTrue(e.moveInlineImage(DocPos(1, 5)))
        assertEquals(Selection(DocPos(1, 5), DocPos(1, 6)), e.selection)
        assertTrue(e.paragraphLength(0) == 0)
        assertEquals(1, e.image().paragraph)
        assertEquals(5, e.image().offset)
        assertTrue(e.undo())
        assertEquals(before, e.body())
        // Soltarla en su mismo sitio no hace nada.
        e.select(e.imageSelection(0, 0)!!)
        assertFalse(e.moveInlineImage(DocPos(0, 1)))
    }

    @Test
    fun estrechoSigueElContornoDeLaImagen() {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.type(texto)
        e.select(Selection(DocPos(0, 0)))
        e.insertImage(circulo(192))
        e.select(e.imageSelection(0, 0)!!)
        assertTrue(e.setImageWrap(ImageWrap.SQUARE))
        val square = e.lines(0).take(3).map { l -> l.xs.first() }
        assertTrue(e.setImageWrap(ImageWrap.TIGHT))
        val xml = e.body()
        val poly = xml.substringAfter("<wp:wrapPolygon edited=\"0\">").substringBefore("</wp:wrapPolygon>")
        assertTrue(poly.startsWith("<wp:start "), xml)
        assertTrue(poly.split("<wp:lineTo").size > 6, poly)
        val model = DocxModelReader.read(DocxDocument.open(e.document.save()))
        val f = (model.blocks[0] as Paragraph).inlines.filterIsInstance<FloatingImage>().single()
        assertEquals(ImageWrap.TIGHT, f.wrap)
        assertNotNull(f.wrapPolygon)
        // Arriba del círculo el texto se acerca más que con Cuadrado (la esquina está vacía).
        val tight = e.lines(0).take(3).map { l -> l.xs.first() }
        assertTrue(tight.first() < square.first() - 10f, "$tight $square")
        // También al pasar directamente de en línea a Estrecho.
        assertTrue(e.setImageWrap(ImageWrap.INLINE))
        assertTrue(e.setImageWrap(ImageWrap.TIGHT))
        assertTrue(e.body().substringAfter("<wp:wrapPolygon").split("<wp:lineTo").size > 6, e.body())
        // Una imagen opaca tiene de contorno su rectángulo, como en Word.
        assertEquals(ImageContour.RECTANGLE, ImageContour.polygon(png(20, 20)))
    }

    @Test
    fun bordeDeImagenComoWord() {
        val e = documento()
        assertNull(e.selectedImageBorder())
        val b = ImageBorder(2f, 0xFFFF0000L, "dash", "sng")
        assertTrue(e.setImageBorder(b))
        val xml = e.body()
        assertTrue("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:ln w=\"25400\"><a:solidFill><a:srgbClr val=\"FF0000\"/></a:solidFill><a:prstDash val=\"dash\"/></a:ln></pic:spPr>" in xml, xml)
        assertEquals(b, e.selectedImageBorder())
        assertEquals(b, e.image().border)
        assertTrue(e.setImageBorder(ImageBorder(3f, 0xFF0070C0L, "solid", "dbl")))
        assertTrue("<a:ln w=\"38100\" cmpd=\"dbl\"><a:solidFill><a:srgbClr val=\"0070C0\"/></a:solidFill></a:ln>" in e.body(), e.body())
        val model = DocxModelReader.read(DocxDocument.open(e.document.save()))
        assertEquals(ImageBorder(3f, 0xFF0070C0L, "solid", "dbl"), (model.blocks[0] as Paragraph).inlines.filterIsInstance<InlineImage>().single().border)
        assertTrue(e.setImageBorder(null))
        assertFalse("<a:ln" in e.body())
    }

    @Test
    fun recortarPorLaIzquierdaNoMueveElBordeDerecho() {
        val e = documento()
        e.setImageWrap(ImageWrap.SQUARE)
        val img = e.image()
        // Se quita un cuarto por la izquierda: la imagen visible empieza 36 pt más a la derecha.
        assertTrue(e.setImageCrop(ImageCrop(0.25f, 0f, 0f, 0f), 36f to 0f))
        assertEquals(img.x + 36f, e.image().x, 0.1f)
        assertEquals(img.x + img.width, e.image().x + e.image().width, 0.1f)
        assertEquals(img.y, e.image().y, 0.1f)
    }
}
