package com.procesadortexto.shared.model

import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.model.Ooxml.attr
import com.procesadortexto.shared.model.Ooxml.child
import com.procesadortexto.shared.model.Ooxml.children
import com.procesadortexto.shared.model.Ooxml.flag
import com.procesadortexto.shared.model.Ooxml.value

/** Un estilo de styles.xml (DOCX-003). */
internal class StyleDef(
    val id: String,
    val type: String,
    val basedOn: String?,
    val isDefault: Boolean,
    val pPr: XmlElement?,
    val rPr: XmlElement?,
    val tblPr: XmlElement?,
    /** Estilo del párrafo siguiente (w:next). */
    val next: String? = null,
)

/** Fuentes del tema (theme1.xml): títulos (major) y cuerpo (minor). */
internal class ThemeFonts(val major: String = "Calibri Light", val minor: String = "Calibri")

/**
 * Hoja de estilos del documento con la herencia resuelta como Word (DOCX-003):
 * valores por omisión del documento → estilo de párrafo (y los estilos en los que se
 * basa) → estilo de carácter → formato directo.
 *
 * [SUP-F2] Las propiedades "alternantes" (negrita, cursiva…) se aplican como
 * "la última gana", sin la regla XOR de la norma entre estilos; en la práctica Word
 * da el mismo resultado salvo en combinaciones raras de estilo de párrafo y carácter.
 */
internal class StyleSheet(root: XmlElement?, val theme: ThemeFonts) {
    private val styles: Map<String, StyleDef>
    private val defaultRPr: XmlElement?
    private val defaultPPr: XmlElement?
    val defaultParagraphStyleId: String?
    val defaultTableStyleId: String?

    init {
        val map = HashMap<String, StyleDef>()
        var defPara: String? = null
        var defTable: String? = null
        root?.children("style")?.forEach { s ->
            val id = s.attr("styleId") ?: return@forEach
            val type = s.attr("type") ?: "paragraph"
            val isDefault = s.attr("default").let { it == "1" || it == "true" }
            val def = StyleDef(id, type, s.child("basedOn")?.value, isDefault, s.child("pPr"), s.child("rPr"), s.child("tblPr"), s.child("next")?.value)
            map[id] = def
            if (isDefault && type == "paragraph" && defPara == null) defPara = id
            if (isDefault && type == "table" && defTable == null) defTable = id
        }
        styles = map
        defaultParagraphStyleId = defPara
        defaultTableStyleId = defTable
        val docDefaults = root?.child("docDefaults")
        defaultRPr = docDefaults?.child("rPrDefault")?.child("rPr")
        defaultPPr = docDefaults?.child("pPrDefault")?.child("pPr")
    }

    fun style(id: String?): StyleDef? = id?.let { styles[it] }

    /** El estilo y los estilos en los que se basa, del más general al más concreto. */
    fun chain(id: String?): List<StyleDef> {
        val result = ArrayList<StyleDef>()
        var current = style(id)
        val seen = HashSet<String>()
        while (current != null && seen.add(current.id)) {
            result += current
            current = style(current.basedOn)
        }
        return result.asReversed()
    }

    /** Valores de partida de Word si styles.xml no dice nada: Times New Roman 10 pt. */
    fun baseRunProps(): RunProps = RunProps(fontName = "Times New Roman", sizePt = 10f).let { applyRunProps(it, defaultRPr) }

    /**
     * [SUP-F4] Control de líneas viudas y huérfanas activado por omisión: la norma dice
     * lo contrario, pero Word lo trata como activado si el archivo no dice nada (solo
     * escribe w:widowControl w:val="0" al desactivarlo).
     */
    fun baseParagraphProps(): ParagraphProps = applyParagraphProps(ParagraphProps(widowControl = true), defaultPPr)

    fun applyRunProps(base: RunProps, rPr: XmlElement?): RunProps {
        if (rPr == null) return base
        var p = base
        for (e in rPr.childElements) {
            p = when (e.localName) {
                "rFonts" -> fontFrom(e)?.let { p.copy(fontName = it) } ?: p
                "sz" -> Ooxml.halfPoints(e.value)?.let { p.copy(sizePt = it) } ?: p
                "b" -> p.copy(bold = e.flag())
                "i" -> p.copy(italic = e.flag())
                "u" -> p.copy(underline = underlineOf(e.value), underlineColor = Ooxml.color(e.attr("color")))
                "strike" -> p.copy(strike = e.flag())
                "dstrike" -> p.copy(doubleStrike = e.flag())
                "color" -> p.copy(color = Ooxml.color(e.value))
                "highlight" -> p.copy(highlight = Ooxml.highlightColor(e.value))
                "shd" -> p.copy(shading = Ooxml.color(e.attr("fill")))
                "vertAlign" -> p.copy(
                    verticalPosition = when (e.value) {
                        "superscript" -> VerticalPosition.SUPERSCRIPT
                        "subscript" -> VerticalPosition.SUBSCRIPT
                        else -> VerticalPosition.BASELINE
                    },
                )
                "caps" -> p.copy(caps = e.flag())
                "smallCaps" -> p.copy(smallCaps = e.flag())
                "vanish" -> p.copy(hidden = e.flag())
                "spacing" -> Ooxml.twips(e.value)?.let { p.copy(charSpacing = it) } ?: p
                "position" -> Ooxml.halfPoints(e.value)?.let { p.copy(raise = it) } ?: p
                else -> p
            }
        }
        return p
    }

    private fun fontFrom(rFonts: XmlElement): String? {
        rFonts.attr("asciiTheme")?.let { return themeFont(it) }
        rFonts.attr("ascii")?.let { return it }
        rFonts.attr("hAnsiTheme")?.let { return themeFont(it) }
        return rFonts.attr("hAnsi")
    }

