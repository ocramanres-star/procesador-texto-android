package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.ConfigException
import com.procesadortexto.shared.config.Defaults
import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.StylesConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDePrueba
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.RoundTripCheck
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.DocxModelReader
import com.procesadortexto.shared.model.Paragraph
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Estilos de estilos.json (RF-009, DOCX-003) y listas con viñetas y numeradas (RF-010, DOCX-004). */
class EstilosListasTest {
    private val w = DocxDePrueba.W

    private fun editor(body: String): DocxEditor {
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n" +
            "<w:document xmlns:w=\"$w\"><w:body>$body" +
            "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/></w:sectPr></w:body></w:document>"
        return DocxEditor(DocxDocument.open(DocxDePrueba.minimo(documento = xml)), PruebaFuentes.catalogo)
    }

    private fun blank(styles: StylesConfig = StylesConfig.DEFAULT) =
        DocxEditor(DocxDocument.open(BlankDocument.create(styles)), PruebaFuentes.catalogo).also { it.stylesConfig = styles }

    private fun DocxEditor.body(): String =
        document.mainDocument!!.root.toXmlString().substringAfter("<w:body>").substringBefore("<w:sectPr>")

    private fun DocxEditor.part(name: String): String = document.pkg.part(name)!!.xml!!.toXmlString()

    private fun DocxEditor.labels(): List<String?> = paragraphs.map { it.listLabel?.text }

    private fun DocxEditor.at(p: Int, o: Int) = select(Selection(DocPos(p, o)))

    private fun DocxEditor.range(p1: Int, o1: Int, p2: Int, o2: Int) = select(Selection(DocPos(p1, o1), DocPos(p2, o2)))

    private fun cm(points: Float) = points / 72f * 2.54f

    @Test
    fun elDocumentoNuevoTieneNormalComoWord() {
        val e = blank()
        val styles = e.part("/word/styles.xml")
        assertTrue("<w:spacing w:after=\"160\" w:line=\"276\" w:lineRule=\"auto\"/>" in styles)
        assertTrue("<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style>" in styles)
        assertFalse("heading 1" in styles)
        assertEquals(11f, e.paragraphs[0].markProps.sizePt)
    }

    @Test
    fun aplicarTitulo1AnadeElEstiloNativoDeWord() {
        val e = blank()
        e.type("Introducción")
        assertTrue(e.applyStyle("heading 1"))
        assertEquals("<w:p><w:pPr><w:pStyle w:val=\"Ttulo1\"/></w:pPr><w:r><w:t>Introducción</w:t></w:r></w:p>", e.body())
        val styles = e.part("/word/styles.xml")
        assertTrue(
            "<w:style w:type=\"paragraph\" w:styleId=\"Ttulo1\"><w:name w:val=\"heading 1\"/><w:basedOn w:val=\"Normal\"/>" +
                "<w:next w:val=\"Normal\"/><w:uiPriority w:val=\"9\"/><w:qFormat/>" +
                "<w:pPr><w:keepNext/><w:keepLines/><w:spacing w:before=\"240\" w:after=\"120\" w:line=\"240\" w:lineRule=\"auto\"/><w:outlineLvl w:val=\"0\"/></w:pPr>" +
                "<w:rPr><w:rFonts w:ascii=\"Calibri Light\" w:eastAsia=\"Calibri Light\" w:hAnsi=\"Calibri Light\" w:cs=\"Calibri Light\"/>" +
                "<w:b/><w:bCs/><w:sz w:val=\"36\"/><w:szCs w:val=\"36\"/></w:rPr></w:style>" in styles,
            styles,
        )
        val p = e.paragraphs[0]
        assertEquals("Ttulo1", p.props.styleId)
        assertEquals(12f, p.props.spaceBefore)
        assertEquals(18f, p.markProps.sizePt)
        assertTrue(p.markProps.bold)
        assertEquals("heading 1", e.currentStyleWordName())
        // Intro al final de un título: el párrafo siguiente es Normal (w:next), como Word.
        e.newParagraph()
        assertEquals("Normal", e.currentStyleWordName())
        // Volver a Normal quita el w:pStyle.
        e.at(0, 0)
        e.applyStyle("Normal")
        assertEquals("<w:p><w:r><w:t>Introducción</w:t></w:r></w:p><w:p/>", e.body())
    }

