package com.procesadortexto.shared.math

/**
 * Formato lineal de las ecuaciones (el "UnicodeMath" del formato lineal de Word, RF-019):
 * `a/b` fracción, `x^2` y `x_i` índices, `√(x)` raíz, `∑_(i=1)^n▒x` sumatorio, `■(a&b@c&d)`
 * matriz, `sin⁡x` función, `"texto"` texto normal y `⬚` hueco por rellenar.
 *
 * [parse] lo convierte en un árbol (que se escribe como OMML) y [write] hace lo contrario
 * para editar cualquier ecuación, también las de Word.
 */
object LinearMath {
    /** Hueco vacío (m:e vacío), como el recuadro punteado de Word. */
    const val PLACEHOLDER = "⬚"

    /** Aplicación de función (U+2061): separa el nombre de la función de su argumento. */
    const val FUNCTION_APPLY = "⁡"

    fun parse(text: String, shortcuts: Map<String, String> = emptyMap()): MathRow {
        val prepared = expandShortcuts(text, shortcuts)
            .replace("<=", "≤").replace(">=", "≥").replace("->", "→").replace("+-", "±")
        return LinearParser(prepared).parseAll()
    }

    /**
     * Como [parse], pero cada carácter recuerda de qué parte de [text] sale (MText.src, MDelim.begSrc…)
     * y los huecos vacíos quedan como MText("") con su posición: con esto se coloca el cursor
     * dentro de la ecuación ya construida (RF-019). Se dibuja igual que [parse].
     */
    fun parseTracked(text: String, shortcuts: Map<String, String> = emptyMap()): MathRow {
        val sb = StringBuilder()
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        fun put(value: String, from: Int, to: Int) {
            for (c in value) {
                sb.append(c)
                starts += from
                ends += to
            }
        }
        var i = 0
        val pairs = mapOf("<=" to "≤", ">=" to "≥", "->" to "→", "+-" to "±")
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && shortcuts.isNotEmpty()) {
                var j = i + 1
                while (j < text.length && text[j].isLetter()) j++
                val value = shortcuts[text.substring(i, j)]
                if (value != null && j > i + 1) {
                    val to = if (j < text.length && text[j] == ' ') j + 1 else j
                    put(value, i, to)
                    i = to
                    continue
                }
            }
            if (i + 1 < text.length) {
                val pair = pairs[text.substring(i, i + 2)]
                if (pair != null) {
                    put(pair, i, i + 2)
                    i += 2
                    continue
                }
            }
            put(c.toString(), i, i + 1)
            i++
        }
        return LinearParser(sb.toString(), Spans(starts.toIntArray(), ends.toIntArray(), text.length)).parseAll()
    }

    /** Por cada carácter (UTF-16) del texto preparado, su inicio y su fin en el texto original. */
    internal class Spans(val starts: IntArray, val ends: IntArray, val length: Int)

    /**
     * Sustituye los atajos `\nombre` (p. ej. `\alpha`, `\frac`) que van seguidos de algo que no
     * es una letra, como la autocorrección matemática de Word (RF-020).
     */
    fun expandShortcuts(text: String, shortcuts: Map<String, String>): String {
        if ('\\' !in text || shortcuts.isEmpty()) return text
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\') {
                var j = i + 1
                while (j < text.length && text[j].isLetter()) j++
                val name = text.substring(i, j)
                val value = shortcuts[name]
                if (value != null && j > i + 1) {
                    sb.append(value)
                    // El espacio que dispara el atajo no forma parte de la ecuación.
                    i = if (j < text.length && text[j] == ' ') j + 1 else j
                    continue
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    /**
     * Formato lineal de [row]. Con [grouped], cada hueco de una estructura (exponente, denominador,
     * argumento de función…) va entre 〖〗, como al escribirla: así, al volver a editar una ecuación,
     * Tab sale de la estructura igual que mientras se escribía (RF-019).
     */
    fun write(row: MathRow, grouped: Boolean = false): String = LinearWriter(grouped).row(row)

    /** Texto del editor con su selección (de [start] a [end]). */
    data class Edit(val text: String, val start: Int, val end: Int)

    /**
     * Autocorrección matemática al escribir (RF-020): si lo último escrito antes del cursor es
     * un espacio tras `\nombre` con atajo, lo sustituye. Si el resultado es una estructura con
     * huecos (⬚), deja seleccionado el primero para escribir encima, como Word.
     */
    fun autocorrect(text: String, cursor: Int, shortcuts: Map<String, String>, grouped: Boolean = false): Edit? {
        if (cursor <= 0 || cursor > text.length || text[cursor - 1] != ' ') return null
        val end = cursor - 1
        var i = end
        while (i > 0 && text[i - 1].isLetter()) i--
        if (i == end || i == 0 || text[i - 1] != '\\') return null
        val value = shortcuts[text.substring(i - 1, end)] ?: return null
        return insert(text, i - 1, cursor, value, grouped)
    }

    /**
     * Cada hueco ⬚ de una estructura nueva va entre 〖〗 (grupo invisible): lo que se escriba en él,
     * también espacios y operadores, se queda dentro hasta pulsar Tab o → (como Word, RF-019).
     */
    fun groupSlots(value: String): String = value.replace(PLACEHOLDER, "〖$PLACEHOLDER〗")

    /** Pone [value] en lugar de text[from, to) y selecciona su primer hueco (o deja el cursor detrás). */
    fun insert(text: String, from: Int, to: Int, value: String, grouped: Boolean = false): Edit {
        val v = if (grouped) groupSlots(value) else value
        return insertRaw(text, from, to, v)
    }

    private fun insertRaw(text: String, from: Int, to: Int, value: String): Edit {
        val result = text.substring(0, from) + value + text.substring(to)
        val ph = value.indexOf(PLACEHOLDER)
        return if (ph >= 0) Edit(result, from + ph, from + ph + PLACEHOLDER.length) else Edit(result, from + value.length, from + value.length)
    }

    /** Siguiente hueco (⬚) desde [from], volviendo al principio si hace falta (tecla Tab). */
    fun nextPlaceholder(text: String, from: Int): Int? {
        val k = text.indexOf(PLACEHOLDER, from)
        if (k >= 0) return k
        return text.indexOf(PLACEHOLDER).takeIf { it >= 0 }
    }
}

private class LinearParser(text: String, spans: LinearMath.Spans? = null) {
    /** Índice UTF-16 en el texto preparado de cada punto de código. */
    private val units = ArrayList<Int>()
    private val cps: IntArray = run {
        val out = ArrayList<Int>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            units += i
            if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
                out += 0x10000 + ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
                i += 2
            } else {
                out += c.code
                i++
            }
        }
        out.toIntArray()
    }
    private var i = 0

    // ------------------------------------------------------------ Posiciones en el texto (solo al editar)

    private val tracked = spans != null
    private val srcStart: IntArray? = spans?.let { sp -> IntArray(cps.size) { k -> sp.starts[units[k]] } }
    private val srcEnd: IntArray? = spans?.let { sp ->
        IntArray(cps.size) { k -> sp.ends[if (cps[k] > 0xFFFF) units[k] + 1 else units[k]] }
    }
    private val srcLength = spans?.length ?: 0

    /** Dónde empieza en el texto original el punto de código [k] (o el final, si no hay). */
    private fun startOf(k: Int): Int = srcStart?.let { if (k < it.size) it[k] else srcLength } ?: -1

    private fun spanOf(from: Int, to: Int): IntArray? {
        if (!tracked) return null
        val out = IntArray((to - from) * 2)
        for (k in from until to) {
            out[(k - from) * 2] = srcStart!![k]
            out[(k - from) * 2 + 1] = srcEnd!![k]
        }
        return out
    }

    /** Texto de un solo punto de código que sale del [k]. */
    private fun textAt(k: Int, s: String, upright: Boolean = false) = MText(s, upright = upright, src = spanOf(k, k + 1))

    /** Hueco vacío en la posición actual (lo que se escriba irá aquí); sin seguimiento, nada. */
    private fun emptyHere(at: Int = i): MathRow = if (tracked) listOf(MText("", src = intArrayOf(startOf(at), startOf(at)))) else emptyList()

    private fun orEmptyHere(r: MathRow, at: Int = i): MathRow = if (r.isEmpty()) emptyHere(at) else r

    /** Cierres que esperan los grupos abiertos (para |x| y los paréntesis). */
    private val closers = ArrayList<Int>()

    private fun peek(k: Int = 0): Int = if (i + k < cps.size) cps[i + k] else -1

    private fun str(cp: Int): String = if (cp <= 0xFFFF) cp.toChar().toString() else {
        val v = cp - 0x10000
        charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
    }

    fun parseAll(): MathRow {
        val out = ArrayList<MathNode>()
        while (i < cps.size) {
            out += row()
            // Un cierre sin apertura se queda como texto.
            if (i < cps.size) {
                out += textAt(i, str(cps[i]))
                i++
            }
        }
        return orEmptyHere(clean(out), 0)
    }

    // ------------------------------------------------------------ Filas

    private fun isStop(c: Int): Boolean {
        if (c == -1) return true
        if (c == '&'.code || c == '@'.code || c == '│'.code) return closers.isNotEmpty()
        if (c in CLOSE_SET || c == '┤'.code || c == '〗'.code) return closers.isNotEmpty()
        if (c == '|'.code || c == '‖'.code) return closers.lastOrNull() == c
        return false
    }

    private fun isOperator(c: Int): Boolean = c >= 0 && c < 0x10000 && (c.toChar() in MathChars.BINARY || c.toChar() in MathChars.RELATIONS || c.toChar() in ",;:" || c == '-'.code || c == '*'.code)

    /** Una fila hasta un cierre, '&', '@' o el final. */
    private fun row(): MutableList<MathNode> {
        val items = ArrayList<MathNode>()
        var boundary = 0
        while (true) {
            val c = peek()
            if (isStop(c)) break
            when {
                c == ' '.code -> {
                    // El espacio se ve en la ecuación (petición de Ocram, 2026-12-10) y separa, como en Word.
                    items += textAt(i, " ")
                    i++
                    boundary = items.size
                }
                c == '\t'.code || c == FA || c == ZWSP -> {
                    i++
                    boundary = items.size
                }
                c == '/'.code || c == '¦'.code -> {
                    i++
                    val num = items.subList(boundary, items.size).filter { it !is MMark }
                    repeat(num.size) { items.removeAt(items.size - 1) }
                    val den = ArrayList<MathNode>()
                    if (peek() == '-'.code || peek() == '−'.code) {
                        den += textAt(i, "−")
                        i++
                    }
                    while (!isStop(peek()) && !isOperator(peek()) && peek() != ' '.code && peek() != '/'.code && peek() != '¦'.code) {
                        den += factorWithPostfix() ?: break
                    }
                    items += MFrac(orEmptyHere(unwrap(num), i - 1), orEmptyHere(unwrap(den)), if (c == '¦'.code) "noBar" else "bar")
                    if (tracked) items += MMark(startOf(i))
                }
                isOperator(c) -> {
                    items += textAt(i, if (c == '-'.code) "−" else str(c))
                    i++
                    boundary = items.size
                }
                else -> {
                    val f = factorWithPostfix()
                    if (f == null) {
                        items += textAt(i, str(c))
                        i++
                    } else {
                        items += f
                        // Al editar: el cursor puede ir justo detrás de una estructura (salir de una raíz…).
                        if (tracked && f !is MText) items += MMark(startOf(i))
                    }
                }
            }
        }
        return items
    }

    // ------------------------------------------------------------ Factores

    private fun factorWithPostfix(): MathNode? {
        var base = factor() ?: return null
        while (true) {
            val c = peek()
            when {
                c == '_'.code || c == '^'.code -> {
                    var sub: MathRow? = null
                    var sup: MathRow? = null
                    while (peek() == '_'.code || peek() == '^'.code) {
                        val k = cps[i++]
                        val a = scriptArg()
                        if (k == '_'.code && sub == null) sub = a else if (k == '^'.code && sup == null) sup = a else break
                    }
                    base = if (base is MText && isFunctionLike(base) && sub != null && sup == null && base.text in LIMIT_FUNCTIONS) {
                        MLim(true, listOf(base), sub)
                    } else {
                        val (prefix, b) = splitForScript(base)
                        val s = MScript(baseRow(b), sub, sup)
                        if (prefix != null) return groupOf(listOf(prefix, s)) else s
                    }
                }
                c >= 0 && MathChars.isCombining(c) -> {
                    i++
                    val (prefix, b) = splitForScript(base)
                    val a = MAcc(str(c), baseRow(b))
                    if (prefix != null) return groupOf(listOf(prefix, a)) else base = a
                }
                c == '┬'.code || c == '┴'.code -> {
                    i++
                    base = MLim(c == '┬'.code, baseRow(base), scriptArg())
                }
                else -> break
            }
        }
        if (base is MText && isFunctionLike(base) || (base is MLim && (base.base.singleOrNull() as? MText)?.let { isFunctionLike(it) } == true) ||
            (base is MScript && (base.base.singleOrNull() as? MText)?.let { isFunctionLike(it) } == true)
        ) {
            // Función: el argumento es el siguiente factor (como "sin x" o "lim┬(n→∞) a_n").
            while (peek() == ' '.code || peek() == FA) i++
            val c = peek()
            val node = if (isStop(c) || isOperator(c) || c == '/'.code) null else factorWithPostfix()
            val arg = when {
                node == null -> emptyHere()
                // Argumento escrito en el campo de la función con algún operador (sin⁡〖x+1〗): se ve
                // entre paréntesis, sin(x+1), como pidió Ocram (2026-12-11); el campo se conserva.
                node is MDelim && node.beg == GROUP_OPEN && node.items.firstOrNull()?.any { isOperatorNode(it) } == true ->
                    listOf(MDelim("(", ")", "|", node.items, node.begSrc, node.endSrc))
                else -> baseRow(node)
            }
            return MFunc(listOf(base), orEmptyHere(arg))
        }
        return base
    }

    private fun isFunctionLike(t: MText) = t.upright && t.text in MathChars.FUNCTIONS

    private fun isOperatorNode(n: MathNode) = n is MText && n.text.length == 1 &&
        (n.text[0] in MathChars.BINARY || n.text[0] in MathChars.RELATIONS || n.text[0] in ",;:-*")

    /** Grupo invisible 〖…〗: se deshace al usarlo como argumento. */
    private fun groupOf(row: MathRow) = MDelim(GROUP_OPEN, GROUP_CLOSE, "|", listOf(row))

    private fun baseRow(n: MathNode): MathRow = when {
        n is MDelim && n.beg == GROUP_OPEN -> n.items.firstOrNull() ?: emptyList()
        n is MText && n.text.isEmpty() -> if (n.src != null) listOf(n) else emptyList()
        else -> listOf(n)
    }

    /** "ab^2" pone el índice solo a la b, como Word. */
    private fun splitForScript(n: MathNode): Pair<MathNode?, MathNode> {
        if (n is MText && !n.normalText && !n.upright && n.text.length > 1 && n.text.last().isLetter()) {
            val cut = n.text.length - (if (n.text.last().isLowSurrogate()) 2 else 1)
            val src = n.src
            return MText(n.text.substring(0, cut), src = src?.copyOfRange(0, src.size - 2)) to MText(n.text.substring(cut), src = src?.copyOfRange(src.size - 2, src.size))
        }
        return null to n
    }

    /** Argumento de un índice, límite o raíz: un factor sin paréntesis (o con signo delante). */
    private fun scriptArg(): MathRow {
        val c = peek()
        if (c == '-'.code || c == '−'.code || c == '+'.code) {
            val sign = textAt(i, if (c == '+'.code) "+" else "−")
            i++
            val f = factor()
            return listOf(sign) + (f?.let { unwrap(listOf(it)) } ?: emptyList())
        }
        if (isStop(c) || isOperator(c) || c == ' '.code) return emptyHere()
        val at = i
        val f = factor() ?: return emptyHere()
        return orEmptyHere(unwrap(listOf(f)), at)
    }

    private fun factor(): MathNode? {
        val c = peek()
        if (c == -1 || isStop(c) || c == ZWSP) return null
        when {
            c == '"'.code -> {
                i++
                val from = i
                val sb = StringBuilder()
                while (peek() != -1 && peek() != '"'.code) sb.append(str(cps[i++]))
                val src = spanOf(from, i)
                if (peek() == '"'.code) i++
                return MText(sb.toString(), normalText = true, src = src)
            }
            c == PH -> {
                i++
                return MText("", src = spanOf(i - 1, i))
            }
            c == '〖'.code -> {
                val begSrc = startOf(i)
                i++
                closers += '〗'.code
                val at = i
                val r = row()
                closers.removeAt(closers.size - 1)
                val endSrc = if (peek() == '〗'.code) startOf(i++) else -1
                return MDelim(GROUP_OPEN, GROUP_CLOSE, "|", listOf(orEmptyHere(clean(r), at)), begSrc, endSrc)
            }
            c in OPEN_SET || c == '├'.code || c == '|'.code || c == '‖'.code -> return delimited()
            c == '√'.code || c == '∛'.code || c == '∜'.code -> {
                val at = startOf(i)
                i++
                val fixed = when (c) {
                    '∛'.code -> listOf(MText("3"))
                    '∜'.code -> listOf(MText("4"))
                    else -> null
                }
                if (fixed == null && peek() == '('.code) {
                    val d = delimited() as MDelim
                    if (d.items.size == 1 && d.sep == "&") return MRad(null, d.items[0], at)
                    if (d.sep == "&" && d.items.size == 2) return MRad(d.items[0], d.items[1], at)
                    return MRad(null, unwrap(listOf(d)), at)
                }
                return MRad(fixed, scriptArg(), at)
            }
            c < 0x10000 && c.toChar() in MathChars.NARY -> {
                val at = startOf(i)
                i++
                val chr = str(c)
                var sub: MathRow? = null
                var sup: MathRow? = null
                while (peek() == '_'.code || peek() == '^'.code) {
                    val k = cps[i++]
                    if (k == '_'.code) sub = scriptArg() else sup = scriptArg()
                }
                while (peek() == ' '.code) i++
                val base: MathRow = when {
                    peek() == '▒'.code -> {
                        i++
                        factorWithPostfix()?.let { unwrap(listOf(it)) } ?: emptyHere()
                    }
                    isStop(peek()) || isOperator(peek()) -> emptyHere()
                    else -> factorWithPostfix()?.let { baseRow(it) } ?: emptyHere()
                }
                return MNary(chr, sub, sup, orEmptyHere(base), if (chr in MathChars.INTEGRALS) "subSup" else "undOvr", at)
            }
            c == '■'.code || c == '█'.code -> {
                i++
                if (peek() != '('.code) return textAt(i - 1, str(c))
                i++
                closers += ')'.code
                val rows = ArrayList<List<MathRow>>()
                var cells = ArrayList<MathRow>()
                while (true) {
                    val at = i
                    cells += orEmptyHere(clean(row()), at)
                    when (peek()) {
                        '&'.code -> i++
                        '@'.code -> {
                            i++
                            rows += cells
                            cells = ArrayList()
                        }
                        else -> break
                    }
                }
                rows += cells
                closers.removeAt(closers.size - 1)
                if (peek() == ')'.code) i++
                return if (c == '█'.code) MEqArr(rows.map { r -> r.flatMapIndexed { k, cell -> if (k == 0) cell else listOf(MText("&")) + cell } }) else MMatrix(rows)
            }
            c == '‾'.code || c == '▁'.code -> {
                i++
                return MBar(c == '‾'.code, scriptArg())
            }
            c < 0x10000 && (c.toChar() in MathChars.GROUP_TOP || c.toChar() in MathChars.GROUP_BOTTOM) -> {
                i++
                return MGroupChr(str(c), c.toChar() in MathChars.GROUP_TOP, scriptArg())
            }
            c == '▭'.code || c == '□'.code -> {
                i++
                return MBox(scriptArg(), c == '▭'.code)
            }
            c == '_'.code || c == '^'.code -> {
                // Índices a la izquierda: _a^b x
                var sub: MathRow = emptyList()
                var sup: MathRow = emptyList()
                while (peek() == '_'.code || peek() == '^'.code) {
                    val k = cps[i++]
                    if (k == '_'.code) sub = scriptArg() else sup = scriptArg()
                }
                val base = factor()?.let { baseRow(it) } ?: emptyList()
                return MPre(sub, sup, base)
            }
            isAlnum(c) -> {
                val start = i
                val digits = isDigit(c)
                while (i < cps.size && isAlnum(cps[i]) && (!digits || isDigit(cps[i]) || cps[i] == '.'.code && i + 1 < cps.size && isDigit(cps[i + 1]))) {
                    if (!digits && isDigit(cps[i])) break
                    i++
                }
                val s = buildString { for (k in start until i) append(str(cps[k])) }
                if (!digits && s in MathChars.FUNCTIONS) {
                    val next = peek()
                    if (next == -1 || next == ' '.code || next == FA || next == '('.code || next == '_'.code || next == '^'.code || next == '┬'.code || next == '['.code) {
                        return MText(s, upright = true, src = spanOf(start, i))
                    }
                }
                return MText(s, src = spanOf(start, i))
            }
            isOperator(c) -> return null
            else -> {
                i++
                return textAt(i - 1, str(c))
            }
        }
    }

    /** ( … ), [ … ], |x|, ├ … ┤: m:d con sus separadores. */
    private fun delimited(): MathNode {
        val begSrc = startOf(i)
        val open = cps[i++]
        val beg = if (open == '├'.code) "" else str(open)
        val expected = when (open) {
            '|'.code -> '|'.code
            '‖'.code -> '‖'.code
            else -> -2
        }
        closers += if (expected != -2) expected else ')'.code
        val items = ArrayList<MathRow>()
        var sep = "|"
        while (true) {
            val at = i
            items += orEmptyHere(clean(row()), at)
            when (peek()) {
                '│'.code -> {
                    i++
                    sep = "|"
                }
                '&'.code -> {
                    i++
                    sep = "&"
                }
                else -> break
            }
        }
        closers.removeAt(closers.size - 1)
        val close = peek()
        val endSrc = if (close == -1) -1 else startOf(i)
        val end = when {
            close == '┤'.code -> {
                i++
                ""
            }
            close in CLOSE_SET || close == expected -> {
                i++
                str(close)
            }
            else -> ""
        }
        return MDelim(beg, end, sep, items, begSrc, if (end.isEmpty()) -1 else endSrc)
    }

    private fun isDigit(c: Int) = c in '0'.code..'9'.code

    private fun isAlnum(c: Int): Boolean {
        if (c < 0) return false
        if (isDigit(c)) return true
        if (c >= 0x10000) return c in 0x1D400..0x1D7FF
        val ch = c.toChar()
        return ch.isLetter() && ch !in "∂∇ℏℓ℘ℵ"
    }

    // ------------------------------------------------------------ Limpieza

    /** Quita los huecos (⬚) y deshace los grupos invisibles que no son argumento. */
    fun clean(r: List<MathNode>): MathRow {
        val out = ArrayList<MathNode>()
        for (n in r) {
            when {
                n is MText && n.text.isEmpty() -> if (n.src != null) out += n
                n is MDelim && n.beg == GROUP_OPEN -> out.addAll(n.items.flatMap { clean(it) })
                else -> out += n
            }
        }
        // Al editar, el hueco solo se queda si la fila no tiene nada más (como al dibujar sin seguimiento).
        if (out.size > 1 && out.any { it is MText && it.text.isEmpty() }) {
            val rest = out.filter { !(it is MText && it.text.isEmpty()) }
            if (rest.any { it !is MMark }) return rest
            return listOf(out.first { it is MText && it.text.isEmpty() }) + rest
        }
        return out
    }

    /** Argumento: sin los paréntesis que solo agrupan ("(a+b)/2" → numerador a+b). */
    fun unwrap(r: List<MathNode>): MathRow {
        val c = clean(r)
        val single = c.singleOrNull()
        if (single is MDelim && single.beg == "(" && single.end == ")" && single.items.size == 1) return single.items[0]
        if (r.singleOrNull().let { it is MDelim && it.beg == GROUP_OPEN }) return c
        return c
    }

    companion object {
        const val GROUP_OPEN = "〖"
        const val GROUP_CLOSE = "〗"
        val FA = 0x2061
        val PH = 0x2B1A

        /** Separador invisible (U+200B): lo usa el formato lineal escrito para que dos trozos no se junten. */
        val ZWSP = 0x200B
        val OPEN_SET: Set<Int> = MathChars.OPEN.map { it.code }.toSet()
        val CLOSE_SET: Set<Int> = MathChars.CLOSE.map { it.code }.toSet()
        val LIMIT_FUNCTIONS = setOf("lim", "max", "min", "sup", "inf")
    }
}

