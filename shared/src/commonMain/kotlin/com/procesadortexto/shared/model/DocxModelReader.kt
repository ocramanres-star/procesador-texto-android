package com.procesadortexto.shared.model

import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.opc.OpcRelationship
import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.fonts.FontGenericFamily
import com.procesadortexto.shared.math.MText
import com.procesadortexto.shared.math.MathEquation
import com.procesadortexto.shared.math.OmmlReader
import com.procesadortexto.shared.model.Ooxml.attr
import com.procesadortexto.shared.model.Ooxml.child
import com.procesadortexto.shared.model.Ooxml.children
import com.procesadortexto.shared.model.Ooxml.flag
import com.procesadortexto.shared.model.Ooxml.textContent
import com.procesadortexto.shared.model.Ooxml.value

/**
 * Convierte un .docx abierto en el [DocumentModel] que se dibuja (Fase 2).
 *
 * Solo lee: no toca el árbol XML, así que abrir y guardar sigue sin perder nada
 * (DOCX-001). Lo que todavía no sabe dibujar se cuenta en [DocumentModel.notices].
 */
class DocxModelReader private constructor(private val doc: DocxDocument) {
    private val mainName = doc.mainPart.name
    private val mainRelationships: Map<String, OpcRelationship> =
        doc.pkg.relationships(mainName).associateBy { it.id }

    /** Relaciones de la parte que se está leyendo (el documento o un encabezado o pie). */
    private var relationships: Map<String, OpcRelationship> = mainRelationships

    /** Parte del encabezado o pie que se está leyendo, o null en el cuerpo (RF-033). */
    private var story: String? = null

    /** Encabezados y pies ya leídos, por nombre de parte. */
    private val storyCache = HashMap<String, HeaderFooter?>()

    /** Encabezados y pies vigentes: una sección sin referencia de un tipo hereda el de la anterior (como Word). */
    private var currentHeaders = HeaderFooterSet()
    private var currentFooters = HeaderFooterSet()
    private val evenAndOddHeaders: Boolean

    private val styles: StyleSheet
    private val numbering: Numbering
    private val fontFamilies: Map<String, FontGenericFamily>

    private val defaultTabStop: Float
    private val compatibilityMode: Int

    private var footnoteCounter = 0
    private var endnoteCounter = 0
    private var anchoredDrawings = 0
    private var vmlObjects = 0
    private var equations = 0
    private var paragraphCounter = 0

    /** Formas de dibujo (DOCX-013), con los colores del tema. */
    private val shapeReader by lazy { ShapeReader(partByRelType("/theme")) }

    /** Color del texto de la forma que se está leyendo (wps:style/a:fontRef), para el texto sin color propio. */
    private var shapeTextColor: Long? = null

    /** Texto visible del párrafo que se está leyendo y de qué elementos sale (para editar). */
    private class SourceBuilder {
        val pieces = ArrayList<TextPiece>()
        val text = StringBuilder()

        fun add(s: String, node: XmlElement, kind: PieceKind) {
            if (s.isEmpty()) return
            pieces += TextPiece(text.length, s.length, node, kind)
            text.append(s)
        }
    }

    init {
        val theme = partByRelType("/theme")?.let { readTheme(it) } ?: ThemeFonts()
        styles = StyleSheet(partByRelType("/styles"), theme)
        numbering = Numbering(partByRelType("/numbering"))
        numbering.styleNumIds = { styleId -> styles.style(styleId)?.pPr?.child("numPr")?.child("numId")?.value }
        fontFamilies = partByRelType("/fontTable")?.children("font")?.associate { f ->
            (f.attr("name") ?: "").lowercase() to when (f.child("family")?.value) {
                "roman" -> FontGenericFamily.SERIF
                "swiss" -> FontGenericFamily.SANS
                "modern" -> FontGenericFamily.MONO
                else -> FontGenericFamily.UNKNOWN
            }
        }.orEmpty()
        val settings = partByRelType("/settings")
        defaultTabStop = Ooxml.twips(settings?.child("defaultTabStop")?.value) ?: 36f
        evenAndOddHeaders = settings?.child("evenAndOddHeaders")?.flag() == true
        compatibilityMode = settings?.child("compat")?.children("compatSetting")
            ?.firstOrNull { it.attr("name") == "compatibilityMode" }?.value?.toIntOrNull() ?: 12
    }

    private fun partByRelType(suffix: String): XmlElement? {
        val rel = mainRelationships.values.firstOrNull { it.type.endsWith(suffix) && !it.isExternal } ?: return null
        return rel.targetPartName?.let { doc.pkg.part(it)?.xml?.root }
    }

    private fun readTheme(root: XmlElement): ThemeFonts {
        val scheme = root.child("themeElements")?.child("fontScheme")
        val major = scheme?.child("majorFont")?.child("latin")?.attr("typeface")
        val minor = scheme?.child("minorFont")?.child("latin")?.attr("typeface")
        return ThemeFonts(major?.takeIf { it.isNotEmpty() } ?: "Calibri Light", minor?.takeIf { it.isNotEmpty() } ?: "Calibri")
    }

    private fun read(): DocumentModel {
        val body = doc.mainDocument?.root?.child("body")
            ?: return DocumentModel(emptyList(), SectionSetup(), listOf("No se ha podido leer el texto del documento."))
        val blocks = readBlocks(body, TableContext.NONE)
        val finalSection = body.child("sectPr")?.let { section(it) } ?: SectionSetup()
        val footnotes = readNotes("footnote", footnotesPartName, footnoteNumbers)
        val endnotes = readNotes("endnote", endnotesPartName, endnoteNumbers)
        val notices = buildList {
            if (anchoredDrawings > 0) add("Hay $anchoredDrawings gráfico(s), SmartArt u objeto(s) de dibujo que todavía no se dibujan; se conservan al guardar.")
            if (vmlObjects > 0) add("Hay $vmlObjects objeto(s) antiguo(s) (VML) que todavía no se dibujan.")
        }
        return DocumentModel(blocks, finalSection, notices, defaultTabStop, fontFamilies, compatibilityMode, evenAndOddHeaders, footnotes, endnotes)
    }