    @Test
    fun siElDocumentoYaTieneElEstiloSeUsaElSuyo() {
        val styles = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n<w:styles xmlns:w=\"$w\">" +
            "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style>" +
            "<w:style w:type=\"paragraph\" w:styleId=\"Heading1\"><w:name w:val=\"heading 1\"/><w:basedOn w:val=\"Normal\"/>" +
            "<w:rPr><w:sz w:val=\"40\"/></w:rPr></w:style></w:styles>"
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n<w:document xmlns:w=\"$w\"><w:body><w:p><w:r><w:t>Hola</w:t></w:r></w:p></w:body></w:document>"
        val bytes = DocxDePrueba.minimo(
            documento = xml,
            extra = listOf(
                "word/_rels/document.xml.rels" to ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>").encodeToByteArray(),
                "word/styles.xml" to styles.encodeToByteArray(),
            ),
        )
        val e = DocxEditor(DocxDocument.open(bytes), PruebaFuentes.catalogo)
        e.applyStyle("heading 1")
        assertEquals("<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr><w:r><w:t>Hola</w:t></w:r></w:p>", e.document.mainDocument!!.root.toXmlString().substringAfter("<w:body>").substringBefore("</w:body>"))
        assertEquals(styles, e.part("/word/styles.xml"))
        assertEquals(20f, e.paragraphs[0].markProps.sizePt)
    }

    @Test
    fun vinetasCreanNumberingXmlYElEstiloDeLista() {
        val e = editor("<w:p><w:r><w:t>Uno</w:t></w:r></w:p><w:p><w:r><w:t>Dos</w:t></w:r></w:p>")
        e.range(0, 0, 1, 3)
        assertTrue(e.toggleList(bullet = true))
        assertEquals(listOf("•", "•"), e.labels())
        assertTrue(e.isList(bullet = true))
        assertFalse(e.isList(bullet = false))
        assertTrue("<w:pStyle w:val=\"Listaconvietas\"/>" in e.body())
        val numbering = e.part("/word/numbering.xml")
        assertTrue(
            "<w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/><w:numFmt w:val=\"bullet\"/><w:lvlText w:val=\"\"/><w:lvlJc w:val=\"left\"/>" +
                "<w:pPr><w:spacing w:before=\"0\" w:after=\"80\" w:line=\"276\" w:lineRule=\"auto\"/><w:ind w:left=\"709\" w:hanging=\"352\"/></w:pPr>" +
                "<w:rPr><w:rFonts w:ascii=\"Symbol\" w:hAnsi=\"Symbol\" w:hint=\"default\"/></w:rPr></w:lvl>" in numbering,
            numbering,
        )
        assertTrue("<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>" in numbering)
        assertTrue("<w:numPr><w:numId w:val=\"1\"/></w:numPr>" in e.part("/word/styles.xml"))
        assertTrue("PartName=\"/word/numbering.xml\"" in e.part("/[Content_Types].xml"))
        assertTrue("Target=\"numbering.xml\"" in e.part("/word/_rels/document.xml.rels"))
        // Número a 0,63 cm y texto a 1,25 cm (especificación, "Lista numerada").
        val props = e.paragraphs[0].props
        assertEquals(1.25f, cm(props.indentLeft), 0.01f)
        assertEquals(0.63f, cm(props.indentLeft + props.indentFirstLine), 0.01f)
        // Volver a pulsar Viñetas la quita y el párrafo vuelve a Normal.
        assertTrue(e.toggleList(bullet = true))
        assertEquals("<w:p><w:r><w:t>Uno</w:t></w:r></w:p><w:p><w:r><w:t>Dos</w:t></w:r></w:p>", e.body())
        assertEquals(listOf(null, null), e.labels())
    }

