package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.StylesConfig

/** Un estilo de la lista del cuadro Estilos (RF-062). */
data class StyleEntry(
    val id: String,
    /** Nombre que se ve ("Título 1"). */
    val name: String,
    /** Nombre interno (w:name: "heading 1"). */
    val wordName: String,
    val character: Boolean,
    /** Estilo de Word (no se puede renombrar ni eliminar). */
    val builtIn: Boolean,
    val inUse: Boolean,
)

/**
 * Lo que se ve y se cambia en el cuadro Modificar estilo (RF-062), como en Word: con los valores
 * efectivos (heredados incluidos). Al guardar solo se escribe lo que difiere del estilo base.
 * Medidas en puntos; [lineValue] en líneas con [lineRule] "auto" y en puntos con "exact"/"atLeast".
 */
data class StyleForm(
    val name: String,
    val character: Boolean = false,
    /** styleId del estilo base, o null. */
    val basedOn: String? = null,
    /** styleId del estilo del párrafo siguiente (null = el mismo). */
    val next: String? = null,
    val font: String = "Calibri",
    val sizePt: Float = 11f,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    /** RRGGBB, o null = automático. */
    val color: String? = null,
    val alignment: ParagraphAlign = ParagraphAlign.LEFT,
    val left: Float = 0f,
    val right: Float = 0f,
    /** Negativa = sangría francesa. */
    val firstLine: Float = 0f,
    val before: Float = 0f,
    val after: Float = 0f,
    val lineRule: String = "auto",
    val lineValue: Float = 1f,
    val borderTop: Boolean = false,
    val borderBottom: Boolean = false,
)

/** Nombres de los estilos de Word en español, como los muestra Word (RF-062). */
object StyleNames {
    private val SPANISH = mapOf(
        "normal" to "Normal", "title" to "Título", "subtitle" to "Subtítulo", "quote" to "Cita", "intense quote" to "Cita destacada",
        "list bullet" to "Lista con viñetas", "list number" to "Lista numerada", "list paragraph" to "Párrafo de lista",
        "no spacing" to "Sin espaciado", "hyperlink" to "Hipervínculo", "header" to "Encabezado", "footer" to "Pie de página",
        "strong" to "Texto en negrita", "emphasis" to "Énfasis", "subtle emphasis" to "Énfasis sutil", "intense emphasis" to "Énfasis intenso",
        "caption" to "Descripción", "footnote text" to "Texto nota pie", "footnote reference" to "Referencia de nota al pie", "endnote text" to "Texto nota final", "endnote reference" to "Referencia de nota al final",
        "default paragraph font" to "Fuente de párrafo predeter.", "toc heading" to "TDC Título",
    )

    /** Estilos de Word que no se pueden eliminar (como en Word). */
    private val UNDELETABLE = setOf("normal", "default paragraph font") + (1..9).map { "heading $it" }

    fun display(wordName: String, config: StylesConfig? = null): String {
        config?.byWordName(wordName)?.let { return it.name }
        val lower = wordName.lowercase()
        SPANISH[lower]?.let { return it }
        Regex("heading (\\d)").matchEntire(lower)?.let { return "Título ${it.groupValues[1]}" }
        Regex("toc (\\d)").matchEntire(lower)?.let { return "TDC ${it.groupValues[1]}" }
        return wordName
    }

    /** Nombre de Word de un estilo de Word (en inglés), o el mismo si es propio. */
    fun isBuiltIn(wordName: String): Boolean {
        val lower = wordName.lowercase()
        return lower in SPANISH || Regex("(heading|toc) \\d").matches(lower)
    }

    fun deletable(wordName: String): Boolean = wordName.lowercase() !in UNDELETABLE
}