    /** Parte de las notas al pie (footnotes.xml), o null. */
    private val footnotesPartName: String? by lazy {
        mainRelationships.values.firstOrNull { it.type.endsWith("/footnotes") && !it.isExternal }?.targetPartName
    }

    /** Parte de las notas al final (endnotes.xml), o null. */
    private val endnotesPartName: String? by lazy {
        mainRelationships.values.firstOrNull { it.type.endsWith("/endnotes") && !it.isExternal }?.targetPartName
    }

    /** Número de cada nota (al pie o al final): el orden de su referencia en el documento (RF-038, como Word). */
    private fun noteNumbers(tag: String): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        fun visit(e: XmlElement) {
            if (e.localName == "${tag}Reference" && e.attr("customMarkFollows") == null) e.attr("id")?.let { if (it !in out) out[it] = out.size + 1 }
            e.childElements.forEach(::visit)
        }
        doc.mainDocument?.root?.let(::visit)
        return out
    }

    private val footnoteNumbers: Map<String, Int> by lazy { noteNumbers("footnote") }
    private val endnoteNumbers: Map<String, Int> by lazy { noteNumbers("endnote") }

    /** Formato de número de las notas al final: w:endnotePr/w:numFmt de la sección o settings.xml; Word usa i, ii, iii. */
    private val endnoteFormat: String by lazy {
        val fromSection = doc.mainDocument?.root?.child("body")?.child("sectPr")?.child("endnotePr")?.child("numFmt")?.attr("val")
        fromSection ?: partByRelType("/settings")?.child("endnotePr")?.child("numFmt")?.attr("val") ?: "lowerRoman"
    }

    /** Número de la nota que contiene [node] (para w:footnoteRef o w:endnoteRef), o null. */
    private fun noteNumberAt(node: XmlElement, tag: String): Int? {
        var e: XmlElement? = node
        while (e != null && e.localName != tag) e = e.parent
        return e?.attr("id")?.let { (if (tag == "endnote") endnoteNumbers else footnoteNumbers)[it] }
    }

    /**
     * Notas al pie o al final con referencia en el texto (RF-038, DOCX-011): su contenido, en el
     * orden de su parte. Las de separación (w:type) no se leen como texto.
     */
    private fun readNotes(tag: String, partName: String?, numbers: Map<String, Int>): NotesStory? {
        partName ?: return null
        val root = doc.pkg.part(partName)?.xml?.root ?: return null
        val savedRels = relationships
        relationships = doc.pkg.relationships(partName).associateBy { it.id }
        story = partName
        paragraphCounter = 0
        try {
            val notes = LinkedHashMap<String, List<Block>>()
            for (f in root.children(tag)) {
                val type = f.attr("type")
                if (type != null && type != "normal") continue
                val id = f.attr("id") ?: continue
                if (id !in numbers) continue
                notes[id] = readBlocks(f, TableContext.NONE)
            }
            // Al final, en el orden de sus llamadas (como Word), no en el de la parte.
            val ordered = if (tag == "endnote") LinkedHashMap(notes.entries.sortedBy { numbers[it.key] ?: 0 }.associate { it.key to it.value }) else notes
            return NotesStory(partName, ordered)
        } finally {
            relationships = savedRels
            story = null
        }
    }

    private enum class TableContext { NONE, IN_TABLE }

    private class TableStyleInfo(val pPr: List<XmlElement>, val rPr: List<XmlElement>)

    private fun readBlocks(container: XmlElement, ctx: TableContext, tableStyle: TableStyleInfo? = null): List<Block> {
        val out = ArrayList<Block>()
        fun visit(e: XmlElement) {
            when (e.localName) {
                "p" -> out += paragraph(e, tableStyle)
                "tbl" -> out += table(e)
                "sdt" -> e.child("sdtContent")?.childElements?.forEach(::visit)
                "customXml", "ins", "moveTo" -> e.childElements.forEach(::visit)
                "AlternateContent" -> (e.child("Choice") ?: e.child("Fallback"))?.childElements?.forEach(::visit)
            }
        }
        container.childElements.forEach(::visit)
        return out
    }

    // ---------------------------------------------------------------- Párrafos

    private fun paragraph(p: XmlElement, tableStyle: TableStyleInfo?): Paragraph {
        // El número se toma antes de leer el contenido: los párrafos de un cuadro de texto anclado
        // aquí (título de una imagen flotante) van justo detrás de este.
        val index = paragraphCounter++
        val pPr = p.child("pPr")
        val styleId = pPr?.child("pStyle")?.value ?: styles.defaultParagraphStyleId
        val chain = styles.chain(styleId)
        val isDefaultStyle = styleId == styles.defaultParagraphStyleId

        // Propiedades de párrafo: por omisión → (tabla) → estilo → numeración → directas.
        var props = styles.baseParagraphProps()
        // [SUP-F5] Peculiaridad de Word: el formato de párrafo del estilo de tabla gana
        // al del estilo Normal, pero no a otros estilos de párrafo.
        if (!isDefaultStyle) tableStyle?.pPr?.forEach { props = styles.applyParagraphProps(props, it) }
        for (s in chain) props = styles.applyParagraphProps(props, s.pPr)
        if (isDefaultStyle) tableStyle?.pPr?.forEach { props = styles.applyParagraphProps(props, it) }

        // Lista: numPr directo o heredado del estilo.
        var numId: String? = null
        var ilvl = 0
        for (s in chain) s.pPr?.child("numPr")?.let { n ->
            n.child("numId")?.value?.let { numId = it }
            n.child("ilvl")?.value?.toIntOrNull()?.let { ilvl = it }
        }
        pPr?.child("numPr")?.let { n ->
            n.child("numId")?.value?.let { numId = it }
            n.child("ilvl")?.value?.toIntOrNull()?.let { ilvl = it }
        }
        val level = numId?.let { numbering.level(it, ilvl) }
        if (level != null) props = styles.applyParagraphProps(props, level.pPr)
        props = styles.applyParagraphProps(props, pPr).copy(styleId = styleId, listNumId = numId?.takeIf { level != null }, listLevel = ilvl, listBullet = level?.format == "bullet")
        // Con sangría francesa, Word también usa la sangría izquierda como tabulación (ver maquetador).

        // Formato de texto heredado del párrafo.
        var paragraphRun = styles.baseRunProps()
        tableStyle?.rPr?.forEach { paragraphRun = styles.applyRunProps(paragraphRun, it) }
        for (s in chain) paragraphRun = styles.applyRunProps(paragraphRun, s.rPr)

        val markProps = styles.applyRunProps(paragraphRun, pPr?.child("rPr"))
        val label = if (level != null) {
            numbering.nextLabel(numId!!, ilvl)?.let { text ->
                // El número usa el formato de la marca de párrafo más el del nivel.
                ListLabel(text, styles.applyRunProps(markProps.copy(underline = Underline.NONE), level.rPr), level.suffix)
            }
        } else {
            null
        }

        val inlines = ArrayList<Inline>()
        val fieldState = FieldState()
        val src = SourceBuilder()
        collectInlines(p, paragraphRun, inlines, fieldState, src)

        // Una ecuación sola en su párrafo se presenta en su propia línea, centrada, como en Word.
        inlines.singleOrNull()?.let { only -> if (only is EquationInline && !only.equation.display) inlines[0] = EquationInline(only.equation.copy(display = true), only.props) }
        val sectionEnd = pPr?.child("sectPr")?.let { section(it) }
        val source = ParagraphSource(p, index, src.pieces, src.text.toString(), story)
        return Paragraph(props, inlines, markProps, label, sectionEnd, source)
    }

    /** Un campo complejo abierto (w:fldChar begin … end). */
    private class Field {
        /** Estamos en la parte de instrucción (antes de separate). */
        var instruction = true
        val instr = StringBuilder()
        /** Campo de número de página de un encabezado o pie: su resultado guardado no se muestra. */
        var page: PageField? = null
    }

    /** Estado de los campos complejos (w:fldChar): se muestra el resultado, no la instrucción. */
    private class FieldState {
        val stack = ArrayList<Field>()
        val inInstruction: Boolean get() = stack.any { it.instruction || it.page != null }
    }

    /** PAGE, NUMPAGES o SECTIONPAGES (con sus modificadores \\* …), solo en encabezados y pies (RF-033). */
    private fun pageFieldOf(instr: String?): PageField? {
        if (story == null || instr == null) return null
        return when (instr.trim().substringBefore(' ').uppercase()) {
            "PAGE" -> PageField.PAGE
            "NUMPAGES" -> PageField.NUMPAGES
            "SECTIONPAGES" -> PageField.SECTIONPAGES
            else -> null
        }
    }

    private fun collectInlines(container: XmlElement, paragraphRun: RunProps, out: MutableList<Inline>, fields: FieldState, src: SourceBuilder) {
        for (e in container.childElements) {
            when (e.localName) {
                "r" -> run(e, paragraphRun, out, fields, src)
                "fldSimple" -> {
                    val kind = pageFieldOf(e.attr("instr"))
                    if (kind == null || fields.inInstruction) {
                        collectInlines(e, paragraphRun, out, fields, src)
                    } else {
                        val first = e.childElements.firstOrNull { it.localName == "r" }
                        out += TextRun(PAGE_FIELD_TEXT, first?.let { runProps(it, paragraphRun) } ?: paragraphRun, kind)
                        src.add(PAGE_FIELD_TEXT, e, PieceKind.PROTECTED)
                    }
                }
                "hyperlink", "smartTag", "customXml", "ins", "moveTo", "dir", "bdo" ->
                    collectInlines(e, paragraphRun, out, fields, src)
                "sdt" -> e.child("sdtContent")?.let { collectInlines(it, paragraphRun, out, fields, src) }
                "AlternateContent" -> (e.child("Choice") ?: e.child("Fallback"))?.let { collectInlines(it, paragraphRun, out, fields, src) }
                "oMath", "oMathPara" -> equation(e, paragraphRun, out, src)
                // del, moveFrom: texto borrado con control de cambios; se muestra el resultado final (DOCX-010).
            }
        }
    }

    /** Ecuación (m:oMath o m:oMathPara, DOCX-014): un solo elemento que se edita con el editor de ecuaciones (RF-019). */
    private fun equation(e: XmlElement, paragraphRun: RunProps, out: MutableList<Inline>, src: SourceBuilder) {
        equations++
        val eq = runCatching { OmmlReader.equation(e) }.getOrElse { MathEquation(listOf(MText(e.descendantsAndSelf().filter { it.localName == "t" }.joinToString("") { it.textContent }))) }
        // Tamaño y color: los de la primera m:r con w:rPr (Word los escribe en cada una).
        val wrPr = e.descendantsAndSelf().firstOrNull { it.localName == "r" }?.childElements?.firstOrNull { it.localName == "rPr" && it.namespaceUri?.contains("wordprocessingml") == true }
        out += EquationInline(eq, styles.applyRunProps(paragraphRun, wrPr))
        src.add(EQUATION_MARK, e, PieceKind.ATOM)
    }

    /** Formato efectivo de un w:r dentro de un párrafo con el formato heredado [paragraphRun]. */
    private fun runProps(r: XmlElement, paragraphRun: RunProps): RunProps {
        val rPr = r.child("rPr")
        var props = paragraphRun
        rPr?.child("rStyle")?.value?.let { id -> for (s in styles.chain(id)) props = styles.applyRunProps(props, s.rPr) }
        val result = styles.applyRunProps(props, rPr)
        return shapeTextColor?.takeIf { result.color == null }?.let { result.copy(color = it) } ?: result
    }

    private fun run(r: XmlElement, paragraphRun: RunProps, out: MutableList<Inline>, fields: FieldState, src: SourceBuilder) {
        val props = runProps(r, paragraphRun)
        if (props.hidden) return

        fun noteMark(number: String, node: XmlElement, kind: PieceKind) {
            if (fields.inInstruction) return
            out += TextRun(number, props, single = true)
            src.add(NOTE_MARK, node, kind)
        }

        fun text(s: String, node: XmlElement, kind: PieceKind) {
            if (fields.inInstruction || s.isEmpty()) return
            val last = out.lastOrNull()
            if (last is TextRun && last.pageField == null && !last.single && last.props == props) out[out.size - 1] = TextRun(last.text + s, props) else out += TextRun(s, props)
            src.add(s, node, kind)
        }

        for (c in r.childElements) {
            when (c.localName) {
                "t" -> text(c.textContent, c, PieceKind.TEXT)
                "tab", "ptab" -> if (!fields.inInstruction) {
                    out += TabChar(props)
                    src.add("\t", c, PieceKind.ATOM)
                }
                "br" -> if (!fields.inInstruction) {
                    out += when (c.attr("type")) {
                        "page" -> PageBreak(props)
                        "column" -> ColumnBreak(props)
                        else -> LineBreak(props)
                    }
                    src.add("\n", c, PieceKind.ATOM)
                }
                "cr" -> if (!fields.inInstruction) {
                    out += LineBreak(props)
                    src.add("\n", c, PieceKind.ATOM)
                }
                "noBreakHyphen" -> text("‑", c, PieceKind.ATOM)
                "sym" -> c.attr("char")?.toIntOrNull(16)?.let { code ->
                    text(Numbering.bulletText(code.toChar().toString()), c, PieceKind.ATOM)
                }
                "instrText" -> fields.stack.lastOrNull()?.let { if (it.instruction) it.instr.append(c.textContent) }
                "fldChar" -> when (c.attr("fldCharType")) {
                    "begin" -> fields.stack += Field()
                    "separate", "end" -> fields.stack.lastOrNull()?.let { f ->
                        if (f.instruction) {
                            f.instruction = false
                            val outer = fields.stack.dropLast(1).any { it.instruction || it.page != null }
                            val kind = if (outer) null else pageFieldOf(f.instr.toString())
                            if (kind != null) {
                                f.page = kind
                                out += TextRun(PAGE_FIELD_TEXT, props, kind)
                            }
                        }
                        if (c.attr("fldCharType") == "end") {
                            // El campo ocupa una posición, en su w:fldChar end: lo que se escriba detrás queda fuera del campo.
                            if (f.page != null) src.add(PAGE_FIELD_TEXT, c, PieceKind.PROTECTED)
                            fields.stack.removeLast()
                        }
                    }
                }
                // Llamada de nota al pie (RF-038): ocupa una posición, tenga las cifras que tenga, y se
                // puede borrar como un carácter (su nota se va con ella).
                "footnoteReference" -> if (c.attr("customMarkFollows") == null) {
                    footnoteCounter++
                    noteMark((c.attr("id")?.let { footnoteNumbers[it] } ?: footnoteCounter).toString(), c, PieceKind.ATOM)
                }
                // Número de la nota dentro de su texto (RF-038).
                "footnoteRef" -> noteNumberAt(c, "footnote")?.let { noteMark(it.toString(), c, PieceKind.PROTECTED) }
                // Notas al final (RF-038): igual, con su numeración (i, ii, iii por omisión).
                "endnoteReference" -> if (c.attr("customMarkFollows") == null) {
                    endnoteCounter++
                    noteMark(Numbering.format(c.attr("id")?.let { endnoteNumbers[it] } ?: endnoteCounter, endnoteFormat), c, PieceKind.ATOM)
                }
                "endnoteRef" -> noteNumberAt(c, "endnote")?.let { noteMark(Numbering.format(it, endnoteFormat), c, PieceKind.PROTECTED) }
                "drawing" -> if (drawing(c, props, out)) src.add("\uFFFC", c, PieceKind.ATOM)
                "pict", "object" -> vmlObjects++
                "AlternateContent" -> {
                    val choice = c.child("Choice")
                    val drawing = choice?.child("drawing")
                    if (drawing != null) {
                        if (drawing(drawing, props, out)) src.add("\uFFFC", c, PieceKind.ATOM)
                    } else if (c.child("Fallback")?.child("pict") != null) {
                        vmlObjects++
                    }
                }
            }
        }
    }

    /** Devuelve true si ha añadido una imagen o una forma (en línea o flotante). */
    private fun drawing(d: XmlElement, props: RunProps, out: MutableList<Inline>): Boolean {
        val inline = d.child("inline")
        if (inline == null) {
            val anchor = d.child("anchor") ?: return false
            return anchor(anchor, props, out).also { if (!it) anchoredDrawings++ }
        }
        if (!isSupportedDrawing(inline)) {
            anchoredDrawings++
            return false
        }
        val extent = inline.child("extent")
        val width = Ooxml.emu(extent?.attr("cx")) ?: return false
        val height = Ooxml.emu(extent?.attr("cy")) ?: return false
        val description = inline.child("docPr")?.attr("descr") ?: ""
        // Formas en línea (DOCX-013): se dibujan; su texto, de momento, no (se conserva en el XML).
        val content = drawingContent(inline, withText = false)
        val data = if (content.shapes.isNotEmpty() && content.pictureRect == null) null else pictureData(inline)
        out += InlineImage(width, height, data, props, description, crop(inline), border(inline), content.shapes)
        return true
    }

    /** Imagen (pic:pic), forma (wps:wsp) o grupo (wpg:wgp); los gráficos, SmartArt y lienzos todavía no. */
    private fun isSupportedDrawing(frame: XmlElement): Boolean {
        val data = frame.child("graphic")?.child("graphicData") ?: return false
        return data.childElements.any { it.localName == "pic" || it.localName == "wsp" || it.localName == "wgp" }
    }

    private fun pictureData(frame: XmlElement): ByteArray? {
        val blip = frame.descendantsAndSelf().firstOrNull { it.localName == "blip" }
        val embed = blip?.attr("embed")
        return embed?.let { relationships[it] }?.takeIf { !it.isExternal }?.targetPartName?.let { name ->
            doc.pkg.part(name)?.takeIf { it.isReadable }?.let { part ->
                runCatching { part.originalContent }.getOrNull()
            }
        }
    }

    /** a:srcRect: lo recortado de cada lado, en milésimas de porcentaje. */
    private fun crop(frame: XmlElement): ImageCrop? {
        val r = frame.descendantsAndSelf().firstOrNull { it.localName == "srcRect" } ?: return null
        fun f(n: String) = (r.attr(n)?.toFloatOrNull() ?: 0f) / 100000f
        return ImageCrop(f("l"), f("t"), f("r"), f("b")).takeIf { !it.isEmpty }
    }

    /** Contorno de la imagen: a:ln de pic:spPr con relleno sólido (sin a:noFill). */
    private fun border(frame: XmlElement): ImageBorder? {
        val spPr = frame.descendantsAndSelf().firstOrNull { it.localName == "spPr" && it.parent?.localName == "pic" } ?: return null
        val ln = spPr.child("ln") ?: return null
        if (ln.child("noFill") != null) return null
        val fill = ln.child("solidFill") ?: return null
        val rgb = fill.child("srgbClr")?.attr("val")?.toLongOrNull(16) ?: when (fill.child("prstClr")?.attr("val")) {
            "black" -> 0x000000L
            "white" -> 0xFFFFFFL
            else -> 0x000000L
        }
        val width = Ooxml.emu(ln.attr("w")) ?: 0.75f
        return ImageBorder(width, 0xFF000000L or rgb, ln.child("prstDash")?.attr("val") ?: "solid", ln.attr("cmpd") ?: "sng")
    }

    /** Imagen, forma o grupo flotante (wp:anchor, DOCX-006, DOCX-013); los gráficos y SmartArt todavía no se dibujan. */
    private fun anchor(a: XmlElement, props: RunProps, out: MutableList<Inline>): Boolean {
        if (!isSupportedDrawing(a)) return false
        val extent = a.child("extent")
        val width = Ooxml.emu(extent?.attr("cx")) ?: return false
        val height = Ooxml.emu(extent?.attr("cy")) ?: return false
        val wrap = when {
            a.child("wrapSquare") != null -> ImageWrap.SQUARE
            a.child("wrapTight") != null || a.child("wrapThrough") != null -> ImageWrap.TIGHT
            a.child("wrapTopAndBottom") != null -> ImageWrap.TOP_AND_BOTTOM
            a.attr("behindDoc").let { it == "1" || it == "true" || it == "on" } -> ImageWrap.BEHIND
            else -> ImageWrap.IN_FRONT
        }
        val h = a.child("positionH")
        val v = a.child("positionV")
        fun dist(n: String) = Ooxml.emu(a.attr(n)) ?: 0f
        val content = drawingContent(a, withText = true)
        val data = if (content.shapes.isNotEmpty() && content.pictureRect == null) null else pictureData(a)
        out += FloatingImage(
            width, height, data, props, a.child("docPr")?.attr("descr") ?: "", crop(a), wrap,
            hRelative = h?.attr("relativeFrom") ?: "column",
            hAlign = h?.child("align")?.textContent?.trim(),
            hOffset = Ooxml.emu(h?.child("posOffset")?.textContent) ?: 0f,
            vRelative = v?.attr("relativeFrom") ?: "paragraph",
            vAlign = v?.child("align")?.textContent?.trim(),
            vOffset = Ooxml.emu(v?.child("posOffset")?.textContent) ?: 0f,
            distTop = dist("distT"), distBottom = dist("distB"), distLeft = dist("distL"), distRight = dist("distR"),
            wrapPolygon = (a.child("wrapTight") ?: a.child("wrapThrough"))?.child("wrapPolygon")?.let { poly ->
                poly.childElements.filter { it.localName == "start" || it.localName == "lineTo" }.mapNotNull { pt ->
                    val x = pt.attr("x")?.toFloatOrNull() ?: return@mapNotNull null
                    val y = pt.attr("y")?.toFloatOrNull() ?: return@mapNotNull null
                    x / 21600f to y / 21600f
                }.takeIf { it.size >= 3 }
            },
            border = border(a),
            pictureRect = content.pictureRect,
            textBoxes = content.textBoxes,
            shapes = content.shapes,
            shapesBelowPicture = content.shapesBelow,
        )
        return true
    }

    /** Lo que hay dentro de un dibujo: imagen del grupo, formas, cuántas van bajo la imagen y cuadros de texto. */
    private class DrawingContent(val pictureRect: FloatArray?, val shapes: List<ShapeGeom>, val shapesBelow: Int, val textBoxes: List<FloatTextBox>)

    /**
     * Contenido de un dibujo (DOCX-013): una forma suelta (wps:wsp) ocupa todo el marco; un grupo
     * (wpg:wgp, también anidado con wpg:grpSp) reparte imagen, formas y cuadros de texto según sus
     * a:off/a:ext y los a:chOff/a:chExt del grupo, todo en fracciones del marco. Con [withText], el
     * texto de las formas (wps:txbx) se lee como párrafos que se pueden seleccionar y editar.
     */
    private fun drawingContent(frame: XmlElement, withText: Boolean): DrawingContent {
        val data = frame.child("graphic")?.child("graphicData")
        val shapes = ArrayList<ShapeGeom>()
        val boxes = ArrayList<FloatTextBox>()
        var picture: FloatArray? = null
        var below = -1
        fun num(e: XmlElement?, n: String) = e?.attr(n)?.toFloatOrNull()

        /** Coordenadas de un hijo → fracciones del marco: v * s + t. */
        class Xf(val sx: Float, val sy: Float, val tx: Float, val ty: Float)
        fun rect(spPr: XmlElement?, xf: Xf): FloatArray? {
            val x = spPr?.child("xfrm") ?: return null
            val off = x.child("off")
            val e = x.child("ext") ?: return null
            return floatArrayOf((num(off, "x") ?: 0f) * xf.sx + xf.tx, (num(off, "y") ?: 0f) * xf.sy + xf.ty, (num(e, "cx") ?: 0f) * xf.sx, (num(e, "cy") ?: 0f) * xf.sy)
        }
        /** Como en Word, el texto gira con su forma (y del revés si está volteada en vertical), salvo con upright. */
        fun textRotation(sp: XmlElement, body: XmlElement?): Float {
            if (body?.attr("upright").let { it == "1" || it == "true" }) return 0f
            val xfrm = sp.child("spPr")?.child("xfrm")
            val flipped = xfrm?.attr("flipV").let { it == "1" || it == "true" }
            val turn = ((num(xfrm, "rot") ?: 0f) + (num(body, "rot") ?: 0f)) / 60000f + if (flipped) 180f else 0f
            return ((turn % 360f) + 360f) % 360f
        }
        fun textBox(sp: XmlElement, r: FloatArray) {
            if (!withText) return
            val content = sp.child("txbx")?.child("txbxContent") ?: return
            val body = sp.child("bodyPr")
            fun inset(n: String, def: Float) = Ooxml.emu(body?.attr(n)) ?: def
            // Sus párrafos se pueden seleccionar y editar (revisión de la 0.31.0): llevan su origen y
            // su número, que va justo antes del párrafo del ancla. El texto sin color toma el de la forma.
            val previous = shapeTextColor
            shapeTextColor = shapeReader.textColor(sp)
            val paras = try {
                content.childElements.filter { it.localName == "p" }.map { p ->
                    val par = paragraph(p, null)
                    Paragraph(par.props, par.inlines, par.markProps, par.listLabel, null, par.source)
                }
            } finally {
                shapeTextColor = previous
            }
            boxes += FloatTextBox(
                r[0], r[1], r[2], r[3], floatArrayOf(inset("lIns", 7.2f), inset("tIns", 3.6f), inset("rIns", 7.2f), inset("bIns", 3.6f)), paras,
                verticalAnchor = body?.attr("anchor") ?: "t",
                rotation = textRotation(sp, body),
            )
        }
        fun shape(sp: XmlElement, r: FloatArray) {
            shapes += shapeReader.shape(sp, r)
            textBox(sp, r)
        }
        fun walk(g: XmlElement, xf: Xf) {
            for (c in g.childElements) {
                when (c.localName) {
                    "pic" -> if (picture == null) {
                        picture = rect(c.child("spPr"), xf)
                        below = shapes.size
                    }
                    "wsp" -> rect(c.child("spPr"), xf)?.let { shape(c, it) }
                    "grpSp" -> {
                        val gx = c.child("grpSpPr")?.child("xfrm") ?: continue
                        val r = rect(c.child("grpSpPr"), xf) ?: continue
                        val chOff = gx.child("chOff")
                        val chExt = gx.child("chExt") ?: gx.child("ext")
                        val cw = num(chExt, "cx")?.takeIf { it > 0f } ?: continue
                        val ch = num(chExt, "cy")?.takeIf { it > 0f } ?: continue
                        val sx = r[2] / cw
                        val sy = r[3] / ch
                        walk(c, Xf(sx, sy, r[0] - (num(chOff, "x") ?: 0f) * sx, r[1] - (num(chOff, "y") ?: 0f) * sy))
                    }
                }
            }
        }
        val group = data?.child("wgp")
        val lone = data?.child("wsp")
        if (group != null) {
            val xfrm = group.child("grpSpPr")?.child("xfrm")
            val chOff = xfrm?.child("chOff")
            val chExt = xfrm?.child("chExt") ?: xfrm?.child("ext")
            val cw = num(chExt, "cx")?.takeIf { it > 0f }
            val ch = num(chExt, "cy")?.takeIf { it > 0f }
            if (cw != null && ch != null) walk(group, Xf(1f / cw, 1f / ch, -(num(chOff, "x") ?: 0f) / cw, -(num(chOff, "y") ?: 0f) / ch))
        } else if (lone != null) {
            shape(lone, floatArrayOf(0f, 0f, 1f, 1f))
        }
        return DrawingContent(picture, shapes, if (below < 0) shapes.size else below, boxes)
    }

    // ---------------------------------------------------------------- Secciones

    private fun section(sectPr: XmlElement): SectionSetup {
        var s = SectionSetup()
        sectPr.child("pgSz")?.let { sz ->
            Ooxml.twips(sz.attr("w"))?.let { s = s.copy(pageWidth = it) }
            Ooxml.twips(sz.attr("h"))?.let { s = s.copy(pageHeight = it) }
        }
        sectPr.child("pgMar")?.let { m ->
            Ooxml.twips(m.attr("top"))?.let { s = s.copy(marginTop = kotlin.math.abs(it)) }
            Ooxml.twips(m.attr("bottom"))?.let { s = s.copy(marginBottom = kotlin.math.abs(it)) }
            Ooxml.twips(m.attr("left") ?: m.attr("start"))?.let { s = s.copy(marginLeft = it) }
            Ooxml.twips(m.attr("right") ?: m.attr("end"))?.let { s = s.copy(marginRight = it) }
            Ooxml.twips(m.attr("header"))?.let { s = s.copy(headerDistance = it) }
            Ooxml.twips(m.attr("footer"))?.let { s = s.copy(footerDistance = it) }
            Ooxml.twips(m.attr("gutter"))?.let { s = s.copy(gutter = it) }
        }
        s = s.copy(
            start = when (sectPr.child("type")?.value) {
                "continuous" -> SectionStart.CONTINUOUS
                "evenPage" -> SectionStart.EVEN_PAGE
                "oddPage" -> SectionStart.ODD_PAGE
                "nextColumn" -> SectionStart.NEXT_COLUMN
                else -> SectionStart.NEXT_PAGE
            },
            columns = (sectPr.child("cols")?.attr("num")?.toIntOrNull() ?: 1).coerceIn(1, 45),
            columnSpace = Ooxml.twips(sectPr.child("cols")?.attr("space")) ?: 36f,
        )
        // Encabezados y pies (RF-033): los tipos que la sección no nombra se heredan de la anterior.
        fun refs(kind: String, current: HeaderFooterSet): HeaderFooterSet {
            var set = current
            for (ref in sectPr.children(kind + "Reference")) {
                val part = ref.attr("id")?.let { mainRelationships[it] }?.takeIf { !it.isExternal }?.targetPartName ?: continue
                val hf = storyPart(part)
                set = when (ref.attr("type")) {
                    "first" -> set.copy(first = hf)
                    "even" -> set.copy(even = hf)
                    else -> set.copy(default = hf)
                }
            }
            return set
        }
        currentHeaders = refs("header", currentHeaders)
        currentFooters = refs("footer", currentFooters)
        val pgNum = sectPr.child("pgNumType")
        return s.copy(
            headers = currentHeaders,
            footers = currentFooters,
            titlePage = sectPr.child("titlePg")?.flag() == true,
            pageNumberStart = pgNum?.attr("start")?.toIntOrNull(),
            pageNumberFormat = pgNum?.attr("fmt") ?: "decimal",
        )
    }

    /** Lee un encabezado o pie (w:hdr / w:ftr) con sus propias relaciones; sus párrafos se cuentan aparte. */
    private fun storyPart(partName: String): HeaderFooter? = storyCache.getOrPut(partName) {
        val root = doc.pkg.part(partName)?.xml?.root ?: return@getOrPut null
        val savedRels = relationships
        val savedStory = story
        val savedCounter = paragraphCounter
        relationships = doc.pkg.relationships(partName).associateBy { it.id }
        story = partName
        paragraphCounter = 0
        try {
            HeaderFooter(partName, readBlocks(root, TableContext.NONE))
        } finally {
            relationships = savedRels
            story = savedStory
            paragraphCounter = savedCounter
        }
    }

    // ---------------------------------------------------------------- Tablas

    private fun table(tbl: XmlElement): Table {
        val tblPr = tbl.child("tblPr")
        val styleId = tblPr?.child("tblStyle")?.value ?: styles.defaultTableStyleId
        val chain = styles.chain(styleId)
        val styleTblPrs = chain.mapNotNull { it.tblPr } + listOfNotNull(tblPr)

        var borders = BorderSet()
        var indent = 0f
        var alignment = Alignment.LEFT
        var marL = 5.4f
        var marR = 5.4f
        var marT = 0f
        var marB = 0f
        for (t in styleTblPrs) {
            t.child("tblBorders")?.let { borders = mergeBorders(borders, it) }
            t.child("tblInd")?.let { ind -> if (ind.attr("type") != "pct") Ooxml.twips(ind.attr("w"))?.let { indent = it } }
            t.child("jc")?.value?.let {
                alignment = when (it) {
                    "center" -> Alignment.CENTER
                    "right", "end" -> Alignment.RIGHT
                    else -> Alignment.LEFT
                }
            }
            t.child("tblCellMar")?.let { m ->
                m.child("left")?.let { Ooxml.twips(it.attr("w"))?.let { v -> marL = v } }
                m.child("start")?.let { Ooxml.twips(it.attr("w"))?.let { v -> marL = v } }
                m.child("right")?.let { Ooxml.twips(it.attr("w"))?.let { v -> marR = v } }
                m.child("end")?.let { Ooxml.twips(it.attr("w"))?.let { v -> marR = v } }
                m.child("top")?.let { Ooxml.twips(it.attr("w"))?.let { v -> marT = v } }
                m.child("bottom")?.let { Ooxml.twips(it.attr("w"))?.let { v -> marB = v } }
            }
        }
        val styleInfo = TableStyleInfo(chain.mapNotNull { it.pPr }, chain.mapNotNull { it.rPr })

        val grid = tbl.child("tblGrid")?.children("gridCol")?.map { Ooxml.twips(it.attr("w")) ?: 0f }.orEmpty()
        val rows = ArrayList<TableRow>()
        fun visitRow(tr: XmlElement) {
            val trPr = tr.child("trPr")
            val h = trPr?.child("trHeight")
            val cells = ArrayList<TableCell>()
            fun visitCell(tc: XmlElement) {
                val tcPr = tc.child("tcPr")
                cells += TableCell(
                    blocks = readBlocks(tc, TableContext.IN_TABLE, styleInfo),
                    gridSpan = tcPr?.child("gridSpan")?.value?.toIntOrNull() ?: 1,
                    verticalMerge = tcPr?.child("vMerge")?.let { if (it.value == "restart") VerticalMerge.RESTART else VerticalMerge.CONTINUE }
                        ?: VerticalMerge.NONE,
                    borders = tcPr?.child("tcBorders")?.let { mergeBorders(BorderSet(), it) } ?: BorderSet(),
                    fill = Ooxml.color(tcPr?.child("shd")?.attr("fill")),
                    verticalAlign = when (tcPr?.child("vAlign")?.value) {
                        "center" -> VerticalAlign.CENTER
                        "bottom" -> VerticalAlign.BOTTOM
                        else -> VerticalAlign.TOP
                    },
                )
            }
            for (c in tr.childElements) {
                when (c.localName) {
                    "tc" -> visitCell(c)
                    "sdt" -> c.child("sdtContent")?.children("tc")?.forEach(::visitCell)
                    "customXml" -> c.children("tc").forEach(::visitCell)
                }
            }
            val header = trPr?.child("tblHeader")?.let { it.value == null || it.value in setOf("1", "true", "on") } == true
            rows += TableRow(cells, Ooxml.twips(h?.value) ?: 0f, h?.attr("hRule") == "exact", header)
        }
        for (c in tbl.childElements) {
            when (c.localName) {
                "tr" -> visitRow(c)
                "sdt" -> c.child("sdtContent")?.children("tr")?.forEach(::visitRow)
                "customXml" -> c.children("tr").forEach(::visitRow)
            }
        }
        return Table(rows, grid, TableProps(indent, alignment, borders, marL, marR, marT, marB))
    }

    private fun mergeBorders(base: BorderSet, e: XmlElement): BorderSet {
        fun b(name: String, alt: String? = null, current: Border?): Border? {
            val x = e.child(name) ?: alt?.let { e.child(it) } ?: return current
            val v = x.value
            // Un borde quitado en la celda tapa el de la tabla (DOCX-005).
            if (v == null || v == "nil" || v == "none") return Border.NONE
            val width = (x.attr("sz")?.toFloatOrNull() ?: 4f) / 8f
            val pattern = when (v) {
                "dotted" -> BorderPattern.DOTTED
                "dashed", "dashSmallGap", "dotDash", "dotDotDash" -> BorderPattern.DASHED
                else -> BorderPattern.SOLID
            }
            return Border(width.coerceAtLeast(0.25f), Ooxml.color(x.attr("color")) ?: 0xFF000000, v == "double", pattern)
        }
        return BorderSet(
            top = b("top", null, base.top),
            bottom = b("bottom", null, base.bottom),
            left = b("left", "start", base.left),
            right = b("right", "end", base.right),
            insideH = b("insideH", null, base.insideH),
            insideV = b("insideV", null, base.insideV),
        )
    }

    // ---------------------------------------------------------------- Edición (Fase 3)

    /** Formato heredado por el texto de un párrafo: valores por omisión + estilo de párrafo. */
    private fun paragraphRunProps(p: XmlElement): RunProps {
        val styleId = p.child("pPr")?.child("pStyle")?.value ?: styles.defaultParagraphStyleId
        var props = styles.baseRunProps()
        for (s in styles.chain(styleId)) props = styles.applyRunProps(props, s.rPr)
        return props
    }

    /** Herramientas que necesita el editor para consultar estilos sin volver a leer todo. */
    inner class EditingView {
        /** Hoja de estilos con la herencia resuelta (cuadro Estilos, RF-062). */
        internal val styleSheet: StyleSheet get() = styles

        /** Texto visible y trozos de un w:p, igual que al dibujarlo. */
        fun scan(p: XmlElement): ParagraphSource {
            val src = SourceBuilder()
            // En un encabezado o pie, los campos de página ocupan un carácter, como al dibujarlos (RF-033).
            var top = p
            while (true) top = top.parent ?: break
            story = if (top.localName == "hdr" || top.localName == "ftr") "?" else null
            try {
                collectInlines(p, paragraphRunProps(p), ArrayList(), FieldState(), src)
            } finally {
                story = null
            }
            return ParagraphSource(p, -1, src.pieces, src.text.toString())
        }

        /** Formato efectivo de un w:r del párrafo [p] (estilos + formato directo). */
        fun runProps(p: XmlElement, r: XmlElement): RunProps = this@DocxModelReader.runProps(r, paragraphRunProps(p))

        /** Formato que tendría [r] sin su formato directo (solo estilos): para saber si "quitar" basta. */
        fun styleRunProps(p: XmlElement, r: XmlElement): RunProps {
            var props = paragraphRunProps(p)
            r.child("rPr")?.child("rStyle")?.value?.let { id -> for (s in styles.chain(id)) props = styles.applyRunProps(props, s.rPr) }
            return props
        }

        /** Propiedades de párrafo que vienen del estilo (sin formato directo). */
        fun styleParagraphProps(p: XmlElement): ParagraphProps {
            val styleId = p.child("pPr")?.child("pStyle")?.value ?: styles.defaultParagraphStyleId
            var props = styles.baseParagraphProps()
            for (s in styles.chain(styleId)) props = styles.applyParagraphProps(props, s.pPr)
            return props
        }

        /** Estilo del párrafo siguiente al pulsar Intro al final (w:next), como en Word. */
        fun nextStyleId(p: XmlElement): String? {
            val styleId = p.child("pPr")?.child("pStyle")?.value ?: return null
            return styles.style(styleId)?.next
        }

        val defaultParagraphStyleId: String? get() = styles.defaultParagraphStyleId
    }

    companion object {
        /** Carácter que ocupa una ecuación en el texto del párrafo (un solo elemento, RF-019). */
        const val EQUATION_MARK = "\u2063"

        /** Carácter que ocupa en el texto la llamada o el número de una nota al pie (RF-038). */
        const val NOTE_MARK = "\uFFFC"

        /** Texto provisional de un campo de número de página: el maquetador pone el de cada página (RF-033). */
        const val PAGE_FIELD_TEXT = "#"

        /** Lee el contenido de un documento para dibujarlo. */
        /** Relleno y contorno con los que se ve la forma [sp] (wps:wsp), con el tema y su estilo ya resueltos. */
        fun shapeOf(doc: DocxDocument, sp: XmlElement): ShapeGeom = DocxModelReader(doc).shapeReader.shape(sp, floatArrayOf(0f, 0f, 1f, 1f))

        fun read(doc: DocxDocument): DocumentModel = DocxModelReader(doc).read()

        /** Consultas de estilos para el editor (RF-005, RF-007). */
        fun editingView(doc: DocxDocument): EditingView = DocxModelReader(doc).EditingView()
    }
}
