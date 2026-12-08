package com.procesadortexto.shared.docx.xml

/** El XML no se ha podido leer. La parte se conserva sin tocar (DOCX-001). */
class XmlFormatException(message: String) : Exception(message)

/**
 * Árbol XML "sin pérdidas" para el motor .docx (DT-002).
 *
 * A diferencia de un parser XML normal, guarda el texto original de cada etiqueta,
 * de cada texto (con sus entidades tal como estaban) y de los comentarios e
 * instrucciones de proceso. Si nadie modifica un nodo, se vuelve a escribir byte a
 * byte igual que en el archivo original. Solo se regenera el texto de lo que la app
 * cambie, igual que hace Word con los elementos que conoce (DOCX-001).
 */
sealed class XmlNode {
    /** Elemento que contiene este nodo, o null si está en el nivel superior del documento. */
    var parent: XmlElement? = null
        internal set

    internal abstract fun writeTo(out: StringBuilder)

    /** Copia independiente del nodo y de todo lo que contiene. */
    abstract fun deepCopy(): XmlNode

    fun toXmlString(): String = StringBuilder().also { writeTo(it) }.toString()
}

/** Texto entre etiquetas. [raw] conserva las entidades (&amp;, &#x41;…) tal como venían. */
class XmlText(raw: String) : XmlNode() {
    var raw: String = raw
        private set

    /** Texto ya decodificado (sin entidades). */
    var text: String
        get() = XmlEscaping.decode(raw)
        set(value) {
            raw = XmlEscaping.escapeText(value)
        }

    override fun writeTo(out: StringBuilder) {
        out.append(raw)
    }

    override fun deepCopy(): XmlNode = XmlText(raw)
}

/** Nodo que se conserva literalmente y la app no interpreta. */
class XmlRaw(val kind: Kind, val raw: String) : XmlNode() {
    enum class Kind { PROCESSING_INSTRUCTION, COMMENT, CDATA, DOCTYPE }

    override fun writeTo(out: StringBuilder) {
        out.append(raw)
    }

    override fun deepCopy(): XmlNode = XmlRaw(kind, raw)
}

/** Un atributo; [rawValue] es el valor tal como estaba escrito, sin las comillas. */
class XmlAttribute(val name: String, val rawValue: String) {
    val value: String get() = XmlEscaping.decode(rawValue)
    val prefix: String get() = name.substringBefore(':', "")
    val localName: String get() = name.substringAfter(':')
}

