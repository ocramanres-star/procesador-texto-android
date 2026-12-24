package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.ImageItem
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.layout.TextItem
import com.procesadortexto.shared.model.FloatingImage
import com.procesadortexto.shared.model.ImageWrap
import com.procesadortexto.shared.model.Paragraph
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Título de una imagen flotante (RF-043, revisión de la 0.30.1): va en un cuadro de texto agrupado
 * con la imagen (wpg:wgp + wps:txbx, como Word) y se mueve con ella.
 */
class TituloFlotanteTest {
    private fun png(w: Int, h: Int): ByteArray {
        val out = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "png", out)
        return out.toByteArray()
    }

    private fun documento(): DocxEditor {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.insertImage(png(192, 192))
        e.newParagraph()
        e.type("Texto que rodea la imagen. ".repeat(20))
        e.select(e.imageSelection(0, 0)!!)
        assertTrue(e.setImageWrap(ImageWrap.SQUARE))
        e.select(e.imageSelection(0, 0)!!)
        return e
    }

    private fun DocxEditor.xml() = document.mainDocument!!.root.toXmlString()
    private fun DocxEditor.captionText() = pages[0].items.filterIsInstance<TextItem>().filter { it.text.startsWith("Figura") || it.text == "1" || it.text.contains("Gato") }

    @Test
    fun elTituloVaEnUnCuadroAgrupadoYSeMueveConLaImagen() {
        val e = documento()
        val before = e.paragraphs.size
        assertTrue(e.insertCaption("Figura", ": Gato", above = false))
        val xml = e.xml()
        assertTrue("<mc:AlternateContent><mc:Choice Requires=\"wpg\"><w:drawing>" in xml, xml)
        assertTrue("<wpg:wgp>" in xml && "<wps:txbx><w:txbxContent><w:p>" in xml, xml)
        assertTrue(" SEQ Figura \\* ARABIC " in xml)
        // El título está en el cuadro; su párrafo se puede editar y va justo detrás del del ancla.
        assertEquals(before + 1, e.paragraphs.size)
        assertEquals("Figura 1: Gato", e.paragraphs[1].source!!.text)
        val c = e.captions().single()
        assertTrue(c.boxed)
        assertEquals("1", c.number)
        assertEquals(": Gato", c.text)
        // Se dibuja debajo de la imagen, dentro del grupo.
        val img = e.pages[0].items.filterIsInstance<ImageItem>().single()
        val pic = assertNotNull(img.picture)
        assertEquals(144f, pic[3], 0.5f)
        assertTrue(img.height > 150f, img.height.toString())
        val label = e.pages[0].items.filterIsInstance<TextItem>().first { it.text.startsWith("Figura") }
        assertTrue(label.baseline > pic[1] + pic[3] && label.baseline < img.y + img.height + 2f, "${label.baseline} ${img.y} ${img.height}")
        // Al mover la imagen, el título va con ella.
        e.select(e.imageSelection(0, 0)!!)
        assertTrue(e.moveFloatingImage(40f, 30f))
        val label2 = e.pages[0].items.filterIsInstance<TextItem>().first { it.text.startsWith("Figura") }
        assertEquals(label.x + 40f, label2.x, 1f)
        assertEquals(label.baseline + 30f, label2.baseline, 1f)
        // Guardar y volver a abrir: sigue siendo un grupo con su cuadro de texto.
        val again = DocxEditor(DocxDocument.open(e.document.save()), PruebaFuentes.catalogo)
        val f = again.model.blocks.filterIsInstance<Paragraph>().flatMap { it.inlines }.filterIsInstance<FloatingImage>().single()
        assertEquals(1, f.textBoxes.size)
        assertEquals(1, again.captions().size)
    }

    @Test
    fun referenciaModificarYEliminarElTituloDeLaImagen() {
        val e = documento()
        assertTrue(e.insertCaption("Figura", ": Gato", above = false))
        // Un título normal detrás: es la figura 2.
        // (el párrafo 1 es el del título de la imagen; el texto que la rodea es el 2)
        e.select(com.procesadortexto.shared.editing.Selection(DocPos(2, e.paragraphs[2].source!!.length)))
        assertTrue(e.insertCaption("Figura", ": Otra", above = false))
        assertEquals(listOf("1", "2"), e.captions().map { it.number })
        // Referencia cruzada al título de la imagen.
        val target = e.crossRefTargets("Figura").first()
        assertEquals("Figura 1: Gato", target.text)
        e.select(com.procesadortexto.shared.editing.Selection(DocPos(2, 0)))
        assertTrue(e.insertCrossReference("Figura", target, DocxEditor.RefContent.TEXT))
        val ref = e.crossReferences().single()
        assertEquals("Figura 1: Gato", ref.shown)
        assertEquals(0, ref.targetParagraph)
        assertEquals("Figura", ref.targetKind)
        // Modificar el texto del título: la referencia lo sigue.
        val c = e.captions().first()
        assertTrue(e.editCaption(c, "Figura", ": Perro"))
        assertEquals(": Perro", e.captions().first().text)
        assertEquals("Figura 1: Perro", e.crossReferences().single().shown)
        assertFalse(e.crossReferences().single().broken)
        // Eliminar el título: se deshace el grupo y la referencia queda con error.
        assertTrue(e.deleteCaption(e.captions().first()))
        val xml = e.xml()
        assertFalse("wgp" in xml || "txbx" in xml || "AlternateContent" in xml, xml)
        assertEquals(listOf("1"), e.captions().map { it.number })
        assertTrue(e.crossReferences().single().broken)
        val img = e.pages[0].items.filterIsInstance<ImageItem>().single()
        assertEquals(144f, img.height, 0.5f)
        // Deshacer lo devuelve todo.
        e.undo()
        assertEquals(2, e.captions().size)
    }

    /** Revisión de la 0.31.0: el título de una imagen flotante se puede seleccionar y cambiar. */
    @Test
    fun elTituloDeLaImagenFlotanteSeSeleccionaYSeEdita() {
        val e = documento()
        assertTrue(e.insertCaption("Figura", ": Gato", above = false))
        val label = e.pages[0].items.filterIsInstance<TextItem>().first { it.text.startsWith("Figura") }
        // Un clic sobre el texto del título pone el cursor en su párrafo.
        val pos = assertNotNull(CaretMap(e.caretPages).hit(0, label.x + 2f, label.baseline - 3f))
        assertEquals(1, pos.paragraph)
        assertTrue(e.inTextBox())
        e.select(Selection(pos))
        assertTrue(e.inTextBox())
        assertNotNull(e.captionAt())
        assertTrue(e.captionAt()!!.boxed)
        // Seleccionar todo el título y cambiarle el tamaño de letra.
        e.select(Selection(DocPos(1, 0), DocPos(1, e.paragraphs[1].source!!.length)))
        assertTrue(e.setSize(14f))
        assertTrue("<w:sz w:val=\"28\"/>" in e.xml())
        // Escribir al final del título.
        e.select(Selection(DocPos(1, e.paragraphs[1].source!!.length)))
        assertTrue(e.type(" negro"))
        assertEquals(": Gato negro", e.captions().single().text)
        // Retroceso al principio del título no lo une con el párrafo de la imagen.
        e.select(Selection(DocPos(1, 0)))
        assertFalse(e.backspace())
        assertEquals(1, e.captions().size)
        // La imagen sigue siendo la del párrafo 0.
        assertNotNull(e.imageSelection(0, 0))
    }

    private fun reabierto(e: DocxEditor, change: (String) -> String): DocxEditor {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val input = ZipInputStream(e.document.save().inputStream())
            while (true) {
                val entry = input.nextEntry ?: break
                val bytes = input.readBytes()
                zip.putNextEntry(ZipEntry(entry.name))
                zip.write(if (entry.name == "word/document.xml") change(bytes.decodeToString()).encodeToByteArray() else bytes)
            }
        }
        val doc = DocxDocument.open(out.toByteArray())
        return DocxEditor(doc, PruebaFuentes.catalogo)
    }

    /** Revisión de la 0.36.1: un grupo de Word con la imagen y un texto que no es título admite su título. */
    @Test
    fun unCuadroDeTextoQueNoEsTituloNoCuentaComoTitulo() {
        val first = documento()
        assertTrue(first.insertCaption("Figura", ": x", above = false))
        // El mismo grupo, pero con un texto suelto ("a)") en vez del título, como los que dibuja Word.
        val e = reabierto(first) { xml ->
            val a = xml.indexOf("<w:txbxContent>")
            val b = xml.indexOf("</w:txbxContent>")
            xml.substring(0, a) + "<w:txbxContent><w:p><w:r><w:t>a)</w:t></w:r></w:p>" + xml.substring(b)
        }
        assertEquals(0, e.captions().size)
        val before = e.pages[0].items.filterIsInstance<ImageItem>().single()
        for (above in listOf(false, true)) {
            e.select(e.imageSelection(0, 0)!!)
            assertTrue(e.insertCaption("Figura", ": Gato", above), e.notice)
            assertEquals(": Gato", e.captions().single().text)
            val img = e.pages[0].items.filterIsInstance<ImageItem>().single()
            val pic = img.picture!!
            assertEquals(before.picture!![3], pic[3], 0.5f)
            val title = e.pages[0].items.filterIsInstance<TextItem>().first { it.text.startsWith("Figura") }
            val label = e.pages[0].items.filterIsInstance<TextItem>().first { it.text == "a)" }
            assertTrue(if (above) title.baseline <= pic[1] + 1f else title.baseline > label.baseline, "$above ${title.baseline} ${pic[1]}")
            // Al quitarlo, el grupo de antes queda como estaba.
            assertTrue(e.deleteCaption(e.captions().single()))
            assertTrue("a)" in e.xml() && "wgp" in e.xml())
            assertEquals(before.height, e.pages[0].items.filterIsInstance<ImageItem>().single().height, 0.5f)
        }
    }

    /** Si se borra a mano el texto del título, se puede volver a poner: ocupa el cuadro vacío. */
    @Test
    fun trasBorrarElTextoDelTituloSePuedePonerOtro() {
        val e = documento()
        assertTrue(e.insertCaption("Figura", ": Gato", above = false))
        e.select(Selection(DocPos(1, 0), DocPos(1, e.paragraphs[1].source!!.length)))
        assertTrue(e.deleteSelection())
        assertEquals(0, e.captions().count { !it.empty })
        e.select(e.imageSelection(0, 0)!!)
        assertTrue(e.insertCaption("Figura", ": Perro", above = false), e.notice)
        assertEquals("Figura 1: Perro", e.captions().single().display)
        assertEquals(1, "<wps:txbx>".toRegex().findAll(e.xml()).count())
    }

    /** El giro de la imagen se conserva al agruparla con su título. */
    @Test
    fun elGiroDeLaImagenSeConserva() {
        val e = reabierto(documento()) { it.replaceFirst("<a:xfrm>", "<a:xfrm rot=\"5400000\">") }
        e.select(e.imageSelection(0, 0)!!)
        assertTrue(e.insertCaption("Figura", ": Gato", above = false))
        assertTrue("<a:xfrm rot=\"5400000\"><a:off" in e.xml(), e.xml())
    }
}
