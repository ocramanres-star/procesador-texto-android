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
    /** Con "numero" en la forma de Word (%1.%2.), el tipo de número del nivel: 1, a, A, i o I. */
    val kind: Char = '1',
)

/** Un estilo de lista numerada (RF-010): su estilo de párrafo y sus 9 niveles. */
data class NumberedListSpec(val name: String, val wordName: String, val levels: List<ListLevelSpec>)

/**
 * estilos.json: los estilos del documento y los niveles de las listas (RF-009, RF-010).
 * [styles] incluye un estilo de párrafo por cada lista numerada, para la galería.
 */
data class StylesConfig(
    val styles: List<StyleSpec>,
    val numberedLists: List<NumberedListSpec>,
    val bullets: List<ListLevelSpec>,
) {
    /** Niveles de la primera lista numerada, la del botón Lista numerada. */
    val numbered: List<ListLevelSpec> get() = numberedLists.first().levels

    fun byWordName(wordName: String): StyleSpec? = styles.firstOrNull { it.wordName.equals(wordName, ignoreCase = true) }

    /** Lista numerada que lleva el estilo con ese nombre de Word, o null. */
    fun numberedListFor(wordName: String): NumberedListSpec? = numberedLists.firstOrNull { it.wordName.equals(wordName, ignoreCase = true) }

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
            val listStyle = styles.firstOrNull { it.wordName == "List Number" } ?: styles.first { it.wordName == "Normal" }
            val lists = if (o.containsKey("listasNumeradas")) {
                val all = o["listasNumeradas"].asList("\"listasNumeradas\"")
                if (all.isEmpty()) throw ConfigException("\"listasNumeradas\" necesita al menos una lista")
                all.mapIndexed { k, item ->
                    val e = item.asObject("\"listasNumeradas\", lista ${k + 1}")
                    val name = e["nombre"].asText("En \"listasNumeradas\", lista ${k + 1}, \"nombre\"")
                    // La primera es la de Word ("List Number"); las demás son estilos propios con su nombre.
                    val word = if (k == 0) "List Number" else name
                    NumberedListSpec(name, word, levels(e["niveles"], "listasNumeradas\", lista ${k + 1}, \"niveles", bullet = false))
                }
            } else {
                listOf(NumberedListSpec(listStyle.name, "List Number", levels(o["listaNumerada"], "listaNumerada", bullet = false)))
            }
            val names = HashSet<String>()
            for (l in lists) if (!names.add(l.wordName.lowercase()) || (l.wordName != "List Number" && styles.any { it.wordName.equals(l.wordName, ignoreCase = true) })) {
                throw ConfigException("hay dos estilos que se llaman \"${l.name}\"")
            }
            // Cada lista numerada extra es un estilo de párrafo más, con el formato de "Lista numerada".
            val extra = lists.drop(1).map { listStyle.copy(name = it.name, wordName = it.wordName) }
            val at = styles.indexOfFirst { it.wordName == "List Number" }.let { if (it < 0) styles.size else it + 1 }
            val allStyles = styles.take(at) + extra + styles.drop(at)
            return StylesConfig(allStyles, lists, levels(o["listaVinetas"], "listaVinetas", bullet = true))
        }

        private fun levels(value: Any?, key: String, bullet: Boolean): List<ListLevelSpec> {
            val list = value.asList("\"$key\"")
            if (list.size != 9) throw ConfigException("\"$key\" debe tener 9 niveles, como Word")
            return list.mapIndexed { k, item ->
                val e = item.asObject("\"$key\", nivel ${k + 1}")
                val what = "En \"$key\", nivel ${k + 1}"
                val pattern = if (bullet) {
                    e["vineta"].asText("$what, \"vineta\"").also { if (it.isEmpty()) throw ConfigException("$what, \"vineta\" está vacía") }
                } else {
                    e["numero"].asText("$what, \"numero\"").also {
                        if ('%' in it) {
                            if (!Regex("%[1-9]").containsMatchIn(it)) throw ConfigException("$what, \"numero\" con % necesita %1, %2… como en Word")
                            if (Regex("%([1-9])").findAll(it).any { m -> m.groupValues[1].toInt() > k + 1 }) throw ConfigException("$what, \"numero\" no puede usar niveles inferiores")
                        } else {
                            val n = it.count { c -> c in NUMBER_KINDS }
                            if (n == 0) throw ConfigException("$what, \"numero\" debe contener 1, a, A, i o I (p. ej. \"1.\", \"a)\" o \"1.1.\")")
                            if (n > k + 1) throw ConfigException("$what, \"numero\" tiene más números que niveles hay por encima")
                        }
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
                    kind = (e["formato"] ?: "1").asText("$what, \"formato\"").let {
                        if (it.length != 1 || it[0] !in NUMBER_KINDS) throw ConfigException("$what, \"formato\" debe ser 1, a, A, i o I")
                        it[0]
                    },
                )
            }
        }

        /**
         * Letras que indican el tipo de número en "numero": 1 → 1, 2, 3; a → a, b, c; i → i, ii, iii…
         * Si hay varias ("1.1."), las anteriores repiten los números de los niveles de encima.
         */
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