    @Test
    fun cursorEnElementoDeListaVacioVaDondeEmpiezaElTexto() {
        // RF-010 (revisión de la 0.22.0): en un elemento vacío el cursor no va a la izquierda del
        // número o la viñeta, sino donde se va a escribir, con su sangría (como Word).
        for (bullet in listOf(false, true)) {
            val e = blank()
            e.type("Uno")
            e.toggleList(bullet = bullet)
            e.newParagraph()
            val lines = e.caretPages[0].items.filterIsInstance<com.procesadortexto.shared.layout.CaretLine>()
            val first = lines.first { it.paragraph == 0 }
            val empty = lines.first { it.paragraph == 1 }
            assertEquals(first.xs[0], empty.xs[0], 0.01f, "viñetas=$bullet")
        }
    }

    @Test
    fun listaNumeradaConNivelesYTab() {
        val e = blank()
        e.type("Uno\nDos\nTres")
        e.range(0, 0, 2, 4)
        e.toggleList(bullet = false)
        assertEquals(listOf("1.", "2.", "3."), e.labels())
        // Tab al principio de un elemento: baja un nivel (w:ilvl directo), como Word.
        e.at(1, 0)
        assertTrue(e.tab(shift = false))
        assertEquals(listOf("1.", "a.", "2."), e.labels())
        assertTrue("<w:numPr><w:ilvl w:val=\"1\"/><w:numId w:val=\"1\"/></w:numPr>" in e.body())
        assertEquals(2.5f, cm(e.paragraphs[1].props.indentLeft), 0.01f)
        e.at(1, 0)
        e.tab(shift = false)
        assertEquals("i.", e.labels()[1])
        e.at(1, 0)
        e.tab(shift = true)
        e.tab(shift = true)
        assertEquals(listOf("1.", "2.", "3."), e.labels())
        // Tab en medio del texto escribe una tabulación.
        e.at(0, 2)
        e.tab(shift = false)
        assertEquals("Un\to", e.source(0).text)
        // Aumentar sangría en una lista también cambia de nivel.
        e.at(2, 0)
        e.indent(true)
        assertEquals(1, e.paragraphs[2].props.listLevel)
    }

    @Test
    fun cambiarDeVinetasANumerosConservaElNivel() {
        val e = blank()
        e.type("Uno\nDos")
        e.range(0, 0, 1, 3)
        e.toggleList(bullet = true)
        e.at(1, 0)
        e.tab(shift = false)
        assertEquals(listOf("•", "o"), e.labels())
        e.range(0, 0, 1, 3)
        e.toggleList(bullet = false)
        assertEquals(listOf("1.", "a."), e.labels())
    }

    @Test
    fun introEnUnElementoVacioTerminaLaLista() {
        val e = blank()
        e.type("Uno")
        e.toggleList(bullet = false)
        e.newParagraph()
        assertEquals(listOf("1.", "2."), e.labels())
        e.tab(shift = false)
        assertEquals("a.", e.labels()[1])
        // Vacío en el nivel 2: sube al nivel 1; vacío en el nivel 1: termina la lista.
        e.newParagraph()
        assertEquals("2.", e.labels()[1])
        e.newParagraph()
        assertNull(e.labels()[1])
        assertEquals(2, e.paragraphs.size)
        assertEquals("Normal", e.currentStyleWordName())
    }

    @Test
    fun retrocesoAlPrincipioQuitaElNumero() {
        val e = blank()
        e.type("Uno\nDos")
        e.range(0, 0, 1, 3)
        e.toggleList(bullet = false)
        e.at(1, 0)
        assertTrue(e.backspace())
        assertEquals(listOf("1.", null), e.labels())
        assertEquals("Dos", e.source(1).text)
    }

    @Test
    fun deshacerQuitaLaLista() {
        val e = blank()
        e.type("Uno")
        val before = e.body()
        e.toggleList(bullet = true)
        assertTrue(e.undo())
        assertEquals(before, e.body())
        assertEquals(listOf<String?>(null), e.labels())
        assertTrue(e.redo())
        assertEquals(listOf<String?>("•"), e.labels())
    }