private class LinearWriter(private val grouped: Boolean) {
    fun row(r: MathRow): String {
        val sb = StringBuilder()
        for ((k, n) in r.withIndex()) {
            val s = node(n)
            // Evita que dos trozos se unan en otra cosa al volver a leerlos ("sin" + "x").
            val prev = r.getOrNull(k - 1)
            // Separador invisible (no un espacio, que ahora se ve en la ecuación).
            val sep = '\u200B'
            val space = prev is MText && prev.text.endsWith(" ") || n is MText && n.text.startsWith(" ")
            if (!space) {
                if (k > 0 && n is MPre) sb.append(sep)
                if (prev is MFrac && (n is MText && !isOperatorText(n) || n is MFrac)) sb.append(sep)
                if (prev != null && n is MFrac && !(prev is MText && isOperatorText(prev))) sb.append(sep)
            }
            sb.append(s)
        }
        return sb.toString()
    }

    private fun isOperatorText(t: MText) = t.text.length == 1 && (t.text[0] in MathChars.BINARY || t.text[0] in MathChars.RELATIONS || t.text[0] in ",;:")

    private fun isSimpleText(n: MathNode): Boolean {
        if (n !is MText || n.normalText) return false
        val t = n.text
        if (t.isEmpty()) return false
        if (t.all { it.isDigit() || it == '.' }) return true
        if (t.codePointCountCompat() == 1) return true
        return t.all { it.isLetter() } && !n.upright
    }

