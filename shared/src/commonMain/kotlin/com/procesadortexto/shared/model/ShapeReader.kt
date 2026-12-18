package com.procesadortexto.shared.model

import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.model.Ooxml.attr
import com.procesadortexto.shared.model.Ooxml.child
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lee las formas de dibujo de Word (DrawingML wps:wsp, DOCX-013) a [ShapeGeom]: geometría,
 * giro, relleno y contorno, con los colores del tema (a:clrScheme) y los valores por omisión del
 * estilo de la forma (wps:style: lnRef, fillRef, fontRef), como los resuelve Word. Solo lee: el XML
 * no se toca (DOCX-001).
 */
internal class ShapeReader(theme: XmlElement?) {
    private val elements = theme?.child("themeElements")
    private val scheme: Map<String, Long> = HashMap<String, Long>().apply {
        putAll(OFFICE_COLORS)
        elements?.child("clrScheme")?.childElements?.forEach { c ->
            val v = c.childElements.firstOrNull()
            val rgb = when (v?.localName) {
                "srgbClr" -> v.attr("val")?.toLongOrNull(16)
                "sysClr" -> (v.attr("lastClr") ?: SYSTEM_COLORS[v.attr("val")])?.toLongOrNull(16)
                else -> null
            }
            if (rgb != null) put(c.localName, 0xFF000000L or rgb)
        }
    }

    /** Grosores de a:lnStyleLst del tema (lnRef idx 1, 2, 3), en puntos. */
    private val lineWidths: List<Float> = elements?.child("fmtScheme")?.child("lnStyleLst")?.childElements
        ?.filter { it.localName == "ln" }?.map { Ooxml.emu(it.attr("w")) ?: 0.75f }
        ?.takeIf { it.isNotEmpty() } ?: listOf(0.5f, 1f, 1.5f)

    /** Forma [sp] (wps:wsp) colocada en el rectángulo [r] (x, y, ancho, alto en fracciones del dibujo). */
    fun shape(sp: XmlElement, r: FloatArray): ShapeGeom {
        val spPr = sp.child("spPr")
        val style = sp.child("style")
        val xfrm = spPr?.child("xfrm")
        val prst = spPr?.child("prstGeom")
        val cust = spPr?.child("custGeom")
        val adjust = HashMap<String, Float>()
        (prst ?: cust)?.child("avLst")?.childElements?.forEach { gd ->
            val name = gd.attr("name") ?: return@forEach
            val f = gd.attr("fmla")?.trim() ?: return@forEach
            if (f.startsWith("val ")) f.substring(4).trim().toFloatOrNull()?.let { adjust[name] = it }
        }
        val ext = xfrm?.child("ext")
        val custom = cust?.let { customPaths(it, Ooxml.emu(ext?.attr("cx")) ?: 0f, Ooxml.emu(ext?.attr("cy")) ?: 0f) }
        val preset = when {
            custom != null -> "custom"
            prst != null -> prst.attr("prst") ?: "rect"
            else -> "rect"
        }
        val isLine = preset in LINE_PRESETS
        return ShapeGeom(
            preset = preset,
            x = r[0], y = r[1], width = r[2], height = r[3],
            rotation = (xfrm?.attr("rot")?.toFloatOrNull() ?: 0f) / 60000f,
            flipH = xfrm?.attr("flipH").isOn(),
            flipV = xfrm?.attr("flipV").isOn(),
            fill = if (isLine) null else fill(spPr, style),
            line = line(spPr, style),
            adjust = adjust,
            custom = custom,
        )
    }

    /** Color del texto de la forma por omisión (wps:style/a:fontRef), p. ej. blanco en las formas nuevas de Word. */
    fun textColor(sp: XmlElement): Long? = sp.child("style")?.child("fontRef")?.let { color(it) }

