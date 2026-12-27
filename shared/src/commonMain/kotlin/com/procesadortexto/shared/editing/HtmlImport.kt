package com.procesadortexto.shared.editing

/**
 * Pegar HTML de otras apps (RF-005): Chrome, Gmail, Word u OneNote ponen en el portapapeles el
 * contenido como HTML. Aquí se lee ese HTML (sin exigir que sea XML válido) y se convierte en
 * párrafos, títulos, listas, tablas, vínculos e imágenes, que [DocxEditor.pasteHtml] escribe con
 * los elementos OOXML nativos de Word.
 */
object HtmlImport {
    /** Formato de un tramo de texto. Tamaño en puntos; color en hexadecimal RRGGBB. */
    data class Format(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val strike: Boolean = false,
        val superscript: Boolean = false,
        val subscript: Boolean = false,
        val color: String? = null,
        val highlight: String? = null,
        val size: Float? = null,
        val font: String? = null,
        val link: String? = null,
    )

    sealed interface Inline

    /** Texto con su formato. */
    data class Text(val text: String, val format: Format) : Inline

    /** Salto de línea (br). */
    data class Break(val format: Format) : Inline

    /** Imagen: dirección (data: o http) y tamaño pedido en puntos, si lo hay. */
    data class Image(val src: String, val width: Float?, val height: Float?, val alt: String, val format: Format) : Inline

    sealed interface Block

    /**
     * Párrafo: [heading] 1..6 (h1-h6), [list] la lista a la que pertenece (null = ninguna) y su
     * nivel, [align] left/center/right/both.
     */
    data class Paragraph(
        val inlines: List<Inline>,
        val heading: Int? = null,
        val list: ListRef? = null,
        val align: String? = null,
        val quote: Boolean = false,
    ) : Block {
        val isEmpty: Boolean get() = inlines.none { it !is Text || it.text.isNotBlank() }

        /** Una o varias imágenes sin texto: el párrafo de un objeto pegado. */
        val isOnlyImages: Boolean get() = inlines.any { it is Image } && inlines.none { it is Text && it.text.isNotBlank() }
    }

    /** Lista del HTML: [id] distingue una lista de otra; [ordered] = numerada (ol). */
    data class ListRef(val id: Int, val ordered: Boolean, val level: Int)

    data class Cell(val blocks: List<Block>, val colspan: Int = 1, val header: Boolean = false)

    data class Table(val rows: List<List<Cell>>) : Block {
        val columns: Int get() = rows.maxOfOrNull { r -> r.sumOf { it.colspan } } ?: 0
    }

    // ------------------------------------------------------------------ Árbol HTML

    class Node(val name: String, val attrs: Map<String, String> = emptyMap()) {
        val children = ArrayList<Any>() // Node o String
        var parent: Node? = null
        fun attr(n: String): String? = attrs[n]
    }

    private val VOID = setOf("br", "img", "hr", "meta", "link", "input", "col", "area", "base", "wbr", "source", "param", "embed")
    private val SKIP = setOf("style", "script", "head", "title", "xml", "template", "noscript")
    private val BLOCKS = setOf(
        "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "ul", "ol", "table", "tr", "td", "th", "thead", "tbody", "tfoot",
        "blockquote", "pre", "section", "article", "header", "footer", "main", "nav", "aside", "figure", "figcaption",
        "dl", "dt", "dd", "hr", "address", "center", "caption",
    )