class XmlElement(
    /** Nombre con prefijo, p. ej. "w:p". */
    val name: String,
    attributes: List<XmlAttribute> = emptyList(),
) : XmlNode() {
    private val attributeList = attributes.toMutableList()
    private val childList = mutableListOf<XmlNode>()

    // Texto original de la etiqueta de apertura y de cierre. null = se genera al escribir.
    internal var startTagRaw: String? = null
    internal var endTagRaw: String? = null
    internal var selfClosing: Boolean = false

    val prefix: String get() = name.substringBefore(':', "")
    val localName: String get() = name.substringAfter(':')

    val attributes: List<XmlAttribute> get() = attributeList
    val children: List<XmlNode> get() = childList
    val childElements: List<XmlElement> get() = childList.filterIsInstance<XmlElement>()

    /** Espacio de nombres del elemento, según las declaraciones xmlns en vigor. */
    val namespaceUri: String? get() = resolvePrefix(prefix)

    fun resolvePrefix(prefix: String): String? {
        val declaration = if (prefix.isEmpty()) "xmlns" else "xmlns:$prefix"
        var e: XmlElement? = this
        while (e != null) {
            e.attributeList.firstOrNull { it.name == declaration }?.let { return it.value }
            e = e.parent
        }
        return if (prefix == "xml") "http://www.w3.org/XML/1998/namespace" else null
    }

    /** Valor de un atributo por su nombre con prefijo (p. ej. "w:val"). */
    fun attribute(name: String): String? = attributeList.firstOrNull { it.name == name }?.value

    /** Valor de un atributo por espacio de nombres y nombre local. */
    fun attribute(namespaceUri: String?, localName: String): String? = attributeList.firstOrNull {
        it.localName == localName && !it.name.startsWith("xmlns") &&
            (if (it.prefix.isEmpty()) namespaceUri == null else resolvePrefix(it.prefix) == namespaceUri)
    }?.value

    fun setAttribute(name: String, value: String) {
        val index = attributeList.indexOfFirst { it.name == name }
        val attribute = XmlAttribute(name, XmlEscaping.escapeAttribute(value))
        if (index >= 0) attributeList[index] = attribute else attributeList += attribute
        startTagRaw = null
    }

    fun removeAttribute(name: String) {
        if (attributeList.removeAll { it.name == name }) startTagRaw = null
    }

    fun addChild(node: XmlNode, index: Int = childList.size) {
        node.parent?.removeChild(node)
        node.parent = this
        childList.add(index, node)
        if (selfClosing) {
            selfClosing = false
            startTagRaw = null
        }
    }

    fun removeChild(node: XmlNode) {
        if (childList.remove(node)) node.parent = null
    }

    /** Recorre este elemento y todos sus descendientes. */
    fun descendantsAndSelf(): Sequence<XmlElement> = sequence {
        val stack = ArrayDeque<XmlElement>()
        stack.addLast(this@XmlElement)
        while (stack.isNotEmpty()) {
            val e = stack.removeLast()
            yield(e)
            for (i in e.childList.indices.reversed()) (e.childList[i] as? XmlElement)?.let { stack.addLast(it) }
        }
    }

    override fun writeTo(out: StringBuilder) {
        val start = startTagRaw
        // Un elemento nuevo o modificado sin hijos se escribe abreviado (<w:b/>), como hace Word.
        val empty = childList.isEmpty() && (selfClosing || start == null)
        if (start != null) {
            out.append(start)
        } else {
            out.append('<').append(name)
            for (a in attributeList) out.append(' ').append(a.name).append("=\"").append(a.rawValue).append('"')
            out.append(if (empty) "/>" else ">")
        }
        if (empty) return
        for (child in childList) child.writeTo(out)
        out.append(endTagRaw ?: "</$name>")
    }

    /** Quita todos los hijos. */
    fun removeAllChildren() {
        for (c in childList) c.parent = null
        childList.clear()
    }

    /** Posición de [node] entre los hijos, o -1. */
    fun indexOf(node: XmlNode): Int = childList.indexOfFirst { it === node }

    /** Copia profunda que conserva el texto original de etiquetas y textos (para deshacer, RF-006). */
    override fun deepCopy(): XmlElement {
        val copy = XmlElement(name, attributeList.toList())
        copy.startTagRaw = startTagRaw
        copy.endTagRaw = endTagRaw
        copy.selfClosing = selfClosing
        for (c in childList) copy.appendParsedChild(c.deepCopy())
        return copy
    }

    internal fun appendParsedChild(node: XmlNode) {
        node.parent = this
        childList += node
    }
}

