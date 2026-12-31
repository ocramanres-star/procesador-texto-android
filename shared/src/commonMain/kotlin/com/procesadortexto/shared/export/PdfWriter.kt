package com.procesadortexto.shared.export

import com.procesadortexto.shared.AppInfo
import com.procesadortexto.shared.docx.zip.Deflate
import com.procesadortexto.shared.fonts.TrueTypeFont
import com.procesadortexto.shared.layout.ImageItem
import com.procesadortexto.shared.layout.LineItem
import com.procesadortexto.shared.layout.LineStyle
import com.procesadortexto.shared.layout.PageItem
import com.procesadortexto.shared.layout.PageLayout
import com.procesadortexto.shared.layout.RectItem
import com.procesadortexto.shared.layout.ShapeItem
import com.procesadortexto.shared.model.PathCommand
import com.procesadortexto.shared.layout.TextItem
import com.procesadortexto.shared.layout.TurnedItem

/** Imagen ya descodificada: píxeles ARGB fila a fila. */
class RgbaImage(val width: Int, val height: Int, val argb: IntArray)

/**
 * Crea el PDF de un documento (RF-026, RF-049) a partir de las mismas páginas que se ven en
 * pantalla (RF-014): cada texto, línea, rectángulo e imagen ya colocado por el maquetador se
 * escribe en el mismo sitio, con las mismas fuentes incrustadas (subconjuntos) y sus anchos,
 * así que el PDF coincide con la vista. Las marcas de formato, el cursor y la selección no salen.
 *
 * Es código común: Android y escritorio generan exactamente el mismo PDF.
 */
class PdfWriter(private val decodeImage: (ByteArray) -> RgbaImage?) {

    private class FontRes(val name: String, val font: TrueTypeFont) {
        /** Glifo → texto Unicode (para copiar y buscar en el PDF). */
        val used = LinkedHashMap<Int, Int>()
    }

    private class ImageRes(val name: String, val objectId: Int)

    private val objects = ArrayList<ByteArray?>()

    private fun reserve(): Int {
        objects += null
        return objects.size
    }

    private fun set(id: Int, body: ByteArray) {
        objects[id - 1] = body
    }

    private fun add(body: String): Int = reserve().also { set(it, body.encodeToByteArray()) }

    private fun stream(dict: String, data: ByteArray, compress: Boolean = true): ByteArray {
        val bytes = if (compress) zlib(data) else data
        val filter = if (compress) " /Filter /FlateDecode" else ""
        val out = Bytes(bytes.size + 128)
        out.text("<< $dict$filter /Length ${bytes.size} >>\nstream\n")
        out.bytes(bytes)
        out.text("\nendstream")
        return out.toByteArray()
    }

    private val fonts = LinkedHashMap<TrueTypeFont, FontRes>()
    private val images = HashMap<ByteArray, ImageRes?>()

