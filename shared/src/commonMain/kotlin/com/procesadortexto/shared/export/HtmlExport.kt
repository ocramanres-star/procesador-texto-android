package com.procesadortexto.shared.export

import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.fonts.FontCatalog
import com.procesadortexto.shared.layout.ShapeGeometry
import com.procesadortexto.shared.model.*
import kotlin.math.roundToInt

/**
 * Página HTML del documento (modo visualización, RF-063): [html] y los archivos que usa (imágenes
 * y fuentes) por su ruta relativa. No lleva scripts.
 */
class HtmlPage(val html: String, val files: Map<String, ByteArray>) {
    companion object {
        /** Ancla del párrafo número [paragraph] del documento. */
        fun paragraphId(paragraph: Int) = "p$paragraph"

        /** Tipo MIME de un archivo de la página. */
        fun mimeOf(path: String): String = when (path.substringAfterLast('.')) {
            "html" -> "text/html"
            "ttf" -> "font/ttf"
            "png" -> "image/png"
            "jpg" -> "image/jpeg"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "webp" -> "image/webp"
            else -> "application/octet-stream"
        }

        /** Protocolos que un vínculo puede abrir fuera de la app. */
        private val EXTERNAL = setOf("http", "https", "mailto", "tel", "ftp")

        /** [address] si es una dirección que se abre fuera (web, correo, teléfono); null si no. */
        fun externalAddress(address: String): String? {
            val a = address.trim()
            if (a.startsWith("www.", ignoreCase = true)) return "http://$a"
            return a.takeIf { it.substringBefore(':', "").lowercase() in EXTERNAL }
        }
    }
}

/**
 * Convierte el documento en una página HTML adaptable al ancho de la pantalla (RF-063), como la
 * vista Diseño web de Word: sin páginas, encabezados ni pies; con sus estilos, listas, tablas,
 * imágenes, formas, ecuaciones (MathML), notas y vínculos. Solo sirve para leer: el .docx no cambia.
 *
 * [headings] es el nivel (1-9) de los párrafos que son títulos, por su número.
 */
