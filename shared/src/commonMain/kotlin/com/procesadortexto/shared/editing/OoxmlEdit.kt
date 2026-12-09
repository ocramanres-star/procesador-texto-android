package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.docx.xml.XmlNode
import com.procesadortexto.shared.docx.xml.XmlText

/**
 * Operaciones de bajo nivel sobre WordprocessingML para editar sin perder nada (DOCX-001):
 * solo se tocan los elementos afectados, y lo nuevo se escribe con los mismos elementos y
 * en el mismo orden que exige el esquema y que usa Word (principio 3 de CLAUDE.md).
 */
internal object OoxmlEdit {
    /** Orden de los hijos de w:rPr (CT_RPr, ISO/IEC 29500-1 §17.3.2). Word rechaza otro orden. */
    val RPR_ORDER = listOf(
        "rStyle", "rFonts", "b", "bCs", "i", "iCs", "caps", "smallCaps", "strike", "dstrike", "outline",
        "shadow", "emboss", "imprint", "noProof", "snapToGrid", "vanish", "webHidden", "color", "spacing",
        "w", "kern", "position", "sz", "szCs", "highlight", "u", "effect", "bdr", "shd", "fitText",
        "vertAlign", "rtl", "cs", "em", "lang", "eastAsianLayout", "specVanish", "oMath", "rPrChange",
    )

    /** Orden de los hijos de w:pPr (CT_PPr, §17.3.1). */
    /** Orden de los hijos de w:sectPr según el esquema. */
    val SECTPR_ORDER = listOf(
        "headerReference", "footerReference", "footnotePr", "endnotePr", "type", "pgSz", "pgMar", "paperSrc",
        "pgBorders", "lnNumType", "pgNumType", "cols", "formProt", "vAlign", "noEndnote", "titlePg",
        "textDirection", "bidi", "rtlGutter", "docGrid", "printerSettings", "sectPrChange",
    )

    val PPR_ORDER = listOf(
        "pStyle", "keepNext", "keepLines", "pageBreakBefore", "framePr", "widowControl", "numPr",
        "suppressLineNumbers", "pBdr", "shd", "tabs", "suppressAutoHyphens", "kinsoku", "wordWrap",
        "overflowPunct", "topLinePunct", "autoSpaceDE", "autoSpaceDN", "bidi", "adjustRightInd",
        "snapToGrid", "spacing", "ind", "contextualSpacing", "mirrorIndents", "suppressOverlap", "jc",
        "textDirection", "textAlignment", "textboxTightWrap", "outlineLvl", "divId", "cnfStyle", "rPr",
        "sectPr", "pPrChange",
    )

    /** Orden de los hijos de w:tcPr (CT_TcPr, §17.4.70). */
    val TCPR_ORDER = listOf(
        "cnfStyle", "tcW", "gridSpan", "hMerge", "vMerge", "tcBorders", "shd", "noWrap", "tcMar", "textDirection",
        "tcFitText", "vAlign", "hideMark", "headers", "cellIns", "cellDel", "cellMerge", "tcPrChange",
    )

    /** Orden de los hijos de w:tblPr (CT_TblPr, §17.4.60). */
    val TBLPR_ORDER = listOf(
        "tblStyle", "tblpPr", "tblOverlap", "bidiVisual", "tblStyleRowBandSize", "tblStyleColBandSize", "tblW", "jc",
        "tblCellSpacing", "tblInd", "tblBorders", "shd", "tblLayout", "tblCellMar", "tblLook", "tblCaption", "tblDescription",
        "tblPrChange",
    )

    /** Orden de los hijos de w:trPr (CT_TrPr, §17.4.82). */
    val TRPR_ORDER = listOf(
        "cnfStyle", "divId", "gridBefore", "gridAfter", "wBefore", "wAfter", "cantSplit", "trHeight", "tblHeader",
        "tblCellSpacing", "jc", "hidden", "ins", "del", "trPrChange",
    )

    /** Orden de los bordes en w:tcBorders y w:tblBorders (left/start y right/end ocupan el mismo sitio). */
    val BORDERS_ORDER = listOf("top", "left", "start", "bottom", "right", "end", "insideH", "insideV", "tl2br", "tr2bl")

    /** Contenedores de runs que se pueden partir en dos copiando sus atributos (al pulsar Intro). */
    val SPLITTABLE = setOf("hyperlink", "smartTag", "customXml", "dir", "bdo", "ins", "moveTo")

    /** Atributos que identifican un párrafo y no deben repetirse en una copia. */
    private val UNIQUE_PARAGRAPH_ATTRIBUTES = setOf("paraId", "textId")

    /** "w:" o "" según el prefijo de [e]. */
    fun ns(e: XmlElement): String = if (e.prefix.isEmpty()) "" else e.prefix + ":"

    fun element(name: String, vararg attrs: Pair<String, String>): XmlElement {
        val e = XmlElement(name)
        for ((k, v) in attrs) e.setAttribute(k, v)
        return e
    }

    fun child(e: XmlElement, localName: String): XmlElement? = e.childElements.firstOrNull { it.localName == localName }

    fun textOf(t: XmlElement): String = buildString { for (c in t.children) if (c is XmlText) append(c.text) }

    /** Cambia el texto de un w:t; añade xml:space="preserve" si hay espacios en los bordes, como Word. */
    fun setText(t: XmlElement, s: String) {
        t.removeAllChildren()
        if (s.isNotEmpty()) t.addChild(XmlText("").also { it.text = s })
        if (s.isNotEmpty() && (s.first().isWhitespace() || s.last().isWhitespace())) t.setAttribute("xml:space", "preserve")
    }

    fun newText(w: String, s: String): XmlElement = XmlElement("${w}t").also { setText(it, s) }

