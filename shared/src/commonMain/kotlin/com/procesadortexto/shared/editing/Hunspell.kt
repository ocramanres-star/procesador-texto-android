package com.procesadortexto.shared.editing

/**
 * Lector propio de diccionarios Hunspell (.aff + .dic) para la ortografía (RF-034), sin
 * dependencias: prefijos y sufijos (también dobles, con clases de continuación, y cruzados),
 * REP, MAP y TRY para las sugerencias. Basta para el diccionario español de LibreOffice
 * (RLA-ES), que no usa palabras compuestas. Banderas de un carácter (FLAG UTF-8 o por omisión).
 */
class Hunspell(aff: String, dic: String) : WordChecker {
    private class Affix(val flag: Char, val prefix: Boolean, val cross: Boolean, val strip: String, val add: String, val cont: String, val cond: Regex?)

    /** Palabra del diccionario → sus banderas. */
    private val words = HashMap<String, String>(80_000)

    /** Sufijos por el texto que añaden (y prefijos igual). */
    private val suffixes = HashMap<String, MutableList<Affix>>()
    private val prefixes = HashMap<String, MutableList<Affix>>()
    private var maxSuffix = 0
    private var maxPrefix = 0

    /** Banderas que alguna regla tiene como continuación (sufijo sobre sufijo). */
    private val contFlags = HashSet<Char>()

    private var tryChars = ""
    private val rep = ArrayList<Pair<String, String>>()
    private val maps = ArrayList<String>()

    init {
        parseAff(aff)
        parseDic(dic)
    }

    private fun parseAff(text: String) {
        val headers = HashMap<String, Pair<Boolean, Int>>()
        for (raw in text.lineSequence()) {
            val line = raw.substringBefore('#').trim().takeIf { it.isNotEmpty() } ?: continue
            val f = line.split(Regex("\\s+"))
            when (f[0]) {
                "TRY" -> tryChars = f.getOrElse(1) { "" }
                "REP" -> if (f.size >= 3) rep += f[1].replace('_', ' ') to f[2].replace('_', ' ')
                "MAP" -> if (f.size >= 2 && f[1].toIntOrNull() == null) maps += f[1]
                "PFX", "SFX" -> {
                    val prefix = f[0] == "PFX"
                    val flag = f.getOrNull(1)?.firstOrNull() ?: continue
                    val key = "${f[0]}$flag"
                    if (key !in headers && f.size >= 4 && f[3].toIntOrNull() != null) {
                        headers[key] = (f[2] == "Y") to f[3].toInt()
                        continue
                    }
                    if (f.size < 4) continue
                    val cross = headers[key]?.first ?: false
                    val strip = if (f[2] == "0") "" else f[2]
                    val addField = f[3]
                    val add = addField.substringBefore('/').let { if (it == "0") "" else it }
                    val cont = if ('/' in addField) addField.substringAfter('/') else ""
                    val condText = f.getOrElse(4) { "." }
                    val cond = if (condText == ".") null else runCatching { Regex(if (prefix) "^$condText" else "$condText$") }.getOrNull()
                    val a = Affix(flag, prefix, cross, strip, add, cont, cond)
                    contFlags += cont.toSet()
                    if (prefix) {
                        prefixes.getOrPut(add) { ArrayList() } += a
                        maxPrefix = maxOf(maxPrefix, add.length)
                    } else {
                        suffixes.getOrPut(add) { ArrayList() } += a
                        maxSuffix = maxOf(maxSuffix, add.length)
                    }
                }
            }
        }
    }

    private fun parseDic(text: String) {
        var first = true
        for (raw in text.lineSequence()) {
            if (first) { first = false; if (raw.trim().toIntOrNull() != null) continue }
            val line = raw.substringBefore('\t').trim()
            if (line.isEmpty()) continue
            // "palabra/BANDERAS" (una barra escapada \/ forma parte de la palabra).
            val slash = line.indexOf('/').let { i -> if (i > 0 && line[i - 1] == '\\') line.indexOf('/', i + 1) else i }
            val word = (if (slash > 0) line.substring(0, slash) else line.substringBefore(' ')).replace("\\/", "/")
            val flags = if (slash > 0) line.substring(slash + 1).substringBefore(' ') else ""
            words[word] = (words[word] ?: "") + flags
        }
    }

    val size: Int get() = words.size

    // ------------------------------------------------------------ Comprobar

    override fun isCorrect(word: String): Boolean {
        if (word.isEmpty()) return true
        if (check(word)) return true
        // "Hola" al principio de la oración: vale si "hola" está.
        val lower = word.lowercase()
        if (lower != word && word.drop(1) == lower.drop(1) && check(lower)) return true
        return false
    }

