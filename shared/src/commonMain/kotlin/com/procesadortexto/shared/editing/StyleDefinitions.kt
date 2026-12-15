package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.ListLevelSpec
import com.procesadortexto.shared.config.StyleSpec
import com.procesadortexto.shared.config.StylesConfig
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.xml.XmlElement
import kotlin.math.roundToInt

/**
 * Escribe los estilos de estilos.json y las listas como los escribe Word (RF-009, RF-010,
 * DOCX-003, DOCX-004): w:style con su nombre interno ("heading 1") en styles.xml, y
 * w:abstractNum + w:num en numbering.xml. Nunca cambia lo que ya hay en el documento: solo
 * añade lo que falta, así que un .docx de Word conserva sus propios estilos.
 */
internal class StyleDefinitions(private val doc: DocxDocument, private val config: StylesConfig) {

    private val mainName get() = doc.mainPart.name

    /** Partes que se han creado o cambiado aquí (nombres del ZIP), para la comprobación al guardar. */
    val touchedParts = LinkedHashSet<String>()

    // ------------------------------------------------------------ styles.xml

    private fun partFor(relSuffix: String): com.procesadortexto.shared.docx.opc.OpcPart? {
        val rel = doc.pkg.relationships(mainName).firstOrNull { it.type.endsWith(relSuffix) && !it.isExternal } ?: return null
        return rel.targetPartName?.let { doc.pkg.part(it) }
    }

    private fun stylesRoot(create: Boolean): XmlElement? {
        partFor("/styles")?.let { part ->
            val root = part.xml?.root ?: return null
            if (create) touchedParts += part.name.removePrefix("/")
            return root
        }
        if (!create) return null
        val part = doc.pkg.addPart(
            "/word/styles.xml", STYLES_TYPE,
            (HEADER + "<w:styles xmlns:w=\"$W\"></w:styles>").encodeToByteArray(), mainName, "$REL/styles",
        )
        touchNew(part.name)
        return part.xml?.root
    }

    /** Raíz de styles.xml (se crea si hace falta y [create]), para el cuadro Estilos (RF-062). */
    fun root(create: Boolean): XmlElement? = stylesRoot(create)

    private fun touchNew(name: String) {
        touchedParts += name.removePrefix("/")
        touchedParts += "[Content_Types].xml"
        touchedParts += com.procesadortexto.shared.docx.opc.OpcPackage.relationshipsPartName(mainName).removePrefix("/")
    }

    /** styleId del estilo de párrafo con ese nombre interno de Word, o null si el documento no lo tiene. */
    fun findStyleId(wordName: String, type: String = "paragraph"): String? {
        val root = stylesRoot(create = false) ?: return null
        return root.childElements.firstOrNull { s ->
            s.localName == "style" && attr(s, "type") == type &&
                s.childElements.firstOrNull { it.localName == "name" }?.let { attr(it, "val") }.equals(wordName, ignoreCase = true)
        }?.let { attr(it, "styleId") }
    }

    private fun styleById(id: String?): XmlElement? {
        if (id == null) return null
        return stylesRoot(create = false)?.childElements?.firstOrNull { it.localName == "style" && attr(it, "styleId") == id }
    }

    /** Nombre interno de Word del estilo ("heading 1"), o su styleId si no tiene nombre. */
    fun wordNameOf(styleId: String?): String? {
        val s = styleById(styleId) ?: return styleId
        return s.childElements.firstOrNull { it.localName == "name" }?.let { attr(it, "val") } ?: styleId
    }

    /** numId de la lista que lleva el estilo (o el estilo en que se basa), o null si no lleva lista. */
    fun numIdOfStyle(styleId: String?): String? {
        var s = styleById(styleId)
        val seen = HashSet<String>()
        while (s != null && seen.add(attr(s, "styleId") ?: "")) {
            s.childElements.firstOrNull { it.localName == "pPr" }?.childElements?.firstOrNull { it.localName == "numPr" }
                ?.childElements?.firstOrNull { it.localName == "numId" }?.let { return attr(it, "val") }
            s = styleById(s.childElements.firstOrNull { it.localName == "basedOn" }?.let { attr(it, "val") })
        }
        return null
    }

    /** styleId del estilo; si el documento no lo tiene, lo añade desde estilos.json. Null si no se puede. */
    /** Estilos que se están creando (para no dar vueltas si se basan unos en otros). */
    private val creating = HashSet<String>()