    private fun fill(spPr: XmlElement?, style: XmlElement?): Long? {
        spPr?.childElements?.forEach { e ->
            when (e.localName) {
                "noFill" -> return null
                "solidFill" -> return color(e)
                // Degradado: el primer color (aproximado hasta que se dibujen degradados).
                "gradFill" -> return e.child("gsLst")?.childElements?.firstOrNull()?.let { color(it) }
                "pattFill" -> return e.child("fgClr")?.let { color(it) }
                // Imagen de relleno o relleno del grupo: sin relleno propio.
                "blipFill", "grpFill" -> return null
            }
        }
        val ref = style?.child("fillRef") ?: return null
        val idx = ref.attr("idx")?.toIntOrNull() ?: 0
        return if (idx == 0) null else color(ref)
    }

    private fun line(spPr: XmlElement?, style: XmlElement?): ShapeLine? {
        val ln = spPr?.child("ln")
        val ref = style?.child("lnRef")
        val refIdx = ref?.attr("idx")?.toIntOrNull() ?: 0
        if (ln?.child("noFill") != null) return null
        val explicit = ln?.childElements?.firstOrNull { it.localName == "solidFill" || it.localName == "gradFill" || it.localName == "pattFill" }
        val color = when (explicit?.localName) {
            "solidFill" -> color(explicit)
            "gradFill" -> explicit.child("gsLst")?.childElements?.firstOrNull()?.let { color(it) }
            "pattFill" -> explicit.child("fgClr")?.let { color(it) }
            else -> if (refIdx > 0) color(ref!!) else null
        } ?: return null
        val width = Ooxml.emu(ln?.attr("w")) ?: lineWidths.getOrElse(refIdx - 1) { 0.75f }
        val head = ln?.child("headEnd")
        val tail = ln?.child("tailEnd")
        fun end(e: XmlElement?) = e?.attr("type")?.takeIf { it != "none" }
        return ShapeLine(
            width = width, color = color,
            dash = ln?.child("prstDash")?.attr("val") ?: "solid",
            head = end(head), headWidth = head?.attr("w") ?: "med", headLength = head?.attr("len") ?: "med",
            tail = end(tail), tailWidth = tail?.attr("w") ?: "med", tailLength = tail?.attr("len") ?: "med",
        )
    }

    /** Color de DrawingML dentro de [holder] (srgbClr, schemeClr, prstClr, sysClr, scrgbClr, hslClr) con sus modificadores. */
    fun color(holder: XmlElement): Long? {
        val c = holder.childElements.firstOrNull { it.localName.endsWith("Clr") } ?: return null
        var argb = when (c.localName) {
            "srgbClr" -> c.attr("val")?.toLongOrNull(16)?.let { 0xFF000000L or it }
            "schemeClr" -> scheme[schemeName(c.attr("val"))]
            "sysClr" -> (c.attr("lastClr") ?: SYSTEM_COLORS[c.attr("val")])?.toLongOrNull(16)?.let { 0xFF000000L or it }
            "prstClr" -> PRESET_COLORS[c.attr("val")]?.let { 0xFF000000L or it }
            "scrgbClr" -> {
                fun ch(n: String) = ((c.attr(n)?.toFloatOrNull() ?: 0f) / 100000f * 255f).roundToInt().coerceIn(0, 255).toLong()
                0xFF000000L or (ch("r") shl 16) or (ch("g") shl 8) or ch("b")
            }
            "hslClr" -> {
                val hsl = floatArrayOf((c.attr("hue")?.toFloatOrNull() ?: 0f) / 60000f, (c.attr("sat")?.toFloatOrNull() ?: 0f) / 100000f, (c.attr("lum")?.toFloatOrNull() ?: 0f) / 100000f)
                fromHsl(hsl, 1f)
            }
            else -> null
        } ?: return null
        for (m in c.childElements) {
            val v = (m.attr("val")?.toFloatOrNull() ?: continue) / 100000f
            argb = when (m.localName) {
                "lumMod", "lumOff" -> {
                    val (hsl, a) = toHsl(argb)
                    hsl[2] = if (m.localName == "lumMod") hsl[2] * v else hsl[2] + v
                    fromHsl(hsl, a)
                }
                "shade" -> mapRgb(argb) { it * v }
                "tint" -> mapRgb(argb) { it + (255f - it) * (1f - v) }
                "alpha" -> (argb and 0xFFFFFFL) or ((v * 255f).roundToInt().coerceIn(0, 255).toLong() shl 24)
                "satMod" -> { val (hsl, a) = toHsl(argb); hsl[1] *= v; fromHsl(hsl, a) }
                else -> argb
            }
        }
        return argb
    }

