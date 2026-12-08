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
