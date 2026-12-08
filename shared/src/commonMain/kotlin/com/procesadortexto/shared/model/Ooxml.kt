package com.procesadortexto.shared.model

import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.docx.xml.XmlText

/** Utilidades para leer WordprocessingML por nombre local (válido con cualquier prefijo). */
internal object Ooxml {
    fun XmlElement.child(localName: String): XmlElement? = childElements.firstOrNull { it.localName == localName }

    fun XmlElement.children(localName: String): List<XmlElement> = childElements.filter { it.localName == localName }

    /** Atributo por nombre local, sin importar el prefijo (w:val, val…). */
    fun XmlElement.attr(localName: String): String? =
        attributes.firstOrNull { it.localName == localName && !it.name.startsWith("xmlns") }?.value

    /** Atributo w:val. */
    val XmlElement.value: String? get() = attr("val")

    /** Propiedad booleana de OOXML: presente sin valor = activa; "0", "false", "off" = desactivada. */
    fun XmlElement.flag(): Boolean = when (value?.lowercase()) {
        null, "1", "true", "on" -> true
        else -> false
    }

    fun XmlElement.flagChild(localName: String): Boolean? = child(localName)?.flag()

    /** Texto contenido (concatenando los nodos de texto directos). */
    val XmlElement.textContent: String
        get() = buildString { for (c in children) if (c is XmlText) append(c.text) }

    fun twips(v: String?): Float? = v?.trim()?.let { parseNumber(it) }?.let { it / 20f }

    fun halfPoints(v: String?): Float? = v?.trim()?.let { parseNumber(it) }?.let { it / 2f }

    fun emu(v: String?): Float? = v?.trim()?.toLongOrNull()?.let { it / 12700f }

    /** Número OOXML: entero, decimal o con unidades ("1440", "2.5in", "12pt", "2cm", "20mm"). */
    fun parseNumber(s: String): Float? {
        s.toFloatOrNull()?.let { return it }
        val units = mapOf("pt" to 20f, "in" to 1440f, "cm" to 566.929f, "mm" to 56.6929f, "pc" to 240f, "pi" to 240f)
        for ((suffix, toTwips) in units) {
            if (s.endsWith(suffix)) return s.dropLast(suffix.length).toFloatOrNull()?.let { it * toTwips }
        }
        return null
    }

    /** Color "RRGGBB" → ARGB opaco; "auto" o inválido = null. */
    fun color(v: String?): Long? {
        if (v == null || v.equals("auto", true) || v.length != 6) return null
        return v.toLongOrNull(16)?.let { 0xFF000000L or it }
    }

    /** Colores de resaltado de Word (w:highlight). */
    fun highlightColor(v: String?): Long? = when (v) {
        "yellow" -> 0xFFFFFF00
        "green" -> 0xFF00FF00
        "cyan" -> 0xFF00FFFF
        "magenta" -> 0xFFFF00FF
        "blue" -> 0xFF0000FF
        "red" -> 0xFFFF0000
        "darkBlue" -> 0xFF000080
        "darkCyan" -> 0xFF008080
        "darkGreen" -> 0xFF008000
        "darkMagenta" -> 0xFF800080
        "darkRed" -> 0xFF800000
        "darkYellow" -> 0xFF808000
        "darkGray" -> 0xFF808080
        "lightGray" -> 0xFFC0C0C0
        "black" -> 0xFF000000
        "white" -> 0xFFFFFFFF
        else -> null
    }
}
