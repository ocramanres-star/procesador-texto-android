package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.DocxDePrueba
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.RoundTripCheck
import com.procesadortexto.shared.layout.ImageItem
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.DocxModelReader
import com.procesadortexto.shared.model.InlineImage
import com.procesadortexto.shared.model.Paragraph
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Insertar imágenes, seleccionarlas y cambiar su tamaño (RF-012, RF-027, DOCX-006). */
class ImagenesTest {
    private fun editor(bytes: ByteArray = DocxDePrueba.minimo()) = DocxEditor(DocxDocument.open(bytes), PruebaFuentes.catalogo)
    private fun DocxEditor.body() = document.mainDocument!!.root.toXmlString()

    private fun imagen(w: Int, h: Int, formato: String): ByteArray {
        val img = BufferedImage(w, h, if (formato == "png") BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = java.awt.Color.RED
        g.fillRect(0, 0, w / 2, h)
        g.dispose()
        val out = ByteArrayOutputStream()
        assertTrue(ImageIO.write(img, formato, out))
        return out.toByteArray()
    }

    @Test
    fun leeElTamanoDePngJpegYGif() {
        assertEquals(ImageFormat.PNG, ImageFormats.format(imagen(30, 20, "png")))
        assertEquals(30 to 20, ImageFormats.pixelSize(imagen(30, 20, "png")))
        assertEquals(ImageFormat.JPEG, ImageFormats.format(imagen(41, 17, "jpg")))
        assertEquals(41 to 17, ImageFormats.pixelSize(imagen(41, 17, "jpg")))
        assertEquals(ImageFormat.GIF, ImageFormats.format(imagen(12, 9, "gif")))
        assertEquals(12 to 9, ImageFormats.pixelSize(imagen(12, 9, "gif")))
        assertNull(ImageFormats.format("hola".encodeToByteArray()))
    }

    @Test
    fun insertaLaImagenComoWord() {
        val e = editor()
        e.type("Antes ")
        val png = imagen(96, 48, "png")
        assertTrue(e.insertImage(png, "Foto"))
        val xml = e.body()
        // 96 px a 96 ppp = 1 pulgada = 914400 EMU.
        assertTrue("<wp:extent cx=\"914400\" cy=\"457200\"/>" in xml, xml)
        assertTrue("<a:graphicFrameLocks xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" noChangeAspect=\"1\"/>" in xml, xml)
        assertTrue("uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"" in xml)
        val rid = Regex("r:embed=\"(rId\\d+)\"").find(xml)!!.groupValues[1]
        val rel = e.document.pkg.relationships("/word/document.xml").first { it.id == rid }
        assertEquals("/word/media/image1.png", rel.targetPartName)
        assertEquals("image/png", e.document.pkg.contentTypeOf("/word/media/image1.png"))
        // El cursor queda detrás de la imagen y la maquetación la sitúa en su párrafo.
        assertEquals(DocPos(0, 7), e.selection.focus)
        val item = e.pages[0].items.filterIsInstance<ImageItem>().single()
        assertEquals(0, item.paragraph)
        assertEquals(6, item.offset)
        assertEquals(72f, item.width, 0.01f)
    }

    @Test
    fun unaImagenGrandeSeAjustaAlAnchoDeLaColumna() {
        val e = editor()
        assertTrue(e.insertImage(imagen(2000, 1000, "jpg")))
        val img = e.pages[0].items.filterIsInstance<ImageItem>().single()
        val col = e.model.finalSection.columnWidth
        assertEquals(col, img.width, 0.5f)
        assertEquals(col / 2, img.height, 0.5f)
    }

    @Test
    fun rechazaLoQueNoEsUnaImagen() {
        val e = editor()
        val before = e.body()
        assertFalse(e.insertImage("no es una imagen".encodeToByteArray()))
        assertEquals(before, e.body())
        assertNotNull(e.notice)
    }

    @Test
    fun seleccionarYCambiarElTamano() {
        val e = editor()
        e.insertImage(imagen(96, 96, "png"))
        val sel = assertNotNull(e.imageSelection(0, 0))
        e.select(sel)
        val img = assertNotNull(e.selectedImage())
        assertEquals(72f, img.width, 0.01f)
        assertTrue(e.resizeImage(144f, 36f))
        assertTrue("cx=\"1828800\" cy=\"457200\"" in e.body())
        assertEquals(2, Regex("cx=\"1828800\" cy=\"457200\"").findAll(e.body()).count(), "wp:extent y a:ext")
        assertEquals(144f, e.pages[0].items.filterIsInstance<ImageItem>().single().width, 0.01f)
        assertTrue(e.undo())
        assertEquals(72f, e.pages[0].items.filterIsInstance<ImageItem>().single().width, 0.01f)
        // Sin imagen en ese sitio no hay selección de imagen.
        assertNull(e.imageSelection(0, 1))
    }

    @Test
    fun deshacerQuitaLaImagenYBorrarlaTambien() {
        val e = editor()
        e.type("ab")
        e.insertImage(imagen(10, 10, "gif"))
        assertEquals(1, e.pages[0].items.filterIsInstance<ImageItem>().size)
        assertTrue(e.undo())
        assertEquals(0, e.pages[0].items.filterIsInstance<ImageItem>().size)
        assertTrue(e.redo())
        e.select(e.imageSelection(0, 2)!!)
        assertTrue(e.deleteSelection())
        assertEquals(0, e.pages[0].items.filterIsInstance<ImageItem>().size)
    }

    @Test
    fun dosImagenesTienenPartesEIdentificadoresDistintos() {
        val e = editor()
        val a = imagen(10, 10, "png")
        val b = imagen(20, 10, "png")
        e.insertImage(a)
        e.insertImage(b)
        val xml = e.body()
        val ids = Regex("<wp:docPr id=\"(\\d+)\"").findAll(xml).map { it.groupValues[1] }.toList()
        assertEquals(2, ids.toSet().size)
        assertNotNull(e.document.pkg.part("/word/media/image2.png"))
        // Copiar la imagen seleccionada da sus bytes (para pegarla en la app).
        e.select(e.imageSelection(0, 1)!!)
        assertContentEquals(b, e.selectedImageData())
    }

    @Test
    fun guardarYVolverAAbrirConservaLaImagen() {
        val original = DocxDePrueba.minimo()
        val e = editor(original)
        val png = imagen(48, 24, "png")
        e.insertImage(png)
        val saved = e.document.save()
        val report = RoundTripCheck.compare(original, saved)
        val allowed = e.touchedParts
        val unexpected = report.differences.filter { d -> allowed.none { d == "La parte $it ha cambiado" || d == "Parte nueva inesperada: $it" } }
        assertEquals(emptyList(), unexpected)
        val model = DocxModelReader.read(DocxDocument.open(saved))
        val img = (model.blocks[0] as Paragraph).inlines.filterIsInstance<InlineImage>().single()
        assertEquals(36f, img.width, 0.01f)
        assertEquals(18f, img.height, 0.01f)
        assertContentEquals(png, img.data)
    }

    @Test
    fun duplicarConservaLosCambios() {
        val e = editor()
        e.insertImage(imagen(96, 48, "png"))
        e.select(e.imageSelection(0, 0)!!)
        e.resizeImage(200f, 30f)
        val copy = assertNotNull(e.selectedDrawingCopy())
        e.select(Selection(DocPos(0, 1)))
        assertTrue(e.pasteDrawing(copy))
        val xml = e.body()
        assertEquals(2, Regex("<wp:extent cx=\"2540000\" cy=\"381000\"/>").findAll(xml).count(), xml)
        val ids = Regex("<wp:docPr id=\"(\\d+)\"").findAll(xml).map { it.groupValues[1] }.toList()
        assertEquals(2, ids.toSet().size)
        // Las dos usan la misma imagen de word/media.
        assertEquals(1, Regex("r:embed=\"(rId\\d+)\"").findAll(xml).map { it.groupValues[1] }.toSet().size)
        assertEquals(null, e.document.pkg.part("/word/media/image2.png"))
        assertTrue(e.undo())
        assertEquals(1, Regex("<wp:docPr ").findAll(e.body()).count())
    }

    @Test
    fun tamanoOriginal() {
        val e = editor()
        e.insertImage(imagen(96, 48, "png"))
        e.select(e.imageSelection(0, 0)!!)
        e.resizeImage(10f, 10f)
        val (w, h) = assertNotNull(e.selectedImageOriginalSize())
        assertEquals(72f, w, 0.01f)
        assertEquals(36f, h, 0.01f)
    }

    /** Con la imagen seleccionada, Retroceso y Suprimir la borran entera (Ocram, 2026-12-27). */
    @Test
    fun retrocesoBorraLaImagenSeleccionada() {
        for (borrar in listOf<(DocxEditor) -> Boolean>({ it.backspace() }, { it.delete() })) {
            val e = editor()
            e.type("ab")
            e.insertImage(imagen(10, 10, "png"))
            e.select(e.imageSelection(0, 2)!!)
            assertTrue(borrar(e))
            assertFalse("w:drawing" in e.body())
            assertTrue("ab" in e.body())
        }
    }
}
