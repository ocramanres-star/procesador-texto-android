package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.zip.Deflate
import com.procesadortexto.shared.model.ImageCrop

/**
 * Contorno de una imagen para el ajuste "Estrecho" (RF-027), como el que calcula Word para
 * wp:wrapPolygon: sigue las zonas no transparentes del dibujo. Las coordenadas van de 0 a 21600
 * sobre la parte visible de la imagen (con el recorte aplicado). Sin transparencia (JPEG, PNG
 * opaco…) el contorno es el rectángulo de la imagen, como en Word.
 */
object ImageContour {
    const val UNITS = 21600

    /** Rectángulo completo, el contorno que Word pone a una imagen sin transparencia. */
    val RECTANGLE: List<Pair<Int, Int>> = listOf(0 to 0, 0 to UNITS, UNITS to UNITS, UNITS to 0, 0 to 0)

    /** Franjas horizontales en que se mide el contorno. */
    private const val BANDS = 40

    /** Píxeles con menos opacidad que esta (0-255) cuentan como transparentes. */
    private const val ALPHA_MIN = 24

    fun polygon(bytes: ByteArray?, crop: ImageCrop? = null): List<Pair<Int, Int>> {
        val img = bytes?.let { runCatching { decodeAlpha(it) }.getOrNull() } ?: return RECTANGLE
        val c = crop ?: ImageCrop(0f, 0f, 0f, 0f)
        val x0 = (c.left * img.width).toInt().coerceIn(0, img.width - 1)
        val x1 = (img.width - c.right * img.width).toInt().coerceIn(x0 + 1, img.width)
        val y0 = (c.top * img.height).toInt().coerceIn(0, img.height - 1)
        val y1 = (img.height - c.bottom * img.height).toInt().coerceIn(y0 + 1, img.height)
        val w = x1 - x0
        val h = y1 - y0
        var anyTransparent = false
        val bands = minOf(BANDS, h)
        val lefts = IntArray(bands) { -1 }
        val rights = IntArray(bands) { -1 }
        for (b in 0 until bands) {
            val ya = y0 + b * h / bands
            val yb = y0 + (b + 1) * h / bands
            var l = Int.MAX_VALUE
            var r = -1
            for (y in ya until maxOf(yb, ya + 1)) for (x in x0 until x1) {
                if (img.alpha(x, y) >= ALPHA_MIN) {
                    if (x < l) l = x
                    if (x > r) r = x
                } else {
                    anyTransparent = true
                }
            }
            if (r >= 0) { lefts[b] = l - x0; rights[b] = r + 1 - x0 }
        }
        if (!anyTransparent) return RECTANGLE
        val first = lefts.indexOfFirst { it >= 0 }
        val last = lefts.indexOfLast { it >= 0 }
        if (first < 0) return RECTANGLE
        // Las franjas vacías en medio toman la medida de la anterior.
        for (b in first..last) if (lefts[b] < 0) { lefts[b] = lefts[b - 1]; rights[b] = rights[b - 1] }
        fun ux(px: Int) = (px.toLong() * UNITS / w).toInt().coerceIn(0, UNITS)
        fun uy(band: Int) = (band.toLong() * UNITS / bands).toInt().coerceIn(0, UNITS)
        val leftSide = ArrayList<Pair<Int, Int>>()
        val rightSide = ArrayList<Pair<Int, Int>>()
        for (b in first..last) {
            leftSide += ux(lefts[b]) to uy(b)
            leftSide += ux(lefts[b]) to uy(b + 1)
            rightSide += ux(rights[b]) to uy(b)
            rightSide += ux(rights[b]) to uy(b + 1)
        }
        val points = simplify(leftSide + rightSide.asReversed())
        return points + points.first()
    }

    /** Quita los puntos que están en línea recta con sus vecinos. */
    private fun simplify(p: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        for (pt in p) {
            if (out.isNotEmpty() && out.last() == pt) continue
            if (out.size >= 2) {
                val a = out[out.size - 2]
                val b = out.last()
                val cross = (b.first - a.first).toLong() * (pt.second - a.second) - (b.second - a.second).toLong() * (pt.first - a.first)
                if (cross == 0L) out.removeAt(out.size - 1)
            }
            out += pt
        }
        return out
    }