    private fun themeFont(name: String): String = if (name.startsWith("major")) theme.major else theme.minor

    private fun underlineOf(v: String?): Underline = when (v) {
        null, "single" -> Underline.SINGLE
        "none" -> Underline.NONE
        "double" -> Underline.DOUBLE
        "thick" -> Underline.THICK
        "words" -> Underline.WORDS
        "dotted", "dottedHeavy" -> Underline.DOTTED
        "dash", "dashedHeavy", "dashLong", "dashLongHeavy", "dotDash", "dashDotHeavy", "dotDotDash", "dashDotDotHeavy" -> Underline.DASHED
        "wave", "wavyHeavy", "wavyDouble" -> Underline.WAVY
        else -> Underline.SINGLE
    }

    fun applyParagraphProps(base: ParagraphProps, pPr: XmlElement?): ParagraphProps {
        if (pPr == null) return base
        var p = base
        for (e in pPr.childElements) {
            p = when (e.localName) {
                "jc" -> p.copy(
                    alignment = when (e.value) {
                        "center" -> Alignment.CENTER
                        "right", "end" -> Alignment.RIGHT
                        "both", "lowKashida", "mediumKashida", "highKashida", "thaiDistribute" -> Alignment.JUSTIFY
                        "distribute" -> Alignment.DISTRIBUTE
                        else -> Alignment.LEFT
                    },
                )
                "ind" -> {
                    var q = p
                    (e.attr("left") ?: e.attr("start"))?.let { v -> Ooxml.twips(v)?.let { q = q.copy(indentLeft = it) } }
                    (e.attr("right") ?: e.attr("end"))?.let { v -> Ooxml.twips(v)?.let { q = q.copy(indentRight = it) } }
                    e.attr("firstLine")?.let { v -> Ooxml.twips(v)?.let { q = q.copy(indentFirstLine = it) } }
                    e.attr("hanging")?.let { v -> Ooxml.twips(v)?.let { q = q.copy(indentFirstLine = -it) } }
                    q
                }
                "spacing" -> {
                    var q = p
                    Ooxml.twips(e.attr("before"))?.let { q = q.copy(spaceBefore = it) }
                    Ooxml.twips(e.attr("after"))?.let { q = q.copy(spaceAfter = it) }
                    // [SUP-F3] Espaciado automático "HTML" (beforeAutospacing): Word usa 14 pt.
                    if (e.attr("beforeAutospacing").let { it == "1" || it == "true" }) q = q.copy(spaceBefore = 14f)
                    if (e.attr("afterAutospacing").let { it == "1" || it == "true" }) q = q.copy(spaceAfter = 14f)
                    val line = e.attr("line")?.let { Ooxml.parseNumber(it) }
                    if (line != null) {
                        q = when (e.attr("lineRule")) {
                            "exact" -> q.copy(lineRule = LineRule.EXACT, lineValue = line / 20f)
                            "atLeast" -> q.copy(lineRule = LineRule.AT_LEAST, lineValue = line / 20f)
                            else -> q.copy(lineRule = LineRule.AUTO, lineValue = line / 240f)
                        }
                    }
                    q
                }
                "contextualSpacing" -> p.copy(contextualSpacing = e.flag())
                "keepNext" -> p.copy(keepNext = e.flag())
                "outlineLvl" -> p.copy(outlineLevel = e.value?.toIntOrNull())
                "keepLines" -> p.copy(keepLines = e.flag())
                "pageBreakBefore" -> p.copy(pageBreakBefore = e.flag())
                "widowControl" -> p.copy(widowControl = e.flag())
                "shd" -> p.copy(shading = Ooxml.color(e.attr("fill")))
                "pBdr" -> p.copy(
                    borderTop = e.child("top")?.let { paragraphBorder(it) } ?: p.borderTop,
                    borderBottom = e.child("bottom")?.let { paragraphBorder(it) } ?: p.borderBottom,
                )
                "tabs" -> p.copy(tabs = mergeTabs(p.tabs, e))
                else -> p
            }
        }
        return p
    }

    private fun paragraphBorder(b: XmlElement): ParagraphBorder? {
        val v = b.value
        if (v == null || v == "nil" || v == "none") return null
        val width = ((b.attr("sz")?.toFloatOrNull() ?: 4f) / 8f).coerceAtLeast(0.25f)
        val border = Border(width, Ooxml.color(b.attr("color")) ?: 0xFF000000, v == "double")
        return ParagraphBorder(border, b.attr("space")?.toFloatOrNull() ?: 0f)
    }

    private fun mergeTabs(inherited: List<TabStop>, tabs: XmlElement): List<TabStop> {
        val result = inherited.toMutableList()
        for (t in tabs.children("tab")) {
            val pos = Ooxml.twips(t.attr("pos")) ?: continue
            result.removeAll { kotlin.math.abs(it.position - pos) < 0.05f }
            val kind = when (t.value) {
                "clear" -> null
                "center" -> TabKind.CENTER
                "right", "end" -> TabKind.RIGHT
                "decimal" -> TabKind.DECIMAL
                "bar" -> TabKind.BAR
                else -> TabKind.LEFT
            } ?: continue
            val leader = when (t.attr("leader")) {
                "dot" -> TabLeader.DOT
                "hyphen" -> TabLeader.HYPHEN
                "underscore", "heavy" -> TabLeader.UNDERSCORE
                "middleDot" -> TabLeader.MIDDLE_DOT
                else -> TabLeader.NONE
            }
            result += TabStop(pos, kind, leader)
        }
        return result.sortedBy { it.position }
    }
}