/** Documento XML completo: declaración, comentarios y el elemento raíz, en orden. */
class XmlDocument internal constructor(
    private val nodes: MutableList<XmlNode>,
    /** El archivo original empezaba con la marca de orden de bytes de UTF-8. */
    val hasUtf8Bom: Boolean,
) {
    val topLevelNodes: List<XmlNode> get() = nodes

    val root: XmlElement get() = nodes.first { it is XmlElement } as XmlElement

    fun toXmlString(): String = StringBuilder().also { sb -> nodes.forEach { it.writeTo(sb) } }.toString()

    fun toBytes(): ByteArray {
        val body = toXmlString().encodeToByteArray()
        return if (hasUtf8Bom) UTF8_BOM + body else body
    }

    companion object {
        private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

        /** Lee un documento XML en UTF-8. */
        fun parse(bytes: ByteArray): XmlDocument {
            val bom = bytes.size >= 3 && bytes[0] == UTF8_BOM[0] && bytes[1] == UTF8_BOM[1] && bytes[2] == UTF8_BOM[2]
            if (bytes.size >= 2 && ((bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) || (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()))) {
                throw XmlFormatException("XML en UTF-16: todavía no se admite")
            }
            val text = try {
                bytes.decodeToString(if (bom) 3 else 0, bytes.size, throwOnInvalidSequence = true)
            } catch (e: CharacterCodingException) {
                throw XmlFormatException("El XML no está en UTF-8 válido")
            }
            return XmlDocument(XmlParser(text).parseDocument(), bom)
        }

        fun parse(text: String): XmlDocument = XmlDocument(XmlParser(text).parseDocument(), false)

        /**
         * Lee el XML y comprueba que al volver a escribirlo sale idéntico byte a byte.
         * Devuelve null si no es así: en ese caso la parte se conserva sin interpretar,
         * para no perder nada nunca (DOCX-001).
         */
        fun parseLossless(bytes: ByteArray): XmlDocument? {
            val document = try {
                parse(bytes)
            } catch (_: XmlFormatException) {
                return null
            }
            return if (document.toBytes().contentEquals(bytes)) document else null
        }
    }
}

