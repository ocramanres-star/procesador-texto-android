package com.procesadortexto.shared.model

import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.DocxDePrueba
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Lectura del contenido con los estilos resueltos como Word (DOCX-002, DOCX-003, DOCX-004, DOCX-007). */
class ModeloDocxTest {
    private fun leer(nombre: String) =
        DocxModelReader.read(DocxDocument.open(File("src/desktopTest/resources/maquetacion/$nombre").readBytes()))

    private val parrafos get() = leer("01-texto-titulos-listas.docx").blocks.filterIsInstance<Paragraph>()

    @Test
    fun estilosHeredadosYFuentesDelTema() {
        val titulo1 = parrafos.first { it.props.styleId == "Heading1" }
        val run = (titulo1.inlines.first() as TextRun).props
        assertEquals(14f, run.sizePt)
        assertTrue(run.bold)
        assertEquals("Calibri", run.fontName) // fuente "major" del tema de python-docx
        assertTrue(titulo1.props.keepNext)
        assertEquals(24f, titulo1.props.spaceBefore)
        // Normal hereda de docDefaults: 10 pt después e interlineado 1,15.
        val normal = parrafos.first { it.props.styleId == "Normal" && it.inlines.isNotEmpty() }
        assertEquals(10f, normal.props.spaceAfter)
        assertEquals(1.15f, normal.props.lineValue, 0.001f)
    }

    @Test
    fun formatoDirectoNegritaCursiva() {
        val run = parrafos.flatMap { it.inlines }.filterIsInstance<TextRun>().first { it.text.contains("Negrita y cursiva") }
        assertTrue(run.props.bold && run.props.italic)
    }

    @Test
    fun numerosYVinetasDeLista() {
        val vinetas = parrafos.filter { it.props.styleId == "ListBullet" }
        assertEquals(5, vinetas.size)
        assertEquals("•", vinetas[0].listLabel?.text)
        val numerados = parrafos.filter { it.props.styleId == "ListNumber" }
        assertEquals(listOf("1.", "2.", "3.", "4.", "5."), numerados.map { it.listLabel?.text })
        // La sangría viene del nivel de la lista.
        assertTrue(numerados[0].props.indentLeft > 0f && numerados[0].props.indentFirstLine < 0f)
    }

    @Test
    fun bordeInferiorDelTitulo() {
        assertNotNull(parrafos.first { it.props.styleId == "Title" }.props.borderBottom)
    }

    @Test
    fun seccionApaisadaConMargenesEstrechos() {
        val s = leer("05-arial-apaisado.docx").finalSection
        assertTrue(s.pageWidth > s.pageHeight)
        assertEquals(42.5f, s.marginLeft, 0.1f)
    }

    @Test
    fun tablaConRejillaYBordes() {
        val tabla = leer("03-tabla.docx").blocks.filterIsInstance<Table>().single()
        assertEquals(45, tabla.rows.size)
        assertEquals(3, tabla.gridColumns.size)
        assertNotNull(tabla.props.borders.insideH)
        // El estilo "Table Grid" quita el espacio después de los párrafos de las celdas.
        val celda = tabla.rows[0].cells[1].blocks.first() as Paragraph
        assertEquals(0f, celda.props.spaceAfter)
    }

    @Test
    fun camposMuestranSuResultadoYNoLaInstruccion() {
        val w = DocxDePrueba.W
        val xml = "<w:document xmlns:w=\"$w\"><w:body><w:p>" +
            "<w:r><w:t xml:space=\"preserve\">Página </w:t></w:r>" +
            "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText>PAGE</w:instrText></w:r>" +
            "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>7</w:t></w:r>" +
            "<w:r><w:fldChar w:fldCharType=\"end\"/></w:r>" +
            "<w:del><w:r><w:delText>borrado</w:delText></w:r></w:del>" +
            "<w:ins><w:r><w:t>!</w:t></w:r></w:ins>" +
            "</w:p></w:body></w:document>"
        val modelo = DocxModelReader.read(DocxDocument.open(DocxDePrueba.minimo(xml)))
        val p = modelo.blocks.single() as Paragraph
        assertEquals("Página 7!", p.inlines.filterIsInstance<TextRun>().joinToString("") { it.text })
        assertNull(p.listLabel)
        // Sin styles.xml: Times New Roman 10 pt, como Word.
        assertEquals(10f, (p.inlines.first() as TextRun).props.sizePt)
    }
}
