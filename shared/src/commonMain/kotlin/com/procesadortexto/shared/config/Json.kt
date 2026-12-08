package com.procesadortexto.shared.config

/** Error en un archivo de configuración, con la línea y la columna para mostrarlo al usuario (DT-006). */
class JsonError(val line: Int, val column: Int, message: String) : Exception(message) {
    override fun toString(): String = "línea $line, columna $column: $message"
}

/**
 * Lector de JSON pequeño y propio (sin dependencias), pensado para los archivos de
 * configuración editables a mano: da la línea exacta de cada error, como pide la
 * especificación ("muestra qué línea falla"). Admite comentarios // y comas finales
 * para que editar a mano sea más cómodo.
 *
 * Objetos → LinkedHashMap (conserva el orden), listas → List, números → Double,
 * true/false → Boolean, null → null.
 */
object Json {
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skip()
        val v = p.value()
        p.skip()
        if (!p.atEnd) p.fail("sobra texto después del final")
        return v
    }

    /** Escribe un valor como JSON legible, con sangría de 2 espacios. */
    fun write(value: Any?): String = StringBuilder().also { write(it, value, 0) }.append('\n').toString()

    private fun write(sb: StringBuilder, v: Any?, indent: Int) {
        val pad = "  ".repeat(indent + 1)
        when (v) {
            null -> sb.append("null")
            is String -> quote(sb, v)
            is Boolean -> sb.append(v)
            is Number -> {
                val d = v.toDouble()
                if (d == kotlin.math.floor(d) && kotlin.math.abs(d) < 1e15) sb.append(d.toLong()) else sb.append(d)
            }
            is Map<*, *> -> {
                if (v.isEmpty()) {
                    sb.append("{}")
                    return
                }
                sb.append("{\n")
                var first = true
                for ((k, x) in v) {
                    if (!first) sb.append(",\n")
                    first = false
                    sb.append(pad)
                    quote(sb, k.toString())
                    sb.append(": ")
                    write(sb, x, indent + 1)
                }
                sb.append('\n').append("  ".repeat(indent)).append('}')
            }
            is List<*> -> {
                // Listas cortas de valores simples en una sola línea, más fáciles de leer.
                if (v.all { it !is Map<*, *> && it !is List<*> } && v.size <= 12) {
                    sb.append('[')
                    v.forEachIndexed { i, x ->
                        if (i > 0) sb.append(", ")
                        write(sb, x, indent + 1)
                    }
                    sb.append(']')
                    return
                }
                sb.append("[\n")
                v.forEachIndexed { i, x ->
                    if (i > 0) sb.append(",\n")
                    sb.append(pad)
                    write(sb, x, indent + 1)
                }
                sb.append('\n').append("  ".repeat(indent)).append(']')
            }
            else -> quote(sb, v.toString())
        }
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\t' -> sb.append("\\t")
                '\r' -> sb.append("\\r")
                else -> if (c < ' ') sb.append("\\u" + c.code.toString(16).padStart(4, '0')) else sb.append(c)
            }
        }
        sb.append('"')
    }

    private class Parser(val s: String) {
        var i = 0
        val atEnd get() = i >= s.length

        fun fail(msg: String): Nothing {
            var line = 1
            var col = 1
            for (k in 0 until minOf(i, s.length)) {
                if (s[k] == '\n') {
                    line++
                    col = 1
                } else {
                    col++
                }
            }
            throw JsonError(line, col, msg)
        }

        fun skip() {
            while (i < s.length) {
                val c = s[i]
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '﻿') {
                    i++
                } else if (c == '/' && i + 1 < s.length && s[i + 1] == '/') {
                    while (i < s.length && s[i] != '\n') i++
                } else {
                    break
                }
            }
        }

        fun value(): Any? {
            if (atEnd) fail("el archivo termina antes de tiempo")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> list()
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) number() else fail("no se esperaba '$c'")
            }
        }

        fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) fail("no se esperaba '${s[i]}'")
            i += w.length
            return v
        }

        fun number(): Double {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            return s.substring(start, i).toDoubleOrNull() ?: run {
                i = start
                fail("número no válido")
            }
        }

        fun string(): String {
            i++ // "
            val sb = StringBuilder()
            while (true) {
                if (atEnd) fail("falta cerrar las comillas")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\n' -> {
                        i--
                        fail("falta cerrar las comillas")
                    }
                    '\\' -> {
                        if (atEnd) fail("falta cerrar las comillas")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = s.substring(i, minOf(i + 4, s.length))
                                val code = hex.takeIf { it.length == 4 }?.toIntOrNull(16) ?: fail("\\u necesita 4 cifras hexadecimales")
                                sb.append(code.toChar())
                                i += 4
                            }
                            else -> {
                                i--
                                fail("escape \\$e no válido")
                            }
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        fun obj(): Map<String, Any?> {
            i++
            val m = LinkedHashMap<String, Any?>()
            skip()
            if (!atEnd && s[i] == '}') {
                i++
                return m
            }
            while (true) {
                skip()
                if (!atEnd && s[i] == '}') { // coma final
                    i++
                    return m
                }
                if (atEnd || s[i] != '"') fail("se esperaba un nombre entre comillas")
                val k = string()
                skip()
                if (atEnd || s[i] != ':') fail("se esperaban dos puntos (:) después de \"$k\"")
                i++
                skip()
                m[k] = value()
                skip()
                if (atEnd) fail("falta cerrar la llave }")
                when (s[i]) {
                    ',' -> i++
                    '}' -> {
                        i++
                        return m
                    }
                    else -> fail("falta una coma o la llave }")
                }
            }
        }

        fun list(): List<Any?> {
            i++
            val l = ArrayList<Any?>()
            skip()
            if (!atEnd && s[i] == ']') {
                i++
                return l
            }
            while (true) {
                skip()
                if (!atEnd && s[i] == ']') {
                    i++
                    return l
                }
                l += value()
                skip()
                if (atEnd) fail("falta cerrar el corchete ]")
                when (s[i]) {
                    ',' -> i++
                    ']' -> {
                        i++
                        return l
                    }
                    else -> fail("falta una coma o el corchete ]")
                }
            }
        }
    }
}