    private fun check(w: String): Boolean {
        if (w in words) return true
        // Sufijo (y sufijo doble).
        if (suffixed(w, null, 0)) return true
        // Prefijo, y prefijo + sufijo cruzados.
        for (len in 1..minOf(maxPrefix, w.length)) {
            val list = prefixes[w.substring(0, len)] ?: continue
            for (p in list) {
                val base = p.strip + w.substring(len)
                if (p.cond != null && !p.cond.containsMatchIn(base)) continue
                if (words[base]?.contains(p.flag) == true) return true
                if (p.cross && suffixed(base, p, 0)) return true
            }
        }
        prefixes[""]?.forEach { p ->
            val base = p.strip + w
            if ((p.cond == null || p.cond.containsMatchIn(base)) && words[base]?.contains(p.flag) == true) return true
        }
        return false
    }

    /** [w] es una raíz con un sufijo (si [needFlag] no es null, la regla debe tener esa continuación… ver abajo). */
    private fun suffixed(w: String, prefix: Affix?, depth: Int, contNeeded: Char? = null): Boolean {
        for (len in 0..minOf(maxSuffix, w.length)) {
            val list = suffixes[w.substring(w.length - len)] ?: continue
            for (s in list) {
                if (prefix != null && !s.cross) continue
                if (contNeeded != null && contNeeded !in s.cont) continue
                val base = w.substring(0, w.length - len) + s.strip
                if (base.isEmpty()) continue
                if (s.cond != null && !s.cond.containsMatchIn(base)) continue
                val flags = words[base]
                if (flags != null && s.flag in flags && (prefix == null || prefix.flag in flags || prefix.flag in s.cont)) return true
                // Sufijo doble: la raíz con otro sufijo cuya continuación es esta bandera (creación → creaciones).
                if (depth == 0 && s.flag in contFlags && prefix == null && suffixed(base, null, 1, s.flag)) return true
            }
        }
        return false
    }

    // ------------------------------------------------------------ Sugerencias

    override fun suggest(word: String, max: Int): List<String> {
        // Candidatos con su peso (menos = mejor): REP y MAP (fallos típicos, tildes), luego letra que
        // falta, sobra o está al revés, y por último letra cambiada; a igual peso, más principio común.
        val found = LinkedHashMap<String, Int>()
        val cap = word.firstOrNull()?.isUpperCase() == true
        val w = if (cap) word.lowercase() else word
        fun tryAdd(c: String, weight: Int) {
            if (c == w || found.size >= 200) return
            val old = found[c]
            if (old != null) { if (weight < old) found[c] = weight; return }
            if (check(c)) found[c] = weight
        }
        // Nombre propio escrito en minúscula: "madrid" → "Madrid".
        if (!cap) word.replaceFirstChar { it.uppercase() }.let { if (check(it)) found[it] = 0 }
        // REP: fallos habituales (v/b, ll/y, z/s…).
        for ((from, to) in rep) {
            var i = w.indexOf(from)
            while (i >= 0) {
                tryAdd(w.substring(0, i) + to + w.substring(i + from.length), 0)
                i = w.indexOf(from, i + 1)
            }
        }
        // MAP: tildes que faltan o sobran.
        for (i in w.indices) for (m in maps) if (w[i] in m) for (c in m) if (c != w[i] && !c.isUpperCase()) tryAdd(w.substring(0, i) + c + w.substring(i + 1), 0)
        val letters = tryChars.filter { !it.isUpperCase() }.ifEmpty { "aeiosnrtlcdumpbgvfhzjqñyxk" }
        // Dos letras al revés.
        for (i in 0 until w.length - 1) tryAdd(w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2), 1)
        // Una letra que falta.
        for (i in 0..w.length) for (c in letters) tryAdd(w.substring(0, i) + c + w.substring(i), 1)
        // Una letra de más.
        for (i in w.indices) tryAdd(w.removeRange(i, i + 1), 1)
        // Una letra cambiada.
        for (i in w.indices) for (c in letters) if (c != w[i]) tryAdd(w.substring(0, i) + c + w.substring(i + 1), 2)
        // Dos palabras juntas.
        for (i in 2..w.length - 2) {
            val a = w.substring(0, i)
            val b = w.substring(i)
            if (check(a) && check(b)) found.putIfAbsent("$a $b", 3)
        }
        fun common(c: String): Int { var k = 0; while (k < c.length && k < w.length && c[k].lowercaseChar() == w[k]) k++; return k }
        return found.entries.sortedWith(compareBy({ it.value }, { -common(it.key) })).take(max)
            .map { it.key }.map { if (cap) it.replaceFirstChar { c -> c.uppercase() } else it }
    }
}