    fun ensureStyle(wordName: String): String? {
        val spec = config.byWordName(wordName)
        findStyleId(wordName, if (spec?.character == true) "character" else "paragraph")?.let { return it }
        if (spec == null || !creating.add(spec.wordName.lowercase())) return null
        try {
            val root = stylesRoot(create = true) ?: return null
            val w = prefix(root)
            val numId = if (spec.wordName == "List Bullet") {
                createList(bullet = true)
            } else {
                config.numberedListFor(spec.wordName)?.let { createList(bullet = false, levels = it.levels) }
            }
            val normalId = findStyleId("Normal")
            val normal = config.byWordName("Normal")
            // Basado en otro estilo de estilos.json (RF-062): se compara con él, como Word.
            val parent = spec.basedOn?.takeIf { !it.equals("Normal", ignoreCase = true) && !it.equals(spec.wordName, ignoreCase = true) }
            val parentSpec = parent?.let { config.byWordName(it) }?.takeIf { it.character == spec.character }
            val parentId = parentSpec?.let { ensureStyle(it.wordName) }
            val self = spec.next?.equals(spec.wordName, ignoreCase = true) == true
            val nextId = spec.next?.takeIf { !self }?.let { ensureStyle(it) } ?: normalId
            // Como Word: el styleId es el nombre sin espacios ni letras que no sean ASCII.
            val id = newStyleId(root, SPANISH_IDS[spec.wordName] ?: spec.wordName)
            val baseSpec = if (parentId != null) parentSpec else normal.takeIf { normalId != null }
            val basedOnId = parentId ?: if (spec.character) null else normalId
            root.addChild(styleElement(w, id, spec, baseSpec, normalId, numId, basedOnId, if (self) id else nextId))
            return id
        } finally {
            creating.remove(spec.wordName.lowercase())
        }
    }

