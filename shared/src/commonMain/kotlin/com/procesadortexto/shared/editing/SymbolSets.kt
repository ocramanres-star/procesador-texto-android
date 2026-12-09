package com.procesadortexto.shared.editing

/**
 * Grupos del cuadro Insertar símbolo (RF-042), como los subconjuntos de "(texto normal)" de
 * Word, más su pestaña Caracteres especiales. Solo hay símbolos que
 * las fuentes incluidas pueden dibujar (lo comprueba SimboloNavegacionTest): lo que se ve es lo que se imprime.
 */
object SymbolSets {
    class Group(val name: String, val symbols: List<String>)

    /** Caracteres especiales de Word: carácter y nombre. */
    val SPECIAL: List<Pair<String, String>> = listOf(
        "—" to "Guion largo", "–" to "Guion corto", " " to "Espacio de no separación",
        "©" to "Copyright", "®" to "Registrado", "™" to "Marca comercial",
        "§" to "Sección", "¶" to "Párrafo", "…" to "Puntos suspensivos",
        "‘" to "Comilla simple de apertura", "’" to "Comilla simple de cierre",
        "“" to "Comilla doble de apertura", "”" to "Comilla doble de cierre",
        "«" to "Comilla angular de apertura", "»" to "Comilla angular de cierre",
    )

    private fun range(from: Int, to: Int, skip: Set<Int> = emptySet()): List<String> =
        (from..to).filter { it !in skip }.map { it.toChar().toString() }

    private fun chars(s: String): List<String> = s.map { it.toString() }

    val GROUPS: List<Group> = listOf(
        Group("Latín-1", range(0xA1, 0xFF, setOf(0xAD))),
        Group("Griego", range(0x391, 0x3A9, setOf(0x3A2)) + range(0x3B1, 0x3C9)),
        Group("Flechas", chars("←↑→↓↔↕⇔")),
        Group("Matemáticos", chars("±×÷≈≠≡≤≥∞√∑∏∫∂∆∩¬°′″‰")),
        Group("Monedas", chars("€£¥¢¤₹₩₪₫")),
        Group("Puntuación", chars("–—‘’‚“”„†‡•…‹›¡¿«»§¶©®™")),
        Group("Formas", chars("■□▪▫▲▼○●◊")),
    )

    /** Símbolo de un código Unicode en hexadecimal (como "Código de carácter" de Word), o null. */
    fun fromHex(code: String): String? {
        val n = code.trim().removePrefix("U+").removePrefix("u+").toIntOrNull(16) ?: return null
        if (n < 0x20 || n in 0x7F..0x9F || n in 0xD800..0xDFFF || n > 0x10FFFF) return null
        return if (n <= 0xFFFF) n.toChar().toString()
        else (n - 0x10000).let { charArrayOf((0xD800 + (it shr 10)).toChar(), (0xDC00 + (it and 0x3FF)).toChar()).concatToString() }
    }

    /** Código Unicode en hexadecimal de [symbol] (p. ej. "20AC" para €). */
    fun hexOf(symbol: String): String {
        val c = symbol.firstOrNull() ?: return ""
        val cp = if (c.isHighSurrogate() && symbol.length > 1) 0x10000 + ((c.code - 0xD800) shl 10) + (symbol[1].code - 0xDC00) else c.code
        return cp.toString(16).uppercase().padStart(4, '0')
    }
}