    /** Lee [html] como lo hace un navegador, sin exigir que esté bien formado. */
    fun parse(html: String): Node {
        val root = Node("#root")
        var cur = root
        var i = 0
        val n = html.length
        val text = StringBuilder()
        fun flush() {
            if (text.isNotEmpty()) {
                cur.children += decode(text.toString())
                text.clear()
            }
        }
        fun close(name: String) {
            var x: Node? = cur
            while (x != null && x !== root && x.name != name) x = x.parent
            if (x != null && x !== root) cur = x.parent ?: root
        }
        fun open(name: String) {
            // Lo que el navegador cierra solo: un p ante otro bloque, un li ante otro li, celdas y filas.
            when (name) {
                "li" -> closeUpTo(cur, setOf("li"), setOf("ul", "ol"))?.let { cur = it }
                "td", "th" -> closeUpTo(cur, setOf("td", "th"), setOf("tr", "table"))?.let { cur = it }
                "tr" -> closeUpTo(cur, setOf("tr"), setOf("table", "tbody", "thead", "tfoot"))?.let { cur = it }
                "dt", "dd" -> closeUpTo(cur, setOf("dt", "dd"), setOf("dl"))?.let { cur = it }
            }
            if (name in BLOCKS && name != "li" && name != "td" && name != "th") {
                closeUpTo(cur, setOf("p"), setOf("div", "td", "th", "li", "blockquote", "body", "#root"))?.let { cur = it }
            }
        }
        while (i < n) {
            val c = html[i]
            if (c == '<') {
                if (html.startsWith("<!--", i)) {
                    val end = html.indexOf("-->", i + 4)
                    i = if (end < 0) n else end + 3
                    continue
                }
                if (html.startsWith("<!", i) || html.startsWith("<?", i)) {
                    val end = html.indexOf('>', i)
                    i = if (end < 0) n else end + 1
                    continue
                }
                val end = tagEnd(html, i)
                if (end < 0) { text.append(c); i++; continue }
                val raw = html.substring(i + 1, end)
                i = end + 1
                if (raw.startsWith("/")) {
                    flush()
                    val name = raw.substring(1).trim().lowercase().substringBefore(' ').substringAfter(':')
                    close(name)
                    continue
                }
                val name = raw.takeWhile { !it.isWhitespace() && it != '/' }.lowercase().substringAfter(':')
                if (name.isEmpty()) { text.append('<').append(raw).append('>'); continue }
                flush()
                if (name in SKIP) {
                    // Su contenido no es texto del documento.
                    val close = Regex("</\\s*(?:\\w+:)?$name\\s*>", RegexOption.IGNORE_CASE).find(html, i)
                    i = close?.range?.last?.plus(1) ?: n
                    continue
                }
                open(name)
                val node = Node(name, attributes(raw.substring(raw.indexOfFirst { it.isWhitespace() || it == '/' }.let { if (it < 0) raw.length else it })))
                node.parent = cur
                cur.children += node
                if (name !in VOID && !raw.trimEnd().endsWith("/")) cur = node
            } else {
                text.append(c)
                i++
            }
        }
        flush()
        return root
    }

    /** Cierra hasta el primer [names] por encima de [from] sin pasar por [stops]; su padre, o null si no hay. */
    private fun closeUpTo(from: Node, names: Set<String>, stops: Set<String>): Node? {
        var x: Node? = from
        while (x != null && x.name !in stops) {
            if (x.name in names) return x.parent
            x = x.parent
        }
        return null
    }

    private fun tagEnd(html: String, start: Int): Int {
        var quote: Char? = null
        var k = start + 1
        if (k >= html.length || !(html[k].isLetter() || html[k] == '/')) return -1
        while (k < html.length) {
            val ch = html[k]
            if (quote != null) { if (ch == quote) quote = null }
            else if (ch == '"' || ch == '\'') quote = ch
            else if (ch == '>') return k
            k++
        }
        return -1
    }

    private val ATTR = Regex("([^\\s=/]+)(?:\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+))?")

    private fun attributes(s: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (m in ATTR.findAll(s)) {
            val k = m.groupValues[1].lowercase()
            var v = m.groupValues[2]
            if (v.length >= 2 && (v[0] == '"' || v[0] == '\'')) v = v.substring(1, v.length - 1)
            out[k] = decode(v)
        }
        return out
    }

