package com.procesadortexto.shared.fonts

/** El archivo de fuente no se puede leer. */
class FontFormatException(message: String) : Exception(message)

/**
 * Lector propio de las medidas de una fuente TrueType/OpenType (DT-003, DT-004).
 *
 * El motor de maquetación no usa las medidas de texto de Android ni de Skia, sino las
 * que vienen dentro del archivo de la fuente. Así el resultado es idéntico en Android,
 * en Windows y en el PDF (RF-014, RF-026), y se puede calcular igual que Word:
 *
 * - Anchos de cada carácter: tablas cmap + hmtx, sin interletraje (Word no lo aplica
 *   si el documento no lo pide).
 * - Alto de línea sencillo: el mismo que usa Word en Windows (métricas GDI):
 *   usWinAscent + usWinDescent de la tabla OS/2, más el "external leading" que GDI
 *   calcula a partir de la tabla hhea. Con esto, Calibri/Carlito 11 pt da 13,43 pt y
 *   Times New Roman/Liberation Serif 12 pt da 13,8 pt, como en Word.
 */
class TrueTypeFont private constructor(
    /** Nombre de la familia (tabla name), p. ej. "Carlito". */
    val familyName: String,
    val unitsPerEm: Int,
    val winAscent: Int,
    val winDescent: Int,
    /** Espacio adicional entre líneas según GDI (tmExternalLeading), en unidades de la fuente. */
    val externalLeading: Int,
    /** Posición del subrayado (negativa = por debajo de la línea base) y grosor, tabla post. */
    val underlinePosition: Int,
    val underlineThickness: Int,
    /** Posición y grosor del tachado, tabla OS/2. */
    val strikeoutPosition: Int,
    val strikeoutSize: Int,
    val isBold: Boolean,
    val isItalic: Boolean,
    private val advances: IntArray,
    private val cmap: CharacterMap,
    /** Tabla MATH (constantes de OpenType Math), solo en fuentes de ecuaciones (STIX Two Math). */
    val math: MathConstants? = null,
    private val outlines: GlyphOutlines? = null,
    /** El archivo de la fuente tal cual, para incrustarla en los PDF (RF-026). */
    val data: ByteArray = ByteArray(0),
) {
    /** Avance de un glifo por su número, en unidades de la fuente (PDF, RF-026). */
    fun glyphAdvance(glyph: Int): Int = if (advances.isEmpty()) 0 else advances[if (glyph < advances.size) glyph else advances.size - 1]

    /**
     * Caja de la tinta del carácter (xMin, yMin, xMax, yMax) en unidades de la fuente, o null
     * si la fuente no tiene contornos TrueType. La usa el motor de ecuaciones (RF-019).
     */
    fun glyphBounds(codePoint: Int): IntArray? = outlines?.bounds(glyphId(codePoint))

    /** Número de glifo del carácter, o 0 si la fuente no lo tiene. */
    fun glyphId(codePoint: Int): Int = cmap.glyphId(codePoint)

    fun hasGlyph(codePoint: Int): Boolean = glyphId(codePoint) != 0

    /** Avance horizontal del carácter, en unidades de la fuente. */
    fun advance(codePoint: Int): Int {
        val glyph = glyphId(codePoint)
        if (advances.isEmpty()) return 0
        return advances[if (glyph < advances.size) glyph else advances.size - 1]
    }

    /** Avance del carácter en puntos para un tamaño dado. */
    fun advancePt(codePoint: Int, sizePt: Float): Float = advance(codePoint) * sizePt / unitsPerEm

    /** Parte de la línea por encima de la línea base, en puntos. */
    fun ascentPt(sizePt: Float): Float = winAscent * sizePt / unitsPerEm

    /** Parte de la línea por debajo de la línea base, en puntos (incluye el external leading de GDI). */
    fun descentPt(sizePt: Float): Float = (winDescent + externalLeading) * sizePt / unitsPerEm

    /** Alto de línea sencillo (interlineado 1,0) en puntos, como Word. */
    fun lineHeightPt(sizePt: Float): Float = ascentPt(sizePt) + descentPt(sizePt)

    /** Lo que hace falta para ofrecer una fuente sin leerla entera (RF-047). */
    class Info(val familyName: String, val isBold: Boolean, val isItalic: Boolean)

    companion object {
        /** Familia y variante de [bytes]. Lanza [FontFormatException] si no es una fuente que se pueda usar. */
        fun readInfo(bytes: ByteArray): Info = try {
            val r = Reader(bytes)
            val tables = readTables(r, bytes)
            for (t in listOf("hhea", "maxp", "hmtx", "cmap")) if (t !in tables) throw FontFormatException("Falta la tabla $t")
            val macStyle = r.u16((tables["head"] ?: throw FontFormatException("Falta la tabla head")) + 44)
            val fsSelection = tables["OS/2"]?.let { r.u16(it + 62) } ?: 0
            val family = tables["name"]?.let { readFamilyName(r, it) }?.trim().orEmpty()
            if (family.isEmpty()) throw FontFormatException("La fuente no dice su nombre")
            Info(family, isBold(fsSelection, macStyle), isItalic(fsSelection, macStyle))
        } catch (e: IndexOutOfBoundsException) {
            throw FontFormatException("El archivo está incompleto")
        }

        private fun isBold(fsSelection: Int, macStyle: Int) = (fsSelection and 0x20) != 0 || (macStyle and 1) != 0
        private fun isItalic(fsSelection: Int, macStyle: Int) = (fsSelection and 0x01) != 0 || (macStyle and 2) != 0

        /** Dónde empieza cada tabla del archivo. */
        private fun readTables(r: Reader, bytes: ByteArray): Map<String, Int> {
            val version = r.u32(0)
            if (version != 0x00010000L && version != 0x4F54544FL /* OTTO */ && version != 0x74727565L /* true */) {
                throw FontFormatException("No es una fuente TrueType u OpenType")
            }
            val numTables = r.u16(4)
            val tables = HashMap<String, Int>()
            for (i in 0 until numTables) {
                val rec = 12 + i * 16
                val tag = buildString { for (k in 0 until 4) append((bytes[rec + k].toInt() and 0xFF).toChar()) }
                tables[tag] = r.u32(rec + 8).toInt()
            }
            return tables
        }

        fun parse(bytes: ByteArray): TrueTypeFont {
            val r = Reader(bytes)
            val tables = readTables(r, bytes)
            fun table(tag: String) = tables[tag] ?: throw FontFormatException("Falta la tabla $tag")

            val head = table("head")
            val unitsPerEm = r.u16(head + 18)
            val macStyle = r.u16(head + 44)

            val hhea = table("hhea")
            val hheaAscender = r.s16(hhea + 4)
            val hheaDescender = r.s16(hhea + 6)
            val hheaLineGap = r.s16(hhea + 8)
            val numberOfHMetrics = r.u16(hhea + 34)

            val maxp = table("maxp")
            val numGlyphs = r.u16(maxp + 4)

            val hmtx = table("hmtx")
            val advances = IntArray(maxOf(numGlyphs, numberOfHMetrics))
            var last = 0
            for (g in advances.indices) {
                if (g < numberOfHMetrics) last = r.u16(hmtx + g * 4)
                advances[g] = last
            }

            var winAscent = hheaAscender
            var winDescent = -hheaDescender
            var strikeoutSize = unitsPerEm / 20
            var strikeoutPosition = unitsPerEm * 22 / 100
            var fsSelection = 0
            tables["OS/2"]?.let { os2 ->
                strikeoutSize = r.s16(os2 + 26)
                strikeoutPosition = r.s16(os2 + 28)
                fsSelection = r.u16(os2 + 62)
                winAscent = r.u16(os2 + 74)
                winDescent = r.u16(os2 + 76)
            }
            // tmExternalLeading de GDI: el hueco de hhea que no cubren ya las métricas Win.
            val externalLeading = maxOf(0, hheaLineGap - ((winAscent + winDescent) - (hheaAscender - hheaDescender)))

            var underlinePosition = -unitsPerEm / 10
            var underlineThickness = unitsPerEm / 20
            tables["post"]?.let { post ->
                underlinePosition = r.s16(post + 8)
                underlineThickness = r.s16(post + 10)
            }

            val cmap = CharacterMap.parse(r, table("cmap"))
            val outlines = tables["loca"]?.let { loca -> tables["glyf"]?.let { glyf -> GlyphOutlines(r, loca, glyf, r.s16(head + 50), numGlyphs) } }
            val math = tables["MATH"]?.let { MathConstants.parse(r, it) }
            val family = tables["name"]?.let { readFamilyName(r, it) } ?: ""

            return TrueTypeFont(
                familyName = family,
                unitsPerEm = unitsPerEm,
                winAscent = winAscent,
                winDescent = winDescent,
                externalLeading = externalLeading,
                underlinePosition = underlinePosition,
                underlineThickness = underlineThickness,
                strikeoutPosition = strikeoutPosition,
                strikeoutSize = strikeoutSize,
                isBold = isBold(fsSelection, macStyle),
                isItalic = isItalic(fsSelection, macStyle),
                advances = advances,
                cmap = cmap,
                math = math,
                outlines = outlines,
                data = bytes,
            )
        }

        /** Nombre de familia (ID 1), preferiblemente en Unicode de Windows y en inglés, que es el que guarda Word. */
        private fun readFamilyName(r: Reader, name: Int): String? {
            val count = r.u16(name + 2)
            val storage = name + r.u16(name + 4)
            var fallback: String? = null
            var unicode: String? = null
            for (i in 0 until count) {
                val rec = name + 6 + i * 12
                val platform = r.u16(rec)
                val nameId = r.u16(rec + 6)
                if (nameId != 1) continue
                val length = r.u16(rec + 8)
                val offset = storage + r.u16(rec + 10)
                if (platform == 3 || platform == 0) {
                    val text = CharArray(length / 2) { k -> r.u16(offset + k * 2).toChar() }.concatToString()
                    if (platform == 3 && r.u16(rec + 4) == ENGLISH_US) return text
                    if (unicode == null) unicode = text
                } else if (platform == 1 && fallback == null) {
                    fallback = buildString { for (k in 0 until length) append((r.u8(offset + k)).toChar()) }
                }
            }
            return unicode ?: fallback
        }

        private const val ENGLISH_US = 0x409
    }
}

