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
    // Lo que se puede cambiar además en el cuadro Estilos (RF-062).
    /** Estilo de carácter (w:type="character") en lugar de párrafo. */
    val character: Boolean = false,
    val underline: Boolean = false,
    /** Sangrías en cm; [firstLineCm] negativa = francesa. */
    val indentLeftCm: Float = 0f,
    val indentRightCm: Float = 0f,
    val firstLineCm: Float = 0f,
    /** "auto" (interlineado en líneas), "exact" o "atLeast" (interlineado en puntos). */
    val lineRule: String = "auto",
    val borderTop: Boolean = false,
    val borderBottom: Boolean = false,
    /** Nombre de Word del estilo en que se basa (null = Normal) y del párrafo siguiente (null = Normal). */
    val basedOn: String? = null,
    val next: String? = null,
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

        private val RULES = mapOf("multiple" to "auto", "exacto" to "exact", "minimo" to "atLeast")
        private val BORDERS = setOf("ninguno", "superior", "inferior", "ambos")

        private fun optional(e: Map<String, Any?>, key: String, what: String, range: ClosedFloatingPointRange<Float>): Float =
            if (e[key] == null) 0f else number(e, key, what, range)

        /**
         * Objeto de estilos.json para [spec], en una sola línea como los de serie (RF-062: guardar
         * el estilo también para documentos nuevos). Solo lleva las claves nuevas si no son las de omisión.
         */
        fun specJson(spec: StyleSpec): String {
            fun q(s: String) = Json.write(s).trim()
            fun n(f: Float): String = if (f == f.toInt().toFloat()) f.toInt().toString() else ((f * 100).roundToIntCompat() / 100.0).toString()
            val align = ALIGNMENTS.entries.firstOrNull { it.value == spec.alignment }?.key ?: "izquierda"
            val sb = StringBuilder("{ ")
            sb.append("\"nombre\": ${q(spec.name)}, \"word\": ${q(spec.wordName)}, ")
            if (spec.character) sb.append("\"tipo\": \"caracter\", ")
            sb.append("\"fuente\": ${q(spec.font)}, \"tamano\": ${n(spec.sizePt)}, \"negrita\": ${spec.bold}, \"cursiva\": ${spec.italic}, ")
            if (spec.underline) sb.append("\"subrayado\": true, ")
            sb.append("\"color\": ${q(spec.color ?: "automatico")}, \"alineacion\": \"$align\", ")
            if (spec.lineRule != "auto") sb.append("\"reglaInterlineado\": \"${RULES.entries.first { it.value == spec.lineRule }.key}\", ")
            sb.append("\"interlineado\": ${n(spec.lineSpacing)}, \"espacioAntes\": ${n(spec.spaceBeforePt)}, \"espacioDespues\": ${n(spec.spaceAfterPt)}")
            if (spec.indentLeftCm != 0f) sb.append(", \"sangriaIzquierda\": ${n(spec.indentLeftCm)}")
            if (spec.indentRightCm != 0f) sb.append(", \"sangriaDerecha\": ${n(spec.indentRightCm)}")
            if (spec.firstLineCm != 0f) sb.append(", \"sangriaEspecial\": ${n(spec.firstLineCm)}")
            val borders = when {
                spec.borderTop && spec.borderBottom -> "ambos"
                spec.borderTop -> "superior"
                spec.borderBottom -> "inferior"
                else -> null
            }
            borders?.let { sb.append(", \"bordes\": \"$it\"") }
            spec.basedOn?.let { sb.append(", \"basadoEn\": ${q(it)}") }
            spec.next?.let { sb.append(", \"siguiente\": ${q(it)}") }
            sb.append(" }")
            return sb.toString()
        }

        /**
         * estilos.json con [spec] cambiado o añadido en "estilos", sin tocar el resto del archivo
         * (comentarios incluidos): se sustituye el objeto con el mismo "word" o se añade al final.
         */
        fun upsertStyle(text: String, spec: StyleSpec): String {
            val key = Regex("\"estilos\"\\s*:\\s*\\[").find(text) ?: throw ConfigException("estilos.json no tiene \"estilos\"")
            val open = key.range.last
            val objects = ArrayList<IntRange>()
            var depth = 0
            var start = -1
            var close = -1
            var i = open + 1
            while (i < text.length && close < 0) {
                val c = text[i]
                when {
                    c == '"' -> { i++; while (i < text.length && text[i] != '"') { if (text[i] == '\\') i++; i++ } }
                    c == '/' && text.getOrNull(i + 1) == '/' -> while (i < text.length && text[i] != '\n') i++
                    c == '{' || c == '[' -> { if (depth == 0 && c == '{') start = i; depth++ }
                    c == '}' || c == ']' -> {
                        if (depth == 0) close = i else {
                            depth--
                            if (depth == 0 && c == '}') objects += start..i
                        }
                    }
                }
                i++
            }
            if (close < 0) throw ConfigException("\"estilos\" no se cierra")
            val json = specJson(spec)
            for (r in objects) {
                val word = (Json.parse(text.substring(r)) as? Map<*, *>)?.get("word") as? String
                if (word.equals(spec.wordName, ignoreCase = true)) return text.replaceRange(r, json)
            }
            val last = objects.lastOrNull() ?: return text.replaceRange(close, close, "\n    $json\n  ")
            return text.replaceRange(last.last + 1, last.last + 1, ",\n    $json")
        }

        private fun Float.roundToIntCompat(): Int = kotlin.math.round(this).toInt()

        private val ALIGNMENTS = mapOf("izquierda" to "left", "centro" to "center", "derecha" to "right", "justificada" to "both")

        fun parse(json: Any?): StylesConfig {
            val o = json.asObject("El archivo")
            val styles = o["estilos"].asList("\"estilos\"").mapIndexed { k, item ->
                val e = item.asObject("El estilo ${k + 1}")
                val what = "En el estilo ${k + 1}"
                val name = e["nombre"].asText("$what, \"nombre\"")
                val word = e["word"].asText("$what, \"word\"")
                // Los nombres de Word conocidos se escriben como Word; los demás son estilos propios (RF-062).
                if (word.isBlank()) throw ConfigException("$what, \"word\" está vacío")
                val color = (e["color"] ?: "automatico").asText("$what, \"color\"")
                val hex = if (color == "automatico") null else color.removePrefix("#").uppercase().also {
                    if (it.length != 6 || it.any { c -> c !in "0123456789ABCDEF" }) throw ConfigException("$what, \"color\" debe ser \"automatico\" o RRGGBB")
                }
                val align = (e["alineacion"] ?: "izquierda").asText("$what, \"alineacion\"")
                val kind = (e["tipo"] ?: "parrafo").asText("$what, \"tipo\"")
                if (kind != "parrafo" && kind != "caracter") throw ConfigException("$what, \"tipo\" debe ser parrafo o caracter")
                val rule = (e["reglaInterlineado"] ?: "multiple").asText("$what, \"reglaInterlineado\"")
                val borders = (e["bordes"] ?: "ninguno").asText("$what, \"bordes\"")
                if (borders !in BORDERS) throw ConfigException("$what, \"bordes\" debe ser ninguno, superior, inferior o ambos")
                StyleSpec(
                    name = name,
                    wordName = KNOWN_WORD_NAMES.firstOrNull { it.equals(word, ignoreCase = true) } ?: word,
                    character = kind == "caracter",
                    underline = flag(e, "subrayado", what),
                    indentLeftCm = optional(e, "sangriaIzquierda", what, -55f..55f),
                    indentRightCm = optional(e, "sangriaDerecha", what, -55f..55f),
                    firstLineCm = optional(e, "sangriaEspecial", what, -55f..55f),
                    lineRule = RULES[rule] ?: throw ConfigException("$what, \"reglaInterlineado\" debe ser multiple, exacto o minimo"),
                    borderTop = borders == "superior" || borders == "ambos",
                    borderBottom = borders == "inferior" || borders == "ambos",
                    basedOn = (e["basadoEn"])?.asText("$what, \"basadoEn\""),
                    next = (e["siguiente"])?.asText("$what, \"siguiente\""),
                    font = e["fuente"].asText("$what, \"fuente\""),
                    sizePt = number(e, "tamano", what, 1f..1638f),
                    bold = flag(e, "negrita", what),
                    italic = flag(e, "cursiva", what),
                    color = hex,
                    alignment = ALIGNMENTS[align] ?: throw ConfigException("$what, \"alineacion\" debe ser izquierda, centro, derecha o justificada"),
                    lineSpacing = number(e, "interlineado", what, if (rule == "multiple") 0.06f..132f else 0.7f..1584f),
                    spaceBeforePt = number(e, "espacioAntes", what, 0f..1584f),
                    spaceAfterPt = number(e, "espacioDespues", what, 0f..1584f),
                )
            }
            styles.groupBy { it.wordName.lowercase() }.values.firstOrNull { it.size > 1 }?.let {
                throw ConfigException("hay dos estilos con \"word\": \"${it.first().wordName}\"")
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
