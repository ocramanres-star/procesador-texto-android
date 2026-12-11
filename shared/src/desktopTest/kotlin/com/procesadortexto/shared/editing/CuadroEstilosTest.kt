package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.Defaults
import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.StylesConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDePrueba
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.RoundTripCheck
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.Alignment
import com.procesadortexto.shared.model.DocxModelReader
import com.procesadortexto.shared.model.Paragraph
import com.procesadortexto.shared.model.TextRun
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Cuadro Estilos (RF-062): crear, modificar, eliminar, actualizar desde la selección y estilos.json. */
class CuadroEstilosTest {
    private fun blank(styles: StylesConfig = StylesConfig.DEFAULT) =
        DocxEditor(DocxDocument.open(BlankDocument.create(styles)), PruebaFuentes.catalogo).also { it.stylesConfig = styles }

    private fun DocxEditor.styles(): String = document.pkg.part("/word/styles.xml")!!.xml!!.toXmlString()

    private fun DocxEditor.styleXml(id: String): String = styles().substringAfter("w:styleId=\"$id\"").substringBefore("</w:style>")

    private fun DocxEditor.firstRun(i: Int) = paragraphs[i].inlines.filterIsInstance<TextRun>().first().props

    /** Tres párrafos: Título 1, Normal, Título 1. */
    private fun conTitulos(): DocxEditor {
        val e = blank()
        e.type("Uno")
        e.applyStyle("heading 1")
        e.newParagraph()
        e.applyStyle("Normal")
        e.type("texto")
        e.newParagraph()
        e.type("Dos")
        e.applyStyle("heading 1")
        return e
    }

    @Test
    fun modificarTitulo1CambiaTodosSusParrafos() {
        val e = conTitulos()
        val id = e.styleList().first { it.wordName == "heading 1" }.id
        val form = e.styleForm(id)!!
        assertEquals("Título 1", form.name)
        assertEquals(18f, form.sizePt)
        assertTrue(form.bold)
        val depth = e.undoDepth
        assertNotNull(e.saveStyle(id, form.copy(sizePt = 20f, color = "C00000", alignment = ParagraphAlign.CENTER, borderBottom = true)))
        assertEquals(depth + 1, e.undoDepth, "un paso de deshacer")
        for (i in listOf(0, 2)) {
            assertEquals(20f, e.firstRun(i).sizePt)
            assertEquals(0xFFC00000, e.firstRun(i).color)
            assertEquals(Alignment.CENTER, e.paragraphs[i].props.alignment)
            assertNotNull(e.paragraphs[i].props.borderBottom)
        }
        assertEquals(11f, e.firstRun(1).sizePt, "Normal no cambia")
        // Lo que escribe Word: solo lo que difiere de Normal, con su nombre interno.
        val xml = e.styleXml(id)
        assertTrue("<w:name w:val=\"heading 1\"/>" in xml && "<w:sz w:val=\"40\"/>" in xml && "<w:color w:val=\"C00000\"/>" in xml, xml)
        assertTrue("<w:jc w:val=\"center\"/>" in xml && "<w:bottom w:val=\"single\"" in xml, xml)
        // Deshacer lo deja como estaba.
        e.undo()
        assertEquals(18f, e.firstRun(0).sizePt)
        e.redo()
        assertEquals(20f, e.firstRun(2).sizePt)
    }