    @Test
    fun quitarUnaListaQueVieneDeOtroEstiloEscribeNumId0() {
        val e = blank()
        e.type("Uno")
        e.toggleList(bullet = false)
        // Un título numerado de Word: estilo con numPr que no es de lista.
        val styles = e.document.pkg.part("/word/styles.xml")!!.xml!!.root
        val heading = styles.childElements.first { it.attributes.any { a -> a.value == "Listaconnmeros" } }
        heading.childElements.first { it.localName == "name" }.setAttribute("w:val", "Numbered heading")
        e.removeList()
        assertTrue("<w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"0\"/></w:numPr>" in e.body(), e.body())
        assertNull(e.labels()[0])
    }

    @Test
    fun laSangriaDelNivel2SoloAfectaAlNivel2() {
        val changed = Defaults.ESTILOS.replace(
            "\"posicionNumero\": 1.88, \"posicionTexto\": 2.5,",
            "\"posicionNumero\": 3, \"posicionTexto\": 4,",
        )
        val config = StylesConfig.parse(Json.parse(changed))
        assertEquals(4f, config.numbered[1].textCm)
        val a = blank()
        val b = blank(config)
        for (e in listOf(a, b)) {
            e.type("Uno\nDos\nTres")
            e.range(0, 0, 2, 4)
            e.toggleList(bullet = false)
            e.at(1, 0)
            e.tab(shift = false)
        }
        assertEquals(cm(a.paragraphs[0].props.indentLeft), cm(b.paragraphs[0].props.indentLeft), 0.001f)
        assertEquals(cm(a.paragraphs[2].props.indentLeft), cm(b.paragraphs[2].props.indentLeft), 0.001f)
        assertEquals(2.5f, cm(a.paragraphs[1].props.indentLeft), 0.01f)
        assertEquals(4f, cm(b.paragraphs[1].props.indentLeft), 0.01f)
        assertEquals(3f, cm(b.paragraphs[1].props.indentLeft + b.paragraphs[1].props.indentFirstLine), 0.01f)
    }

    @Test
    fun estilosJsonSeLeeYAvisaDeErrores() {
        val c = StylesConfig.DEFAULT
        assertEquals(10, c.styles.size)
        assertEquals("Esquema numerado", c.styles[9].name)
        assertEquals("Título 1", c.byWordName("heading 1")!!.name)
        assertEquals("5A5A5A", c.byWordName("Subtitle")!!.color)
        assertEquals(listOf("1.", "a.", "i."), c.numbered.take(3).map { it.pattern })
        assertEquals(0.63f, c.numbered[0].numberCm)
        assertFailsWith<ConfigException> {
            StylesConfig.parse(Json.parse(Defaults.ESTILOS.replace("\"numero\": \"1.\"", "\"numero\": \"x\"")))
        }
        // Un "word" desconocido es un estilo propio (RF-062); repetido, no vale.
        assertEquals("Cita rara", StylesConfig.parse(Json.parse(Defaults.ESTILOS.replace("\"word\": \"Quote\"", "\"word\": \"Cita rara\""))).styles[6].wordName)
        assertFailsWith<ConfigException> {
            StylesConfig.parse(Json.parse(Defaults.ESTILOS.replace("\"word\": \"Quote\"", "\"word\": \"heading 1\"")))
        }
        assertEquals("lowerRoman" to "(%3)", StyleDefinitions.numberFormat("(i)", 2))
        assertEquals("upperLetter" to "%1)", StyleDefinitions.numberFormat("A)", 0))
    }

    @Test
    fun guardarSoloCambiaLasPartesTocadasYSeVuelveAAbrir() {
        val original = DocxDePrueba.minimo()
        val e = DocxEditor(DocxDocument.open(original), PruebaFuentes.catalogo)
        e.toggleList(bullet = false)
        e.applyStyle("Quote")
        e.toggleList(bullet = false)
        val saved = e.document.save()
        val report = RoundTripCheck.compare(original, saved)
        val allowed = e.touchedParts
        assertTrue("word/document.xml" in allowed && "word/numbering.xml" in allowed && "word/styles.xml" in allowed, allowed.toString())
        val unexpected = report.differences.filter { d -> allowed.none { d == "La parte $it ha cambiado" || d == "Parte nueva inesperada: $it" } }
        assertEquals(emptyList(), unexpected)
        // Al volver a abrirlo, la lista sigue ahí.
        val model = DocxModelReader.read(DocxDocument.open(saved))
        assertEquals("1.", (model.blocks[0] as Paragraph).listLabel?.text)
    }

