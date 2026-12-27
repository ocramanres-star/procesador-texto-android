package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.ParagraphProps
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Una imagen o una tabla pegada tiene antes y después el espaciado del estilo donde se pega
 * (RF-005, RF-011, RF-012; Ocram, 2026-12-27).
 */
class EspaciadoAlPegarTest {
    private val png = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
    private val img = "<img src=\"data:image/png;base64,${java.util.Base64.getEncoder().encodeToString(png)}\">"

    /** «antes» y «después» en el estilo Cita (con espaciado propio), con el cursor entre las dos. */
    private fun cita(): DocxEditor {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.type("normal\nantesdespués")
        e.select(Selection(DocPos(1, 0)))
        assertTrue(e.applyStyle("Quote"))
        e.select(Selection(DocPos(1, 5)))
        return e
    }

    private fun ParagraphProps.spacing() = listOf(styleId, spaceBefore, spaceAfter, contextualSpacing)
    private fun DocxEditor.object_(i: Int) = "\uFFFC" == paragraphs[i].source!!.text

    @Test
    fun elEstiloDeLaPruebaTieneOtroEspaciado() {
        val e = cita()
        assertTrue(e.paragraphs[0].props.spacing() != e.paragraphs[1].props.spacing())
        assertTrue(e.paragraphs[0].props.spaceBefore != e.paragraphs[1].props.spaceBefore)
    }

    @Test
    fun imagenPegadaDesdeOtraApp() {
        for (keep in listOf(true, false)) {
            val e = cita()
            val target = e.paragraphs[1].props.spacing()
            assertTrue(e.pasteHtml(HtmlImport.convert("<p>uno</p><p style=\"text-align:center\">$img</p><p>dos</p>"), keepSource = keep))
            val i = e.paragraphs.indices.single { e.object_(it) }
            assertEquals(target, e.paragraphs[i].props.spacing(), "mantener formato: $keep")
        }
    }

    @Test
    fun soloUnaImagen() {
        val e = cita()
        val target = e.paragraphs[1].props.spacing()
        assertTrue(e.pasteHtml(HtmlImport.convert("<p>$img</p>")))
        assertEquals(target, e.paragraphs[1].props.spacing())
        assertEquals(2, e.paragraphs.size)
        assertTrue(e.insertImage(png))
        assertEquals(target, e.paragraphs[1].props.spacing())
    }

    @Test
    fun tablaPegada() {
        val table = "<table><tr><td>A</td><td>B</td></tr></table>"
        for (keep in listOf(true, false)) for (html in listOf(table, "<p>uno</p>$table<p>dos</p>")) {
            val e = cita()
            val target = e.paragraphs[1].props.spacing()
            assertTrue(e.pasteHtml(HtmlImport.convert(html), keepSource = keep))
            val a = e.paragraphs.indexOfFirst { it.source!!.text == "A" }
            assertEquals(target, e.paragraphs[a - 1].props.spacing(), "antes, $keep, $html")
            assertEquals(target, e.paragraphs[a + 2].props.spacing(), "después, $keep, $html")
            e.undo()
            assertEquals(listOf("normal", "antesdespués"), e.paragraphs.map { it.source!!.text })
        }
    }

    @Test
    fun imagenCopiadaConTextoDentroDeLaApp() {
        val e = cita()
        // Un párrafo normal con una imagen sola, copiado junto con sus vecinos.
        e.select(Selection(DocPos(0, 6)))
        e.type("\nX\nfin")
        e.select(Selection(DocPos(1, 0), DocPos(1, 1)))
        e.insertImage(png)
        assertTrue(e.object_(1))
        e.select(Selection(DocPos(0, 0), DocPos(2, 3)))
        val clip = e.copyRich()!!
        val target = e.paragraphs[3].props.spacing()
        e.select(Selection(DocPos(3, 5)))
        assertTrue(e.pasteRich(clip, keepSource = true))
        assertTrue(e.object_(4))
        assertEquals(target, e.paragraphs[4].props.spacing())
    }
}