    @Test
    fun nuevoEstiloDeParrafoBasadoEnOtroYConParrafoSiguiente() {
        val e = conTitulos()
        val h1 = e.styleList().first { it.wordName == "heading 1" }.id
        // Nuevo estilo desde un Título 1: parte de su formato (negrita incluida).
        e.select(Selection(DocPos(0, 0)))
        val form = e.newStyleForm().copy(name = "Destacado", basedOn = h1, next = h1, italic = true, left = 36f, firstLine = -18f, lineRule = "exact", lineValue = 20f)
        val id = e.saveStyle(null, form)!!
        assertEquals("Destacado", id)
        val xml = e.styleXml(id)
        assertTrue("w:customStyle=\"1\"" in e.styles(), xml)
        assertTrue("<w:basedOn w:val=\"$h1\"/>" in xml && "<w:next w:val=\"$h1\"/>" in xml && "<w:qFormat/>" in xml, xml)
        assertTrue("<w:i/>" in xml && "<w:ind w:left=\"720\" w:right=\"0\" w:hanging=\"360\"/>" in xml, xml)
        assertTrue("w:line=\"400\" w:lineRule=\"exact\"" in xml, xml)
        e.select(Selection(DocPos(1, 0)))
        assertTrue(e.applyStyleById(id))
        val p = e.paragraphs[1]
        assertEquals(id, p.props.styleId)
        assertEquals(36f, p.props.indentLeft)
        assertEquals(-18f, p.props.indentFirstLine)
        assertTrue(e.firstRun(1).italic && e.firstRun(1).bold, "hereda la negrita de Título 1")
        // Sale en la lista y no se puede repetir el nombre.
        assertTrue(e.styleList().any { it.id == id && !it.builtIn && it.inUse })
        assertNull(e.saveStyle(null, form))
    }

    @Test
    fun duplicarEstiloCreaUnoIgualConNumero() {
        val e = conTitulos()
        val id = e.saveStyle(null, e.newStyleForm().copy(name = "Cita propia", sizePt = 15f, italic = true))!!
        val copia = e.duplicateStyle(id)!!
        assertEquals("Cita propia 2", e.styleList().first { it.id == copia }.name)
        val f = e.styleForm(copia)!!
        assertEquals(15f, f.sizePt)
        assertTrue(f.italic == true)
        // Otra copia: número siguiente.
        val tercera = e.duplicateStyle(id)
        assertEquals("Cita propia 3", e.styleList().first { it.id == tercera }.name)
        assertEquals(e.styleList().first { it.id == id }.wordName, "Cita propia")
    }

    @Test
    fun estiloDeCaracterSeAplicaALaPalabra() {
        val e = conTitulos()
        val id = e.saveStyle(null, e.newStyleForm(character = true).copy(name = "Rojo", color = "FF0000", bold = true))!!
        assertTrue("w:type=\"character\" w:customStyle=\"1\" w:styleId=\"Rojo\"" in e.styles(), e.styles())
        e.select(Selection(DocPos(1, 2)))
        assertTrue(e.applyStyleById(id))
        val runs = e.paragraphs[1].inlines.filterIsInstance<TextRun>()
        assertEquals(0xFFFF0000, runs.first { it.text == "texto" }.props.color)
        assertTrue("<w:rStyle w:val=\"Rojo\"/>" in e.document.mainDocument!!.root.toXmlString())
    }

    @Test
    fun eliminarUnEstiloPropioDejaSusParrafosEnNormal() {
        val e = conTitulos()
        val id = e.saveStyle(null, e.newStyleForm().copy(name = "Mi estilo", sizePt = 15f))!!
        e.select(Selection(DocPos(1, 0)))
        e.applyStyleById(id)
        assertEquals(15f, e.firstRun(1).sizePt)
        val h1 = e.styleList().first { it.wordName == "heading 1" }.id
        assertFalse(e.deleteStyle(h1), "los títulos de Word no se eliminan")
        val depth = e.undoDepth
        assertTrue(e.deleteStyle(id))
        assertFalse("Mi estilo" in e.styles())
        assertFalse("w:val=\"$id\"" in e.document.mainDocument!!.root.toXmlString())
        assertEquals(11f, e.firstRun(1).sizePt)
        // Un solo Ctrl+Z lo devuelve todo (estilo y párrafo).
        e.undo()
        assertEquals(depth, e.undoDepth)
        assertEquals(15f, e.firstRun(1).sizePt)
        assertTrue("Mi estilo" in e.styles())
        e.redo()
        assertFalse("Mi estilo" in e.styles())
        assertEquals(11f, e.firstRun(1).sizePt)
    }