    @Test
    fun esquemaNumeradoEnCadena() {
        val e = blank()
        e.type("Uno\nUno.uno\nUno.uno.uno\nDos")
        e.range(0, 0, 3, 3)
        assertTrue(e.applyStyle("Esquema numerado"))
        e.at(1, 0)
        e.tab(shift = false)
        e.at(2, 0)
        e.tab(shift = false)
        e.tab(shift = false)
        assertEquals(listOf("1.", "1.1.", "1.1.1.", "2."), e.labels())
        assertTrue(e.isList(bullet = false))
        val numbering = e.part("/word/numbering.xml")
        assertTrue("<w:lvlText w:val=\"%1.%2.%3.\"/>" in numbering, numbering)
        val styles = e.part("/word/styles.xml")
        assertTrue("w:styleId=\"Esquemanumerado\"><w:name w:val=\"Esquema numerado\"/>" in styles, styles)
        assertEquals("Esquema numerado", e.currentStyleWordName())
        // Quitar la lista devuelve el párrafo a Normal.
        e.at(3, 0)
        e.toggleList(bullet = false)
        assertNull(e.labels()[3])
        assertEquals("Normal", e.currentStyleWordName())
    }

    @Test
    fun dosEstilosDeListaNoSeMezclan() {
        @Suppress("UNCHECKED_CAST")
        val json = Json.parse(Defaults.ESTILOS) as MutableMap<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val lists = (json["listasNumeradas"] as List<Map<String, Any?>>)
        @Suppress("UNCHECKED_CAST")
        val letras = mapOf(
            "nombre" to "Letras",
            "niveles" to (lists[0]["niveles"] as List<Map<String, Any?>>).map { it + ("numero" to "A)") },
        )
        json["listasNumeradas"] = lists + letras
        val config = StylesConfig.parse(json)
        assertEquals(listOf("Lista numerada", "Esquema numerado", "Letras"), config.numberedLists.map { it.name })
        assertEquals("Letras", config.styles[10].name)
        val e = blank(config)
        e.type("Uno\nDos\nOtro\nTres")
        e.range(0, 0, 1, 3)
        e.toggleList(bullet = false)
        e.at(2, 0)
        e.applyStyle("Letras")
        e.at(3, 0)
        e.toggleList(bullet = false)
        assertEquals(listOf("1.", "2.", "A)", "3."), e.labels())
    }

    @Test
    fun formatosDeNumero() {
        assertEquals("decimal" to "%1.%2.", StyleDefinitions.numberFormat("1.1.", 1))
        assertEquals("lowerLetter" to "%1.%2", StyleDefinitions.numberFormat("1.a", 1))
        assertEquals("lowerLetter" to "%1-%2", StyleDefinitions.numberFormat("%1-%2", 1, 'a'))
        assertFailsWith<ConfigException> {
            StylesConfig.parse(Json.parse(Defaults.ESTILOS.replace("\"numero\": \"1.1.\"", "\"numero\": \"1.1.1.\"")))
        }
        // El formato anterior ("listaNumerada", una sola lista) sigue valiendo.
        val viejo = Defaults.ESTILOS.substringBefore("\"listasNumeradas\"") + "\"listaNumerada\": " +
            Defaults.ESTILOS.substringAfter("\"niveles\": ").substringBefore("]") + "],\n" +
            Defaults.ESTILOS.substring(Defaults.ESTILOS.indexOf("\"listaVinetas\""))
        val c = StylesConfig.parse(Json.parse(viejo))
        assertEquals(1, c.numberedLists.size)
        assertEquals("1.", c.numbered[0].pattern)
    }
}
