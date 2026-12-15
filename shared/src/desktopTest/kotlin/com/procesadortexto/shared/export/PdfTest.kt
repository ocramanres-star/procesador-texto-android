package com.procesadortexto.shared.export

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.layout.PruebaFuentes
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** PDF propio (RF-026, RF-049): mismas páginas, fuentes incrustadas en subconjunto. */
class PdfTest {
    private fun editor() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)

    @Test
    fun unaPaginaPorPaginaYFuentesIncrustadas() {
        val e = editor()
        e.type("Hola PDF con ñ y €")
        e.insertPageBreak()
        e.type("Segunda página")
        e.enterStory(0, header = false)
        e.insertPageNumber()
        e.exitStory()
        val pdf = PdfExport.create(e.pages, "prueba")
        val text = pdf.decodeToString()
        assertTrue(text.startsWith("%PDF-1.7"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        assertEquals(2, Regex("/Type /Page ").findAll(text).count())
        assertTrue("/FontFile2" in text && "/CIDToGIDMap /Identity" in text && "/ToUnicode" in text)
        // El subconjunto es mucho más pequeño que la fuente entera (Carlito ~ 600 kB).
        assertTrue(pdf.size < 200_000, "el PDF ocupa ${pdf.size} bytes")
    }

    @Test
    fun numeros() {
        assertEquals("1.5", PdfWriter.num(1.5f))
        assertEquals("-0.25", PdfWriter.num(-0.25f))
        assertEquals("72", PdfWriter.num(72f))
        assertEquals("0.333", PdfWriter.num(1f / 3f))
    }

    /** Con PDF_DOCX=<carpeta>, crea el .pdf de cada .docx de la carpeta (para compararlo con la vista). */
    @Test
    fun volcar() {
        val dir = System.getenv("PDF_DOCX")?.let(::File) ?: return
        for (f in dir.listFiles().orEmpty().filter { it.name.endsWith(".docx") }) {
            val e = DocxEditor(DocxDocument.open(f.readBytes()), PruebaFuentes.catalogo)
            File(dir, f.nameWithoutExtension + ".nuestro.pdf").writeBytes(PdfExport.create(e.pages, f.nameWithoutExtension))
        }
    }
}