/** Tabla cmap: de carácter Unicode a número de glifo (formatos 4 y 12). */
internal class CharacterMap private constructor(
    private val starts: IntArray,
    private val ends: IntArray,
    private val lookup: (index: Int, codePoint: Int) -> Int,
) {
    fun glyphId(codePoint: Int): Int {
        var lo = 0
        var hi = starts.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            when {
                codePoint < starts[mid] -> hi = mid - 1
                codePoint > ends[mid] -> lo = mid + 1
                else -> return lookup(mid, codePoint)
            }
        }
        return 0
    }

    companion object {
        fun parse(r: Reader, cmap: Int): CharacterMap {
            val count = r.u16(cmap + 2)
            var best: Int? = null
            var bestScore = -1
            for (i in 0 until count) {
                val rec = cmap + 4 + i * 8
                val platform = r.u16(rec)
                val encoding = r.u16(rec + 2)
                val sub = cmap + r.u32(rec + 4).toInt()
                val format = r.u16(sub)
                val score = when {
                    platform == 3 && encoding == 10 && format == 12 -> 4
                    platform == 0 && format == 12 -> 3
                    platform == 3 && encoding == 1 && format == 4 -> 2
                    platform == 0 && format == 4 -> 1
                    // Fuentes de símbolos (Symbol, Wingdings): caracteres en U+F0xx.
                    platform == 3 && encoding == 0 && format == 4 -> 0
                    else -> -1
                }
                if (score > bestScore) {
                    bestScore = score
                    best = sub
                }
            }
            val sub = best ?: return CharacterMap(IntArray(0), IntArray(0)) { _, _ -> 0 }
            return if (r.u16(sub) == 12) parseFormat12(r, sub) else parseFormat4(r, sub)
        }

        private fun parseFormat4(r: Reader, sub: Int): CharacterMap {
            val segCount = r.u16(sub + 6) / 2
            val endsAt = sub + 14
            val startsAt = endsAt + segCount * 2 + 2
            val deltasAt = startsAt + segCount * 2
            val rangesAt = deltasAt + segCount * 2
            val starts = IntArray(segCount) { r.u16(startsAt + it * 2) }
            val ends = IntArray(segCount) { r.u16(endsAt + it * 2) }
            val deltas = IntArray(segCount) { r.s16(deltasAt + it * 2) }
            val ranges = IntArray(segCount) { r.u16(rangesAt + it * 2) }
            return CharacterMap(starts, ends) { i, cp ->
                if (ranges[i] == 0) {
                    (cp + deltas[i]) and 0xFFFF
                } else {
                    val address = rangesAt + i * 2 + ranges[i] + (cp - starts[i]) * 2
                    val glyph = r.u16(address)
                    if (glyph == 0) 0 else (glyph + deltas[i]) and 0xFFFF
                }
            }
        }

        private fun parseFormat12(r: Reader, sub: Int): CharacterMap {
            val groups = r.u32(sub + 12).toInt()
            val starts = IntArray(groups) { r.u32(sub + 16 + it * 12).toInt() }
            val ends = IntArray(groups) { r.u32(sub + 20 + it * 12).toInt() }
            val firstGlyphs = IntArray(groups) { r.u32(sub + 24 + it * 12).toInt() }
            return CharacterMap(starts, ends) { i, cp -> firstGlyphs[i] + (cp - starts[i]) }
        }
    }
}

