package com.procesadortexto.shared.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.docx.xml.XmlDocument
import com.procesadortexto.shared.docx.xml.XmlElement
import kotlin.math.atan2
import kotlin.math.sqrt

/** Un SVG convertido para la cinta; [singleColor]: de un solo color, se pinta con el del tema (RF-061). */
class SvgIcon(val vector: ImageVector, val singleColor: Boolean)

/**
 * Lector de SVG pequeño y propio para los iconos de la cinta (RF-061): Compose no dibuja SVG en
 * Android. Admite lo que usan los iconos planos: path, rect, circle, ellipse, line, polyline,
 * polygon y g, con fill, stroke, opacidad, style="…" y transform (translate, scale, rotate y
 * matrix sin inclinación). Los degradados se dibujan en gris.
 */
object SvgReader {
    fun read(bytes: ByteArray): SvgIcon {
        val root = XmlDocument.parse(bytes).root
        if (root.localName != "svg") throw IllegalArgumentException("No es un SVG")
        val vb = root.attribute("viewBox")?.split(Regex("[\\s,]+"))?.mapNotNull { it.toFloatOrNull() }
        val w = vb?.getOrNull(2) ?: length(root.attribute("width")) ?: 24f
        val h = vb?.getOrNull(3) ?: length(root.attribute("height")) ?: 24f
        val b = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp * (h / w), viewportWidth = w, viewportHeight = h)
        val colors = HashSet<Long>()
        val ctx = Ctx(b, colors)
        if (vb != null && (vb[0] != 0f || vb[1] != 0f)) {
            b.addGroup(translationX = -vb[0], translationY = -vb[1])
            ctx.children(root, Style())
            b.clearGroup()
        } else ctx.children(root, Style())
        return SvgIcon(b.build(), colors.size <= 1 && !ctx.gradient)
    }

    private fun length(v: String?): Float? = v?.trim()?.removeSuffix("px")?.toFloatOrNull()

    /** Estilo heredado de los g. */
    private data class Style(
        val fill: String? = "#000000", val stroke: String? = null, val strokeWidth: Float = 1f,
        val opacity: Float = 1f, val fillOpacity: Float = 1f, val strokeOpacity: Float = 1f, val evenOdd: Boolean = false,
        val cap: String = "butt", val join: String = "miter",
    )

    private class Ctx(val b: ImageVector.Builder, val colors: HashSet<Long>) {
        var gradient = false

        fun children(e: XmlElement, parent: Style) {
            for (c in e.childElements) element(c, parent)
        }

        private fun style(e: XmlElement, p: Style): Style {
            val props = HashMap<String, String>()
            for (a in e.attributes) props[a.localName] = a.value
            e.attribute("style")?.split(';')?.forEach { d ->
                val k = d.substringBefore(':', "").trim()
                if (k.isNotEmpty()) props[k] = d.substringAfter(':').trim()
            }
            fun f(k: String) = props[k]?.trim()?.removeSuffix("px")?.toFloatOrNull()
            return p.copy(
                fill = props["fill"] ?: p.fill,
                stroke = props["stroke"] ?: p.stroke,
                strokeWidth = f("stroke-width") ?: p.strokeWidth,
                opacity = p.opacity * (f("opacity") ?: 1f),
                fillOpacity = f("fill-opacity") ?: p.fillOpacity,
                strokeOpacity = f("stroke-opacity") ?: p.strokeOpacity,
                evenOdd = props["fill-rule"]?.let { it == "evenodd" } ?: p.evenOdd,
                cap = props["stroke-linecap"] ?: p.cap,
                join = props["stroke-linejoin"] ?: p.join,
            )
        }

        private fun element(e: XmlElement, parent: Style) {
            val name = e.localName
            if (name in setOf("defs", "title", "desc", "metadata", "style", "clipPath", "mask", "linearGradient", "radialGradient", "symbol")) return
            val s = style(e, parent)
            val t = e.attribute("transform")
            if (t != null) group(t)
            when (name) {
                "g", "a", "svg" -> children(e, s)
                "path" -> e.attribute("d")?.let { path(it, s) }
                "rect" -> {
                    val x = num(e, "x"); val y = num(e, "y"); val w = num(e, "width"); val h = num(e, "height")
                    var rx = e.attribute("rx")?.toFloatOrNull(); var ry = e.attribute("ry")?.toFloatOrNull()
                    if (rx == null) rx = ry ?: 0f
                    if (ry == null) ry = rx
                    rx = rx.coerceAtMost(w / 2); ry = ry.coerceAtMost(h / 2)
                    if (w > 0 && h > 0) path(
                        if (rx == 0f) "M$x,${y}h${w}v${h}h${-w}Z"
                        else "M${x + rx},${y}h${w - 2 * rx}a$rx,$ry 0 0 1 $rx,$ry v${h - 2 * ry}a$rx,$ry 0 0 1 ${-rx},$ry h${-(w - 2 * rx)}a$rx,$ry 0 0 1 ${-rx},${-ry}v${-(h - 2 * ry)}a$rx,$ry 0 0 1 $rx,${-ry}Z",
                        s,
                    )
                }
                "circle", "ellipse" -> {
                    val cx = num(e, "cx"); val cy = num(e, "cy")
                    val rx = if (name == "circle") num(e, "r") else num(e, "rx")
                    val ry = if (name == "circle") rx else num(e, "ry")
                    if (rx > 0 && ry > 0) path("M${cx - rx},${cy}a$rx,$ry 0 1,0 ${2 * rx},0a$rx,$ry 0 1,0 ${-2 * rx},0Z", s)
                }
                "line" -> path("M${num(e, "x1")},${num(e, "y1")}L${num(e, "x2")},${num(e, "y2")}", s.copy(fill = "none"))
                "polyline", "polygon" -> {
                    val pts = e.attribute("points")?.trim()?.split(Regex("[\\s,]+"))?.mapNotNull { it.toFloatOrNull() }.orEmpty()
                    if (pts.size >= 4) {
                        val d = StringBuilder("M${pts[0]},${pts[1]}")
                        var i = 2
                        while (i + 1 < pts.size) { d.append("L${pts[i]},${pts[i + 1]}"); i += 2 }
                        if (name == "polygon") d.append('Z')
                        path(d.toString(), s)
                    }
                }
            }
            if (t != null) closeGroups(t)
        }

        private fun num(e: XmlElement, a: String) = e.attribute(a)?.trim()?.removeSuffix("px")?.toFloatOrNull() ?: 0f

        private fun paint(v: String?, alpha: Float): SolidColor? {
            if (v == null || v == "none" || v == "transparent") return null
            if (v.startsWith("url(")) {
                gradient = true
                return SolidColor(Color(0xFF888888))
            }
            val c = color(v) ?: Color.Black
            colors += (c.copy(alpha = 1f).value.toLong())
            return SolidColor(c.copy(alpha = c.alpha * alpha))
        }

        private fun path(d: String, s: Style) {
            val nodes = runCatching { PathParser().parsePathString(d).toNodes() }.getOrNull() ?: return
            b.addPath(
                pathData = nodes,
                pathFillType = if (s.evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
                fill = paint(s.fill, 1f),
                fillAlpha = s.opacity * s.fillOpacity,
                stroke = paint(s.stroke, 1f),
                strokeAlpha = s.opacity * s.strokeOpacity,
                strokeLineWidth = s.strokeWidth,
                strokeLineCap = when (s.cap) { "round" -> StrokeCap.Round; "square" -> StrokeCap.Square; else -> StrokeCap.Butt },
                strokeLineJoin = when (s.join) { "round" -> StrokeJoin.Round; "bevel" -> StrokeJoin.Bevel; else -> StrokeJoin.Miter },
            )
        }

        /** Cada función de transform es un grupo (se aplican de izquierda a derecha, como en SVG). */
        private fun group(t: String) {
            for ((fn, a) in transforms(t)) {
                when (fn) {
                    "translate" -> b.addGroup(translationX = a.getOrElse(0) { 0f }, translationY = a.getOrElse(1) { 0f })
                    "scale" -> b.addGroup(scaleX = a.getOrElse(0) { 1f }, scaleY = a.getOrElse(1) { a.getOrElse(0) { 1f } })
                    "rotate" -> b.addGroup(rotate = a.getOrElse(0) { 0f }, pivotX = a.getOrElse(1) { 0f }, pivotY = a.getOrElse(2) { 0f })
                    "matrix" -> {
                        val (ma, mb, mc, md) = listOf(a.getOrElse(0) { 1f }, a.getOrElse(1) { 0f }, a.getOrElse(2) { 0f }, a.getOrElse(3) { 1f })
                        val sx = sqrt(ma * ma + mb * mb)
                        val det = ma * md - mb * mc
                        val sy = if (sx == 0f) 0f else det / sx
                        val angle = atan2(mb, ma) * 180f / kotlin.math.PI.toFloat()
                        b.addGroup(translationX = a.getOrElse(4) { 0f }, translationY = a.getOrElse(5) { 0f })
                        b.addGroup(rotate = angle)
                        b.addGroup(scaleX = sx, scaleY = sy)
                    }
                    else -> b.addGroup()
                }
            }
        }

        private fun closeGroups(t: String) {
            for ((fn, _) in transforms(t)) repeat(if (fn == "matrix") 3 else 1) { b.clearGroup() }
        }

        private fun transforms(t: String): List<Pair<String, List<Float>>> =
            Regex("(\\w+)\\s*\\(([^)]*)\\)").findAll(t).map { m ->
                m.groupValues[1] to m.groupValues[2].trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
            }.toList()
    }

    private val NAMED = mapOf(
        "black" to 0xFF000000, "white" to 0xFFFFFFFF, "red" to 0xFFFF0000, "green" to 0xFF008000, "blue" to 0xFF0000FF,
        "yellow" to 0xFFFFFF00, "orange" to 0xFFFFA500, "gray" to 0xFF808080, "grey" to 0xFF808080, "purple" to 0xFF800080,
        "currentcolor" to 0xFF000000,
    )

    fun color(v: String): Color? {
        val s = v.trim().lowercase()
        NAMED[s]?.let { return Color(it) }
        if (s.startsWith("#")) {
            val hex = s.drop(1)
            val full = when (hex.length) {
                3 -> hex.map { "$it$it" }.joinToString("")
                6 -> hex
                8 -> return hex.toLongOrNull(16)?.let { Color(((it and 0xFF) shl 24) or (it shr 8)) }
                else -> return null
            }
            return full.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
        }
        if (s.startsWith("rgb")) {
            val n = s.substringAfter('(').substringBefore(')').split(',').map { it.trim() }
            fun ch(x: String?) = x?.let { if (it.endsWith("%")) (it.dropLast(1).toFloatOrNull() ?: 0f) / 100f else (it.toFloatOrNull() ?: 0f) / 255f } ?: 0f
            return Color(ch(n.getOrNull(0)), ch(n.getOrNull(1)), ch(n.getOrNull(2)), n.getOrNull(3)?.toFloatOrNull() ?: 1f)
        }
        return null
    }
}