    private fun String.codePointCountCompat(): Int {
        var n = 0
        var i = 0
        while (i < length) {
            i += if (this[i].isHighSurrogate() && i + 1 < length) 2 else 1
            n++
        }
        return n
    }

    /** Argumento que se lee sin paréntesis (los paréntesis se quitarían al leerlo). */
    private fun arg(r: MathRow?): String {
        if (grouped) return "〖" + (if (r.isNullOrEmpty()) LinearMath.PLACEHOLDER else row(r)) + "〗"
        if (r == null || r.isEmpty()) return LinearMath.PLACEHOLDER
        val single = r.singleOrNull()
        if (single != null && (isSimpleText(single) || single is MDelim && !(single.beg == "(" && single.end == ")") || single is MRad || single is MMatrix ||
                single is MAcc || single is MBar)
        ) {
            return node(single)
        }
        return "(" + row(r) + ")"
    }

    /** Base de un índice o acento: se agrupa con 〖…〗 para no convertir el paréntesis en delimitador. */
    private fun base(r: MathRow): String {
        if (r.isEmpty()) return LinearMath.PLACEHOLDER
        val single = r.singleOrNull()
        if (single != null) {
            if (single is MText && isSimpleText(single) && (single.text.all { it.isDigit() || it == '.' } || single.text.codePointCountCompat() == 1)) return node(single)
            if (single is MText && single.upright && single.text in MathChars.FUNCTIONS) return single.text
            if (single is MDelim || single is MRad || single is MAcc || single is MBar || single is MMatrix) return node(single)
        }
        return "〖" + row(r) + "〗"
    }