/** Lectura de enteros big-endian del archivo de fuente. */
/** Cajas de los glifos de la tabla glyf (se leen al pedirlas). */
internal class GlyphOutlines(private val r: Reader, private val loca: Int, private val glyf: Int, private val longOffsets: Int, private val numGlyphs: Int) {
    private val cache = HashMap<Int, IntArray?>()

    fun bounds(glyph: Int): IntArray? = cache.getOrPut(glyph) {
        if (glyph < 0 || glyph >= numGlyphs) return@getOrPut null
        val (start, end) = if (longOffsets == 1) {
            r.u32(loca + glyph * 4).toInt() to r.u32(loca + glyph * 4 + 4).toInt()
        } else {
            r.u16(loca + glyph * 2) * 2 to r.u16(loca + glyph * 2 + 2) * 2
        }
        if (end <= start) intArrayOf(0, 0, 0, 0) else {
            val g = glyf + start
            intArrayOf(r.s16(g + 2), r.s16(g + 4), r.s16(g + 6), r.s16(g + 8))
        }
    }
}

/**
 * Constantes de la tabla MATH de OpenType (en unidades de la fuente) que usa el motor de
 * ecuaciones para colocar fracciones, índices, raíces y límites como Word (RF-019).
 */
class MathConstants(private val values: IntArray) {
    val scriptPercent: Int get() = values[0]
    val scriptScriptPercent: Int get() = values[1]
    val displayOperatorMinHeight: Int get() = values[3]
    private fun v(offset: Int) = values[offset / 2]
    val axisHeight get() = v(12)
    val accentBaseHeight get() = v(16)
    val subscriptShiftDown get() = v(24)
    val subscriptTopMax get() = v(28)
    val subscriptBaselineDropMin get() = v(32)
    val superscriptShiftUp get() = v(36)
    val superscriptShiftUpCramped get() = v(40)
    val superscriptBottomMin get() = v(44)
    val superscriptBaselineDropMax get() = v(48)
    val subSuperscriptGapMin get() = v(52)
    val superscriptBottomMaxWithSubscript get() = v(56)
    val spaceAfterScript get() = v(60)
    val upperLimitGapMin get() = v(64)
    val upperLimitBaselineRiseMin get() = v(68)
    val lowerLimitGapMin get() = v(72)
    val lowerLimitBaselineDropMin get() = v(76)
    val fractionNumeratorShiftUp get() = v(120)
    val fractionNumeratorDisplayStyleShiftUp get() = v(124)
    val fractionDenominatorShiftDown get() = v(128)
    val fractionDenominatorDisplayStyleShiftDown get() = v(132)
    val fractionNumeratorGapMin get() = v(136)
    val fractionNumDisplayStyleGapMin get() = v(140)
    val fractionRuleThickness get() = v(144)
    val fractionDenominatorGapMin get() = v(148)
    val fractionDenomDisplayStyleGapMin get() = v(152)
    val overbarVerticalGap get() = v(164)
    val overbarRuleThickness get() = v(168)
    val overbarExtraAscender get() = v(172)
    val underbarVerticalGap get() = v(176)
    val underbarRuleThickness get() = v(180)
    val radicalVerticalGap get() = v(188)
    val radicalDisplayStyleVerticalGap get() = v(192)
    val radicalRuleThickness get() = v(196)
    val radicalExtraAscender get() = v(200)
    val radicalKernBeforeDegree get() = v(204)
    val radicalKernAfterDegree get() = v(208)
    val radicalDegreeBottomRaisePercent get() = values[106]

    companion object {
        internal fun parse(r: Reader, math: Int): MathConstants {
            val c = math + r.u16(math + 4)
            // 4 valores de 16 bits, 51 registros MathValueRecord (valor + desplazamiento) y un último de 16 bits.
            val values = IntArray(107)
            for (k in 0 until 4) values[k] = r.s16(c + k * 2)
            for (k in 0 until 51) {
                val off = 8 + k * 4
                values[off / 2] = r.s16(c + off)
            }
            values[106] = r.s16(c + 212)
            return MathConstants(values)
        }
    }
}

internal class Reader(private val b: ByteArray) {
    fun u8(at: Int): Int {
        if (at < 0 || at >= b.size) throw FontFormatException("Fuente truncada")
        return b[at].toInt() and 0xFF
    }

    fun u16(at: Int): Int = (u8(at) shl 8) or u8(at + 1)
    fun s16(at: Int): Int = u16(at).toShort().toInt()
    fun u32(at: Int): Long = (u16(at).toLong() shl 16) or u16(at + 2).toLong()
}