    private fun schemeName(v: String?): String? = when (v) {
        "tx1" -> "dk1"
        "bg1" -> "lt1"
        "tx2" -> "dk2"
        "bg2" -> "lt2"
        // phClr (color del estilo) sin contexto: el del primer acento, como las formas nuevas de Word.
        "phClr" -> "accent1"
        else -> v
    }

    /** Trazados de a:custGeom (forma libre); null si usan fórmulas que todavía no se calculan. */
    private fun customPaths(cust: XmlElement, cx: Float, cy: Float): List<ShapePath>? {
        val lst = cust.child("pathLst") ?: return null
        val out = ArrayList<ShapePath>()
        for (p in lst.childElements.filter { it.localName == "path" }) {
            val pw = p.attr("w")?.toFloatOrNull() ?: (cx * 12700f)
            val ph = p.attr("h")?.toFloatOrNull() ?: (cy * 12700f)
            val cmds = ArrayList<PathCommand>()
            for (c in p.childElements) {
                fun pt(e: XmlElement?): Pair<Float, Float>? {
                    val x = e?.attr("x")?.toFloatOrNull() ?: return null
                    val y = e.attr("y")?.toFloatOrNull() ?: return null
                    return x to y
                }
                val pts = c.childElements.filter { it.localName == "pt" }.map { pt(it) ?: return null }
                when (c.localName) {
                    "moveTo" -> pts.firstOrNull()?.let { cmds += PathCommand.MoveTo(it.first, it.second) } ?: return null
                    "lnTo" -> pts.firstOrNull()?.let { cmds += PathCommand.LineTo(it.first, it.second) } ?: return null
                    "cubicBezTo" -> if (pts.size == 3) cmds += PathCommand.CubicTo(pts[0].first, pts[0].second, pts[1].first, pts[1].second, pts[2].first, pts[2].second) else return null
                    "quadBezTo" -> if (pts.size == 2) {
                        // Cuadrática → cúbica: necesita el punto actual.
                        val (x0, y0) = currentPoint(cmds) ?: return null
                        val (qx, qy) = pts[0]
                        val (x, y) = pts[1]
                        cmds += PathCommand.CubicTo(x0 + 2f / 3f * (qx - x0), y0 + 2f / 3f * (qy - y0), x + 2f / 3f * (qx - x), y + 2f / 3f * (qy - y), x, y)
                    } else return null
                    "arcTo" -> {
                        val wr = c.attr("wR")?.toFloatOrNull() ?: return null
                        val hr = c.attr("hR")?.toFloatOrNull() ?: return null
                        val st = c.attr("stAng")?.toFloatOrNull() ?: return null
                        val sw = c.attr("swAng")?.toFloatOrNull() ?: return null
                        cmds += PathCommand.ArcTo(wr, hr, st / 60000f, sw / 60000f)
                    }
                    "close" -> cmds += PathCommand.Close
                }
            }
            if (pw <= 0f || ph <= 0f) continue
            out += ShapePath(pw, ph, cmds, filled = p.attr("fill") != "none", stroked = p.attr("stroke").let { it == null || it.isOn() })
        }
        return out.takeIf { it.isNotEmpty() }
    }

    private fun currentPoint(cmds: List<PathCommand>): Pair<Float, Float>? = when (val c = cmds.lastOrNull()) {
        is PathCommand.MoveTo -> c.x to c.y
        is PathCommand.LineTo -> c.x to c.y
        is PathCommand.CubicTo -> c.x to c.y
        else -> null
    }