internal object XmlEscaping {
    fun escapeText(s: String): String = buildString(s.length) {
        for (c in s) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            else -> append(c)
        }
    }

    fun escapeAttribute(s: String): String = buildString(s.length) {
        for (c in s) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\t' -> append("&#x9;")
            '\n' -> append("&#xA;")
            '\r' -> append("&#xD;")
            else -> append(c)
        }
    }

    fun decode(raw: String): String {
        if ('&' !in raw) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '&') {
                val end = raw.indexOf(';', i)
                if (end > i) {
                    val entity = raw.substring(i + 1, end)
                    val decoded = when {
                        entity == "lt" -> "<"
                        entity == "gt" -> ">"
                        entity == "amp" -> "&"
                        entity == "quot" -> "\""
                        entity == "apos" -> "'"
                        entity.startsWith("#x") || entity.startsWith("#X") -> entity.substring(2).toIntOrNull(16)?.let(::codePointToString)
                        entity.startsWith("#") -> entity.substring(1).toIntOrNull()?.let(::codePointToString)
                        else -> null
                    }
                    if (decoded != null) {
                        sb.append(decoded)
                        i = end + 1
                        continue
                    }
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun codePointToString(cp: Int): String? = when {
        cp < 0 || cp > 0x10FFFF -> null
        cp < 0x10000 -> cp.toChar().toString()
        else -> {
            val v = cp - 0x10000
            charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
        }
    }
}

private class XmlParser(private val s: String) {
    private var pos = 0

    fun parseDocument(): MutableList<XmlNode> {
        val top = mutableListOf<XmlNode>()
        val stack = ArrayList<XmlElement>()
        var rootSeen = false

        fun add(node: XmlNode) {
            if (stack.isEmpty()) {
                if (node is XmlText && node.raw.isNotBlank()) fail("texto fuera del elemento raíz")
                top += node
            } else {
                stack.last().appendParsedChild(node)
            }
        }

        while (pos < s.length) {
            when {
                s.startsWith("<?", pos) -> add(XmlRaw(XmlRaw.Kind.PROCESSING_INSTRUCTION, until("?>")))
                s.startsWith("<!--", pos) -> add(XmlRaw(XmlRaw.Kind.COMMENT, until("-->")))
                s.startsWith("<![CDATA[", pos) -> {
                    if (stack.isEmpty()) fail("CDATA fuera del elemento raíz")
                    add(XmlRaw(XmlRaw.Kind.CDATA, until("]]>")))
                }
                s.startsWith("<!DOCTYPE", pos) -> {
                    if (rootSeen || stack.isNotEmpty()) fail("DOCTYPE mal colocado")
                    add(XmlRaw(XmlRaw.Kind.DOCTYPE, doctype()))
                }
                s.startsWith("</", pos) -> {
                    val start = pos
                    pos += 2
                    val name = name()
                    skipWhitespace()
                    expect('>')
                    val open = stack.removeLastOrNull() ?: fail("etiqueta de cierre </$name> sin apertura")
                    if (open.name != name) fail("se esperaba </${open.name}> y hay </$name>")
                    open.endTagRaw = s.substring(start, pos)
                }
                s[pos] == '<' -> {
                    if (stack.isEmpty()) {
                        if (rootSeen) fail("hay más de un elemento raíz")
                        rootSeen = true
                    }
                    val element = startTag()
                    add(element)
                    if (!element.selfClosing) stack += element
                }
                else -> {
                    val start = pos
                    val next = s.indexOf('<', pos).let { if (it < 0) s.length else it }
                    pos = next
                    add(XmlText(s.substring(start, next)))
                }
            }
        }
        if (stack.isNotEmpty()) fail("falta cerrar <${stack.last().name}>")
        if (!rootSeen) fail("no hay elemento raíz")
        return top
    }

    private fun startTag(): XmlElement {
        val start = pos
        pos++ // '<'
        val name = name()
        val attributes = mutableListOf<XmlAttribute>()
        while (true) {
            val hadSpace = skipWhitespace()
            if (pos >= s.length) fail("etiqueta <$name> sin terminar")
            when {
                s.startsWith("/>", pos) -> {
                    pos += 2
                    return XmlElement(name, attributes).also { it.startTagRaw = s.substring(start, pos); it.selfClosing = true }
                }
                s[pos] == '>' -> {
                    pos++
                    return XmlElement(name, attributes).also { it.startTagRaw = s.substring(start, pos) }
                }
                else -> {
                    if (!hadSpace) fail("falta un espacio entre atributos en <$name>")
                    val attrName = name()
                    skipWhitespace()
                    expect('=')
                    skipWhitespace()
                    val quote = s.getOrNull(pos) ?: fail("atributo sin valor")
                    if (quote != '"' && quote != '\'') fail("valor de atributo sin comillas en <$name>")
                    pos++
                    val end = s.indexOf(quote, pos)
                    if (end < 0) fail("valor de atributo sin cerrar en <$name>")
                    val raw = s.substring(pos, end)
                    if ('<' in raw) fail("carácter < en un atributo de <$name>")
                    if (attributes.any { it.name == attrName }) fail("atributo $attrName repetido en <$name>")
                    attributes += XmlAttribute(attrName, raw)
                    pos = end + 1
                }
            }
        }
    }

    private fun name(): String {
        val start = pos
        while (pos < s.length && !s[pos].isWhitespace() && s[pos] !in "/>=<\"'") pos++
        if (pos == start) fail("nombre XML vacío")
        return s.substring(start, pos)
    }

    private fun skipWhitespace(): Boolean {
        val start = pos
        while (pos < s.length && s[pos].isXmlSpace()) pos++
        return pos > start
    }

    private fun Char.isXmlSpace() = this == ' ' || this == '\t' || this == '\n' || this == '\r'

    private fun expect(c: Char) {
        if (s.getOrNull(pos) != c) fail("se esperaba '$c'")
        pos++
    }

    private fun until(terminator: String): String {
        val end = s.indexOf(terminator, pos)
        if (end < 0) fail("falta \"$terminator\"")
        val start = pos
        pos = end + terminator.length
        return s.substring(start, pos)
    }

    private fun doctype(): String {
        val start = pos
        var depth = 0
        var quote: Char? = null
        while (pos < s.length) {
            val c = s[pos++]
            when {
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                c == '[' -> depth++
                c == ']' -> depth--
                c == '>' && depth == 0 -> return s.substring(start, pos)
            }
        }
        fail("DOCTYPE sin terminar")
    }

    private fun fail(message: String): Nothing {
        val line = s.substring(0, pos.coerceAtMost(s.length)).count { it == '\n' } + 1
        throw XmlFormatException("XML no válido (línea $line): $message")
    }
}
