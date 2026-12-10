package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.PageLayout
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.layout.TextItem
import com.procesadortexto.shared.model.DocxModelReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Encabezados y pies de página con número de página, primera página y pares/impares (RF-033, DOCX-007). */
class EncabezadosTest {
    private fun editor() = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)

    private fun PageLayout.storyText(header: Boolean): String? =
        stories.firstOrNull { it.header == header }?.drawItems?.filterIsInstance<TextItem>()?.joinToString("") { it.text }?.replace(" ", "")

    private fun bodyText(e: DocxEditor, page: Int) = e.pages[page].items.filterIsInstance<TextItem>().joinToString("") { it.text }

    /** Documento de [n] páginas (texto y saltos de página). */
    private fun DocxEditor.paginas(n: Int) {
        for (k in 1..n) {
            type("Página $k")
            if (k < n) insertPageBreak()
        }
    }

    private fun reopen(e: DocxEditor) = DocxEditor(DocxDocument.open(e.document.save()), PruebaFuentes.catalogo)

    @Test
    fun dobleClicCreaElEncabezadoYSeEscribeEnEl() {
        val e = editor()
        e.type("Cuerpo")
        assertTrue(e.enterStory(0, header = true))
        assertEquals(true, e.storyIsHeader)
        e.type("Mi encabezado")
        assertEquals("Miencabezado", e.pages[0].storyText(true))
        assertEquals("Cuerpo", bodyText(e, 0))
        e.exitStory()
        assertNull(e.story)
        assertEquals("Cuerpo", e.source(e.selection.focus.paragraph).text)

        // Se guarda como Word: parte header1.xml, relación, tipo de contenido y w:headerReference.
        val body = e.document.mainDocument!!.root.toXmlString()
        assertTrue(Regex("<w:headerReference w:type=\"default\" r:id=\"rId\\d+\"/>").containsMatchIn(body), body)
        val hdr = e.document.pkg.part("/word/header1.xml")!!.xml!!.root.toXmlString()
        assertTrue("<w:hdr" in hdr && "Mi encabezado" in hdr && "w:pStyle w:val=\"Encabezado\"" in hdr, hdr)
        assertTrue("word/header1.xml" in e.touchedParts)
        val again = reopen(e)
        assertEquals("Miencabezado", again.pages[0].storyText(true))
        assertTrue(again.model.notices.none { "encabezado" in it.lowercase() })
    }

    @Test
    fun deshacerVuelveAlEncabezado() {
        val e = editor()
        e.enterStory(0, header = true)
        e.type("Hola")
        e.exitStory()
        assertTrue(e.undo())
        assertEquals(true, e.storyIsHeader)
        assertEquals("", e.pages[0].storyText(true))
    }

    @Test
    fun numeroDePaginaEnElPieCambiaEnCadaPagina() {
        val e = editor()
        e.paginas(3)
        assertTrue(e.addPageNumber(0, top = false))
        assertEquals(false, e.storyIsHeader)
        val ftr = e.document.pkg.part(e.story!!)!!.xml!!.root.toXmlString()
        assertTrue("<w:instrText xml:space=\"preserve\"> PAGE   \\* MERGEFORMAT </w:instrText>" in ftr, ftr)
        assertTrue("<w:fldChar w:fldCharType=\"separate\"/>" in ftr && "<w:jc w:val=\"center\"/>" in ftr, ftr)
        assertEquals(listOf("1", "2", "3"), e.pages.map { it.storyText(false) })
        // El pie acaba en la distancia del pie desde abajo.
        val area = e.pages[0].stories.single { !it.header }
        assertEquals(e.pages[0].height - e.model.finalSection.footerDistance, area.bottom, 0.5f)
        val again = reopen(e)
        assertEquals(listOf("1", "2", "3"), again.pages.map { it.storyText(false) })
    }

    @Test
    fun soloUnNumeroDePaginaYEnTodasLasPaginas() {
        val e = editor()
        e.paginas(3)
        e.enterStory(0, header = true)
        e.type("Titulo")
        assertTrue(e.setDifferentFirstPage(true))
        e.exitStory()
        e.addPageNumber(0, top = false)
        assertEquals(false, e.pageNumberPosition())
        // También en la primera página, aunque sea diferente.
        assertEquals(listOf("1", "2", "3"), e.pages.map { it.storyText(false) })
        // Otra posición: el del pie se quita.
        e.addPageNumber(0, top = true)
        assertEquals(true, e.pageNumberPosition())
        assertEquals(listOf("", "", ""), e.pages.map { it.storyText(false) ?: "" })
        assertEquals(listOf("1", "Titulo2", "Titulo3"), e.pages.map { it.storyText(true) })
        // Quitarlo lo borra de todas.
        assertTrue(e.removePageNumbers())
        assertNull(e.pageNumberPosition())
        assertEquals(listOf("", "Titulo", "Titulo"), e.pages.map { it.storyText(true) ?: "" })
    }

    @Test
    fun primeraPaginaDiferente() {
        val e = editor()
        e.paginas(2)
        e.enterStory(1, header = true)
        e.type("General")
        assertTrue(e.setDifferentFirstPage(true))
        assertTrue("<w:titlePg/>" in e.document.mainDocument!!.root.toXmlString())
        // Se ha abierto el encabezado de primera página, nuevo y vacío, en la misma página... que es la 2.
        e.enterStory(0, header = true)
        e.type("Portada")
        assertEquals("Portada", e.pages[0].storyText(true))
        assertEquals("General", e.pages[1].storyText(true))
        assertTrue(Regex("<w:headerReference w:type=\"first\"").containsMatchIn(e.document.mainDocument!!.root.toXmlString()))
    }

    @Test
    fun paresEImparesDiferentes() {
        val e = editor()
        e.paginas(3)
        e.enterStory(0, header = true)
        e.type("Impar")
        assertTrue(e.setDifferentOddEven(true))
        val settings = e.document.pkg.part("/word/settings.xml")!!.xml!!.root.toXmlString()
        assertTrue("<w:evenAndOddHeaders/>" in settings, settings)
        e.enterStory(1, header = true)
        e.type("Par")
        assertEquals(listOf("Impar", "Par", "Impar"), e.pages.map { it.storyText(true) })
        val again = reopen(e)
        assertEquals(listOf("Impar", "Par", "Impar"), again.pages.map { it.storyText(true) })
    }

    @Test
    fun unEncabezadoAltoEmpujaElCuerpo() {
        val e = editor()
        e.type("Cuerpo")
        e.enterStory(0, header = true)
        repeat(6) { e.type("Línea\n") }
        e.exitStory()
        val area = e.pages[0].stories.single { it.header }
        val first = e.pages[0].items.filterIsInstance<TextItem>().first()
        assertTrue(area.bottom > 72f, "el encabezado acaba en ${area.bottom}")
        assertTrue(first.baseline > area.bottom, "el cuerpo empieza en ${first.baseline}")
    }

    @Test
    fun seLeenCamposDePaginaYTotal() {
        val e = editor()
        e.paginas(2)
        e.enterStory(0, header = false)
        e.type("Página ")
        e.insertPageNumber()
        e.type(" de ")
        e.insertPageNumber()
        // El segundo campo pasa a NUMPAGES, como lo escribe Word.
        val part = e.document.pkg.part(e.story!!)!!.xml!!.root
        val instr = part.descendantsAndSelf().filter { it.localName == "instrText" }.toList()
        com.procesadortexto.shared.editing.OoxmlEdit.setText(instr[1], " NUMPAGES   \\* MERGEFORMAT ")
        val model = DocxModelReader.read(DocxDocument.open(e.document.save()))
        assertNotNull(model.finalSection.footers.default)
        val again = reopen(e)
        assertEquals(listOf("Página1de2", "Página2de2"), again.pages.map { it.storyText(false) })
    }

    /** Con MUESTRA_ENCABEZADOS=<ruta.docx>, guarda un documento de muestra para probar en la tablet. */
    @Test
    fun muestra() {
        val out = System.getenv("MUESTRA_ENCABEZADOS") ?: return
        val e = editor()
        for (k in 1..4) {
            e.type("Página $k del cuerpo. " + "Texto de relleno para ver el cuerpo bajo el encabezado. ".repeat(6))
            if (k < 4) e.insertPageBreak()
        }
        e.enterStory(0, header = true)
        e.type("Informe de prueba\tEncabezados\t2026")
        e.addPageNumber(0, top = false)
        e.exitStory()
        java.io.File(out).writeBytes(e.document.save())
    }
}