    fun write(pages: List<PageLayout>, title: String = ""): ByteArray {
        val catalog = reserve()
        val pagesId = reserve()
        val pageIds = ArrayList<Int>()
        for (page in pages) {
            val content = Bytes(8192)
            for (item in page.drawItems) draw(item, page.height, content)
            val contentId = reserve().also { set(it, stream("", content.toByteArray())) }
            val fontRefs = fonts.values.joinToString(" ") { "/${it.name} ${fontIds.getOrPut(it.name) { reserve() }} 0 R" }
            val imageRefs = images.values.filterNotNull().joinToString(" ") { "/${it.name} ${it.objectId} 0 R" }
            val gsRefs = alphaStates.values.joinToString(" ") { (name, id) -> "/$name $id 0 R" }
            val id = add(
                "<< /Type /Page /Parent $pagesId 0 R /MediaBox [0 0 ${num(page.width)} ${num(page.height)}] " +
                    "/Resources << /Font << $fontRefs >> /XObject << $imageRefs >> /ExtGState << $gsRefs >> >> /Contents $contentId 0 R >>",
            )
            pageIds += id
        }
        for (f in fonts.values) writeFont(f, fontIds.getOrPut(f.name) { reserve() })
        set(pagesId, "<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pageIds.size} >>".encodeToByteArray())
        set(catalog, "<< /Type /Catalog /Pages $pagesId 0 R >>".encodeToByteArray())
        val info = add("<< /Title ${textString(title)} /Producer ${textString(AppInfo.NAME + " " + AppInfo.VERSION)} /Creator ${textString(AppInfo.NAME)} >>")

        val out = Bytes(1 shl 16)
        out.text("%PDF-1.7\n")
        out.bytes(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))
        val offsets = IntArray(objects.size)
        for ((i, body) in objects.withIndex()) {
            offsets[i] = out.size
            out.text("${i + 1} 0 obj\n")
            out.bytes(body ?: "null".encodeToByteArray())
            out.text("\nendobj\n")
        }
        val xref = out.size
        out.text("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        for (o in offsets) out.text(o.toString().padStart(10, '0') + " 00000 n \n")
        out.text("trailer\n<< /Size ${objects.size + 1} /Root $catalog 0 R /Info $info 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    private val fontIds = HashMap<String, Int>()

    // ------------------------------------------------------------ Dibujo

    private fun draw(item: PageItem, h: Float, out: Bytes) {
        when (item) {
            is TextItem -> text(item, h, out)
            is RectItem -> {
                out.text("q ${rgb(item.color)} rg ${num(item.x)} ${num(h - item.y - item.height)} ${num(item.width)} ${num(item.height)} re f Q\n")
            }
            is LineItem -> line(item, h, out)
            is ImageItem -> if (item.drawsPicture) image(item.drawn, h, out)
            is ShapeItem -> shape(item, h, out)
            is TurnedItem -> {
                // Giro horario alrededor del centro; en el PDF la y crece hacia arriba.
                val t = item.turn
                val rad = t.degrees * kotlin.math.PI / 180
                val c = kotlin.math.cos(rad).toFloat()
                val s = kotlin.math.sin(rad).toFloat()
                out.text("q 1 0 0 1 ${num(t.cx)} ${num(h - t.cy)} cm ${num(c)} ${num(-s)} ${num(s)} ${num(c)} 0 0 cm 1 0 0 1 ${num(-t.cx)} ${num(t.cy - h)} cm\n")
                draw(item.item, h, out)
                out.text("Q\n")
            }
            else -> {}
        }
    }

    private fun text(t: TextItem, h: Float, out: Bytes) {
        if (t.text.isEmpty()) return
        val font = t.face.font
        val res = fonts.getOrPut(font) { FontRes("F${fonts.size + 1}", font) }
        val hex = StringBuilder()
        var i = 0
        while (i < t.text.length) {
            val c = t.text[i]
            val cp = if (c.isHighSurrogate() && i + 1 < t.text.length && t.text[i + 1].isLowSurrogate()) {
                ((c.code - 0xD800) shl 10) + (t.text[i + 1].code - 0xDC00) + 0x10000
            } else c.code
            i += if (cp > 0xFFFF) 2 else 1
            val g = font.glyphId(cp)
            res.used.getOrPut(g) { cp }
            hex.append(g.toString(16).padStart(4, '0'))
        }
        val y = h - t.baseline
        val sy = if (t.scaleY != 1f) num(t.scaleY) else "1"
        // Variantes que la fuente del usuario no trae (RF-047), igual que en pantalla.
        val slant = if (t.face.fakeItalic) num(com.procesadortexto.shared.fonts.FontFace.FAKE_SLANT * t.scaleY) else "0"
        val bold = if (t.face.fakeBold) "${rgb(t.color)} RG ${num(t.sizePt * com.procesadortexto.shared.fonts.FontFace.FAKE_BOLD)} w 2 Tr " else ""
        val tc = if (t.letterSpacing != 0f) "${num(t.letterSpacing)} Tc " else ""
        out.text("q BT /${res.name} ${num(t.sizePt)} Tf ${rgb(t.color)} rg $bold${tc}1 0 $slant $sy ${num(t.x)} ${num(y)} Tm <$hex> Tj ET Q\n")
    }

    private fun line(l: LineItem, h: Float, out: Bytes) {
        val w = l.thickness.coerceAtLeast(0.1f)
        val dash = when (l.style) {
            LineStyle.DOTTED -> "[${num(w)} ${num(w * 2)}] 0 d "
            LineStyle.DASHED -> "[${num(w * 4)} ${num(w * 3)}] 0 d "
            else -> ""
        }
        val path = if (l.style == LineStyle.WAVY) {
            val sb = StringBuilder("${num(l.x1)} ${num(h - l.y1)} m ")
            val step = 2f
            var x = l.x1
            var up = true
            while (x < l.x2) {
                val nx = minOf(l.x2, x + step)
                sb.append("${num(nx)} ${num(h - (l.y1 + if (up) -step / 2 else step / 2))} l ")
                x = nx
                up = !up
            }
            sb.toString()
        } else {
            "${num(l.x1)} ${num(h - l.y1)} m ${num(l.x2)} ${num(h - l.y2)} l "
        }
        out.text("q ${num(w)} w $dash${rgb(l.color)} RG ${path}S Q\n")
    }

    /** Transparencias usadas (alfa 0..255 → nombre y objeto ExtGState). */
    private val alphaStates = LinkedHashMap<Int, Pair<String, Int>>()

    private fun alpha(argb: Long, stroke: Boolean): String {
        val a = ((argb shr 24) and 0xFF).toInt()
        if (a == 255) return ""
        val (name, _) = alphaStates.getOrPut(a) { "GS${alphaStates.size + 1}" to add("<< /Type /ExtGState /ca ${num(a / 255f)} /CA ${num(a / 255f)} >>") }
        return "/$name gs "
    }

    /** Forma de dibujo (DOCX-013): los mismos trazados que en pantalla. */
    private fun shape(item: ShapeItem, h: Float, out: Bytes) {
        for (o in item.outlines) {
            val path = StringBuilder()
            for (c in o.commands) when (c) {
                is PathCommand.MoveTo -> path.append("${num(c.x)} ${num(h - c.y)} m ")
                is PathCommand.LineTo -> path.append("${num(c.x)} ${num(h - c.y)} l ")
                is PathCommand.CubicTo -> path.append("${num(c.x1)} ${num(h - c.y1)} ${num(c.x2)} ${num(h - c.y2)} ${num(c.x)} ${num(h - c.y)} c ")
                PathCommand.Close -> path.append("h ")
                else -> {}
            }
            if (path.isEmpty()) continue
            o.fill?.takeIf { (it shr 24) and 0xFF != 0L }?.let { f -> out.text("q ${alpha(f, false)}${rgb(f)} rg ${path}f Q\n") }
            o.stroke?.takeIf { (it.color shr 24) and 0xFF != 0L }?.let { st ->
                val w = st.width.coerceAtLeast(0.5f)
                val pattern = DASHES[st.dash]?.let { d -> d.joinToString(" ", "[", "] 0 d ") { num(it * w) } } ?: ""
                out.text("q ${alpha(st.color, true)}${num(w)} w $pattern${rgb(st.color)} RG ${path}S Q\n")
            }
        }
    }

    private fun image(item: ImageItem, h: Float, out: Bytes) {
        val x = item.x
        val y = h - item.y - item.height
        val res = item.data?.let { data -> images.getOrPut(data) { imageObject(data) } }
        if (res != null) {
            // Recorte (RF-027): se dibuja la imagen entera más grande, recortada al marco.
            val c = item.crop
            val fw = if (c == null) item.width else item.width / (1f - c.left - c.right).coerceAtLeast(0.01f)
            val fh = if (c == null) item.height else item.height / (1f - c.top - c.bottom).coerceAtLeast(0.01f)
            val fx = x - (c?.left ?: 0f) * fw
            val fy = y - (c?.bottom ?: 0f) * fh
            out.text("q ${num(x)} ${num(y)} ${num(item.width)} ${num(item.height)} re W n ${num(fw)} 0 0 ${num(fh)} ${num(fx)} ${num(fy)} cm /${res.name} Do Q\n")
        } else {
            // Formato que no se puede dibujar: el mismo marco gris que en pantalla.
            out.text(
                "q 0.69 0.69 0.69 RG 0.5 w ${num(x)} ${num(y)} ${num(item.width)} ${num(item.height)} re S " +
                    "${num(x)} ${num(y)} m ${num(x + item.width)} ${num(y + item.height)} l S ${num(x)} ${num(y + item.height)} m ${num(x + item.width)} ${num(y)} l S Q\n",
            )
        }
        item.border?.let { b ->
            val w = b.width.coerceAtLeast(0.5f)
            val pattern = DASHES[b.dash]?.let { d -> d.joinToString(" ", "[", "] 0 d ") { num(it * w) } } ?: ""
            fun rect(inset: Float, width: Float) = "${num(width)} w ${num(x + inset)} ${num(y + inset)} ${num(item.width - 2 * inset)} ${num(item.height - 2 * inset)} re S "
            val body = if (b.compound == "dbl") rect(-w / 3f, w / 3f) + rect(w / 3f, w / 3f) else rect(0f, w)
            out.text("q $pattern${rgb(b.color)} RG $body Q\n")
        }
    }

    /** JPEG tal cual (DCTDecode); el resto se descodifica y va comprimido, con su transparencia aparte. */
    private fun imageObject(data: ByteArray): ImageRes? {
        val name = "Im${images.size + 1}"
        jpegInfo(data)?.let { (w, hgt, comps) ->
            val cs = if (comps == 1) "/DeviceGray" else "/DeviceRGB"
            val id = reserve()
            set(id, stream("/Type /XObject /Subtype /Image /Width $w /Height $hgt /ColorSpace $cs /BitsPerComponent 8 /Filter /DCTDecode", data, compress = false))
            return ImageRes(name, id)
        }
        val img = runCatching { decodeImage(data) }.getOrNull() ?: return null
        val n = img.width * img.height
        val rgb = ByteArray(n * 3)
        val alpha = ByteArray(n)
        var transparent = false
        for (k in 0 until n) {
            val p = img.argb[k]
            rgb[k * 3] = (p shr 16).toByte()
            rgb[k * 3 + 1] = (p shr 8).toByte()
            rgb[k * 3 + 2] = p.toByte()
            val a = (p ushr 24)
            alpha[k] = a.toByte()
            if (a != 255) transparent = true
        }
        val smask = if (transparent) {
            val sid = reserve()
            set(sid, stream("/Type /XObject /Subtype /Image /Width ${img.width} /Height ${img.height} /ColorSpace /DeviceGray /BitsPerComponent 8", alpha))
            " /SMask $sid 0 R"
        } else ""
        val id = reserve()
        set(id, stream("/Type /XObject /Subtype /Image /Width ${img.width} /Height ${img.height} /ColorSpace /DeviceRGB /BitsPerComponent 8$smask", rgb))
        return ImageRes(name, id)
    }

    /** Ancho, alto y componentes de un JPEG de base o progresivo (escala de grises o RGB), o null. */
    private fun jpegInfo(d: ByteArray): Triple<Int, Int, Int>? {
        if (d.size < 4 || d[0] != 0xFF.toByte() || d[1] != 0xD8.toByte()) return null
        var p = 2
        fun u8(i: Int) = d[i].toInt() and 0xFF
        while (p + 9 < d.size) {
            if (u8(p) != 0xFF) return null
            val marker = u8(p + 1)
            if (marker == 0xD8 || marker in 0xD0..0xD7 || marker == 0x01) {
                p += 2
                continue
            }
            val len = (u8(p + 2) shl 8) or u8(p + 3)
            if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                val hgt = (u8(p + 5) shl 8) or u8(p + 6)
                val w = (u8(p + 7) shl 8) or u8(p + 8)
                val comps = u8(p + 9)
                // CMYK (Adobe) se descodifica: sus colores van invertidos según quién lo guardó.
                return if (comps == 1 || comps == 3) Triple(w, hgt, comps) else null
            }
            p += 2 + len
        }
        return null
    }

    // ------------------------------------------------------------ Fuentes

    private fun writeFont(f: FontRes, id: Int) {
        val font = f.font
        val upm = font.unitsPerEm.coerceAtLeast(1)
        fun k(v: Int) = (v * 1000L / upm).toInt()
        val subset = FontSubset.subset(font.data, f.used.keys)
        val tag = subsetTag(f.name)
        val baseName = (font.familyName.ifEmpty { "Fuente" } + (if (font.isBold) "-Bold" else "") + (if (font.isItalic) "-Italic" else ""))
            .filter { it.isLetterOrDigit() || it == '-' }
        val fileId = reserve()
        val cff = subset == null
        set(fileId, if (cff) stream("/Subtype /OpenType", font.data) else stream("/Length1 ${subset!!.size}", subset))
        val (bbox, _) = FontSubset.bbox(font.data) ?: (intArrayOf(0, -k(font.winDescent), upm, font.winAscent) to upm)
        val flags = 32 or (if (font.isItalic) 64 else 0)
        val descriptor = add(
            "<< /Type /FontDescriptor /FontName /$tag+$baseName /Flags $flags " +
                "/FontBBox [${k(bbox[0])} ${k(bbox[1])} ${k(bbox[2])} ${k(bbox[3])}] /ItalicAngle ${if (font.isItalic) -12 else 0} " +
                "/Ascent ${k(font.winAscent)} /Descent ${-k(font.winDescent)} /CapHeight ${k(font.winAscent)} /StemV ${if (font.isBold) 120 else 80} " +
                "/${if (cff) "FontFile3" else "FontFile2"} $fileId 0 R >>",
        )
        val widths = f.used.keys.sorted().joinToString(" ") { g -> "$g [${k(font.glyphAdvance(g))}]" }
        val cid = add(
            "<< /Type /Font /Subtype /${if (cff) "CIDFontType0" else "CIDFontType2"} /BaseFont /$tag+$baseName " +
                "/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> /FontDescriptor $descriptor 0 R " +
                "/DW 1000 /W [$widths]${if (cff) "" else " /CIDToGIDMap /Identity"} >>",
        )
        val toUnicode = reserve().also { set(it, stream("", toUnicodeCMap(f.used).encodeToByteArray())) }
        set(
            id,
            ("<< /Type /Font /Subtype /Type0 /BaseFont /$tag+$baseName /Encoding /Identity-H " +
                "/DescendantFonts [$cid 0 R] /ToUnicode $toUnicode 0 R >>").encodeToByteArray(),
        )
    }

    private fun toUnicodeCMap(used: Map<Int, Int>): String = buildString {
        append("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n")
        append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n")
        append("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n")
        for (chunk in used.entries.chunked(100)) {
            append("${chunk.size} beginbfchar\n")
            for ((g, cp) in chunk) append("<${g.toString(16).padStart(4, '0')}> <${utf16Hex(cp)}>\n")
            append("endbfchar\n")
        }
        append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n")
    }

    private fun utf16Hex(cp: Int): String = if (cp > 0xFFFF) {
        val v = cp - 0x10000
        (0xD800 + (v shr 10)).toString(16).padStart(4, '0') + (0xDC00 + (v and 0x3FF)).toString(16).padStart(4, '0')
    } else cp.toString(16).padStart(4, '0')

    /** Prefijo de subconjunto (seis mayúsculas) distinto para cada fuente. */
    private fun subsetTag(name: String): String {
        var n = name.drop(1).toIntOrNull() ?: 0
        return buildString { repeat(6) { append('A' + n % 26); n /= 26 } }
    }

    companion object {
        private val DASHES = mapOf(
            "sysDot" to floatArrayOf(1f, 1f), "sysDash" to floatArrayOf(3f, 1f), "dash" to floatArrayOf(4f, 3f),
            "dashDot" to floatArrayOf(4f, 3f, 1f, 3f), "lgDash" to floatArrayOf(8f, 3f), "lgDashDot" to floatArrayOf(8f, 3f, 1f, 3f),
            "lgDashDotDot" to floatArrayOf(8f, 3f, 1f, 3f, 1f, 3f), "sysDashDot" to floatArrayOf(3f, 1f, 1f, 1f),
            "sysDashDotDot" to floatArrayOf(3f, 1f, 1f, 1f, 1f, 1f),
        )

        /** Número para el PDF: sin notación científica y con hasta 3 decimales. */
        internal fun num(v: Float): String {
            if (v.isNaN() || v.isInfinite()) return "0"
            val r = kotlin.math.round(v * 1000f) / 1000f
            val i = r.toLong()
            if (r == i.toFloat()) return i.toString()
            val neg = r < 0
            val a = kotlin.math.abs(r)
            val whole = a.toLong()
            val frac = kotlin.math.round((a - whole) * 1000f).toInt()
            val s = if (frac >= 1000) "${whole + 1}" else "$whole.${frac.toString().padStart(3, '0').trimEnd('0')}"
            return if (neg) "-$s" else s
        }

        private fun rgb(argb: Long): String {
            fun c(shift: Int) = num(((argb shr shift) and 0xFF) / 255f)
            return "${c(16)} ${c(8)} ${c(0)}"
        }

        /** Texto de un diccionario del PDF en UTF-16 (título del documento). */
        private fun textString(s: String): String = "<FEFF" + s.map { it.code.toString(16).padStart(4, '0') }.joinToString("") + ">"

        /** Flujo zlib (cabecera, Deflate y Adler-32), como pide FlateDecode. */
        private fun zlib(data: ByteArray): ByteArray {
            val raw = Deflate.deflate(data)
            var a = 1L
            var b = 0L
            for (byte in data) {
                a = (a + (byte.toInt() and 0xFF)) % 65521
                b = (b + a) % 65521
            }
            val adler = (b shl 16) or a
            val out = Bytes(raw.size + 6)
            out.u8(0x78)
            out.u8(0x9C)
            out.bytes(raw)
            out.u32(adler.toInt())
            return out.toByteArray()
        }
    }
}
