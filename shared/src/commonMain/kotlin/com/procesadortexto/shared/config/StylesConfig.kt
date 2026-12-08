package com.procesadortexto.shared.config

/**
 * Un estilo de estilos.json (RF-009). [wordName] es el nombre interno de Word ("heading 1"),
 * con el que se reconoce el estilo en cualquier .docx aunque Word lo muestre traducido.
 */
data class StyleSpec(
    val name: String,
    val wordName: String,
    val font: String,
    val sizePt: Float,
    val bold: Boolean = false,
    val italic: Boolean = false,
    /** RRGGBB, o null = automático. */
    val color: String? = null,
    /** "left", "center", "right" o "both" (valores de w:jc). */
    val alignment: String = "left",
    val lineSpacing: Float = 1.15f,
    val spaceBeforePt: Float = 0f,
    val spaceAfterPt: Float = 0f,
)

/** Un nivel de lista de estilos.json (RF-010). Posiciones en cm desde el margen izquierdo. */
data class ListLevelSpec(
    /** Número ("1.", "a)", "(i)") o viñeta ("•", "o", "▪"). */
    val pattern: String,
    val numberCm: Float,
    val textCm: Float,
    val lineSpacing: Float,
    val spaceBeforePt: Float,
    val spaceAfterPt: Float,
)

/** estilos.json: los estilos del documento y los niveles de las listas (RF-009, RF-010). */
data class StylesConfig(
    val styles: List<StyleSpec>,
    val numbered: List<ListLevelSpec>,
    val bullets: List<ListLevelSpec>,
) {
    fun byWordName(wordName: String): StyleSpec? = styles.firstOrNull { it.wordName.equals(wordName, ignoreCase = true) }

    companion object {
        val DEFAULT: StylesConfig by lazy { parse(Json.parse(Defaults.ESTILOS)) }

        /** Nombres internos de Word de los estilos que la app sabe crear. */
        val KNOWN_WORD_NAMES = listOf(
            "Normal", "Title", "Subtitle", "heading 1", "heading 2", "heading 3", "Quote", "List Bullet", "List Number",
        )

        private val ALIGNMENTS = mapOf("izquierda" to "left", "centro" to "center", "derecha" to "right", "justificada" to "both")

        fun parse(json: Any?): StylesConfig {
            val o = json.asObject("El archivo")
            val styles = o["estilos"].asList("\"estilos\"").mapIndexed { k, item ->
                val e = item.asObject("El estilo ${k + 1}")
                val what = "En el estilo ${k + 1}"
                val name = e["nombre"].asText("$what, \"nombre\"")
                val word = e["word"].asText("$what, \"word\"")
                if (KNOWN_WORD_NAMES.none { it.equals(word, ignoreCase = true) }) {
                    throw ConfigException("$what, \"word\" debe ser uno de: ${KNOWN_WORD_NAMES.joinToString(", ")}")
                }
                val color = (e["color"] ?: "automatico").asText("$what, \"color\"")
                val hex = if (color == "automatico") null else color.removePrefix("#").uppercase().also {
                    if (it.length != 6 || it.any { c -> c !in "0123456789ABCDEF" }) throw ConfigException("$what, \"color\" debe ser \"automatico\" o RRGGBB")
                }
                val align = (e["alineacion"] ?: "izquierda").asText("$what, \"alineacion\"")
                StyleSpec(
                    name = name,
                    wordName = KNOWN_WORD_NAMES.first { it.equals(word, ignoreCase = true) },
                    font = e["fuente"].asText("$what, \"fuente\""),
                    sizePt = number(e, "tamano", what, 1f..1638f),
                    bold = flag(e, "negrita", what),
                    italic = flag(e, "cursiva", what),
                    color = hex,
                    alignment = ALIGNMENTS[align] ?: throw ConfigException("$what, \"alineacion\" debe ser izquierda, centro, derecha o justificada"),
                    lineSpacing = number(e, "interlineado", what, 0.06f..132f),
                    spaceBeforePt = number(e, "espacioAntes", what, 0f..1584f),
                    spaceAfterPt = number(e, "espacioDespues", what, 0f..1584f),
                )
            }
            if (styles.none { it.wordName == "Normal" }) throw ConfigException("falta el estilo Normal (\"word\": \"Normal\")")
            return StylesConfig(styles, levels(o, "listaNumerada", bullet = false), levels(o, "listaVinetas", bullet = true))
        }

        private fun levels(o: Map<String, Any?>, key: String, bullet: Boolean): List<ListLevelSpec> {
            val list = o[key].asList("\"$key\"")
            if (list.size != 9) throw ConfigException("\"$key\" debe tener 9 niveles, como Word")
            return list.mapIndexed { k, item ->
                val e = item.asObject("\"$key\", nivel ${k + 1}")
                val what = "En \"$key\", nivel ${k + 1}"
                val pattern = if (bullet) {
                    e["vineta"].asText("$what, \"vineta\"").also { if (it.isEmpty()) throw ConfigException("$what, \"vineta\" está vacía") }
                } else {
                    e["numero"].asText("$what, \"numero\"").also {
                        if (it.none { c -> c in NUMBER_KINDS }) throw ConfigException("$what, \"numero\" debe contener 1, a, A, i o I (p. ej. \"1.\" o \"a)\")")
                    }
                }
                val number = number(e, "posicionNumero", what, 0f..55f)
                val text = number(e, "posicionTexto", what, 0f..55f)
                ListLevelSpec(
                    pattern = pattern,
                    numberCm = number,
                    textCm = text,
                    lineSpacing = number(e, "interlineado", what, 0.06f..132f),
                    spaceBeforePt = number(e, "espacioAntes", what, 0f..1584f),
                    spaceAfterPt = number(e, "espacioDespues", what, 0f..1584f),
                )
            }
        }

        /** Letras que indican el tipo de número en "numero": 1 → 1, 2, 3; a → a, b, c; i → i, ii, iii… */
        const val NUMBER_KINDS = "1aAiI"

        private fun number(e: Map<String, Any?>, key: String, what: String, range: ClosedFloatingPointRange<Float>): Float {
            val v = e[key] ?: throw ConfigException("$what, falta \"$key\"")
            val n = (v as? Double)?.toFloat() ?: throw ConfigException("$what, \"$key\" debe ser un número")
            if (n !in range) throw ConfigException("$what, \"$key\" está fuera de rango")
            return n
        }

        private fun flag(e: Map<String, Any?>, key: String, what: String): Boolean =
            (e[key] ?: false) as? Boolean ?: throw ConfigException("$what, \"$key\" debe ser true o false")
    }
}