    /** styleId nuevo a partir de un nombre, como Word: sin espacios ni letras que no sean ASCII, y sin repetir. */
    fun newStyleId(root: XmlElement, name: String): String {
        val used = root.childElements.mapNotNull { attr(it, "styleId") }.toSet()
        var id = name.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }.ifEmpty { "Estilo" }
        if (id in used) {
            var k = 1
            while ("$id$k" in used) k++
            id = "$id$k"
        }
        return id
    }

    /**
     * Estilo de tabla "Tabla con cuadrícula" (Table Grid), el que usa Word al insertar una tabla
     * (RF-011): bordes sencillos de 0,5 pt y párrafos sin espacio después. Devuelve su styleId.
     */
    fun ensureTableGrid(): String? {
        val root = stylesRoot(create = false)
        root?.childElements?.firstOrNull { s ->
            s.localName == "style" && attr(s, "type") == "table" &&
                s.childElements.firstOrNull { it.localName == "name" }?.let { attr(it, "val") }.equals("Table Grid", ignoreCase = true)
        }?.let { return attr(it, "styleId") }
        val r = stylesRoot(create = true) ?: return null
        val w = prefix(r)
        val normalTable = r.childElements.firstOrNull { s ->
            s.localName == "style" && attr(s, "type") == "table" &&
                s.childElements.firstOrNull { it.localName == "name" }?.let { attr(it, "val") }.equals("Normal Table", ignoreCase = true)
        }?.let { attr(it, "styleId") }
        val used = r.childElements.mapNotNull { attr(it, "styleId") }.toSet()
        var id = "Tablaconcuadrcula"
        var k = 1
        while (id in used) id = "Tablaconcuadrcula${k++}"
        val st = XmlElement("${w}style")
        st.setAttribute("${w}type", "table")
        st.setAttribute("${w}styleId", id)
        st.addChild(el("${w}name", "${w}val" to "Table Grid"))
        normalTable?.let { st.addChild(el("${w}basedOn", "${w}val" to it)) }
        st.addChild(el("${w}uiPriority", "${w}val" to "39"))
        st.addChild(XmlElement("${w}pPr").apply { addChild(el("${w}spacing", "${w}after" to "0", "${w}line" to "240", "${w}lineRule" to "auto")) })
        val borders = XmlElement("${w}tblBorders")
        for (side in listOf("top", "left", "bottom", "right", "insideH", "insideV")) {
            borders.addChild(el("$w$side", "${w}val" to "single", "${w}sz" to "4", "${w}space" to "0", "${w}color" to "auto"))
        }
        st.addChild(XmlElement("${w}tblPr").apply { addChild(borders) })
        r.addChild(st)
        return id
    }

    /**
     * Estilo de carácter "Hipervínculo" (Hyperlink), el que pone Word a los vínculos (RF-037):
     * azul del tema y subrayado. Devuelve su styleId.
     */
    fun ensureHyperlinkStyle(): String? {
        hyperlinkStyleId()?.let { return it }
        val r = stylesRoot(create = true) ?: return null
        val w = prefix(r)
        val used = r.childElements.mapNotNull { attr(it, "styleId") }.toSet()
        var id = "Hipervnculo"
        var k = 1
        while (id in used) id = "Hipervnculo${k++}"
        val st = XmlElement("${w}style")
        st.setAttribute("${w}type", "character")
        st.setAttribute("${w}styleId", id)
        st.addChild(el("${w}name", "${w}val" to "Hyperlink"))
        find(r, "character", "Default Paragraph Font")?.let { st.addChild(el("${w}basedOn", "${w}val" to it)) }
        st.addChild(el("${w}uiPriority", "${w}val" to "99"))
        st.addChild(XmlElement("${w}unhideWhenUsed"))
        st.addChild(XmlElement("${w}rPr").apply {
            addChild(el("${w}color", "${w}val" to "0563C1", "${w}themeColor" to "hyperlink"))
            addChild(el("${w}u", "${w}val" to "single"))
        })
        r.addChild(st)
        return id
    }

    /**
     * Estilos "Encabezado" (header) y "Pie de página" (footer) de Word (RF-033): basados en Normal,
     * sin espacio después, interlineado sencillo y tabulaciones centrada y derecha en el centro y
     * el final del texto. Devuelve su styleId.
     */
    fun ensureHeaderFooterStyle(header: Boolean, contentWidthTwips: Int): String? {
        val wordName = if (header) "header" else "footer"
        find(stylesRoot(create = false), "paragraph", wordName)?.let { return it }
        val r = stylesRoot(create = true) ?: return null
        val w = prefix(r)
        val used = r.childElements.mapNotNull { attr(it, "styleId") }.toSet()
        val base = if (header) "Encabezado" else "Piedepgina"
        var id = base
        var k = 1
        while (id in used) id = "$base${k++}"
        val st = XmlElement("${w}style")
        st.setAttribute("${w}type", "paragraph")
        st.setAttribute("${w}styleId", id)
        st.addChild(el("${w}name", "${w}val" to wordName))
        findStyleId("Normal")?.let { st.addChild(el("${w}basedOn", "${w}val" to it)) }
        st.addChild(el("${w}uiPriority", "${w}val" to "99"))
        st.addChild(XmlElement("${w}unhideWhenUsed"))
        st.addChild(XmlElement("${w}pPr").apply {
            addChild(XmlElement("${w}tabs").apply {
                addChild(el("${w}tab", "${w}val" to "center", "${w}pos" to (contentWidthTwips / 2).toString()))
                addChild(el("${w}tab", "${w}val" to "right", "${w}pos" to contentWidthTwips.toString()))
            })
            addChild(el("${w}spacing", "${w}after" to "0", "${w}line" to "240", "${w}lineRule" to "auto"))
        })
        r.addChild(st)
        return id
    }

    /** Estilo "Descripción" (caption) de los pies de figura y tabla, como el de Word (RF-043). */
    fun ensureCaptionStyle(): String? {
        find(stylesRoot(create = false), "paragraph", "caption")?.let { return it }
        val r = stylesRoot(create = true) ?: return null
        val w = prefix(r)
        val id = newStyleId(r, "Descripcin")
        val st = XmlElement("${w}style")
        st.setAttribute("${w}type", "paragraph")
        st.setAttribute("${w}styleId", id)
        st.addChild(el("${w}name", "${w}val" to "caption"))
        val normal = findStyleId("Normal")
        normal?.let { st.addChild(el("${w}basedOn", "${w}val" to it)) }
        normal?.let { st.addChild(el("${w}next", "${w}val" to it)) }
        st.addChild(el("${w}uiPriority", "${w}val" to "35"))
        st.addChild(XmlElement("${w}unhideWhenUsed"))
        st.addChild(XmlElement("${w}qFormat"))
        st.addChild(XmlElement("${w}pPr").apply { addChild(el("${w}spacing", "${w}after" to "200", "${w}line" to "240", "${w}lineRule" to "auto")) })
        st.addChild(XmlElement("${w}rPr").apply {
            addChild(XmlElement("${w}i"))
            addChild(XmlElement("${w}iCs"))
            addChild(el("${w}color", "${w}val" to "44546A", "${w}themeColor" to "text2"))
            addChild(el("${w}sz", "${w}val" to "18"))
            addChild(el("${w}szCs", "${w}val" to "18"))
        })
        r.addChild(st)
        return id
    }

    /**
     * Estilos de las notas al pie como los de Word (RF-038): "footnote text" (Texto nota pie,
     * 10 pt sin espacio después) y "footnote reference" (Ref. de nota al pie, superíndice).
     * Devuelve sus styleId (párrafo, carácter).
     */
    fun ensureFootnoteStyles(): Pair<String?, String?> = ensureNoteStyles("footnote")

    /** Lo mismo para las notas al final: "endnote text" (Texto nota final) y "endnote reference". */
    fun ensureEndnoteStyles(): Pair<String?, String?> = ensureNoteStyles("endnote")

    private fun ensureNoteStyles(tag: String): Pair<String?, String?> {
        val end = tag == "endnote"
        val text = find(stylesRoot(create = false), "paragraph", "$tag text") ?: run {
            val r = stylesRoot(create = true) ?: return null to null
            val w = prefix(r)
            val id = newStyleId(r, if (end) "Textonotafinal" else "Textonotapie")
            val st = XmlElement("${w}style")
            st.setAttribute("${w}type", "paragraph")
            st.setAttribute("${w}styleId", id)
            st.addChild(el("${w}name", "${w}val" to "$tag text"))
            findStyleId("Normal")?.let { st.addChild(el("${w}basedOn", "${w}val" to it)) }
            st.addChild(el("${w}uiPriority", "${w}val" to "99"))
            st.addChild(XmlElement("${w}semiHidden"))
            st.addChild(XmlElement("${w}unhideWhenUsed"))
            st.addChild(XmlElement("${w}pPr").apply { addChild(el("${w}spacing", "${w}after" to "0", "${w}line" to "240", "${w}lineRule" to "auto")) })
            st.addChild(XmlElement("${w}rPr").apply {
                addChild(el("${w}sz", "${w}val" to "20"))
                addChild(el("${w}szCs", "${w}val" to "20"))
            })
            r.addChild(st)
            id
        }
        val ref = find(stylesRoot(create = false), "character", "$tag reference") ?: run {
            val r = stylesRoot(create = true) ?: return text to null
            val w = prefix(r)
            val id = newStyleId(r, if (end) "Refdenotaalfinal" else "Refdenotaalpie")
            val st = XmlElement("${w}style")
            st.setAttribute("${w}type", "character")
            st.setAttribute("${w}styleId", id)
            st.addChild(el("${w}name", "${w}val" to "$tag reference"))
            r.childElements.firstOrNull { it.localName == "style" && attr(it, "type") == "character" && attr(it, "default") == "1" }
                ?.let { d -> attr(d, "styleId")?.let { st.addChild(el("${w}basedOn", "${w}val" to it)) } }
            st.addChild(el("${w}uiPriority", "${w}val" to "99"))
            st.addChild(XmlElement("${w}semiHidden"))
            st.addChild(XmlElement("${w}unhideWhenUsed"))
            st.addChild(XmlElement("${w}rPr").apply { addChild(el("${w}vertAlign", "${w}val" to "superscript")) })
            r.addChild(st)
            id
        }
        return text to ref
    }

    private fun find(r: XmlElement?, type: String, name: String) = r?.childElements?.firstOrNull { s ->
        s.localName == "style" && attr(s, "type") == type &&
            s.childElements.firstOrNull { it.localName == "name" }?.let { attr(it, "val") }.equals(name, ignoreCase = true)
    }?.let { attr(it, "styleId") }

    /** styleId del estilo de carácter Hyperlink, o null si el documento no lo tiene. */
    fun hyperlinkStyleId(): String? = find(stylesRoot(create = false), "character", "Hyperlink")

    /**
     * Estilos del índice como los de Word (RF-018): "TOC Heading" (Título de TDC, basado en
     * Título 1) y "toc N" (TDC N, sangría de 220 twips por nivel). Devuelve sus styleId:
     * [0] = título y [n] = nivel n; null si no se pueden crear.
     */
    fun ensureTocStyles(maxLevel: Int): List<String?> {
        val r = stylesRoot(create = true) ?: return List(maxLevel + 1) { null }
        val w = prefix(r)
        val normalId = findStyleId("Normal")
        fun unique(base: String): String {
            val used = r.childElements.mapNotNull { attr(it, "styleId") }.toSet()
            var id = base
            var k = 1
            while (id in used) id = "$base${k++}"
            return id
        }
        val out = ArrayList<String?>()
        out += findStyleId("TOC Heading") ?: run {
            val basedOn = ensureStyle("heading 1")
            val id = unique("TtuloTDC")
            r.addChild(XmlElement("${w}style").apply {
                setAttribute("${w}type", "paragraph")
                setAttribute("${w}styleId", id)
                addChild(el("${w}name", "${w}val" to "TOC Heading"))
                basedOn?.let { addChild(el("${w}basedOn", "${w}val" to it)) }
                normalId?.let { addChild(el("${w}next", "${w}val" to it)) }
                addChild(el("${w}uiPriority", "${w}val" to "39"))
                addChild(XmlElement("${w}unhideWhenUsed"))
                addChild(XmlElement("${w}qFormat"))
                addChild(XmlElement("${w}pPr").apply { addChild(el("${w}outlineLvl", "${w}val" to "9")) })
            })
            id
        }
        for (n in 1..maxLevel) {
            out += findStyleId("toc $n") ?: run {
                val id = unique("TDC$n")
                r.addChild(XmlElement("${w}style").apply {
                    setAttribute("${w}type", "paragraph")
                    setAttribute("${w}styleId", id)
                    addChild(el("${w}name", "${w}val" to "toc $n"))
                    normalId?.let { addChild(el("${w}basedOn", "${w}val" to it)) }
                    normalId?.let { addChild(el("${w}next", "${w}val" to it)) }
                    addChild(XmlElement("${w}autoRedefine"))
                    addChild(el("${w}uiPriority", "${w}val" to "39"))
                    addChild(XmlElement("${w}unhideWhenUsed"))
                    addChild(XmlElement("${w}pPr").apply {
                        addChild(el("${w}spacing", "${w}after" to "100"))
                        if (n > 1) addChild(el("${w}ind", "${w}left" to ((n - 1) * 220).toString()))
                    })
                })
                id
            }
        }
        return out
    }

    // ------------------------------------------------------------ numbering.xml

    private fun numberingRoot(create: Boolean): XmlElement? {
        partFor("/numbering")?.let { part ->
            val root = part.xml?.root ?: return null
            if (create) touchedParts += part.name.removePrefix("/")
            return root
        }
        if (!create) return null
        val part = doc.pkg.addPart(
            "/word/numbering.xml", NUMBERING_TYPE,
            (HEADER + "<w:numbering xmlns:w=\"$W\"></w:numbering>").encodeToByteArray(), mainName, "$REL/numbering",
        )
        touchNew(part.name)
        return part.xml?.root
    }

    /** Crea una lista nueva (w:abstractNum con los 9 niveles de estilos.json + w:num) y devuelve su numId. */
    fun createList(bullet: Boolean, levels: List<ListLevelSpec>? = null): String? {
        val root = numberingRoot(create = true) ?: return null
        val w = prefix(root)
        val abstractId = (root.childElements.filter { it.localName == "abstractNum" }.mapNotNull { attr(it, "abstractNumId")?.toIntOrNull() }.maxOrNull() ?: -1) + 1
        val numId = (root.childElements.filter { it.localName == "num" }.mapNotNull { attr(it, "numId")?.toIntOrNull() }.maxOrNull() ?: 0) + 1
        val abstractNum = abstractNumElement(w, abstractId, levels ?: if (bullet) config.bullets else config.numbered, bullet)
        // Orden del esquema: todos los w:abstractNum antes que los w:num.
        val lastAbstract = root.childElements.lastOrNull { it.localName == "abstractNum" }
        val firstNum = root.childElements.firstOrNull { it.localName == "num" }
        when {
            lastAbstract != null -> OoxmlEdit.insertAfter(lastAbstract, abstractNum)
            firstNum != null -> OoxmlEdit.insertBefore(firstNum, abstractNum)
            else -> root.addChild(abstractNum, root.childElements.indexOfFirst { it.localName == "numIdMacAtCleanup" }.let { if (it < 0) root.children.size else root.indexOf(root.childElements[it]) })
        }
        val num = XmlElement("${w}num").apply {
            setAttribute("${w}numId", numId.toString())
            addChild(OoxmlEdit.element("${w}abstractNumId", "${w}val" to abstractId.toString()))
        }
        val lastNum = root.childElements.lastOrNull { it.localName == "num" }
        if (lastNum != null) OoxmlEdit.insertAfter(lastNum, num) else OoxmlEdit.insertAfter(abstractNum, num)
        return numId.toString()
    }

    companion object {
        const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        private const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        private const val HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n"
        const val STYLES_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"
        const val NUMBERING_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"

        /** Los styleId que usa Word en español para estos estilos. */
        val SPANISH_IDS = mapOf(
            "Normal" to "Normal", "Title" to "Ttulo", "Subtitle" to "Subttulo", "heading 1" to "Ttulo1",
            "heading 2" to "Ttulo2", "heading 3" to "Ttulo3", "Quote" to "Cita", "List Bullet" to "Listaconvietas",
            "List Number" to "Listaconnmeros",
        )

        private fun attr(e: XmlElement, local: String): String? = e.attributes.firstOrNull { it.localName == local }?.value

        private fun prefix(e: XmlElement) = OoxmlEdit.ns(e)

        fun twipsFromCm(cm: Float): Int = (cm * 1440f / 2.54f).roundToInt()

        private fun twipsFromPt(pt: Float): Int = (pt * 20f).roundToInt()

        private fun line(multiple: Float): Int = (multiple * 240f).roundToInt()

        private fun el(name: String, vararg attrs: Pair<String, String>) = OoxmlEdit.element(name, *attrs)

        /**
         * w:style de un estilo de estilos.json. Si se basa en Normal ([normal] no es null), solo
         * se escribe lo que cambia respecto a Normal, como Word.
         */
        fun styleElement(
            w: String, id: String, spec: StyleSpec, normal: StyleSpec?, normalId: String?, numId: String?,
            basedOnId: String? = normalId, nextId: String? = normalId,
        ): XmlElement {
            val isNormal = spec.wordName == "Normal"
            val heading = spec.wordName.startsWith("heading ")
            val s = XmlElement("${w}style")
            s.setAttribute("${w}type", if (spec.character) "character" else "paragraph")
            if (isNormal) s.setAttribute("${w}default", "1")
            val isList = numId != null || spec.wordName.startsWith("List ")
            // Estilo propio (no de Word), como los que crea el cuadro Estilos (RF-062).
            val custom = StylesConfig.KNOWN_WORD_NAMES.none { it.equals(spec.wordName, ignoreCase = true) } && !isList
            if (custom) s.setAttribute("${w}customStyle", "1")
            s.setAttribute("${w}styleId", id)
            s.addChild(el("${w}name", "${w}val" to spec.wordName))
            if (!isNormal && basedOnId != null) s.addChild(el("${w}basedOn", "${w}val" to basedOnId))
            if (!isNormal && !spec.character && nextId != null && nextId != id && spec.wordName != "Quote" && !isList) s.addChild(el("${w}next", "${w}val" to nextId))
            (UI_PRIORITY[spec.wordName] ?: 99).takeIf { it > 0 }?.let { s.addChild(el("${w}uiPriority", "${w}val" to it.toString())) }
            if (spec.wordName in UI_PRIORITY && isList) s.addChild(el("${w}unhideWhenUsed"))
            s.addChild(el("${w}qFormat"))
            val base = normal ?: StyleSpec("", "", "", 0f, alignment = "", lineSpacing = -1f, spaceBeforePt = -1f, spaceAfterPt = -1f)

            val pPr = XmlElement("${w}pPr")
            if (!spec.character && (spec.borderTop != base.borderTop || spec.borderBottom != base.borderBottom)) {
                val bdr = XmlElement("${w}pBdr")
                for ((side, on) in listOf("top" to spec.borderTop, "bottom" to spec.borderBottom)) {
                    bdr.addChild(if (on) el("$w$side", "${w}val" to "single", "${w}sz" to "4", "${w}space" to "1", "${w}color" to "auto") else el("$w$side", "${w}val" to "nil"))
                }
                pPr.addChild(bdr)
            }
            if (heading) {
                pPr.addChild(el("${w}keepNext"))
                pPr.addChild(el("${w}keepLines"))
            }
            if (numId != null) {
                pPr.addChild(XmlElement("${w}numPr").apply { addChild(el("${w}numId", "${w}val" to numId)) })
            }
            if (!spec.character && (spec.spaceBeforePt != base.spaceBeforePt || spec.spaceAfterPt != base.spaceAfterPt || spec.lineSpacing != base.lineSpacing || spec.lineRule != base.lineRule)) {
                pPr.addChild(
                    el(
                        "${w}spacing",
                        "${w}before" to twipsFromPt(spec.spaceBeforePt).toString(),
                        "${w}after" to twipsFromPt(spec.spaceAfterPt).toString(),
                        "${w}line" to (if (spec.lineRule == "auto") line(spec.lineSpacing) else twipsFromPt(spec.lineSpacing)).toString(),
                        "${w}lineRule" to spec.lineRule,
                    ),
                )
            }
            if (!spec.character && (spec.indentLeftCm != base.indentLeftCm || spec.indentRightCm != base.indentRightCm || spec.firstLineCm != base.firstLineCm)) {
                val attrs = arrayListOf("${w}left" to twipsFromCm(spec.indentLeftCm).toString(), "${w}right" to twipsFromCm(spec.indentRightCm).toString())
                if (spec.firstLineCm < 0f) attrs += "${w}hanging" to twipsFromCm(-spec.firstLineCm).toString()
                else attrs += "${w}firstLine" to twipsFromCm(spec.firstLineCm).toString()
                pPr.addChild(el("${w}ind", *attrs.toTypedArray()))
            }
            if (!spec.character && spec.alignment != base.alignment && !(normal == null && spec.alignment == "left")) pPr.addChild(el("${w}jc", "${w}val" to spec.alignment))
            if (heading) pPr.addChild(el("${w}outlineLvl", "${w}val" to (spec.wordName.last() - '1').toString()))
            if (pPr.childElements.isNotEmpty()) s.addChild(pPr)

            val rPr = XmlElement("${w}rPr")
            if (spec.font != base.font) {
                rPr.addChild(el("${w}rFonts", "${w}ascii" to spec.font, "${w}eastAsia" to spec.font, "${w}hAnsi" to spec.font, "${w}cs" to spec.font))
            }
            if (spec.bold != base.bold || (normal == null && spec.bold)) {
                rPr.addChild(if (spec.bold) el("${w}b") else el("${w}b", "${w}val" to "0"))
                rPr.addChild(if (spec.bold) el("${w}bCs") else el("${w}bCs", "${w}val" to "0"))
            }
            if (spec.italic != base.italic || (normal == null && spec.italic)) {
                rPr.addChild(if (spec.italic) el("${w}i") else el("${w}i", "${w}val" to "0"))
                rPr.addChild(if (spec.italic) el("${w}iCs") else el("${w}iCs", "${w}val" to "0"))
            }
            if (spec.underline != base.underline) rPr.addChild(el("${w}u", "${w}val" to if (spec.underline) "single" else "none"))
            if (spec.color != base.color && (spec.color != null || normal != null)) rPr.addChild(el("${w}color", "${w}val" to (spec.color ?: "auto")))
            if (spec.sizePt != base.sizePt) {
                val half = (spec.sizePt * 2).roundToInt().toString()
                rPr.addChild(el("${w}sz", "${w}val" to half))
                rPr.addChild(el("${w}szCs", "${w}val" to half))
            }
            if (rPr.childElements.isNotEmpty()) s.addChild(rPr)
            return s
        }

        private val UI_PRIORITY = mapOf(
            "Normal" to 0, "Title" to 10, "Subtitle" to 11, "heading 1" to 9, "heading 2" to 9, "heading 3" to 9,
            "Quote" to 29, "List Bullet" to 99, "List Number" to 99,
        )

        private fun numFmt(kind: Char): String = when (kind) {
            'a' -> "lowerLetter"
            'A' -> "upperLetter"
            'i' -> "lowerRoman"
            'I' -> "upperRoman"
            else -> "decimal"
        }

        /**
         * Formato de Word (w:numFmt) y w:lvlText de un "numero" de estilos.json: "1." → decimal,
         * "%1."; "1.1." en el nivel 2 → "%1.%2." (numeración en cadena). La forma de Word con %
         * se copia tal cual y el tipo sale de [kind].
         */
        fun numberFormat(pattern: String, level: Int, kind: Char = '1'): Pair<String, String> {
            if ('%' in pattern) return numFmt(kind) to pattern
            val n = pattern.count { it in StylesConfig.NUMBER_KINDS }
            var next = level + 2 - n
            val own = pattern.last { it in StylesConfig.NUMBER_KINDS }
            val text = buildString {
                for (c in pattern) if (c in StylesConfig.NUMBER_KINDS) append("%${next++}") else append(c)
            }
            return numFmt(own) to text
        }

        /** Viñetas de Word: • y ▪ son caracteres de las fuentes Symbol y Wingdings; o, de Courier New. */
        fun bulletGlyph(pattern: String): Pair<String, String?> = when (pattern) {
            "•" -> "" to "Symbol"
            "▪" -> "" to "Wingdings"
            "o" -> "o" to "Courier New"
            else -> pattern to null
        }

        fun abstractNumElement(w: String, abstractId: Int, levels: List<ListLevelSpec>, bullet: Boolean): XmlElement {
            val a = XmlElement("${w}abstractNum")
            a.setAttribute("${w}abstractNumId", abstractId.toString())
            a.addChild(el("${w}multiLevelType", "${w}val" to "hybridMultilevel"))
            levels.forEachIndexed { k, spec ->
                val lvl = XmlElement("${w}lvl")
                lvl.setAttribute("${w}ilvl", k.toString())
                lvl.addChild(el("${w}start", "${w}val" to "1"))
                val font: String?
                if (bullet) {
                    val (glyph, f) = bulletGlyph(spec.pattern)
                    font = f
                    lvl.addChild(el("${w}numFmt", "${w}val" to "bullet"))
                    lvl.addChild(el("${w}lvlText", "${w}val" to glyph))
                } else {
                    font = null
                    val (fmt, text) = numberFormat(spec.pattern, k, spec.kind)
                    lvl.addChild(el("${w}numFmt", "${w}val" to fmt))
                    lvl.addChild(el("${w}lvlText", "${w}val" to text))
                }
                lvl.addChild(el("${w}lvlJc", "${w}val" to "left"))
                val left = twipsFromCm(spec.textCm)
                val number = twipsFromCm(spec.numberCm)
                val pPr = XmlElement("${w}pPr")
                pPr.addChild(
                    el(
                        "${w}spacing",
                        "${w}before" to twipsFromPt(spec.spaceBeforePt).toString(),
                        "${w}after" to twipsFromPt(spec.spaceAfterPt).toString(),
                        "${w}line" to line(spec.lineSpacing).toString(),
                        "${w}lineRule" to "auto",
                    ),
                )
                pPr.addChild(
                    if (left >= number) el("${w}ind", "${w}left" to left.toString(), "${w}hanging" to (left - number).toString())
                    else el("${w}ind", "${w}left" to left.toString(), "${w}firstLine" to (number - left).toString()),
                )
                lvl.addChild(pPr)
                if (font != null) {
                    lvl.addChild(XmlElement("${w}rPr").apply { addChild(el("${w}rFonts", "${w}ascii" to font, "${w}hAnsi" to font, "${w}hint" to "default")) })
                }
                a.addChild(lvl)
            }
            return a
        }

        /**
         * styles.xml de un documento nuevo (RF-001, RF-009): el estilo Normal va en los valores
         * por omisión del documento (w:docDefaults), como en Word, y los demás estilos de
         * estilos.json se añaden cuando se usan por primera vez.
         */
        fun blankStylesXml(config: StylesConfig): String {
            val n = config.byWordName("Normal")!!
            val font = n.font
            val sb = StringBuilder(HEADER)
            sb.append("<w:styles xmlns:w=\"$W\">")
            sb.append("<w:docDefaults><w:rPrDefault><w:rPr>")
            sb.append("<w:rFonts w:ascii=\"$font\" w:eastAsia=\"$font\" w:hAnsi=\"$font\" w:cs=\"Times New Roman\"/>")
            val half = (n.sizePt * 2).roundToInt()
            sb.append("<w:sz w:val=\"$half\"/><w:szCs w:val=\"$half\"/><w:lang w:val=\"es-ES\" w:eastAsia=\"en-US\" w:bidi=\"ar-SA\"/>")
            sb.append("</w:rPr></w:rPrDefault>")
            sb.append("<w:pPrDefault><w:pPr><w:spacing ")
            if (n.spaceBeforePt != 0f) sb.append("w:before=\"${twipsFromPt(n.spaceBeforePt)}\" ")
            sb.append("w:after=\"${twipsFromPt(n.spaceAfterPt)}\" w:line=\"${line(n.lineSpacing)}\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault>")
            sb.append("</w:docDefaults>")
            // Lo que Normal tenga además (negrita, color, alineación…) va en el propio estilo.
            val normal = styleElement("w:", "Normal", n, null, null, null)
            normal.childElements.firstOrNull { it.localName == "pPr" }?.let { p ->
                p.childElements.filter { it.localName == "spacing" }.forEach { p.removeChild(it) }
                if (p.childElements.isEmpty()) normal.removeChild(p)
            }
            normal.childElements.firstOrNull { it.localName == "rPr" }?.let { r ->
                r.childElements.filter { it.localName in setOf("rFonts", "sz", "szCs") }.forEach { r.removeChild(it) }
                if (r.childElements.isEmpty()) normal.removeChild(r)
            }
            sb.append(normal.toXmlString())
            sb.append(
                "<w:style w:type=\"character\" w:default=\"1\" w:styleId=\"Fuentedeprrafopredeter\"><w:name w:val=\"Default Paragraph Font\"/>" +
                    "<w:uiPriority w:val=\"1\"/><w:semiHidden/><w:unhideWhenUsed/></w:style>" +
                    "<w:style w:type=\"table\" w:default=\"1\" w:styleId=\"Tablanormal\"><w:name w:val=\"Normal Table\"/>" +
                    "<w:uiPriority w:val=\"99\"/><w:semiHidden/><w:unhideWhenUsed/><w:tblPr><w:tblInd w:w=\"0\" w:type=\"dxa\"/>" +
                    "<w:tblCellMar><w:top w:w=\"0\" w:type=\"dxa\"/><w:left w:w=\"108\" w:type=\"dxa\"/><w:bottom w:w=\"0\" w:type=\"dxa\"/>" +
                    "<w:right w:w=\"108\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr></w:style>" +
                    "<w:style w:type=\"numbering\" w:default=\"1\" w:styleId=\"Sinlista\"><w:name w:val=\"No List\"/>" +
                    "<w:uiPriority w:val=\"99\"/><w:semiHidden/><w:unhideWhenUsed/></w:style>",
            )
            sb.append("</w:styles>")
            return sb.toString()
        }
    }
}