    /** El w:r que contiene [node] (o null si no está dentro de un run). */
    fun runOf(node: XmlElement): XmlElement? {
        var e: XmlElement? = node
        while (e != null && e.localName != "r") e = e.parent
        return e
    }

    fun insertAfter(ref: XmlNode, node: XmlNode) {
        val parent = ref.parent ?: error("Nodo sin padre")
        parent.addChild(node, parent.indexOf(ref) + 1)
    }

    fun insertBefore(ref: XmlNode, node: XmlNode) {
        val parent = ref.parent ?: error("Nodo sin padre")
        parent.addChild(node, parent.indexOf(ref))
    }

    /** Pone [child] dentro de [parent] respetando el orden del esquema; sustituye al que tenga el mismo nombre. */
    fun setOrdered(parent: XmlElement, child: XmlElement, order: List<String>) {
        child(parent, child.localName)?.let { old ->
            val i = parent.indexOf(old)
            parent.removeChild(old)
            parent.addChild(child, i)
            return
        }
        val rank = order.indexOf(child.localName)
        val kids = parent.children
        var index = kids.size
        for (i in kids.indices) {
            val k = kids[i] as? XmlElement ?: continue
            val r = order.indexOf(k.localName)
            if (r > rank) {
                index = i
                break
            }
        }
        parent.addChild(child, index)
    }

    fun removeChild(parent: XmlElement, localName: String) {
        child(parent, localName)?.let { parent.removeChild(it) }
    }

    /** w:rPr del run (creándolo como primer hijo si no existe). */
    fun ensureRPr(run: XmlElement): XmlElement = child(run, "rPr") ?: XmlElement("${ns(run)}rPr").also { run.addChild(it, 0) }

    /** w:pPr del párrafo (creándolo como primer hijo si no existe). */
    fun ensurePPr(p: XmlElement): XmlElement = child(p, "pPr") ?: XmlElement("${ns(p)}pPr").also { p.addChild(it, 0) }

    /**
     * Formato de un run nuevo a partir de la marca de párrafo (w:pPr/w:rPr), como hace Word al
     * escribir en un párrafo vacío; sin las marcas de revisión, que son de la marca.
     */
    fun runPropsFromMark(p: XmlElement): XmlElement? {
        val mark = child(p, "pPr")?.let { child(it, "rPr") } ?: return null
        val copy = mark.deepCopy()
        for (k in copy.childElements) if (k.localName in setOf("ins", "del", "moveFrom", "moveTo", "rPrChange")) copy.removeChild(k)
        return if (copy.childElements.isEmpty()) null else copy
    }

    /** Run vacío con el mismo w:rPr que [template] (o el dado). */
    fun newRun(w: String, rPr: XmlElement?): XmlElement {
        val r = XmlElement("${w}r")
        rPr?.let { r.addChild(it.deepCopy()) }
        return r
    }

    /**
     * Parte [run] justo después de su hijo [child]: lo que sigue pasa a un run nuevo con el
     * mismo formato, que se devuelve (null si detrás no había nada).
     */
    fun splitRunAfter(run: XmlElement, child: XmlNode): XmlElement? {
        val idx = run.indexOf(child)
        val tail = run.children.drop(idx + 1)
        if (tail.none { it is XmlElement }) return null
        val copy = XmlElement(run.name, run.attributes.toList())
        child(run, "rPr")?.let { copy.addChild(it.deepCopy()) }
        for (n in tail) copy.addChild(n)
        insertAfter(run, copy)
        return copy
    }

    /** Primer hijo de contenido del run (después de w:rPr). */
    fun firstContent(run: XmlElement): XmlElement? = run.childElements.firstOrNull { it.localName != "rPr" }

    /**
     * Parte [run] justo antes de su hijo [child] y devuelve el run que empieza por él (el
     * mismo [run] si ya era el primero).
     */
    fun splitRunBefore(run: XmlElement, child: XmlElement): XmlElement {
        if (firstContent(run) === child) return run
        val kids = run.children
        val idx = run.indexOf(child)
        // Último nodo antes de child.
        return splitRunAfter(run, kids[idx - 1]) ?: run
    }

    /**
     * Parte el w:t [t] en la posición [k] y el run que lo contiene; devuelve el run que
     * empieza en esa posición (null si [k] es el final y no hay nada detrás).
     */
    fun splitAtText(t: XmlElement, k: Int): XmlElement? {
        val run = runOf(t) ?: return null
        val s = textOf(t)
        if (k <= 0) return splitRunBefore(run, t)
        if (k >= s.length) return splitRunAfter(run, t)
        setText(t, s.substring(0, k))
        val rest = XmlElement(t.name, t.attributes.filter { it.name != "xml:space" })
        setText(rest, s.substring(k))
        insertAfter(t, rest)
        return splitRunAfter(run, t)
    }

    /** Quita un run que se ha quedado sin contenido (solo w:rPr), como haría Word. */
    fun removeIfEmptyRun(run: XmlElement?) {
        if (run == null || run.localName != "r") return
        if (run.childElements.all { it.localName == "rPr" }) run.parent?.removeChild(run)
    }

    /** Copia de un w:p para la primera mitad al pulsar Intro: mismos atributos y w:pPr, sin w:sectPr. */
    fun paragraphShell(p: XmlElement): XmlElement {
        val copy = XmlElement(p.name, p.attributes.filter { it.localName !in UNIQUE_PARAGRAPH_ATTRIBUTES || it.name.startsWith("xmlns") })
        child(p, "pPr")?.let { pPr ->
            val c = pPr.deepCopy()
            child(c, "sectPr")?.let { c.removeChild(it) }
            copy.addChild(c)
        }
        return copy
    }

}