class HtmlExport(
    private val model: DocumentModel,
    private val document: DocxDocument,
    private val fonts: FontCatalog,
    private val headings: Map<Int, Int>,
    private val title: String,
) {
    private val files = LinkedHashMap<String, ByteArray>()
    private val imagePaths = HashMap<ByteArray, String>()
    private val classes = LinkedHashMap<String, String>()
    private val faces = LinkedHashMap<String, String>()

    /** Marcadores del documento: nombre → ancla, y los que empiezan en cada w:p. */
    private val anchors = HashMap<String, String>()
    private val anchorsOf = HashMap<XmlElement, MutableList<String>>()

    fun build(): HtmlPage {
        document.mainDocument?.root?.let { collectBookmarks(it) }
        val body = StringBuilder()
        blocks(model.blocks, body)
        notes(model.footnotes, "pie", body)
        notes(model.endnotes, "fin", body)
        val css = StringBuilder(BASE_CSS)
        for (rule in faces.values) css.append(rule)
        for ((style, name) in classes) css.append(".").append(name).append("{").append(style).append("}\n")
        val html = "<!DOCTYPE html>\n<html lang=\"es\"><head><meta charset=\"utf-8\">" +
            "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src 'self' file:; font-src 'self' file:; style-src 'unsafe-inline'\">" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>${escape(title)}</title><style>\n$css</style></head><body><main id=\"inicio\">$body</main></body></html>"
        return HtmlPage(html, files)
    }

    // ---------------------------------------------------------------- Marcadores y vínculos

    private fun collectBookmarks(root: XmlElement) {
        val pending = ArrayList<String>()
        fun visit(e: XmlElement, p: XmlElement?) {
            if (e.localName == "bookmarkStart") {
                val name = e.attr("name") ?: return
                if (name in anchors) return
                val id = "m${anchors.size}"
                anchors[name] = id
                if (p != null) anchorsOf.getOrPut(p) { ArrayList() } += id else pending += id
                return
            }
            var inside = p
            if (e.localName == "p" && e.namespaceUri?.contains("drawingml") != true) {
                inside = e
                if (pending.isNotEmpty()) {
                    // Un marcador entre párrafos señala al párrafo siguiente.
                    anchorsOf.getOrPut(e) { ArrayList() } += pending
                    pending.clear()
                }
            }
            for (c in e.childElements) visit(c, inside)
        }
        visit(root, null)
    }

    /** Dirección de href para la de un vínculo de Word ("#marcador" o externa), o null si no se puede seguir. */
    private fun href(address: String): String? =
        if (address.startsWith("#")) anchors[address.substring(1)]?.let { "#$it" } ?: "#inicio".takeIf { address == "#_top" }
        else HtmlPage.externalAddress(address)

    private class Link(val start: Int, val end: Int, val href: String, val id: String? = null)

    /** Tramos del párrafo que son vínculos: w:hyperlink, campos HYPERLINK, REF y PAGEREF, y llamadas de nota. */
    private fun links(source: ParagraphSource): List<Link> {
        val part = source.story ?: document.mainPart.name
        val fieldLinks = fieldLinks(source.element)
        val out = ArrayList<Link>()
        for (piece in source.pieces) {
            val node = piece.node
            when (node.localName) {
                "footnoteReference", "endnoteReference" -> {
                    val kind = if (node.localName.startsWith("foot")) "pie" else "fin"
                    val id = node.attr("id") ?: continue
                    out += Link(piece.start, piece.end, "#nota-$kind-$id", "llamada-$kind-$id")
                    continue
                }
                "footnoteRef", "endnoteRef" -> {
                    val kind = if (node.localName.startsWith("foot")) "pie" else "fin"
                    var n: XmlElement? = node
                    while (n != null && n.localName != "footnote" && n.localName != "endnote") n = n.parent
                    n?.attr("id")?.let { out += Link(piece.start, piece.end, "#llamada-$kind-$it") }
                    continue
                }
            }
            var n: XmlElement? = node
            while (n != null && n !== source.element && n.localName != "hyperlink") n = n.parent
            val address = if (n != null && n !== source.element) addressOf(n, part) else fieldLinks[node]
            val h = address?.let(::href) ?: continue
            val last = out.lastOrNull()
            if (last != null && last.end == piece.start && last.href == h && last.id == null) out[out.size - 1] = Link(last.start, piece.end, h)
            else out += Link(piece.start, piece.end, h)
        }
        return out
    }

    private fun addressOf(h: XmlElement, part: String): String? {
        val rid = h.attributes.firstOrNull { it.localName == "id" && it.prefix.isNotEmpty() && it.prefix != h.prefix }?.value
        val anchor = h.attr("anchor")
        val target = rid?.let { id -> document.pkg.relationships(part).firstOrNull { it.id == id }?.target }
        return when {
            target.isNullOrEmpty() -> anchor?.let { "#$it" }
            anchor != null -> "$target#$anchor"
            else -> target
        }
    }

    /** Contenido de los campos HYPERLINK, REF y PAGEREF del párrafo → dirección. */
    private fun fieldLinks(p: XmlElement): Map<XmlElement, String> {
        class Open(val instr: StringBuilder = StringBuilder(), var result: Boolean = false, var address: String? = null)
        val stack = ArrayList<Open>()
        val out = HashMap<XmlElement, String>()
        fun visit(e: XmlElement, simple: String?) {
            var address = simple
            when (e.localName) {
                "fldChar" -> when (e.attr("fldCharType")) {
                    "begin" -> stack += Open()
                    "separate" -> stack.lastOrNull()?.let { it.result = true; it.address = fieldAddress(it.instr.toString()) }
                    "end" -> stack.removeLastOrNull()
                }
                "instrText" -> stack.lastOrNull()?.takeIf { !it.result }?.instr?.append(com.procesadortexto.shared.editing.OoxmlEdit.textOf(e))
                "fldSimple" -> address = e.attr("instr")?.let(::fieldAddress) ?: simple
                "txbxContent" -> return
                else -> (address ?: stack.lastOrNull { it.result && it.address != null }?.address)?.let { out[e] = it }
            }
            for (c in e.childElements) visit(c, address)
        }
        visit(p, null)
        return out
    }

    private fun fieldAddress(instr: String): String? {
        val parts = Regex("\"[^\"]*\"|\\S+").findAll(instr.trim()).map { it.value.trim('"') }.toList()
        val target = parts.getOrNull(1) ?: return null
        return when (parts[0].uppercase()) {
            "REF", "PAGEREF" -> "#$target"
            "HYPERLINK" -> if (target == "\\l") parts.getOrNull(2)?.let { "#$it" } else target.takeIf { !it.startsWith("\\") }
            else -> null
        }
    }

    // ---------------------------------------------------------------- Bloques

    private fun blocks(list: List<Block>, out: StringBuilder) {
        for ((i, b) in list.withIndex()) when (b) {
            is Paragraph -> paragraph(b, list.getOrNull(i - 1) as? Paragraph, list.getOrNull(i + 1) as? Paragraph, out)
            is Table -> table(b, out)
        }
    }

    private fun paragraph(p: Paragraph, previous: Paragraph?, next: Paragraph?, out: StringBuilder) {
        val source = p.source
        val main = source != null && source.story == null
        val level = if (main) headings[source!!.index] else null
        val hasBoxes = p.inlines.any { it is FloatingImage && it.textBoxes.isNotEmpty() }
        val tag = when {
            level != null -> "h${level.coerceAtMost(6)}"
            hasBoxes -> "div"
            else -> "p"
        }
        val base = (p.inlines.firstOrNull { it is TextRun } as? TextRun)?.props?.plain() ?: p.markProps.plain()
        // Una tabulación a la derecha (índices, "Nombre ....... 3"): el resto de la línea se reparte.
        val rightTab = p.inlines.indexOfLast { it is TabChar }.takeIf { it >= 0 && p.props.tabs.lastOrNull()?.kind == TabKind.RIGHT }
        out.append("<").append(tag)
        if (main) out.append(" id=\"").append(HtmlPage.paragraphId(source!!.index)).append("\"")
        out.append(classAttr(paragraphCss(p, previous, next, base), if (rightTab != null) "fila" else null)).append(">")
        if (source != null) anchorsOf[source.element]?.forEach { out.append("<a id=\"").append(it).append("\"></a>") }
        if (rightTab != null) out.append("<span>")
        p.listLabel?.let { label(it, p, base, out) }
        val links = source?.let(::links).orEmpty()
        var pos = 0
        var empty = p.listLabel == null
        for ((i, inline) in p.inlines.withIndex()) {
            when (inline) {
                is TextRun -> {
                    val length = if (inline.single || inline.pageField != null) 1 else inline.text.length
                    if (length > 0) empty = false
                    if (inline.single || inline.pageField != null) {
                        linked(links.firstOrNull { it.start <= pos && pos < it.end }, out) { run(inline.text, inline.props, base, out) }
                    } else {
                        // El texto se parte donde empieza o acaba un vínculo.
                        var a = pos
                        val end = pos + length
                        while (a < end) {
                            val link = links.firstOrNull { it.start <= a && a < it.end }
                            val b = minOf(end, link?.end ?: links.filter { it.start > a }.minOfOrNull { it.start } ?: end)
                            linked(link, out) { run(inline.text.substring(a - pos, b - pos), inline.props, base, out) }
                            a = b
                        }
                    }
                    pos += length
                }
                is TabChar -> {
                    if (i == rightTab) {
                        val leader = p.props.tabs.last().leader
                        out.append("</span><span class=\"guia").append(if (leader == TabLeader.NONE) "" else " puntos").append("\"></span><span>")
                    } else out.append("<span class=\"tab\"></span>")
                    empty = false
                    pos++
                }
                is LineBreak -> { out.append("<br>"); pos++ }
                // Sin páginas ni columnas, sus saltos no se ven (como en Diseño web de Word).
                is PageBreak, is ColumnBreak -> pos++
                is EquationInline -> {
                    linked(links.firstOrNull { it.start <= pos && pos < it.end }, out) { MathMl.write(inline.equation, out) }
                    empty = false
                    pos++
                }
                is InlineImage -> {
                    linked(links.firstOrNull { it.start <= pos && pos < it.end }, out) {
                        drawing(inline.width, inline.height, inline.data, inline.crop, inline.border, inline.description, null, inline.shapes, inline.shapes.size, emptyList(), "", out)
                    }
                    empty = false
                    pos++
                }
                is FloatingImage -> {
                    linked(links.firstOrNull { it.start <= pos && pos < it.end }.takeIf { inline.textBoxes.isEmpty() }, out) {
                        drawing(inline.width, inline.height, inline.data, inline.crop, inline.border, inline.description, inline.pictureRect, inline.shapes, inline.shapesBelowPicture, inline.textBoxes, floatCss(inline), out)
                    }
                    empty = false
                    pos++
                }
            }
        }
        // Un párrafo vacío ocupa su línea, como en Word.
        if (empty) out.append("<br>")
        if (rightTab != null) out.append("</span>")
        out.append("</").append(tag).append(">\n")
    }

    private inline fun linked(link: Link?, out: StringBuilder, content: () -> Unit) {
        if (link != null) {
            out.append("<a href=\"").append(escape(link.href)).append("\"")
            link.id?.let { out.append(" id=\"").append(escape(it)).append("\"") }
            out.append(">")
        }
        content()
        if (link != null) out.append("</a>")
    }

    private fun label(l: ListLabel, p: Paragraph, base: RunProps, out: StringBuilder) {
        val hang = -p.props.indentFirstLine
        val css = buildString {
            append("display:inline-block;text-indent:0;")
            if (hang > 0f && l.suffix == ListSuffix.TAB) append("min-width:${pt(hang)};")
            if (l.suffix != ListSuffix.NOTHING) append("padding-right:.25em;box-sizing:border-box;")
            append(runCss(l.props, base))
        }
        out.append("<span").append(classAttr(css)).append(">").append(escape(l.text)).append("</span>")
    }

    private fun run(text: String, props: RunProps, base: RunProps, out: StringBuilder) {
        val css = runCss(props, base)
        if (css.isEmpty()) out.append(escape(text))
        else out.append("<span").append(classAttr(css)).append(">").append(escape(text)).append("</span>")
    }

    private fun paragraphCss(p: Paragraph, previous: Paragraph?, next: Paragraph?, base: RunProps): String = buildString {
        val pr = p.props
        append(fontCss(base)).append("font-size:${pt(base.sizePt)};")
        if (base.bold) append("font-weight:bold;")
        if (base.italic) append("font-style:italic;")
        base.color?.let { append("color:${color(it)};") }
        when (pr.alignment) {
            Alignment.CENTER -> append("text-align:center;")
            Alignment.RIGHT -> append("text-align:right;")
            Alignment.JUSTIFY, Alignment.DISTRIBUTE -> append("text-align:justify;")
            Alignment.LEFT -> {}
        }
        fun together(o: Paragraph?) = pr.contextualSpacing && o != null && o.props.styleId == pr.styleId
        append("margin:${pt(if (together(previous)) 0f else pr.spaceBefore)} ${pt(pr.indentRight.coerceAtLeast(0f))} ")
        append("${pt(if (together(next)) 0f else pr.spaceAfter)} ${pt(pr.indentLeft.coerceAtLeast(0f))};")
        // Nunca hacia fuera de la página por la izquierda.
        val first = pr.indentFirstLine.coerceAtLeast(-pr.indentLeft.coerceAtLeast(0f))
        if (first != 0f) append("text-indent:${pt(first)};")
        val line = when (pr.lineRule) {
            LineRule.AUTO -> pr.lineValue * NATURAL_LINE
            LineRule.EXACT -> pr.lineValue / base.sizePt.coerceAtLeast(1f)
            LineRule.AT_LEAST -> maxOf(NATURAL_LINE, pr.lineValue / base.sizePt.coerceAtLeast(1f))
        }
        append("line-height:${num(line.coerceAtLeast(1f))};")
        pr.shading?.let { append("background:${color(it)};") }
        pr.borderTop?.let { append("border-top:${borderCss(it.border)};padding-top:${pt(it.space)};") }
        pr.borderBottom?.let { append("border-bottom:${borderCss(it.border)};padding-bottom:${pt(it.space)};") }
    }

    /** Lo que cambia en el texto respecto al del párrafo ([base]). */
    private fun runCss(r: RunProps, base: RunProps): String = buildString {
        if (r.fontName != base.fontName) append(fontCss(r))
        else if (r.bold != base.bold || r.italic != base.italic) face(r)
        val small = r.verticalPosition != VerticalPosition.BASELINE
        if (small || r.sizePt != base.sizePt) append("font-size:${pt(if (small) r.sizePt * 0.65f else r.sizePt)};")
        if (r.bold != base.bold) append(if (r.bold) "font-weight:bold;" else "font-weight:normal;")
        if (r.italic != base.italic) append(if (r.italic) "font-style:italic;" else "font-style:normal;")
        if (r.color != base.color) append("color:${r.color?.let(::color) ?: "#000"};")
        (r.highlight ?: r.shading)?.let { append("background:${color(it)};") }
        val lines = listOfNotNull("underline".takeIf { r.underline != Underline.NONE }, "line-through".takeIf { r.strike || r.doubleStrike })
        if (lines.isNotEmpty()) {
            append("text-decoration:${lines.joinToString(" ")}")
            when (r.underline) {
                Underline.DOUBLE -> append(" double")
                Underline.DOTTED -> append(" dotted")
                Underline.DASHED -> append(" dashed")
                Underline.WAVY -> append(" wavy")
                else -> if (r.doubleStrike) append(" double")
            }
            r.underlineColor?.let { append(" ${color(it)}") }
            if (r.underline == Underline.THICK) append(" 2px")
            append(";")
        }
        when (r.verticalPosition) {
            VerticalPosition.SUPERSCRIPT -> append("vertical-align:super;line-height:0;")
            VerticalPosition.SUBSCRIPT -> append("vertical-align:sub;line-height:0;")
            VerticalPosition.BASELINE -> if (r.raise != 0f) append("position:relative;bottom:${pt(r.raise)};")
        }
        if (r.caps) append("text-transform:uppercase;")
        if (r.smallCaps) append("font-variant:small-caps;")
        if (r.charSpacing != 0f) append("letter-spacing:${pt(r.charSpacing)};")
    }

    /** Solo lo que se puede poner en el párrafo entero: el resto se marca en cada trozo de texto. */
    private fun RunProps.plain() = RunProps(fontName, sizePt, bold, italic, color = color)

    private fun fontCss(r: RunProps): String = "font-family:'${face(r)}','stix two math',sans-serif;"

    /** Familia CSS de la fuente de [r]; añade su archivo a la página la primera vez. */
    private fun face(r: RunProps): String {
        val generic = model.fontGenerics[r.fontName.lowercase()] ?: com.procesadortexto.shared.fonts.FontGenericFamily.UNKNOWN
        val f = fonts.resolve(r.fontName, r.bold, r.italic, generic)
        val family = f.font.familyName.lowercase().filter { it.isLetterOrDigit() || it == ' ' || it == '-' }
        addFace(f, family)
        return family
    }

    private fun addFace(f: com.procesadortexto.shared.fonts.FontFace, family: String) {
        if (f.key in faces || f.font.data.isEmpty()) return
        val path = "fuentes/${f.key.filter { it.isLetterOrDigit() || it == '_' }}.ttf"
        files[path] = f.font.data
        faces[f.key] = "@font-face{font-family:'$family';src:url('$path');font-weight:${if (f.font.isBold) "bold" else "normal"};font-style:${if (f.font.isItalic) "italic" else "normal"}}\n"
    }

    // ---------------------------------------------------------------- Tablas

    private fun table(t: Table, out: StringBuilder) {
        val total = t.gridColumns.sum()
        val css = buildString {
            append("width:${pt(total)};")
            when (t.props.alignment) {
                Alignment.CENTER -> append("margin-left:auto;margin-right:auto;")
                Alignment.RIGHT -> append("margin-left:auto;")
                else -> if (t.props.indent > 0f) append("margin-left:${pt(t.props.indent)};")
            }
        }
        out.append("<div class=\"tabla\"><table").append(classAttr(css)).append("><colgroup>")
        for (c in t.gridColumns) out.append("<col style=\"width:${num(if (total > 0f) c / total * 100f else 0f)}%\">")
        out.append("</colgroup>")
        val starts = t.rows.map { row -> var x = 0; row.cells.map { c -> x.also { x += c.gridSpan } } }
        val tb = t.props.borders
        for ((r, row) in t.rows.withIndex()) {
            out.append("<tr").append(if (row.height > 0f) classAttr("height:${pt(row.height)};") else "").append(">")
            for ((ci, cell) in row.cells.withIndex()) {
                if (cell.verticalMerge == VerticalMerge.CONTINUE) continue
                var span = 1
                if (cell.verticalMerge == VerticalMerge.RESTART) {
                    while (r + span < t.rows.size) {
                        val k = starts[r + span].indexOf(starts[r][ci])
                        if (k < 0 || t.rows[r + span].cells[k].verticalMerge != VerticalMerge.CONTINUE) break
                        span++
                    }
                }
                val b = cell.borders
                val cellCss = buildString {
                    append("padding:${pt(t.props.cellMarginTop)} ${pt(t.props.cellMarginRight)} ${pt(t.props.cellMarginBottom)} ${pt(t.props.cellMarginLeft)};")
                    fun side(name: String, border: Border?) { if (border != null && !border.none && border.width > 0f) append("border-$name:${borderCss(border)};") }
                    side("top", b.top ?: if (r == 0) tb.top else tb.insideH)
                    side("bottom", b.bottom ?: if (r + span >= t.rows.size) tb.bottom else tb.insideH)
                    side("left", b.left ?: if (ci == 0) tb.left else tb.insideV)
                    side("right", b.right ?: if (ci == row.cells.size - 1) tb.right else tb.insideV)
                    cell.fill?.let { append("background:${color(it)};") }
                    append(
                        when (cell.verticalAlign) {
                            VerticalAlign.TOP -> "vertical-align:top;"
                            VerticalAlign.CENTER -> "vertical-align:middle;"
                            VerticalAlign.BOTTOM -> "vertical-align:bottom;"
                        },
                    )
                }
                val tag = if (row.header) "th" else "td"
                out.append("<").append(tag)
                if (cell.gridSpan > 1) out.append(" colspan=\"${cell.gridSpan}\"")
                if (span > 1) out.append(" rowspan=\"$span\"")
                out.append(classAttr(cellCss)).append(">")
                blocks(cell.blocks, out)
                out.append("</").append(tag).append(">")
            }
            out.append("</tr>")
        }
        out.append("</table></div>\n")
    }

    private fun borderCss(b: Border): String {
        val style = when {
            b.double -> "double"
            b.pattern == BorderPattern.DOTTED -> "dotted"
            b.pattern == BorderPattern.DASHED -> "dashed"
            else -> "solid"
        }
        return "${pt(maxOf(b.width, if (b.double) 2.25f else 0.75f))} $style ${color(b.color)}"
    }

    // ---------------------------------------------------------------- Imágenes y formas

    /** A un lado con el texto alrededor si en Word lo rodea; si no, en su propia línea. */
    private fun floatCss(f: FloatingImage): String {
        val section = model.finalSection
        val x = if (f.hRelative == "page") f.hOffset - section.marginLeft else f.hOffset
        val side = when (f.hAlign) {
            "left", "inside" -> -1
            "right", "outside" -> 1
            "center" -> 0
            else -> if (x + f.width / 2 > section.contentWidth / 2) 1 else -1
        }
        val margins = "margin:${pt(f.distTop)} ${pt(maxOf(f.distRight, 6f))} ${pt(f.distBottom)} ${pt(maxOf(f.distLeft, 6f))};"
        return when {
            (f.wrap == ImageWrap.SQUARE || f.wrap == ImageWrap.TIGHT) && side != 0 -> "float:${if (side < 0) "left" else "right"};$margins"
            side < 0 -> "display:block;clear:both;margin:4pt auto 4pt 0;"
            side > 0 -> "display:block;clear:both;margin:4pt 0 4pt auto;"
            else -> "display:block;clear:both;margin:4pt auto;"
        }
    }

    private fun drawing(
        width: Float, height: Float, data: ByteArray?, crop: ImageCrop?, border: ImageBorder?, description: String,
        pictureRect: FloatArray?, shapes: List<ShapeGeom>, below: Int, boxes: List<FloatTextBox>, css: String, out: StringBuilder,
    ) {
        if (width <= 0f || height <= 0f) return
        // <div> con cuadros de texto (llevan párrafos dentro); <span> si no, que cabe en un <p>.
        val tag = if (boxes.isEmpty()) "span" else "div"
        val outer = "width:${pt(width)};aspect-ratio:${num(width)}/${num(height)};" + css + (if (boxes.isEmpty()) "max-width:100%;" else "")
        out.append("<$tag").append(classAttr(outer, "dibujo")).append(">")
        svg(shapes.take(below), width, height, out)
        if (data != null || shapes.isEmpty()) {
            val r = pictureRect ?: floatArrayOf(0f, 0f, 1f, 1f)
            val line = border?.let { "outline:${pt(maxOf(it.width, 0.75f))} ${if (it.dash == "solid") "solid" else if ("Dot" in it.dash && "ash" !in it.dash) "dotted" else "dashed"} ${color(it.color)};" } ?: ""
            out.append("<span").append(classAttr("left:${pct(r[0])};top:${pct(r[1])};width:${pct(r[2])};height:${pct(r[3])};$line", "marco")).append(">")
            val path = data?.let(::imageFile)
            if (path == null) {
                out.append("<span class=\"sin-imagen\">").append(escape(description.ifEmpty { "Imagen" })).append("</span>")
            } else {
                val c = crop ?: ImageCrop(0f, 0f, 0f, 0f)
                val w = (1f - c.left - c.right).coerceAtLeast(0.01f)
                val h = (1f - c.top - c.bottom).coerceAtLeast(0.01f)
                out.append("<img src=\"$path\" alt=\"").append(escape(description)).append("\"")
                    .append(classAttr("left:${pct(-c.left / w)};top:${pct(-c.top / h)};width:${pct(1f / w)};height:${pct(1f / h)};")).append(">")
            }
            out.append("</span>")
        }
        svg(shapes.drop(below), width, height, out)
        for (b in boxes) {
            val align = when (b.verticalAnchor) { "ctr" -> "center"; "b" -> "flex-end"; else -> "flex-start" }
            out.append("<div").append(classAttr("left:${pct(b.x)};top:${pct(b.y)};width:${pct(b.width)};min-height:${pct(b.height)};justify-content:$align;padding:${pt(b.insets[1])} ${pt(b.insets[2])} ${pt(b.insets[3])} ${pt(b.insets[0])};", "cuadro")).append(">")
            blocks(b.paragraphs, out)
            out.append("</div>")
        }
        out.append("</$tag>")
    }

    private fun svg(shapes: List<ShapeGeom>, width: Float, height: Float, out: StringBuilder) {
        if (shapes.isEmpty()) return
        out.append("<svg viewBox=\"0 0 ${num(width)} ${num(height)}\" preserveAspectRatio=\"none\">")
        for (s in shapes) for (o in ShapeGeometry.place(s, 0f, 0f, width, height).outlines) {
            out.append("<path d=\"")
            for (c in o.commands) when (c) {
                is PathCommand.MoveTo -> out.append("M${num(c.x)} ${num(c.y)}")
                is PathCommand.LineTo -> out.append("L${num(c.x)} ${num(c.y)}")
                is PathCommand.CubicTo -> out.append("C${num(c.x1)} ${num(c.y1)} ${num(c.x2)} ${num(c.y2)} ${num(c.x)} ${num(c.y)}")
                is PathCommand.Close -> out.append("Z")
                is PathCommand.ArcTo -> {}
            }
            out.append("\" fill=\"").append(o.fill?.let(::color) ?: "none").append("\"")
            o.stroke?.let { st ->
                out.append(" stroke=\"${color(st.color)}\" stroke-width=\"${num(maxOf(st.width, 0.5f))}\"")
                if (st.dash != "solid") out.append(" stroke-dasharray=\"${if ("ash" in st.dash) "${num(st.width * 4)} ${num(st.width * 3)}" else "${num(st.width)} ${num(st.width)}"}\"")
            }
            out.append("/>")
        }
        out.append("</svg>")
    }

    /** Ruta de la imagen en la página, o null si un navegador no la puede enseñar (EMF, WMF…). */
    private fun imageFile(data: ByteArray): String? = imagePaths[data] ?: run {
        fun starts(vararg b: Int) = data.size > b.size && b.indices.all { data[it] == b[it].toByte() }
        val ext = when {
            starts(0x89, 0x50, 0x4E, 0x47) -> "png"
            starts(0xFF, 0xD8) -> "jpg"
            starts(0x47, 0x49, 0x46) -> "gif"
            starts(0x42, 0x4D) -> "bmp"
            starts(0x52, 0x49, 0x46, 0x46) -> "webp"
            else -> return null
        }
        "imagenes/${imagePaths.size + 1}.$ext".also {
            imagePaths[data] = it
            files[it] = data
        }
    }

    // ---------------------------------------------------------------- Notas

    private fun notes(story: NotesStory?, kind: String, out: StringBuilder) {
        val used = story?.notes?.filterValues { it.isNotEmpty() }.orEmpty()
        if (used.isEmpty()) return
        out.append("<section class=\"notas\">")
        for ((id, content) in used) {
            out.append("<div id=\"nota-$kind-").append(escape(id)).append("\">")
            blocks(content, out)
            out.append("</div>")
        }
        out.append("</section>\n")
    }

    // ---------------------------------------------------------------- Utilidades

    /** class="…" con una clase por cada estilo distinto, para no repetirlo en cada párrafo. */
    private fun classAttr(css: String, extra: String? = null): String {
        val own = if (css.isEmpty()) null else classes.getOrPut(css) { "c${classes.size}" }
        val all = listOfNotNull(extra, own)
        return if (all.isEmpty()) "" else " class=\"${all.joinToString(" ")}\""
    }

    private fun XmlElement.attr(local: String): String? = attributes.firstOrNull { it.localName == local }?.value

    companion object {
        /** Alto natural de una línea respecto al tamaño de letra (el de Calibri). */
        private const val NATURAL_LINE = 1.22f

        internal fun escape(s: String): String = buildString(s.length) {
            for (c in s) when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }

        /** Número con dos decimales como mucho y punto decimal. */
        internal fun num(v: Float): String {
            val r = (v * 100f).roundToInt() / 100f
            return if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()
        }

        private fun pt(v: Float) = if (v == 0f) "0" else "${num(v)}pt"
        private fun pct(v: Float) = "${num(v * 100f)}%"

        /** Color CSS de un ARGB. */
        private fun color(argb: Long): String {
            val rgb = "#" + (argb and 0xFFFFFF).toString(16).padStart(6, '0')
            val a = ((argb shr 24) and 0xFF).toInt()
            return if (a == 0xFF) rgb else rgb + a.toString(16).padStart(2, '0')
        }

        private const val BASE_CSS = """html{-webkit-text-size-adjust:100%;scroll-padding-top:12px}
body{margin:0;background:#fff;color:#000}
main{display:flow-root;max-width:50rem;margin:0 auto;padding:24px 20px 40vh;overflow-wrap:break-word}
p,h1,h2,h3,h4,h5,h6{white-space:pre-wrap;font-weight:normal}
a{color:inherit}
a[href]{color:#0563c1}
.tab{display:inline-block;width:2em}
.fila{display:flex;align-items:baseline;gap:.3em}
.guia{flex:1;min-width:1em}
.puntos{border-bottom:1px dotted currentColor}
.tabla{overflow-x:auto;margin:2pt 0}
table{border-collapse:collapse}
th{font-weight:inherit;text-align:inherit}
.dibujo{display:inline-block;position:relative;text-indent:0}
.dibujo>svg{position:absolute;inset:0;width:100%;height:100%;overflow:visible}
.marco{position:absolute;overflow:hidden}
.marco>img{position:absolute;max-width:none}
.sin-imagen{position:absolute;inset:0;display:flex;align-items:center;justify-content:center;border:1px dashed #888;color:#666;font:10pt sans-serif}
.cuadro{position:absolute;box-sizing:border-box;display:flex;flex-direction:column}
.notas{border-top:1px solid #999;margin-top:24pt;padding-top:8pt}
math{font-family:'stix two math',math;font-size:1.05em}
"""
    }

    init {
        // Ecuaciones y símbolos raros: siempre disponible como reserva.
        fonts.mathFace?.let { addFace(it, FontCatalog.MATH_FAMILY) }
    }
}