    companion object {
        /** Líneas y conectores: no tienen relleno. */
        val LINE_PRESETS = setOf(
            "line", "lineInv", "straightConnector1", "bentConnector2", "bentConnector3", "bentConnector4", "bentConnector5",
            "curvedConnector2", "curvedConnector3", "curvedConnector4", "curvedConnector5", "arc",
        )

        /** Tema de Office (2013-2022) por si el documento no trae tema. */
        private val OFFICE_COLORS = mapOf(
            "dk1" to 0xFF000000L, "lt1" to 0xFFFFFFFFL, "dk2" to 0xFF44546AL, "lt2" to 0xFFE7E6E6L,
            "accent1" to 0xFF4472C4L, "accent2" to 0xFFED7D31L, "accent3" to 0xFFA5A5A5L, "accent4" to 0xFFFFC000L,
            "accent5" to 0xFF5B9BD5L, "accent6" to 0xFF70AD47L, "hlink" to 0xFF0563C1L, "folHlink" to 0xFF954F72L,
        )
        private val SYSTEM_COLORS = mapOf("windowText" to "000000", "window" to "FFFFFF", "btnFace" to "F0F0F0", "highlight" to "0078D7")
        private val PRESET_COLORS = mapOf(
            "black" to 0x000000L, "white" to 0xFFFFFFL, "red" to 0xFF0000L, "green" to 0x008000L, "blue" to 0x0000FFL,
            "yellow" to 0xFFFF00L, "cyan" to 0x00FFFFL, "magenta" to 0xFF00FFL, "gray" to 0x808080L, "grey" to 0x808080L,
            "darkGray" to 0xA9A9A9L, "lightGray" to 0xD3D3D3L, "orange" to 0xFFA500L, "purple" to 0x800080L, "brown" to 0xA52A2AL,
            "navy" to 0x000080L, "darkBlue" to 0x00008BL, "darkRed" to 0x8B0000L, "darkGreen" to 0x006400L, "lime" to 0x00FF00L,
            "pink" to 0xFFC0CBL, "gold" to 0xFFD700L, "silver" to 0xC0C0C0L, "teal" to 0x008080L, "olive" to 0x808000L, "maroon" to 0x800000L,
        )

        private fun String?.isOn() = this == "1" || this == "true" || this == "on"

        private fun mapRgb(argb: Long, f: (Float) -> Float): Long {
            fun ch(shift: Int) = f(((argb shr shift) and 0xFF).toFloat()).roundToInt().coerceIn(0, 255).toLong()
            return (argb and 0xFF000000L) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        /** ARGB → (tono 0..6, saturación, luminosidad) y alfa. */
        private fun toHsl(argb: Long): Pair<FloatArray, Float> {
            val r = ((argb shr 16) and 0xFF) / 255f
            val g = ((argb shr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val l = (mx + mn) / 2f
            val d = mx - mn
            val s = if (d == 0f) 0f else d / (1f - kotlin.math.abs(2f * l - 1f))
            val h = when {
                d == 0f -> 0f
                mx == r -> ((g - b) / d).let { if (it < 0) it + 6f else it }
                mx == g -> (b - r) / d + 2f
                else -> (r - g) / d + 4f
            }
            return floatArrayOf(h, s, l) to ((argb shr 24) and 0xFF) / 255f
        }

        private fun fromHsl(hsl: FloatArray, alpha: Float): Long {
            val h = ((hsl[0] % 6f) + 6f) % 6f
            val s = hsl[1].coerceIn(0f, 1f)
            val l = hsl[2].coerceIn(0f, 1f)
            val c = (1f - kotlin.math.abs(2f * l - 1f)) * s
            val x = c * (1f - kotlin.math.abs(h % 2f - 1f))
            val m = l - c / 2f
            val (r, g, b) = when (h.toInt()) {
                0 -> Triple(c, x, 0f)
                1 -> Triple(x, c, 0f)
                2 -> Triple(0f, c, x)
                3 -> Triple(0f, x, c)
                4 -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            fun ch(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255).toLong()
            return ((alpha * 255f).roundToInt().toLong() shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
        }
    }
}
