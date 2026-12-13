package com.procesadortexto.shared.editing

/** Arreglo propuesto: sustituir [start, end) del párrafo por [text]; [label] es lo que se ve en el menú. */
data class ProofFix(val label: String, val start: Int, val end: Int, val text: String, val personal: Boolean = false)

/**
 * Fallo encontrado por el revisor (RF-034) en un párrafo: [start, end) se subraya en rojo
 * ondulado si es ortografía ([spelling]) o en azul con doble línea si es gramática,
 * puntuación o espaciado. [word] es la palabra (ortografía) o el texto marcado.
 */
data class ProofIssue(val start: Int, val end: Int, val spelling: Boolean, val message: String, val fixes: List<ProofFix>, val word: String)

/** Diccionario para la ortografía (RF-034). */
interface WordChecker {
    fun isCorrect(word: String): Boolean
    fun suggest(word: String, max: Int = 5): List<String>
}

/**
 * Revisor ortográfico y gramatical en español, sin conexión (RF-034). La ortografía la da un
 * [WordChecker] (puede no haber); la gramática son reglas propias como las de Word: espacios
 * dobles, espacio antes de signo, signos repetidos, palabra repetida, falta de ¿ o ¡ y
 * mayúscula al comienzo de la oración.
 */
class Proofreader(
    var words: WordChecker? = null,
    /** Palabras del diccionario personal (diccionario.json): también se sugieren, marcadas. */
    val personal: () -> Set<String> = { emptySet() },
    /** Palabras de "Agregar al diccionario" y de "Omitir todo", en minúsculas o tal cual. */
    val accepted: () -> Set<String> = { emptySet() },
) {
    /** Reglas de gramática propias (son del español: con otro idioma solo hay ortografía). */
    var grammarRules: Boolean = true

    fun check(text: String): List<ProofIssue> {
        val out = ArrayList<ProofIssue>()
        if (grammarRules) out += grammar(text)
        words?.let { out += spelling(text, it) }
        // Si una zona tiene ortografía y gramática a la vez, manda la ortografía (como Word).
        return out.filter { g -> g.spelling || out.none { s -> s.spelling && s.start < g.end && g.start < s.end } }.sortedBy { it.start }
    }

    /** Arreglos de [issue]: los de gramática ya vienen; los de ortografía son las sugerencias del diccionario. */
    fun fixesFor(issue: ProofIssue, max: Int = 5): List<ProofFix> {
        if (!issue.spelling) return issue.fixes
        // Primero las del diccionario personal que se parecen (a 1 o 2 letras de distancia), como Word.
        val w = issue.word.lowercase()
        val mine = personal().map { it to editDistance(w, it.lowercase()) }
            .filter { (p, d) -> d in 1..(if (w.length <= 4) 1 else 2) && p.lowercase() != w }
            .sortedWith(compareBy({ it.second }, { it.first })).take(3).map { it.first }
            .map { matchCase(issue.word, it) }
        val dict = words?.suggest(issue.word, max).orEmpty().filter { d -> mine.none { it.equals(d, ignoreCase = true) } }
        return mine.map { ProofFix(it, issue.start, issue.end, it, personal = true) } +
            dict.take((max - mine.size).coerceAtLeast(2)).map { ProofFix(it, issue.start, issue.end, it) }
    }

    /** [word] con la mayúscula inicial de [model] (si el modelo la lleva y la palabra no). */
    private fun matchCase(model: String, word: String): String =
        if (model.firstOrNull()?.isUpperCase() == true && word.firstOrNull()?.isLowerCase() == true) word.replaceFirstChar { it.uppercaseChar() } else word

    /** Distancia de edición con trasposición (Damerau-Levenshtein restringida). */
    private fun editDistance(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 2) return 99
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }

    // ------------------------------------------------------------ Ortografía

    private fun spelling(text: String, dict: WordChecker): List<ProofIssue> {
        val ok = accepted()
        val out = ArrayList<ProofIssue>()
        for (w in tokens(text)) {
            val word = w.text
            if (word.length < 2 && word.lowercase() !in SINGLE_LETTER_ERRORS) continue
            // Como las opciones por omisión de Word: se omiten las palabras en MAYÚSCULAS y con números.
            if (word.any { it.isDigit() }) continue
            if (word.length > 1 && word.all { !it.isLetter() || it.isUpperCase() }) continue
            if (word in ok || word.lowercase() in ok) continue
            if (inUrl(text, w.start, w.end)) continue
            if (dict.isCorrect(word)) continue
            // Las sugerencias se buscan al abrir el menú (fixesFor): buscarlas para todas es lento.
            out += ProofIssue(w.start, w.end, true, "Error ortográfico", emptyList(), word)
        }
        return out
    }

    class Token(val text: String, val start: Int, val end: Int)

    /** Palabras: letras (con tildes, ñ, ü) y apóstrofos o guiones entre letras. */
    fun tokens(text: String): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        while (i < text.length) {
            if (!text[i].isLetterOrDigit()) { i++; continue }
            val s = i
            while (i < text.length && (text[i].isLetterOrDigit() || ((text[i] == '\'' || text[i] == '’' || text[i] == '-') && i + 1 < text.length && text[i + 1].isLetter() && i > s))) i++
            out += Token(text.substring(s, i), s, i)
        }
        return out
    }

    private fun inUrl(text: String, start: Int, end: Int): Boolean {
        var a = start
        while (a > 0 && !text[a - 1].isWhitespace()) a--
        var b = end
        while (b < text.length && !text[b].isWhitespace()) b++
        val chunk = text.substring(a, b)
        return "@" in chunk || "://" in chunk || chunk.startsWith("www.") || Regex("\\.[a-z]{2,4}/").containsMatchIn(chunk)
    }

    // ------------------------------------------------------------ Gramática, puntuación y espaciado

    fun grammar(text: String): List<ProofIssue> {
        val out = ArrayList<ProofIssue>()
        // Espacios de más entre palabras.
        Regex("(?<=\\S)( {2,})(?=\\S)").findAll(text).forEach { m ->
            out += ProofIssue(m.range.first, m.range.last + 1, false, "Espacios de más", listOf(ProofFix("Un solo espacio", m.range.first, m.range.last + 1, " ")), m.value)
        }
        // Espacio antes de , . ; : ) ? ! (no los puntos suspensivos de "y ...": también se marcan, como Word).
        Regex("(?<=\\S)( +)([,.;:)?!»%])").findAll(text).forEach { m ->
            val sp = m.groups[1]!!.range
            val sign = m.groups[2]!!.value
            out += ProofIssue(sp.first, sp.last + 2, false, "Espacio antes de \"$sign\"", listOf(ProofFix(sign, sp.first, sp.last + 2, sign)), m.value)
        }
        // Signos repetidos: ",," ";;" "::" ".." (pero no "...").
        Regex("(?<![.])([,;:])\\1+|(?<![.])\\.\\.(?![.])").findAll(text).forEach { m ->
            val one = m.value.first().toString()
            out += ProofIssue(m.range.first, m.range.last + 1, false, "Signo repetido", listOf(ProofFix(if (one == ".") "." else one, m.range.first, m.range.last + 1, one)), m.value)
        }
        // Palabra repetida: "es es".
        val toks = tokens(text)
        for (i in 1 until toks.size) {
            val a = toks[i - 1]
            val b = toks[i]
            if (a.text.equals(b.text, ignoreCase = true) && a.text.any { it.isLetter() } && text.substring(a.end, b.start).all { it == ' ' } && b.start > a.end &&
                a.text.lowercase() !in ALLOWED_REPEATS
            ) {
                out += ProofIssue(a.start, b.end, false, "Palabra repetida", listOf(ProofFix("Eliminar palabra repetida", a.end, b.end, "")), text.substring(a.start, b.end))
            }
        }
        // Oraciones: ¿ ¡ que faltan y mayúscula al principio.
        for ((s, e) in sentences(text)) {
            val sentence = text.substring(s, e)
            for ((close, open, name) in listOf(Triple('?', '¿', "interrogación"), Triple('!', '¡', "exclamación"))) {
                val k = sentence.indexOf(close)
                if (k >= 0 && open !in sentence.substring(0, k)) {
                    // Desde el inicio de la oración (o tras el último signo de apertura que no sea este).
                    out += ProofIssue(s, s + k + 1, false, "Falta el signo de apertura de $name ($open)", listOf(ProofFix("Añadir $open al principio", s, s, open.toString())), sentence.substring(0, k + 1))
                }
            }
            val li = sentence.indexOfFirst { it.isLetter() }
            if (li < 0) continue
            val first = s + li
            // Solo si antes de la letra no hay nada más que comillas, paréntesis o signos de apertura.
            if (text.substring(s, first).any { it !in "¿¡\"'«“(" && !it.isWhitespace() }) continue
            val c = text[first]
            if (c.isLowerCase() && !startsAfterAbbreviation(text, s)) {
                var we = first
                while (we < text.length && text[we].isLetter()) we++
                val w = text.substring(first, we)
                if (w.length > 1 || s == 0 || text.substring(0, s).trimEnd().lastOrNull() in listOf('.', '?', '!')) {
                    out += ProofIssue(first, we, false, "Mayúscula al comienzo de la oración", listOf(ProofFix(w.replaceFirstChar { it.uppercase() }, first, we, w.replaceFirstChar { it.uppercase() })), w)
                }
            }
        }
        return out
    }

    /** Oraciones del párrafo: [inicio, fin) hasta . ? ! (incluido) o el final. */
    private fun sentences(text: String): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var s = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '.' || c == '?' || c == '!') {
                var e = i + 1
                while (e < text.length && text[e] in ".?!»\"”)") e++
                // Un punto entre cifras o letras (3.5, www.x) no acaba la oración.
                if (c == '.' && e < text.length && !text[e].isWhitespace()) { i = e; continue }
                out += s to e
                s = e
                while (s < text.length && text[s].isWhitespace()) s++
                i = s
                continue
            }
            i++
        }
        if (s < text.length) out += s to text.length
        return out
    }

    /** La oración que empieza en [s] sigue a una abreviatura ("p. ej.", "etc.", "Sr.", una inicial). */
    private fun startsAfterAbbreviation(text: String, s: Int): Boolean {
        val before = text.substring(0, s).trimEnd()
        if (!before.endsWith(".")) return false
        val w = before.dropLast(1).takeLastWhile { it.isLetter() || it == '.' }.lowercase()
        return w.length <= 1 || w in ABBREVIATIONS || w.substringAfterLast('.') in ABBREVIATIONS
    }

    companion object {
        val ABBREVIATIONS = setOf(
            "etc", "ej", "p", "pág", "págs", "sr", "sra", "srta", "dr", "dra", "ud", "uds", "vd", "vds", "núm", "n", "art", "cap", "fig",
            "aprox", "av", "avda", "c", "cf", "dto", "ed", "lic", "ing", "prof", "s", "ss", "vol", "tel", "pp", "vs", "admón", "atte",
        )

        /** "que que" o "como como" a veces son correctos; se dejan sin marcar los más habituales. */
        val ALLOWED_REPEATS = setOf("que", "no", "si", "sí", "ja", "je", "bla", "muy", "poco", "tan")

        /** Letras sueltas que no son palabras en español (las que sí lo son: a, e, o, u, y). */
        val SINGLE_LETTER_ERRORS = emptySet<String>()
    }
}