    private val ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0",
        "laquo" to "«", "raquo" to "»", "ndash" to "–", "mdash" to "—", "hellip" to "…", "euro" to "€",
        "copy" to "©", "reg" to "®", "trade" to "™", "deg" to "°", "middot" to "·", "bull" to "•",
        "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "iexcl" to "¡", "iquest" to "¿",
        "aacute" to "á", "eacute" to "é", "iacute" to "í", "oacute" to "ó", "uacute" to "ú", "ntilde" to "ñ",
        "Aacute" to "Á", "Eacute" to "É", "Iacute" to "Í", "Oacute" to "Ó", "Uacute" to "Ú", "Ntilde" to "Ñ",
        "uuml" to "ü", "Uuml" to "Ü", "ordf" to "ª", "ordm" to "º", "times" to "×", "divide" to "÷", "shy" to "\u00AD",
        "ensp" to "\u2002", "emsp" to "\u2003", "thinsp" to "\u2009", "zwnj" to "\u200C", "zwj" to "\u200D",
    )

    fun decode(s: String): String {
        if ('&' !in s) return s
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '&') {
                val semi = s.indexOf(';', i)
                if (semi in (i + 2)..(i + 10)) {
                    val name = s.substring(i + 1, semi)
                    val v = when {
                        name.startsWith("#x") || name.startsWith("#X") -> name.substring(2).toIntOrNull(16)?.let(::codePoint)
                        name.startsWith("#") -> name.substring(1).toIntOrNull()?.let(::codePoint)
                        else -> ENTITIES[name]
                    }
                    if (v != null) { out.append(v); i = semi + 1; continue }
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun codePoint(cp: Int): String = when {
        cp < 0 || cp > 0x10FFFF -> ""
        cp < 0x10000 -> cp.toChar().toString()
        else -> {
            val v = cp - 0x10000
            charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
        }
    }

    // ------------------------------------------------------------------ Conversión

    /** Bloques del HTML (párrafos y tablas) en orden. */
    fun convert(html: String): List<Block> = Converter().run(parse(html))

    /** Direcciones de las imágenes del HTML (para descargarlas antes de pegar). */
    fun imageSources(blocks: List<Block>): List<String> = blocks.flatMap { b ->
        when (b) {
            is Paragraph -> b.inlines.filterIsInstance<Image>().map { it.src }
            is Table -> b.rows.flatMap { r -> r.flatMap { c -> imageSources(c.blocks) } }
        }
    }

    private class Converter {
        val out = ArrayList<Block>()
        var inlines = ArrayList<Inline>()
        var heading: Int? = null
        var align: String? = null
        var list: ListRef? = null
        var quote = false
        var pre = 0
        var lists = 0
        val listStack = ArrayList<Pair<Int, Boolean>>()

        fun run(root: Node): List<Block> {
            val body = find(root, "body") ?: root
            walk(body, Format())
            endParagraph()
            return out
        }

        fun find(n: Node, name: String): Node? {
            if (n.name == name) return n
            for (c in n.children) if (c is Node) find(c, name)?.let { return it }
            return null
        }

        fun endParagraph() {
            // Espacios del principio y del final de la línea fuera: no se ven en el navegador.
            while (inlines.isNotEmpty() && (inlines.first() as? Text)?.text?.isBlank() == true) inlines.removeAt(0)
            (inlines.firstOrNull() as? Text)?.let { t -> inlines[0] = t.copy(text = t.text.trimStart()) }
            while (inlines.isNotEmpty() && (inlines.last() as? Text)?.text?.isBlank() == true) inlines.removeAt(inlines.size - 1)
            (inlines.lastOrNull() as? Text)?.let { t -> inlines[inlines.size - 1] = t.copy(text = t.text.trimEnd()) }
            if (inlines.isNotEmpty()) out += Paragraph(inlines, heading, list, align, quote)
            inlines = ArrayList()
        }

        fun addText(raw: String, f: Format) {
            var s = raw.replace('\r', ' ')
            if (pre == 0) {
                s = s.replace(Regex("[ \\t\\n\\f]+"), " ")
                // Un espacio tras otro (o al principio de la línea) no se ve.
                val last = (inlines.lastOrNull() as? Text)?.text
                if (s.startsWith(" ") && (inlines.isEmpty() || inlines.last() is Break || last?.endsWith(" ") == true)) s = s.substring(1)
                if (s.isEmpty()) return
                inlines += Text(s, f)
            } else {
                val lines = s.split('\n')
                for ((k, line) in lines.withIndex()) {
                    if (k > 0) inlines += Break(f)
                    if (line.isNotEmpty()) inlines += Text(line, f)
                }
            }
        }

        fun walk(n: Node, f0: Format) {
            for (c in n.children) {
                if (c is String) { addText(c, f0); continue }
                c as Node
                val f = format(c, f0)
                when (c.name) {
                    "br" -> inlines += Break(f)
                    "img" -> c.attr("src")?.takeIf { it.isNotBlank() }?.let { src ->
                        val st = style(c)
                        val w = length(st["width"]) ?: c.attr("width")?.toFloatOrNull()?.times(0.75f)
                        val h = length(st["height"]) ?: c.attr("height")?.toFloatOrNull()?.times(0.75f)
                        inlines += Image(src, w, h, c.attr("alt").orEmpty(), f)
                    }
                    "h1", "h2", "h3", "h4", "h5", "h6" -> block(c, f) { heading = c.name[1].digitToInt() }
                    "p", "div", "section", "article", "header", "footer", "main", "nav", "aside", "figure", "figcaption",
                    "address", "center", "dt", "dd", "caption" -> block(c, f) { if (c.name == "center") align = "center" }
                    "blockquote" -> block(c, f) { quote = true }
                    "pre" -> { pre++; block(c, f.copy(font = f.font ?: "Courier New")) {}; pre-- }
                    "hr" -> { endParagraph() }
                    "ul", "ol" -> {
                        endParagraph()
                        val id = if (listStack.isEmpty()) ++lists else listStack.first().first
                        listStack += id to (c.name == "ol")
                        walk(c, f)
                        endParagraph()
                        listStack.removeAt(listStack.size - 1)
                    }
                    "li" -> {
                        endParagraph()
                        val saved = list
                        val top = listStack.lastOrNull() ?: (++lists to false)
                        list = ListRef(top.first, top.second, (listStack.size - 1).coerceIn(0, 8))
                        val savedAlign = align
                        align = alignOf(c) ?: align
                        val before = out.size
                        walk(c, f)
                        endParagraph()
                        // Un elemento vacío también es una línea de la lista.
                        if (out.size == before) out += Paragraph(emptyList(), heading, list, align, quote)
                        list = saved
                        align = savedAlign
                    }
                    "table" -> {
                        endParagraph()
                        table(c, f)?.let { out += it }
                    }
                    else -> walk(c, f)
                }
            }
        }

        /** Un bloque: lo de antes acaba su párrafo, el contenido forma el suyo y luego se vuelve a lo de fuera. */
        fun block(c: Node, f: Format, setup: () -> Unit) {
            endParagraph()
            val sh = heading
            val sa = align
            val sq = quote
            setup()
            align = alignOf(c) ?: align
            walk(c, f)
            endParagraph()
            heading = sh
            align = sa
            quote = sq
        }

        fun table(t: Node, f: Format): Table? {
            val rows = ArrayList<List<Cell>>()
            fun rowsOf(n: Node) {
                for (c in n.children) if (c is Node) when (c.name) {
                    "tr" -> {
                        val cells = ArrayList<Cell>()
                        for (td in c.children) if (td is Node && (td.name == "td" || td.name == "th")) {
                            val inner = Converter()
                            inner.lists = lists
                            val cf = if (td.name == "th") f.copy(bold = true) else f
                            inner.align = alignOf(td) ?: if (td.name == "th") "center" else null
                            inner.walk(td, format(td, cf))
                            inner.endParagraph()
                            lists = maxOf(lists, inner.lists)
                            cells += Cell(inner.out, td.attr("colspan")?.toIntOrNull()?.coerceIn(1, 63) ?: 1, td.name == "th")
                        }
                        if (cells.isNotEmpty()) rows += cells
                    }
                    "thead", "tbody", "tfoot" -> rowsOf(c)
                    "table" -> {}
                    else -> rowsOf(c)
                }
            }
            rowsOf(t)
            return if (rows.isEmpty()) null else Table(rows)
        }
    }

    // ------------------------------------------------------------------ Estilos CSS en línea

    fun style(n: Node): Map<String, String> {
        val s = n.attr("style") ?: return emptyMap()
        val out = HashMap<String, String>()
        for (decl in s.split(';')) {
            val k = decl.substringBefore(':', "").trim().lowercase()
            val v = decl.substringAfter(':', "").trim()
            if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v.removeSuffix("!important").trim()
        }
        return out
    }

    private fun alignOf(n: Node): String? {
        val v = (style(n)["text-align"] ?: n.attr("align"))?.lowercase()?.trim() ?: return null
        return when (v) {
            "center", "-webkit-center" -> "center"
            "right", "end", "-webkit-right" -> "right"
            "justify" -> "both"
            "left", "start" -> "left"
            else -> null
        }
    }

    /** Medida CSS en puntos (pt, px, em sobre 12 pt, cm, mm, in). */
    fun length(v: String?): Float? {
        val s = v?.trim()?.lowercase() ?: return null
        val num = Regex("^(-?[0-9]*\\.?[0-9]+)\\s*([a-z%]*)").find(s) ?: return null
        val x = num.groupValues[1].toFloatOrNull() ?: return null
        return when (num.groupValues[2]) {
            "pt" -> x
            "px", "" -> x * 0.75f
            "em", "rem" -> x * 12f
            "cm" -> x * 72f / 2.54f
            "mm" -> x * 72f / 25.4f
            "in" -> x * 72f
            else -> null
        }
    }

    private val NAMED_COLORS = mapOf(
        "black" to "000000", "white" to "FFFFFF", "red" to "FF0000", "green" to "008000", "blue" to "0000FF",
        "yellow" to "FFFF00", "gray" to "808080", "grey" to "808080", "orange" to "FFA500", "purple" to "800080",
        "navy" to "000080", "maroon" to "800000", "teal" to "008080", "olive" to "808000", "silver" to "C0C0C0",
        "lime" to "00FF00", "aqua" to "00FFFF", "cyan" to "00FFFF", "fuchsia" to "FF00FF", "magenta" to "FF00FF",
    )

    /** Color CSS (#rgb, #rrggbb, rgb(), nombre) en RRGGBB; null si es transparente o no se entiende. */
    fun color(v: String?): String? {
        val s = v?.trim()?.lowercase() ?: return null
        if (s.startsWith("#")) {
            val h = s.substring(1)
            return when (h.length) {
                3 -> h.map { "$it$it" }.joinToString("").uppercase()
                6 -> h.uppercase().takeIf { it.all { c -> c.isDigit() || c in 'A'..'F' } }
                8 -> h.substring(0, 6).uppercase()
                else -> null
            }
        }
        Regex("^rgba?\\(([^)]*)\\)").find(s)?.let { m ->
            val parts = m.groupValues[1].split(',', ' ', '/').filter { it.isNotBlank() }
            if (parts.size >= 4 && (parts[3].trim().toFloatOrNull() ?: 1f) == 0f) return null
            val rgb = parts.take(3).map { p -> if (p.endsWith("%")) (p.dropLast(1).toFloatOrNull() ?: 0f) * 2.55f else p.toFloatOrNull() ?: 0f }
            if (rgb.size < 3) return null
            return rgb.joinToString("") { it.toInt().coerceIn(0, 255).toString(16).padStart(2, '0') }.uppercase()
        }
        return NAMED_COLORS[s]
    }

    /** Formato heredado más el de [n] (etiqueta y estilo en línea). */
    fun format(n: Node, f0: Format): Format {
        var f = f0
        when (n.name) {
            "b", "strong" -> f = f.copy(bold = true)
            "i", "em", "cite", "dfn", "var" -> f = f.copy(italic = true)
            "u", "ins" -> f = f.copy(underline = true)
            "s", "strike", "del" -> f = f.copy(strike = true)
            "sup" -> f = f.copy(superscript = true, subscript = false)
            "sub" -> f = f.copy(subscript = true, superscript = false)
            "code", "kbd", "samp", "tt" -> f = f.copy(font = "Courier New")
            "mark" -> f = f.copy(highlight = "FFFF00")
            "a" -> n.attr("href")?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("javascript:", ignoreCase = true) }?.let { f = f.copy(link = it) }
            "font" -> {
                color(n.attr("color"))?.let { f = f.copy(color = it) }
                n.attr("face")?.let { face -> fontName(face)?.let { f = f.copy(font = it) } }
                n.attr("size")?.toIntOrNull()?.let { s -> f = f.copy(size = listOf(7.5f, 10f, 12f, 13.5f, 18f, 24f, 36f)[(s - 1).coerceIn(0, 6)]) }
            }
            "th" -> f = f.copy(bold = true)
        }
        val st = style(n)
        if (st.isEmpty()) return f
        st["font-weight"]?.lowercase()?.trim()?.let { w ->
            f = f.copy(bold = w == "bold" || w == "bolder" || (w.toIntOrNull() ?: 0) >= 600)
        }
        st["font-style"]?.lowercase()?.let { f = f.copy(italic = it.startsWith("italic") || it.startsWith("oblique")) }
        (st["text-decoration"] ?: st["text-decoration-line"])?.lowercase()?.let { d ->
            if ("underline" in d) f = f.copy(underline = true)
            if ("line-through" in d) f = f.copy(strike = true)
            if (d == "none") f = f.copy(underline = false, strike = false)
        }
        st["vertical-align"]?.lowercase()?.let { v ->
            if (v == "super") f = f.copy(superscript = true, subscript = false)
            if (v == "sub") f = f.copy(subscript = true, superscript = false)
        }
        color(st["color"])?.let { f = f.copy(color = it) }
        (st["background-color"] ?: st["background"])?.let { color(it) }?.takeIf { it != "FFFFFF" && n.name !in setOf("td", "th", "tr", "table", "div", "p", "body") }?.let { f = f.copy(highlight = it) }
        length(st["font-size"])?.takeIf { it in 1f..1638f }?.let { f = f.copy(size = it) }
        st["font-family"]?.let { fam -> fontName(fam)?.let { f = f.copy(font = it) } }
        return f
    }

    /** Primera fuente de la lista CSS que no es genérica (sans-serif, serif…). */
    private fun fontName(families: String): String? =
        families.split(',').map { it.trim().trim('"', '\'') }.firstOrNull {
            it.isNotEmpty() && it.lowercase() !in setOf("sans-serif", "serif", "monospace", "cursive", "fantasy", "system-ui", "-apple-system", "inherit", "initial")
        }
}
