package com.procesadortexto.shared.editing

/** Posición del cursor: párrafo (por orden en el documento) y posición dentro de su texto. */
data class DocPos(val paragraph: Int, val offset: Int) : Comparable<DocPos> {
    override fun compareTo(other: DocPos): Int =
        if (paragraph != other.paragraph) paragraph.compareTo(other.paragraph) else offset.compareTo(other.offset)
}

/** Selección de [anchor] (donde empezó) a [focus] (donde está el cursor), como en Word. */
data class Selection(val anchor: DocPos, val focus: DocPos = anchor) {
    val start: DocPos get() = minOf(anchor, focus)
    val end: DocPos get() = maxOf(anchor, focus)
    val isCollapsed: Boolean get() = anchor == focus

    companion object {
        val START = Selection(DocPos(0, 0))
    }
}

/** Formato de carácter que se activa o desactiva con un botón o un atajo (RF-007). */
enum class Toggle { BOLD, ITALIC, UNDERLINE, STRIKE, SUPERSCRIPT, SUBSCRIPT }

/** Alineación de párrafo (RF-008). */
enum class ParagraphAlign(val ooxml: String) { LEFT("left"), CENTER("center"), RIGHT("right"), JUSTIFY("both") }

/** Un cambio de formato de carácter que se aplica a cada run afectado (RF-007, RF-016). */
sealed interface RunChange {
    /** Clave para el formato pendiente: un cambio del mismo tipo sustituye al anterior. */
    val key: String

    data class Switch(val toggle: Toggle, val on: Boolean) : RunChange {
        override val key: String get() = when (toggle) {
            Toggle.SUPERSCRIPT, Toggle.SUBSCRIPT -> "vertAlign"
            else -> toggle.name
        }
    }

    /** Tamaño en puntos (w:sz y w:szCs, en medios puntos). */
    data class Size(val pt: Float) : RunChange {
        override val key: String get() = "size"
    }

    /** Aumentar o reducir tamaño por los pasos de Word, según el tamaño de cada trozo. */
    data class Grow(val up: Boolean) : RunChange {
        override val key: String get() = "size"
    }

    /** Fuente (w:rFonts ascii, hAnsi y cs, sin las del tema). */
    data class Font(val name: String) : RunChange {
        override val key: String get() = "font"
    }

    /** Color RRGGBB (w:color); null = automático. */
    data class Color(val hex: String?) : RunChange {
        override val key: String get() = "color"
    }

    /** Resaltado de Word (w:highlight: yellow, green…); null = sin color. */
    data class Highlight(val name: String?) : RunChange {
        override val key: String get() = "highlight"
    }

    /** Borrar formato: quita todo el formato directo del texto. */
    data object Clear : RunChange {
        override val key: String get() = "clear"
    }
}

/** Tamaños de la lista de Word; aumentar y reducir saltan entre ellos. */
val WORD_FONT_SIZES = listOf(8f, 9f, 10f, 11f, 12f, 14f, 16f, 18f, 20f, 22f, 24f, 26f, 28f, 36f, 48f, 72f)

fun nextFontSize(current: Float, up: Boolean): Float = if (up) {
    WORD_FONT_SIZES.firstOrNull { it > current + 0.01f } ?: ((current / 10f).toInt() * 10f + 10f).coerceAtMost(1638f)
} else {
    WORD_FONT_SIZES.lastOrNull { it < current - 0.01f } ?: (current - 1f).coerceAtLeast(1f)
}
