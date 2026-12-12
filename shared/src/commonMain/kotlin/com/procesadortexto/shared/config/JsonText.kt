package com.procesadortexto.shared.config

/**
 * Cambios puntuales en el texto de un archivo de configuración, sin reescribirlo entero: así se
 * conservan los comentarios // y el orden que el usuario haya puesto a mano (RF-061: los iconos
 * y los atajos que se cambian desde el menú de cada herramienta).
 */
object JsonText {
    /**
     * Pone [value] (null = quitar) en la clave [path] del objeto raíz de [text]
     * (p. ej. ["iconos", "guardar"]). Crea los objetos intermedios que falten.
     */
    fun setMember(text: String, path: List<String>, value: Any?): String {
        require(path.isNotEmpty())
        val s = Scanner(text)
        s.skip()
        if (s.peek() != '{') throw ConfigException("el archivo debe empezar con {")
        return set(text, s.obj(), path, value)
    }

    private fun set(text: String, obj: Obj, path: List<String>, value: Any?): String {
        val key = path.first()
        val m = obj.members.firstOrNull { it.key == key }
        if (path.size > 1) {
            if (m != null && m.child != null) return set(text, m.child, path.drop(1), value)
            if (value == null) return text
            var nested: Any? = value
            for (k in path.drop(1).reversed()) nested = linkedMapOf(k to nested)
            return if (m != null) replace(text, m, nested, obj) else insert(text, obj, key, nested)
        }
        return when {
            m == null && value == null -> text
            m == null -> insert(text, obj, key, value)
            value == null -> remove(text, obj, m)
            else -> replace(text, m, value, obj)
        }
    }

    private fun indentOf(text: String, pos: Int): String {
        var i = pos
        while (i > 0 && text[i - 1] != '\n') i--
        var j = i
        while (j < text.length && (text[j] == ' ' || text[j] == '\t')) j++
        return text.substring(i, j)
    }

    private fun format(value: Any?, indent: String): String {
        val raw = when {
            value is List<*> && value.all { it is String } -> value.joinToString(", ", "[", "]") { Json.write(it).trim() }
            else -> Json.write(value).trim()
        }
        return raw.replace("\n", "\n$indent")
    }

    private fun insert(text: String, obj: Obj, key: String, value: Any?): String {
        val last = obj.members.lastOrNull()
        return if (last != null) {
            val ind = indentOf(text, last.keyStart)
            text.substring(0, last.valueEnd) + ",\n" + ind + Json.write(key).trim() + ": " + format(value, ind) + text.substring(last.valueEnd)
        } else {
            val outer = indentOf(text, obj.start)
            val ind = "$outer  "
            text.substring(0, obj.start + 1) + "\n" + ind + Json.write(key).trim() + ": " + format(value, ind) + "\n" + outer + text.substring(obj.end - 1)
        }
    }

    private fun replace(text: String, m: Member, value: Any?, @Suppress("UNUSED_PARAMETER") obj: Obj): String =
        text.substring(0, m.valueStart) + format(value, indentOf(text, m.keyStart)) + text.substring(m.valueEnd)

    private fun remove(text: String, obj: Obj, m: Member): String {
        val i = obj.members.indexOf(m)
        return if (i > 0) {
            text.substring(0, obj.members[i - 1].valueEnd) + text.substring(m.valueEnd)
        } else if (obj.members.size > 1) {
            text.substring(0, m.keyStart) + text.substring(obj.members[1].keyStart)
        } else {
            // El único miembro: se quita con su coma final, si la tiene.
            var end = m.valueEnd
            val s = Scanner(text, end)
            s.skip()
            if (s.peek() == ',') end = s.pos + 1
            var start = m.keyStart
            while (start > obj.start + 1 && text[start - 1].isWhitespace()) start--
            text.substring(0, start) + text.substring(end)
        }
    }

    private class Member(val key: String, val keyStart: Int, val valueStart: Int, val valueEnd: Int, val child: Obj?)

    /** Objeto: posición de "{" y justo después de "}". */
    private class Obj(val start: Int, val end: Int, val members: List<Member>)

    private class Scanner(val t: String, var pos: Int = 0) {
        fun peek(): Char? = t.getOrNull(pos)

        fun skip() {
            while (pos < t.length) {
                val c = t[pos]
                when {
                    c.isWhitespace() -> pos++
                    t.startsWith("//", pos) -> while (pos < t.length && t[pos] != '\n') pos++
                    t.startsWith("/*", pos) -> {
                        val e = t.indexOf("*/", pos + 2)
                        pos = if (e < 0) t.length else e + 2
                    }
                    else -> return
                }
            }
        }

        fun string(): String {
            val start = pos
            pos++
            while (pos < t.length && t[pos] != '"') {
                if (t[pos] == '\\') pos++
                pos++
            }
            pos++
            return Json.parse(t.substring(start, pos)) as String
        }

        fun obj(): Obj {
            val start = pos
            pos++
            val members = ArrayList<Member>()
            while (true) {
                skip()
                when (peek()) {
                    '}' -> { pos++; return Obj(start, pos, members) }
                    ',' -> { pos++; continue }
                    '"' -> {
                        val keyStart = pos
                        val key = string()
                        skip()
                        if (peek() != ':') throw ConfigException("falta \":\" después de \"$key\"")
                        pos++
                        skip()
                        val vs = pos
                        val child = if (peek() == '{') obj() else { value(); null }
                        members += Member(key, keyStart, vs, pos, child)
                    }
                    else -> throw ConfigException("JSON no válido cerca de la posición $pos")
                }
            }
        }

        fun value() {
            when (peek()) {
                '"' -> string()
                '{' -> obj()
                '[' -> {
                    pos++
                    while (true) {
                        skip()
                        when (peek()) {
                            ']' -> { pos++; return }
                            ',' -> pos++
                            null -> throw ConfigException("falta \"]\"")
                            else -> value()
                        }
                    }
                }
                else -> while (pos < t.length && (t[pos].isLetterOrDigit() || t[pos] in "+-.")) pos++
            }
        }
    }
}
