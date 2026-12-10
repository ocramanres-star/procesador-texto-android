package com.procesadortexto.shared.export

/**
 * Subconjunto de una fuente TrueType para incrustarla en un PDF (RF-026): se quedan solo los
 * contornos de los glifos usados (y los que estos usan por dentro), sin cambiar los números
 * de glifo, así que el PDF puede seguir usándolos tal cual (CIDToGIDMap Identity).
 *
 * Devuelve null si la fuente no tiene contornos TrueType (glyf/loca), p. ej. una OpenType CFF:
 * entonces se incrusta entera.
 */
internal object FontSubset {
    private class Tables(val data: ByteArray) {
        val offsets = HashMap<String, Pair<Int, Int>>()

        init {
            val n = u16(4)
            for (i in 0 until n) {
                val rec = 12 + i * 16
                val tag = buildString { for (k in 0 until 4) append((data[rec + k].toInt() and 0xFF).toChar()) }
                offsets[tag] = u32(rec + 8) to u32(rec + 12)
            }
        }

        fun u16(at: Int) = ((data[at].toInt() and 0xFF) shl 8) or (data[at + 1].toInt() and 0xFF)
        fun s16(at: Int) = u16(at).toShort().toInt()
        fun u32(at: Int) = ((data[at].toInt() and 0xFF) shl 24) or ((data[at + 1].toInt() and 0xFF) shl 16) or
            ((data[at + 2].toInt() and 0xFF) shl 8) or (data[at + 3].toInt() and 0xFF)

        fun table(tag: String): ByteArray? = offsets[tag]?.let { (o, l) -> data.copyOfRange(o, minOf(data.size, o + l)) }
    }

    /** Caja de la fuente (xMin, yMin, xMax, yMax) y unidades por em, de la tabla head. */
    fun bbox(font: ByteArray): Pair<IntArray, Int>? = runCatching {
        val t = Tables(font)
        val head = t.offsets["head"]?.first ?: return null
        intArrayOf(t.s16(head + 36), t.s16(head + 38), t.s16(head + 40), t.s16(head + 42)) to t.u16(head + 18)
    }.getOrNull()

    fun subset(font: ByteArray, used: Set<Int>): ByteArray? = runCatching { build(font, used) }.getOrNull()

    private fun build(font: ByteArray, used: Set<Int>): ByteArray? {
        val t = Tables(font)
        val glyf = t.offsets["glyf"] ?: return null
        val locaAt = t.offsets["loca"] ?: return null
        val head = t.offsets["head"] ?: return null
        val maxp = t.offsets["maxp"] ?: return null
        val numGlyphs = t.u16(maxp.first + 4)
        val longLoca = t.s16(head.first + 50) == 1
        fun loca(g: Int): Int = if (longLoca) t.u32(locaAt.first + g * 4) else t.u16(locaAt.first + g * 2) * 2

        // Glifos que hay que conservar: los usados, el 0 (.notdef) y los componentes de los compuestos.
        val keep = HashSet<Int>()
        val pending = ArrayDeque<Int>()
        (used + 0).filter { it in 0 until numGlyphs }.forEach { if (keep.add(it)) pending.addLast(it) }
        while (pending.isNotEmpty()) {
            val g = pending.removeFirst()
            val start = loca(g)
            val end = loca(g + 1)
            if (end - start < 10) continue
            val at = glyf.first + start
            if (t.s16(at) >= 0) continue
            var p = at + 10
            while (true) {
                val flags = t.u16(p)
                val component = t.u16(p + 2)
                if (component < numGlyphs && keep.add(component)) pending.addLast(component)
                p += 4 + (if (flags and 0x1 != 0) 4 else 2)
                p += when {
                    flags and 0x8 != 0 -> 2
                    flags and 0x40 != 0 -> 4
                    flags and 0x80 != 0 -> 8
                    else -> 0
                }
                if (flags and 0x20 == 0) break
            }
        }

        val newGlyf = Bytes()
        val newLoca = Bytes()
        for (g in 0 until numGlyphs) {
            newLoca.u32(newGlyf.size)
            if (g in keep) {
                val start = loca(g)
                val end = loca(g + 1)
                if (end > start) newGlyf.bytes(font, glyf.first + start, end - start)
                while (newGlyf.size % 4 != 0) newGlyf.u8(0)
            }
        }
        newLoca.u32(newGlyf.size)

        val newHead = t.table("head")!!
        // Sin suma de comprobación global (la ponen a 0 muchos subconjuntos) y loca larga.
        for (k in 8 until 12) newHead[k] = 0
        newHead[50] = 0
        newHead[51] = 1

        val tables = linkedMapOf<String, ByteArray>()
        for (tag in listOf("OS/2", "cmap", "cvt ", "fpgm")) t.table(tag)?.let { tables[tag] = it }
        tables["glyf"] = newGlyf.toByteArray()
        tables["head"] = newHead
        t.table("hhea")?.let { tables["hhea"] = it }
        t.table("hmtx")?.let { tables["hmtx"] = it }
        tables["loca"] = newLoca.toByteArray()
        t.table("maxp")?.let { tables["maxp"] = it }
        t.table("name")?.let { tables["name"] = it }
        t.table("post")?.let { tables["post"] = it }
        t.table("prep")?.let { tables["prep"] = it }
        return assemble(tables.toSortedMap())
    }

    private fun assemble(tables: Map<String, ByteArray>): ByteArray {
        val out = Bytes()
        val n = tables.size
        var pow = 1
        var log = 0
        while (pow * 2 <= n) {
            pow *= 2
            log++
        }
        out.u32(0x00010000)
        out.u16(n)
        out.u16(pow * 16)
        out.u16(log)
        out.u16(n * 16 - pow * 16)
        var offset = 12 + n * 16
        val bodies = ArrayList<ByteArray>()
        for ((tag, data) in tables) {
            for (c in tag) out.u8(c.code)
            out.u32(checksum(data))
            out.u32(offset)
            out.u32(data.size)
            val padded = (data.size + 3) / 4 * 4
            offset += padded
            bodies += data
        }
        for (b in bodies) {
            out.bytes(b, 0, b.size)
            while (out.size % 4 != 0) out.u8(0)
        }
        return out.toByteArray()
    }

    private fun checksum(d: ByteArray): Int {
        var sum = 0L
        var i = 0
        while (i < d.size) {
            var v = 0L
            for (k in 0 until 4) v = (v shl 8) or (if (i + k < d.size) (d[i + k].toLong() and 0xFF) else 0L)
            sum = (sum + v) and 0xFFFFFFFFL
            i += 4
        }
        return sum.toInt()
    }
}

/** ByteArray que crece (como ByteArrayOutputStream, pero en código común). */
internal class Bytes(initial: Int = 1024) {
    private var buf = ByteArray(initial)
    var size = 0
        private set

    private fun ensure(extra: Int) {
        if (size + extra <= buf.size) return
        var n = buf.size * 2
        while (n < size + extra) n *= 2
        buf = buf.copyOf(n)
    }

    fun u8(v: Int) {
        ensure(1)
        buf[size++] = v.toByte()
    }

    fun u16(v: Int) {
        u8(v ushr 8)
        u8(v)
    }

    fun u32(v: Int) {
        u16(v ushr 16)
        u16(v and 0xFFFF)
    }

    fun bytes(src: ByteArray, from: Int = 0, length: Int = src.size) {
        ensure(length)
        src.copyInto(buf, size, from, from + length)
        size += length
    }

    fun text(s: String) = bytes(s.encodeToByteArray())

    fun toByteArray(): ByteArray = buf.copyOf(size)
}