    private class Alpha(val width: Int, val height: Int, val data: ByteArray) {
        fun alpha(x: Int, y: Int): Int = data[y * width + x].toInt() and 0xFF
    }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    private fun be32(b: ByteArray, i: Int) = (u8(b, i) shl 24) or (u8(b, i + 1) shl 16) or (u8(b, i + 2) shl 8) or u8(b, i + 3)

    /** Canal alfa de un PNG (sin entrelazar); null si no es un PNG o no tiene transparencia posible. */
    private fun decodeAlpha(b: ByteArray): Alpha? {
        if (ImageFormats.format(b) != ImageFormat.PNG) return null
        var i = 8
        var width = 0
        var height = 0
        var depth = 0
        var colorType = 0
        var interlace = 0
        var trns: ByteArray? = null
        val idat = ArrayList<ByteArray>()
        while (i + 8 <= b.size) {
            val len = be32(b, i)
            val type = b.decodeToString(i + 4, i + 8)
            val data = i + 8
            if (len < 0 || data + len > b.size) break
            when (type) {
                "IHDR" -> {
                    width = be32(b, data); height = be32(b, data + 4)
                    depth = u8(b, data + 8); colorType = u8(b, data + 9); interlace = u8(b, data + 12)
                }
                "tRNS" -> trns = b.copyOfRange(data, data + len)
                "IDAT" -> idat += b.copyOfRange(data, data + len)
                "IEND" -> break
            }
            i = data + len + 4
        }
        if (width <= 0 || height <= 0 || interlace != 0 || idat.isEmpty()) return null
        if (width.toLong() * height > 40_000_000L) return null
        val hasAlpha = colorType == 4 || colorType == 6 || (colorType == 3 && trns != null)
        if (!hasAlpha) return null
        val channels = when (colorType) { 0 -> 1; 2 -> 3; 3 -> 1; 4 -> 2; 6 -> 4; else -> return null }
        val bitsPerPixel = channels * depth
        val stride = (width * bitsPerPixel + 7) / 8
        val bpp = maxOf(1, bitsPerPixel / 8)
        val zlib = idat.fold(ByteArray(0)) { acc, part -> acc + part }
        if (zlib.size < 3) return null
        val raw = Deflate.inflate(zlib.copyOfRange(2, zlib.size), (stride + 1) * height)
        if (raw.size < (stride + 1) * height) return null
        val prev = ByteArray(stride)
        val cur = ByteArray(stride)
        val alpha = ByteArray(width * height)
        for (y in 0 until height) {
            val off = y * (stride + 1)
            val filter = u8(raw, off)
            for (x in 0 until stride) {
                val v = u8(raw, off + 1 + x)
                val a = if (x >= bpp) cur[x - bpp].toInt() and 0xFF else 0
                val up = prev[x].toInt() and 0xFF
                val c = if (x >= bpp) prev[x - bpp].toInt() and 0xFF else 0
                val out = when (filter) {
                    1 -> v + a
                    2 -> v + up
                    3 -> v + (a + up) / 2
                    4 -> {
                        val p = a + up - c
                        val pa = kotlin.math.abs(p - a)
                        val pb = kotlin.math.abs(p - up)
                        val pc = kotlin.math.abs(p - c)
                        v + if (pa <= pb && pa <= pc) a else if (pb <= pc) up else c
                    }
                    else -> v
                }
                cur[x] = out.toByte()
            }
            for (x in 0 until width) {
                alpha[y * width + x] = when (colorType) {
                    6 -> if (depth == 8) cur[x * 4 + 3] else cur[x * 8 + 6]
                    4 -> if (depth == 8) cur[x * 2 + 1] else cur[x * 4 + 2]
                    else -> {
                        // Paleta: el índice del píxel y su alfa en tRNS (255 si no aparece).
                        val bit = x * depth
                        val index = (u8(cur, bit / 8) shr (8 - depth - bit % 8)) and ((1 shl depth) - 1)
                        val t = trns!!
                        if (index < t.size) t[index] else 0xFF.toByte()
                    }
                }
            }
            cur.copyInto(prev)
        }
        return Alpha(width, height, alpha)
    }
}