    private fun node(n: MathNode): String = when (n) {
        is MText -> when {
            n.normalText -> "\"" + n.text + "\""
            n.text.isEmpty() -> LinearMath.PLACEHOLDER
            else -> n.text
        }
        is MFrac -> arg(n.num) + (if (n.type == "noBar") "¦" else "/") + arg(n.den)
        is MScript -> base(n.base) + (n.sub?.let { "_" + arg(it) } ?: "") + (n.sup?.let { "^" + arg(it) } ?: "")
        is MPre -> "_" + arg(n.sub) + "^" + arg(n.sup) + base(n.base)
        is MRad -> if (n.degree == null || n.degree.isEmpty()) "√" + arg(n.base) else "√(" + row(n.degree) + "&" + row(n.base) + ")"
        is MNary -> n.chr + (n.sub?.let { "_" + arg(it) } ?: "") + (n.sup?.let { "^" + arg(it) } ?: "") + "▒" + arg(n.base)
        is MDelim -> {
            val sep = if (n.sep == "|") "│" else n.sep
            (if (n.beg.isEmpty()) "├" else n.beg) + n.items.joinToString(sep) { row(it) } + (if (n.end.isEmpty()) "┤" else n.end)
        }
        is MMatrix -> "■(" + n.rows.joinToString("@") { r -> r.joinToString("&") { row(it) } } + ")"
        is MEqArr -> "█(" + n.rows.joinToString("@") { row(it) } + ")"
        is MFunc -> row(n.name) + LinearMath.FUNCTION_APPLY + if (grouped) arg(n.base) else base(n.base)
        is MAcc -> base(n.base) + n.chr
        is MBar -> (if (n.top) "‾" else "▁") + arg(n.base)
        is MLim -> base(n.base) + (if (n.lower) "┬" else "┴") + arg(n.lim)
        is MGroupChr -> n.chr + arg(n.base)
        is MBox -> (if (n.border) "▭" else "□") + arg(n.base)
        is MMark -> ""
    }
}
