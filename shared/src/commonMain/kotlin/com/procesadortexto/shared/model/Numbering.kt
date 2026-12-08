package com.procesadortexto.shared.model

import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.model.Ooxml.attr
import com.procesadortexto.shared.model.Ooxml.child
import com.procesadortexto.shared.model.Ooxml.children
import com.procesadortexto.shared.model.Ooxml.value

/** Un nivel de lista de numbering.xml (w:lvl, DOCX-004). */
internal class ListLevel(
    val start: Int,
    val format: String,
    val text: String,
    val suffix: ListSuffix,
    val pPr: XmlElement?,
    val rPr: XmlElement?,
)

/**
 * Numeración y viñetas (numbering.xml, DOCX-004), lo justo para mostrarlas en la Fase 2:
 * calcula el texto de cada número ("1.", "a)", "iv.", "•") y la sangría del nivel.
 *
 * Los contadores se comparten entre todas las listas (w:num) que usan la misma
 * definición abstracta, como en Word; un w:startOverride reinicia la cuenta.
 */
internal class Numbering(root: XmlElement?) {
    private val abstractLevels = HashMap<String, Map<Int, ListLevel>>()
    private val abstractStyleLink = HashMap<String, String>()
    private val nums = HashMap<String, NumDef>()

    private class NumDef(val abstractId: String, val startOverrides: Map<Int, Int>, val levelOverrides: Map<Int, ListLevel>)

    // Contadores por definición abstracta y nivel.
    private val counters = HashMap<String, IntArray>()
    private val startedNums = HashSet<String>()

    /** Estilos de numeración (w:numStyleLink) → numId, para seguir los enlaces de estilo. */
    var styleNumIds: (String) -> String? = { null }

    init {
        root?.children("abstractNum")?.forEach { a ->
            val id = a.attr("abstractNumId") ?: return@forEach
            abstractLevels[id] = a.children("lvl").associate { lvl -> (lvl.attr("ilvl")?.toIntOrNull() ?: 0) to level(lvl) }
            a.child("numStyleLink")?.value?.let { abstractStyleLink[id] = it }
        }
        root?.children("num")?.forEach { n ->
            val id = n.attr("numId") ?: return@forEach
            val abstractId = n.child("abstractNumId")?.value ?: return@forEach
            val starts = HashMap<Int, Int>()
            val overrides = HashMap<Int, ListLevel>()
            for (o in n.children("lvlOverride")) {
                val ilvl = o.attr("ilvl")?.toIntOrNull() ?: continue
                o.child("startOverride")?.value?.toIntOrNull()?.let { starts[ilvl] = it }
                o.child("lvl")?.let { overrides[ilvl] = level(it) }
            }
            nums[id] = NumDef(abstractId, starts, overrides)
        }
    }

    private fun level(lvl: XmlElement) = ListLevel(
        start = lvl.child("start")?.value?.toIntOrNull() ?: 0,
        format = lvl.child("numFmt")?.value ?: "decimal",
        text = lvl.child("lvlText")?.value ?: "",
        suffix = when (lvl.child("suff")?.value) {
            "space" -> ListSuffix.SPACE
            "nothing" -> ListSuffix.NOTHING
            else -> ListSuffix.TAB
        },
        pPr = lvl.child("pPr"),
        rPr = lvl.child("rPr"),
    )

    private fun resolveAbstract(numId: String, depth: Int = 0): String? {
        val abstractId = nums[numId]?.abstractId ?: return null
        val link = abstractStyleLink[abstractId] ?: return abstractId
        if (depth > 3) return abstractId
        val linkedNum = styleNumIds(link) ?: return abstractId
        return if (linkedNum == numId) abstractId else resolveAbstract(linkedNum, depth + 1)
    }

    /** Definición del nivel para una lista, o null si la lista no existe (numId 0 = sin lista). */
    fun level(numId: String, ilvl: Int): ListLevel? {
        if (numId == "0") return null
        val num = nums[numId] ?: return null
        num.levelOverrides[ilvl]?.let { return it }
        val abstractId = resolveAbstract(numId) ?: return null
        return abstractLevels[abstractId]?.get(ilvl)
    }

    /** Avanza el contador del nivel y devuelve el texto del número, p. ej. "2.1.". */
    fun nextLabel(numId: String, ilvl: Int): String? {
        val lvl = level(numId, ilvl) ?: return null
        val num = nums[numId] ?: return null
        val abstractId = resolveAbstract(numId) ?: return null
        val levels = abstractLevels[abstractId].orEmpty()
        val values = counters.getOrPut(abstractId) { IntArray(9) { Int.MIN_VALUE } }
        if (startedNums.add(numId)) {
            for ((l, start) in num.startOverrides) if (l in 0..8) values[l] = start - 1
        }
        val level = ilvl.coerceIn(0, 8)
        values[level] = if (values[level] == Int.MIN_VALUE) lvl.start else values[level] + 1
        for (l in level + 1 until 9) values[l] = Int.MIN_VALUE
        if (lvl.format == "none") return ""
        if (lvl.format == "bullet") return bulletText(lvl.text)
        val sb = StringBuilder()
        var i = 0
        while (i < lvl.text.length) {
            val c = lvl.text[i]
            if (c == '%' && i + 1 < lvl.text.length && lvl.text[i + 1] in '1'..'9') {
                val l = lvl.text[i + 1] - '1'
                val defLevel = num.levelOverrides[l] ?: levels[l]
                val v = values[l].takeIf { it != Int.MIN_VALUE } ?: defLevel?.start ?: 1
                sb.append(format(v, if (l == level) lvl.format else defLevel?.format ?: "decimal"))
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    companion object {
        fun format(n: Int, format: String): String = when (format) {
            "decimalZero" -> if (n in 0..9) "0$n" else n.toString()
            "upperRoman" -> roman(n).uppercase()
            "lowerRoman" -> roman(n)
            "upperLetter" -> letter(n).uppercase()
            "lowerLetter" -> letter(n)
            else -> n.toString()
        }

        private fun roman(n: Int): String {
            if (n <= 0) return n.toString()
            val values = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
            val symbols = arrayOf("m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i")
            var rest = n
            return buildString {
                for (k in values.indices) while (rest >= values[k]) {
                    append(symbols[k])
                    rest -= values[k]
                }
            }
        }

        /** Como Word: a…z, aa…zz, aaa… */
        private fun letter(n: Int): String {
            if (n <= 0) return n.toString()
            val c = 'a' + (n - 1) % 26
            return c.toString().repeat((n - 1) / 26 + 1)
        }

        /**
         * Las viñetas de Word suelen usar caracteres privados de las fuentes Symbol y
         * Wingdings (U+F0B7…), que no existen en las fuentes libres: se cambian por el
         * carácter Unicode equivalente.
         */
        fun bulletText(text: String): String = buildString {
            for (c in text) append(
                when (c.code) {
                    0xF0B7, 0xF0B9 -> '•'
                    0xF0A7 -> '▪'
                    0xF0A8 -> '◆'
                    0xF0D8 -> '➢'
                    0xF0FC -> '✓'
                    0xF076 -> '❖'
                    0xF06E -> '■'
                    0xF0E0 -> '➔'
                    0xF02D -> '-'
                    else -> if (c.code in 0xF020..0xF0FF) (c.code - 0xF000).toChar() else c
                },
            )
        }
    }
}