    @Test
    fun actualizarParaQueCoincidaConLaSeleccion() {
        val e = conTitulos()
        e.select(Selection(DocPos(0, 0), DocPos(0, 3)))
        e.toggle(Toggle.ITALIC)
        e.align(ParagraphAlign.RIGHT)
        val h1 = e.styleList().first { it.wordName == "heading 1" }.id
        assertTrue(e.updateStyleToMatchSelection(h1))
        // El otro Título 1 toma el formato; el seleccionado ya no lo lleva directo.
        assertTrue(e.firstRun(2).italic)
        assertEquals(Alignment.RIGHT, e.paragraphs[2].props.alignment)
        val body = e.document.mainDocument!!.root.toXmlString()
        assertFalse("<w:i/>" in body || "<w:jc " in body, body)
        assertTrue("<w:i/>" in e.styleXml(h1))
    }

    @Test
    fun guardarEnEstilosJsonParaDocumentosNuevos() {
        val e = conTitulos()
        val h1 = e.styleList().first { it.wordName == "heading 1" }.id
        e.saveStyle(h1, e.styleForm(h1)!!.copy(sizePt = 22f, underline = true))
        val own = e.saveStyle(null, e.newStyleForm().copy(name = "Nota", basedOn = h1, sizePt = 9f, borderTop = true))!!
        var text = Defaults.ESTILOS
        text = StylesConfig.upsertStyle(text, e.styleSpecOf(h1)!!)
        text = StylesConfig.upsertStyle(text, e.styleSpecOf(own)!!)
        // El archivo conserva sus comentarios y sigue siendo válido.
        assertTrue("// Estilos del documento (RF-009)" in text)
        val config = StylesConfig.parse(Json.parse(text))
        assertEquals(22f, config.byWordName("heading 1")!!.sizePt)
        assertTrue(config.byWordName("heading 1")!!.underline)
        assertEquals(1, Regex("\"word\": \"heading 1\"").findAll(text).count())
        val nota = config.byWordName("Nota")!!
        assertEquals("heading 1", nota.basedOn)
        assertTrue(nota.borderTop)
        // Un documento nuevo ya trae los estilos cambiados al usarlos.
        val nuevo = blank(config)
        nuevo.type("x")
        nuevo.applyStyle("heading 1")
        assertEquals(22f, nuevo.firstRun(0).sizePt)
        nuevo.applyStyle("Nota")
        assertEquals(9f, nuevo.firstRun(0).sizePt)
        assertTrue(nuevo.firstRun(0).bold, "basado en Título 1")
        assertNotNull(nuevo.paragraphs[0].props.borderTop)
        assertTrue(nuevo.styleList().any { it.wordName == "Nota" })
    }

    @Test
    fun losEstilosDeEstilosJsonSeOfrecenAunqueElDocumentoNoLosTenga() {
        val e = blank()
        val entries = e.styleList()
        val quote = entries.first { it.wordName == "Quote" }
        assertTrue(quote.id.startsWith(DocxEditor.CONFIG_STYLE))
        val real = e.resolveStyleId(quote.id)!!
        assertNotNull(e.styleForm(real))
        assertTrue(e.styleList().none { it.wordName == "Quote" && it.id.startsWith(DocxEditor.CONFIG_STYLE) })
    }

    @Test
    fun guardarSoloCambiaLasPartesTocadasYWordLoLee() {
        val original = DocxDePrueba.minimo()
        val e = DocxEditor(DocxDocument.open(original), PruebaFuentes.catalogo)
        val id = e.saveStyle(null, e.newStyleForm().copy(name = "Prueba", bold = true))!!
        e.applyStyleById(id)
        val saved = e.document.save()
        val report = RoundTripCheck.compare(original, saved)
        val allowed = e.touchedParts
        val unexpected = report.differences.filter { d -> allowed.none { d == "La parte $it ha cambiado" || d == "Parte nueva inesperada: $it" } }
        assertEquals(emptyList(), unexpected)
        val model = DocxModelReader.read(DocxDocument.open(saved))
        assertEquals(id, (model.blocks[0] as Paragraph).props.styleId)
    }
}
