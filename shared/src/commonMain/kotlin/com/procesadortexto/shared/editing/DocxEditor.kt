package com.procesadortexto.shared.editing

import com.procesadortexto.shared.model.SectionSetup
import com.procesadortexto.shared.config.StylesConfig
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.docx.xml.XmlNode
import com.procesadortexto.shared.editing.OoxmlEdit.child
import com.procesadortexto.shared.editing.OoxmlEdit.ns
import com.procesadortexto.shared.fonts.FontCatalog
import com.procesadortexto.shared.layout.CaretLine
import com.procesadortexto.shared.layout.LayoutEngine
import com.procesadortexto.shared.layout.PageLayout
import com.procesadortexto.shared.model.Alignment
import com.procesadortexto.shared.model.Block
import com.procesadortexto.shared.model.DocumentModel
import com.procesadortexto.shared.model.DocxModelReader
import com.procesadortexto.shared.model.HeaderFooter
import com.procesadortexto.shared.model.Paragraph
import com.procesadortexto.shared.model.ParagraphSource
import com.procesadortexto.shared.model.PieceKind
import com.procesadortexto.shared.model.RunProps
import com.procesadortexto.shared.model.Table
import com.procesadortexto.shared.model.TextPiece
import com.procesadortexto.shared.model.Underline
import com.procesadortexto.shared.model.VerticalPosition
import kotlin.math.roundToInt
import kotlin.math.abs

/**
 * Editor de un .docx (Fase 3: RF-005, RF-006, RF-007, RF-008, RF-029).
 *
 * El árbol XML del documento es la única fuente de verdad: cada edición modifica solo
 * los elementos afectados (lo demás se guarda byte a byte igual, DOCX-001) y después se
 * vuelven a leer el modelo y la maquetación. Deshacer guarda copias de los párrafos
 * tocados, no del documento entero.
 */
class DocxEditor(val document: DocxDocument, private val fonts: FontCatalog) {
    private val mainRoot: XmlElement? = document.mainDocument?.root

    /** Encabezado o pie que se está editando (nombre de su parte), o null en el cuerpo (RF-033). */
    var story: String? = null
        private set

    /** Página en la que se edita el encabezado o pie (allí se ven el cursor y la selección). */
    var storyPage: Int = 0
        private set

    /** Raíz del XML que se edita: w:document, o w:hdr / w:ftr al editar un encabezado o pie. */
    private val root: XmlElement? get() = if (story == null) mainRoot else storyRootOf(story!!)

    private fun storyRootOf(part: String): XmlElement? = document.pkg.part(part)?.xml?.root

    private val editedStories = LinkedHashSet<String>()

    /** Fuente de las ecuaciones (STIX Two Math), para colocar el cursor dentro de una al editarla. */
    val mathFace get() = fonts.mathFace

    /** El documento no se puede editar (su XML no se ha podido interpretar sin pérdidas). */
    val readOnly: Boolean get() = mainRoot == null

    var model: DocumentModel = DocxModelReader.read(document)
        private set
    /** Párrafos ya medidos, para no volver a partirlos en líneas en cada tecla (RNF-001). */
    private val measureCache = com.procesadortexto.shared.layout.MeasureCache()

    var pages: List<PageLayout> = LayoutEngine(fonts, measureCache).layout(model)
        private set

    /** Párrafos en orden de lectura (incluidos los de las tablas), por [ParagraphSource.index]. */
    var paragraphs: List<Paragraph> = flatten(model.blocks)
        private set

    var selection: Selection = Selection(firstPosition())
        private set

    /**
     * Hay cambios sin guardar. Deshacer hasta donde se guardó lo deja otra vez sin cambios, como Word;
     * modified = false marca ese punto (al guardar) y true lo fuerza (documento recuperado).
     */
    var modified: Boolean
        get() = forcedModified || undoStack.lastOrNull() !== savedTop
        set(v) {
            forcedModified = v
            if (!v) {
                savedTop = undoStack.lastOrNull()
                lastTyping = false // lo que se escriba después es otro paso de deshacer
            }
        }
    private var forcedModified = false
    private var savedTop: UndoRecord? = null

    /** Hubo alguna edición desde que se abrió (para saber qué partes pueden cambiar al guardar). */
    var everEdited: Boolean = false
        private set

    /** Formato pendiente para lo próximo que se escriba (negrita sin selección, como Word). */
    var pending: Map<String, RunChange> = emptyMap()
        private set

    /** Aviso para el usuario de la última operación (p. ej. algo que esta fase aún no edita). */
    var notice: String? = null

    /** Número de cambio: aumenta con cada edición, deshacer o rehacer (para refrescar la vista). */
    var revision: Int = 0
        private set

    /** estilos.json: de aquí salen los estilos y listas que el documento aún no tiene (RF-009, RF-010). */
    var stylesConfig: StylesConfig = StylesConfig.DEFAULT

    private val extraParts = LinkedHashSet<String>()

    /**
     * Partes del paquete (nombres del ZIP) que pueden cambiar al guardar: el documento principal
     * si se ha editado, y styles.xml, numbering.xml y sus registros si se añadieron estilos o listas.
     */
    val touchedParts: Set<String>
        get() = (if (everEdited) setOf(document.mainPart.name.removePrefix("/")) else emptySet()) + extraParts +
            editedStories.map { it.removePrefix("/") }

    /** Convierte el documento en plantilla o al revés (solo cambia el tipo en [Content_Types].xml, RF-041). */
    fun setTemplate(template: Boolean): Boolean {
        if (document.isTemplate == template) return false
        val changed = document.setTemplate(template)
        if (changed) extraParts += "[Content_Types].xml"
        return changed
    }

    private fun definitions(): StyleDefinitions = StyleDefinitions(document, stylesConfig)

    private fun <T> withDefinitions(block: (StyleDefinitions) -> T): T {
        val d = definitions()
        try {
            return block(d)
        } finally {
            extraParts += d.touchedParts
        }
    }

    private val undoStack = ArrayDeque<UndoRecord>()
    private val redoStack = ArrayDeque<UndoRecord>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()

    /** Pasos de deshacer guardados: la vista previa del cuadro Párrafo sabe así si su cambio dejó uno. */
    val undoDepth: Int get() = undoStack.size
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    // ------------------------------------------------------------ Lectura

    private fun flatten(blocks: List<Block>): List<Paragraph> {
        val out = ArrayList<Paragraph>()
        fun visit(blocks: List<Block>) {
            for (b in blocks) when (b) {
                is Paragraph -> if (b.source != null) {
                    out += b
                    // Párrafos de los cuadros de texto de una imagen flotante agrupada (su título, RF-043).
                    for (f in b.inlines) if (f is com.procesadortexto.shared.model.FloatingImage) for (t in f.textBoxes) visit(t.paragraphs)
                }
                is Table -> b.rows.forEach { r -> r.cells.forEach { c -> visit(c.blocks) } }
            }
        }
        visit(blocks)
        out.sortBy { it.source!!.index }
        return out
    }

    /** Mientras es true, las ediciones no vuelven a maquetar (ver [batch]). */
    private var deferRefresh = false

    /**
     * Hace varias ediciones seguidas del mismo párrafo maquetando una sola vez al final; cada una
     * sigue siendo un paso de deshacer (p. ej. los pasos de una ecuación, RF-019).
     */
    fun batch(block: () -> Unit) {
        if (deferRefresh) return block()
        deferRefresh = true
        try {
            block()
        } finally {
            deferRefresh = false
            refresh()
        }
    }

    private fun refresh() {
        if (deferRefresh) return
        model = DocxModelReader.read(document)
        pages = LayoutEngine(fonts, measureCache).layout(model)
        val st = story
        if (st != null && storyBlocks(st) == null) story = null
        paragraphs = flatten(story?.let { storyBlocks(it) } ?: model.blocks)
        revision++
    }

    fun source(i: Int): ParagraphSource = paragraphs[i].source!!

    fun paragraphLength(i: Int): Int = source(i).length

    private fun firstPosition() = DocPos(0, 0)

    fun lastPosition(): DocPos = if (paragraphs.isEmpty()) DocPos(0, 0) else DocPos(paragraphs.size - 1, paragraphLength(paragraphs.size - 1))

    /** Ajusta una posición a los límites del documento. */
    fun clamp(p: DocPos): DocPos {
        if (paragraphs.isEmpty()) return DocPos(0, 0)
        val i = p.paragraph.coerceIn(0, paragraphs.size - 1)
        return DocPos(i, p.offset.coerceIn(0, paragraphLength(i)))
    }

    fun select(s: Selection) {
        val n = Selection(clamp(s.anchor), clamp(s.focus))
        if (n != selection) {
            selection = n
            pending = emptyMap()
            lastTyping = false
        }
    }

    /** Texto de la selección; los párrafos se separan con saltos de línea (portapapeles, RF-005). */
    /** Párrafos que toca la selección. */
    fun selectedParagraphCount(): Int = selection.let { s -> maxOf(s.anchor.paragraph, s.focus.paragraph) - minOf(s.anchor.paragraph, s.focus.paragraph) + 1 }

    fun selectedText(): String {
        val s = selection
        if (s.isCollapsed || paragraphs.isEmpty()) return ""
        val segs = segments(s)
        return segs.joinToString("\n") { (i, a, b) ->
            val text = source(i).text
            text.substring(a.coerceAtMost(text.length), b.coerceIn(a, text.length)).replace("￼", "").replace(com.procesadortexto.shared.model.DocxModelReader.EQUATION_MARK, "")
        }
    }

    /** Formato del carácter anterior al cursor (o del primero seleccionado), para el estado de los botones. */
    fun currentRunProps(): RunProps? {
        val s = selection
        val p = paragraphs.getOrNull(s.start.paragraph) ?: return null
        var pos = 0
        var found: RunProps? = null
        val target = if (s.isCollapsed) s.start.offset - 1 else s.start.offset
        for (inline in p.inlines) {
            val len = when (inline) {
                is com.procesadortexto.shared.model.TextRun -> inline.text.length
                else -> 1
            }
            val props = when (inline) {
                is com.procesadortexto.shared.model.TextRun -> inline.props
                is com.procesadortexto.shared.model.TabChar -> inline.props
                is com.procesadortexto.shared.model.LineBreak -> inline.props
                is com.procesadortexto.shared.model.PageBreak -> inline.props
                is com.procesadortexto.shared.model.ColumnBreak -> inline.props
                is com.procesadortexto.shared.model.InlineImage -> inline.props
                is com.procesadortexto.shared.model.FloatingImage -> inline.props
                is com.procesadortexto.shared.model.EquationInline -> inline.props
            }
            if (target < pos + len) {
                found = props
                break
            }
            found = props
            pos += len
        }
        return found ?: p.markProps
    }

    /** ¿Está activo el formato en la selección (o lo estará lo que se escriba)? */
    fun isActive(t: Toggle): Boolean {
        pending.values.filterIsInstance<RunChange.Switch>().firstOrNull { it.toggle == t }?.let { return it.on }
        if (t == Toggle.SUPERSCRIPT || t == Toggle.SUBSCRIPT) if (pending.containsKey("vertAlign")) return false
        val props = currentRunProps() ?: return false
        return isOn(props, t)
    }

    fun currentAlignment(): Alignment = paragraphs.getOrNull(selection.focus.paragraph)?.props?.alignment ?: Alignment.LEFT

    // ------------------------------------------------------------ Deshacer (RF-006)

    /**
     * Un cambio deshacible: en el elemento de [containerPath], los hijos desde [index]
     * eran [before] y ahora son [afterCount] nodos. La ruta se guarda como índices (no como
     * referencia) porque deshacer otros cambios puede sustituir los elementos por copias.
     */
    private class UndoRecord(
        /** Parte del cambio: null = documento, o el encabezado o pie (RF-033). */
        val part: String?,
        val containerPath: List<Int>,
        val index: Int,
        val before: List<XmlNode>,
        var afterCount: Int,
        val selectionBefore: Selection,
        var selectionAfter: Selection,
        val typing: Boolean,
        var after: List<XmlNode> = emptyList(),
        /** Se deshace y rehace junto con el paso anterior (un cambio que toca varias partes). */
        var linked: Boolean = false,
    )

    private var lastTyping = false

    private fun pathOf(node: XmlElement): List<Int> {
        val path = ArrayList<Int>()
        var n: XmlElement = node
        while (true) {
            val parent = n.parent ?: break
            path += parent.indexOf(n)
            n = parent
        }
        return path.asReversed()
    }

    private fun nodeAt(part: String?, path: List<Int>): XmlElement {
        var e = (if (part == null) mainRoot else storyRootOf(part))!!
        for (i in path) e = e.children[i] as XmlElement
        return e
    }

    /** Contenedor común y tramo de hijos que incluye todos los párrafos [paras]. */
    private fun scope(paras: List<XmlElement>): Triple<XmlElement, Int, Int> {
        val chains = paras.map { p ->
            val chain = ArrayList<XmlElement>()
            var e: XmlElement? = p
            while (e != null) {
                chain += e
                e = e.parent
            }
            chain.asReversed()
        }
        // Profundidad del contenedor común: el antepasado más profundo compartido que no es un párrafo.
        var depth = 0
        val minLen = chains.minOf { it.size }
        while (depth + 1 < minLen - 1 && chains.all { it[depth + 1] === chains[0][depth + 1] }) depth++
        val container = chains[0][depth]
        val indices = chains.map { container.indexOf(it[depth + 1]) }
        return Triple(container, indices.min(), indices.max())
    }

    /**
     * Ejecuta una edición sobre los párrafos [paras] y la registra para deshacer.
     * [block] devuelve la selección final, o null si no ha cambiado nada.
     */
    private fun edit(paras: List<XmlElement>, typing: Boolean = false, block: () -> Selection?): Boolean {
        if (readOnly || paras.isEmpty()) return false
        val (container, i0, i1) = scope(paras)
        return editIn(container, i0, i1, typing, block)
    }

    /** Como [edit], pero sobre los hijos [i0]..[i1] de [container] (p. ej. una tabla entera). */
    private fun editIn(container: XmlElement, i0: Int, i1: Int, typing: Boolean = false, block: () -> Selection?): Boolean {
        if (readOnly) return false
        val path = pathOf(container)
        val part = partOf(container)
        val last = undoStack.lastOrNull()
        val coalesce = typing && lastTyping && last != null && last.typing && last.part == part && last.containerPath == path &&
            last.index == i0 && last.afterCount == i1 - i0 + 1 && last.selectionAfter == selection
        val before = if (coalesce) emptyList() else container.children.subList(i0, i1 + 1).map { it.deepCopy() }
        // Llamadas de nota al pie que había: si se borran, sus notas se van con ellas (RF-038, como Word).
        val touched = container.children.subList(i0, i1 + 1).filterIsInstance<XmlElement>()
        val notesBefore = if (part == null && notesPart != null) noteIdsIn(touched, "footnote") else emptySet()
        val endnotesBefore = if (part == null && endnotesPart != null) noteIdsIn(touched, "endnote") else emptySet()
        val countBefore = container.children.size
        val selBefore = selection
        val result = block() ?: return false
        val afterCount = (i1 - i0 + 1) + (container.children.size - countBefore)
        if (coalesce) {
            last!!.afterCount = afterCount
            last.selectionAfter = result
        } else {
            undoStack.addLast(UndoRecord(part, path, i0, before, afterCount, selBefore, result, typing))
            while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        }
        redoStack.clear()
        everEdited = true
        part?.let { editedStories += it }
        refresh()
        selection = clamp(result.anchor).let { a -> Selection(a, clamp(result.focus)) }
        lastTyping = typing
        if (notesBefore.isNotEmpty() || endnotesBefore.isNotEmpty()) {
            dropOrphanNotes(notesBefore, "footnote")
            dropOrphanNotes(endnotesBefore, "endnote")
            lastTyping = false
        }
        return true
    }

    fun undo(): Boolean {
        val rec = undoStack.removeLastOrNull() ?: return false
        historyStory(rec.part)
        val c = nodeAt(rec.part, rec.containerPath)
        val current = c.children.subList(rec.index, rec.index + rec.afterCount).toList()
        rec.after = current.map { it.deepCopy() }
        replace(c, rec.index, current, rec.before)
        redoStack.addLast(rec)
        afterHistory(rec.selectionBefore)
        if (rec.linked) undo()
        return true
    }

    fun redo(): Boolean {
        val rec = redoStack.removeLastOrNull() ?: return false
        historyStory(rec.part)
        val c = nodeAt(rec.part, rec.containerPath)
        val current = c.children.subList(rec.index, rec.index + rec.before.size).toList()
        replace(c, rec.index, current, rec.after)
        undoStack.addLast(rec)
        afterHistory(rec.selectionAfter)
        if (redoStack.lastOrNull()?.linked == true) redo()
        return true
    }

    /** Deshacer o rehacer un cambio de otra parte (cuerpo, encabezado o pie) vuelve a ella, como Word. */
    private fun historyStory(part: String?) {
        if (part == story) return
        if (part != null && storyRootOf(part)?.localName !in setOf("hdr", "ftr", "footnotes", "endnotes")) return
        story = part
        if (part != null) storyPage = pages.indexOfFirst { pg -> pg.stories.any { it.partName == part } }.coerceAtLeast(0)
    }

    private fun replace(c: XmlElement, index: Int, current: List<XmlNode>, with: List<XmlNode>) {
        current.forEach { c.removeChild(it) }
        with.forEachIndexed { k, n -> c.addChild(n.deepCopy(), index + k) }
    }

    private fun afterHistory(sel: Selection) {
        everEdited = true
        lastTyping = false
        pending = emptyMap()
        refresh()
        selection = Selection(clamp(sel.anchor), clamp(sel.focus))
    }

    // ------------------------------------------------------------ Escribir y borrar (RF-005)

    private val view get() = DocxModelReader.editingView(document)

    private fun element(i: Int): XmlElement = source(i).element

    private fun selectionElements(s: Selection): List<XmlElement> = selectedIndices(s).map { element(it) }

    /** Escribe [text] en el cursor (sustituye la selección). Admite tabulaciones y varias líneas (pegar). */
    fun type(text: String): Boolean {
        if (paragraphs.isEmpty() || text.isEmpty()) return false
        val clean = text.replace("\r\n", "\n").replace('\r', '\n').replace('\u000B', '\n')
        val s = selection
        val isTyping = s.isCollapsed && clean.length == 1 && clean[0] != '\n'
        // Las palabras se deshacen de una en una, como en Word.
        if (isTyping && clean[0] == ' ' && lastTyping) lastTyping = false
        val pendingNow = pending
        val ok = edit(selectionElements(s), typing = isTyping) {
            var pos = deleteSelectionRaw(s) ?: return@edit null
            val lines = clean.split('\n')
            for ((k, line) in lines.withIndex()) {
                if (k > 0) pos = splitRaw(pos)
                if (line.isNotEmpty()) pos = insertRaw(pos, line, pendingNow.values.toList())
            }
            Selection(pos.docPos)
        }
        if (ok) pending = emptyMap()
        return ok
    }

    /**
     * Intro: parte el párrafo (RF-005). En un elemento de lista vacío, como Word, sube un nivel
     * o, en el primer nivel, termina la lista (RF-010).
     */
    fun newParagraph(): Boolean {
        val s = selection
        if (s.isCollapsed) tableToOpenAbove()?.let { return insertParagraphBefore(it) }
        val para = paragraphs.getOrNull(s.focus.paragraph)
        if (s.isCollapsed && para != null && para.props.listNumId != null && paragraphLength(s.focus.paragraph) == 0) {
            return if (para.props.listLevel > 0) changeListLevel(-1) else removeList()
        }
        return type("\n")
    }

    /**
     * Tabla que no tiene párrafo antes (al principio del documento o de una celda, o justo
     * después de otra tabla) cuando el cursor está al principio de su primera celda, o null.
     * Ahí Intro abre un párrafo vacío encima de la tabla, como Word (RF-011).
     */
    fun tableToOpenAbove(): XmlElement? {
        val pos = selection.focus
        if (pos.offset != 0) return null
        val p = paragraphs.getOrNull(pos.paragraph)?.source?.element ?: return null
        val tc = p.parent?.takeIf { it.localName == "tc" } ?: return null
        if (tc.childElements.firstOrNull { it.localName == "p" || it.localName == "tbl" } !== p) return null
        val tr = tc.parent?.takeIf { it.localName == "tr" } ?: return null
        if (tr.childElements.firstOrNull { it.localName == "tc" } !== tc) return null
        val tbl = tr.parent?.takeIf { it.localName == "tbl" } ?: return null
        if (tbl.childElements.firstOrNull { it.localName == "tr" } !== tr) return null
        val container = tbl.parent ?: return null
        val siblings = container.childElements.filter { it.localName == "p" || it.localName == "tbl" }
        val before = siblings.getOrNull(siblings.indexOf(tbl) - 1)
        return tbl.takeIf { before == null || before.localName == "tbl" }
    }

    private fun insertParagraphBefore(tbl: XmlElement): Boolean {
        val c = tbl.parent ?: return false
        val i = c.indexOf(tbl)
        val index = selection.focus.paragraph
        return editIn(c, i, i) {
            c.addChild(XmlElement("${ns(tbl)}p"), c.indexOf(tbl))
            Selection(DocPos(index, 0))
        }
    }

    /** Ctrl+Intro: salto de página nativo (w:br w:type="page") y párrafo nuevo, como Word (RF-029). */
    fun insertPageBreak(): Boolean {
        if (paragraphs.isEmpty()) return false
        val s = selection
        return edit(selectionElements(s)) {
            var pos = deleteSelectionRaw(s) ?: return@edit null
            val w = ns(pos.p)
            val br = OoxmlEdit.element("${w}br", "${w}type" to "page")
            pos = insertNodesRaw(pos, listOf(br), 1, emptyList())
            pos = splitRaw(pos)
            Selection(pos.docPos)
        }
    }

    /** Mayús+Intro: salto de línea (w:br) sin cambiar de párrafo, como Word. */
    fun insertLineBreak(): Boolean {
        if (paragraphs.isEmpty()) return false
        val s = selection
        return edit(selectionElements(s)) {
            val pos = deleteSelectionRaw(s) ?: return@edit null
            Selection(insertNodesRaw(pos, listOf(XmlElement("${ns(pos.p)}br")), 1, emptyList()).docPos)
        }
    }

    /** Retroceso: borra la selección (y la tabla, si está entera) o el carácter anterior; al principio, une con el párrafo anterior. */
    fun backspace(word: Boolean = false): Boolean {
        val s = selection
        // Con la tabla entera seleccionada, Retroceso la quita, como en Word; Suprimir solo vacía sus celdas (RF-011).
        wholeTable(s)?.let { return deleteTable(it) }
        if (!s.isCollapsed) return deleteSelection()
        val pos = s.focus
        // Al principio de un elemento de lista, Retroceso quita el número o la viñeta (RF-010).
        if (pos.offset == 0 && paragraphs.getOrNull(pos.paragraph)?.props?.listNumId != null) return removeList()
        if (pos.offset == 0) {
            if (pos.paragraph == 0) return false
            return mergeParagraphs(pos.paragraph - 1)
        }
        val from = if (word) wordLeft(pos).offset else previousOffset(pos.paragraph, pos.offset)
        return deleteRange(Selection(DocPos(pos.paragraph, from), pos))
    }

    /** Suprimir: borra la selección o el carácter siguiente; al final, une con el párrafo siguiente. */
    fun delete(word: Boolean = false): Boolean {
        val s = selection
        if (!s.isCollapsed) return deleteSelection()
        val pos = s.focus
        if (pos.offset >= paragraphLength(pos.paragraph)) {
            if (pos.paragraph >= paragraphs.size - 1) return false
            return mergeParagraphs(pos.paragraph)
        }
        val to = if (word) wordRight(pos).offset else nextOffset(pos.paragraph, pos.offset)
        return deleteRange(Selection(pos, DocPos(pos.paragraph, to)))
    }

    fun deleteSelection(): Boolean = deleteRange(selection)

    private fun deleteRange(s: Selection): Boolean {
        if (s.isCollapsed) return false
        return edit(selectionElements(s)) { deleteSelectionRaw(s)?.let { Selection(it.docPos) } }
    }

    /** Une el párrafo [i] con el siguiente (borra la marca de párrafo). */
    private fun mergeParagraphs(i: Int): Boolean {
        val a = element(i)
        val b = element(i + 1)
        val aSect = child(child(a, "pPr") ?: a, "sectPr")
        if (aSect != null && a.parent === body && a.parent === b.parent && areMergeable(a, b, ignoreSection = true)) {
            // Borrar un salto de sección, como Word: el texto de antes pasa a la sección siguiente.
            val len = paragraphLength(i)
            val b0 = body!!
            return editIn(b0, 0, b0.children.size - 1) {
                removeSectionBreak(aSect)
                mergeRaw(a, b)
                Selection(DocPos(i, len))
            }
        }
        if (!areMergeable(a, b)) {
            notice = "Esta fase todavía no une párrafos separados por una tabla o un salto de sección."
            return false
        }
        val aEmpty = paragraphLength(i) == 0
        val len = paragraphLength(i)
        return edit(listOf(a, b)) {
            if (aEmpty && child(child(a, "pPr") ?: a, "sectPr") == null) {
                // Párrafo vacío: desaparece y se queda el formato del siguiente, como en Word.
                a.parent!!.removeChild(a)
                Selection(DocPos(i, 0))
            } else {
                mergeRaw(a, b)
                Selection(DocPos(i, len))
            }
        }
    }

    /** Dos párrafos seguidos en el mismo contenedor y sin salto de sección entre ellos. */
    private fun areMergeable(a: XmlElement, b: XmlElement, ignoreSection: Boolean = false): Boolean {
        if (a.parent == null || a.parent !== b.parent) return false
        val parent = a.parent!!
        val ia = parent.indexOf(a)
        val ib = parent.indexOf(b)
        if (ib <= ia) return false
        for (k in ia + 1 until ib) {
            val n = parent.children[k] as? XmlElement ?: continue
            if (n.localName in setOf("tbl", "sdt", "p", "customXml", "altChunk")) return false
        }
        val aPPr = child(a, "pPr")
        return ignoreSection || aPPr == null || child(aPPr, "sectPr") == null
    }

    // ------------------------------------------------------------ Operaciones sin registro (dentro de edit)

    /**
     * Posición durante una edición: el w:p concreto (los índices del modelo dejan de valer
     * en cuanto se parte o se une un párrafo) y el número que tendrá al acabar.
     */
    private class RawPos(val p: XmlElement, val offset: Int, val index: Int) {
        val docPos: DocPos get() = DocPos(index, offset)
    }

    private fun raw(pos: DocPos) = RawPos(element(pos.paragraph), pos.offset, pos.paragraph)

    /**
     * Borra el tramo seleccionado y devuelve la posición resultante. Si cruza párrafos del
     * mismo contenedor, los une, y las tablas que haya entre ellos se van enteras, como en Word;
     * si empieza o acaba dentro de una tabla, solo vacía el texto de cada párrafo.
     */
    private fun deleteSelectionRaw(s: Selection): RawPos? {
        if (s.isCollapsed) return raw(s.start)
        cellSelection(s)?.let { return clearCells(it) }
        val a = s.start
        val b = s.end
        if (a.paragraph == b.paragraph) {
            deleteInParagraph(element(a.paragraph), a.offset, b.offset)
            return raw(a)
        }
        val touched = (a.paragraph..b.paragraph).map { it to element(it) }
        val first = touched.first().second
        val lastEl = touched.last().second
        first.parent?.takeIf { it === lastEl.parent }?.let { c ->
            for (n in c.children.subList(c.indexOf(first), c.indexOf(lastEl)).toList()) if ((n as? XmlElement)?.localName == "tbl") c.removeChild(n)
        }
        val left = touched.filter { (_, p) -> first.parent !== lastEl.parent || p.parent === first.parent || isInside(p, first.parent!!) }
        val elements = left.map { it.second }
        val simple = elements.all { it.parent === first.parent } &&
            elements.zipWithNext().all { (x, y) -> areMergeable(x, y) }
        if (simple) {
            deleteInParagraph(lastEl, 0, b.offset)
            deleteInParagraph(first, a.offset, paragraphLength(a.paragraph))
            for (e in elements.subList(1, elements.size - 1)) e.parent?.removeChild(e)
            mergeRaw(first, lastEl)
        } else {
            for ((i, p) in left) {
                val from = if (i == a.paragraph) a.offset else 0
                val to = if (i == b.paragraph) b.offset else paragraphLength(i)
                deleteInParagraph(p, from, to)
            }
        }
        return RawPos(first, a.offset, a.paragraph)
    }

    /** Borra [from, to) del texto de un párrafo. Lo protegido (ecuaciones, notas) se conserva. */
    private fun deleteInParagraph(p: XmlElement, from: Int, to: Int) {
        if (to <= from) return
        val src = view.scan(p)
        // Campos cuyo resultado se borra entero (un título, una referencia): se va el campo completo,
        // como en Word; si no, quedaba un campo invisible que seguía contando al numerar.
        val wholeFields = if (p.descendantsAndSelf().none { it.localName == "fldChar" }) emptyList() else fieldsIn(p).filter { f ->
            val shown = f.results.filter { OoxmlEdit.textOf(it).isNotEmpty() }
            shown.isNotEmpty() && shown.all { t -> src.pieces.any { it.node === t && it.start >= from && it.end <= to } }
        }
        var skipped = false
        for (piece in src.pieces.asReversed()) {
            val a = maxOf(from, piece.start)
            val b = minOf(to, piece.end)
            if (b <= a) continue
            val run = OoxmlEdit.runOf(piece.node)
            when (piece.kind) {
                PieceKind.TEXT -> {
                    val text = OoxmlEdit.textOf(piece.node)
                    val rest = text.removeRange(a - piece.start, b - piece.start)
                    if (rest.isEmpty()) piece.node.parent?.removeChild(piece.node) else OoxmlEdit.setText(piece.node, rest)
                }
                PieceKind.ATOM -> if (a == piece.start && b == piece.end) piece.node.parent?.removeChild(piece.node)
                PieceKind.PROTECTED -> skipped = true
            }
            OoxmlEdit.removeIfEmptyRun(run)
        }
        for (f in wholeFields) removeFieldRuns(f)
        if (skipped) notice = "Las ecuaciones y las llamadas de nota al pie no se borran todavía: se editarán en una fase posterior."
    }

    /** Quita los runs del campo [f], de su fldChar begin a su end (los dos en el mismo contenedor). */
    private fun removeFieldRuns(f: FieldInfo) {
        val begin = f.beginRun ?: return
        val end = f.endRun ?: return
        val parent = begin.parent ?: return
        if (end.parent !== parent) return
        val i = parent.indexOf(begin)
        val j = parent.indexOf(end)
        if (i < 0 || j < i) return
        for (n in parent.children.subList(i, j + 1).toList()) {
            // Los marcadores (w:bookmarkStart/End) se quedan: Word los conserva aunque se borre el texto.
            if (n is XmlElement && n.localName.startsWith("bookmark")) continue
            parent.removeChild(n)
        }
    }

    /** Pasa el contenido de [b] al final de [a] y quita [b]; [a] conserva su formato de párrafo. */
    private fun mergeRaw(a: XmlElement, b: XmlElement) {
        val bPPr = child(b, "pPr")
        for (n in b.children.toList()) if (n !== bPPr) a.addChild(n)
        // Si el segundo cerraba una sección, la marca que queda la sigue cerrando.
        bPPr?.let { child(it, "sectPr") }?.let { sect -> OoxmlEdit.setOrdered(OoxmlEdit.ensurePPr(a), sect, OoxmlEdit.PPR_ORDER) }
        b.parent?.removeChild(b)
    }

    /** Inserta texto (con tabulaciones) en [pos]; devuelve la posición tras lo insertado. */
    private fun insertRaw(pos: RawPos, text: String, format: List<RunChange>): RawPos {
        val p = pos.p
        val src = view.scan(p)
        if (format.isEmpty() && '\t' !in text) {
            // Lo normal al escribir: el texto entra en el w:t del carácter anterior (toma su formato, como Word).
            val prev = src.pieces.lastOrNull { it.start < pos.offset && it.end >= pos.offset }
            val linkBefore = prev?.takeIf { it.end == pos.offset }?.let { enclosingHyperlink(it.node, p) }
            if (linkBefore != null && src.pieces.none { it.start >= pos.offset && enclosingHyperlink(it.node, p) === linkBefore }) {
                // Lo que se escribe justo detrás de un vínculo no forma parte de él, como en Word.
                return insertBesideHyperlink(pos, linkBefore, OoxmlEdit.runOf(prev.node), text, after = true)
            }
            // Detrás del resultado de un campo (referencia, número de título…), lo escrito va fuera
            // del campo, como en Word; si no, se lo comería al actualizarlo.
            if (prev != null && prev.kind == PieceKind.TEXT && prev.end == pos.offset) {
                fieldEndingWith(prev.node, p)?.let { end -> return insertAfterField(pos, end, OoxmlEdit.runOf(prev.node), text) }
            }
            if (prev == null) {
                val next = src.pieces.firstOrNull { it.start == pos.offset }
                val linkAfter = next?.let { enclosingHyperlink(it.node, p) }
                if (linkAfter != null) return insertBesideHyperlink(pos, linkAfter, OoxmlEdit.runOf(next.node), text, after = false)
            }
            if (prev != null && prev.kind == PieceKind.TEXT) {
                val t = OoxmlEdit.textOf(prev.node)
                val k = pos.offset - prev.start
                OoxmlEdit.setText(prev.node, t.substring(0, k) + text + t.substring(k))
                return RawPos(p, pos.offset + text.length, pos.index)
            }
            if (prev == null) {
                val next = src.pieces.firstOrNull { it.start == pos.offset }
                if (next != null && next.kind == PieceKind.TEXT) {
                    OoxmlEdit.setText(next.node, text + OoxmlEdit.textOf(next.node))
                    return RawPos(p, pos.offset + text.length, pos.index)
                }
            }
        }
        val w = ns(p)
        val nodes = ArrayList<XmlElement>()
        val sb = StringBuilder()
        for (c in text) {
            if (c == '\t') {
                if (sb.isNotEmpty()) nodes += OoxmlEdit.newText(w, sb.toString())
                sb.clear()
                nodes += XmlElement("${w}tab")
            } else {
                sb.append(c)
            }
        }
        if (sb.isNotEmpty()) nodes += OoxmlEdit.newText(w, sb.toString())
        return insertNodesRaw(pos, nodes, text.length, format, src)
    }

    /** Run del fldChar end del campo cuyo resultado termina en el texto [t], o null. */
    private fun fieldEndingWith(t: XmlElement, p: XmlElement): XmlElement? {
        if (p.descendantsAndSelf().none { it.localName == "fldChar" }) return null
        val f = fieldsIn(p).firstOrNull { f -> f.results.any { it === t } } ?: return null
        val after = f.results.dropWhile { it !== t }.drop(1)
        return f.endRun?.takeIf { after.all { OoxmlEdit.textOf(it).isEmpty() } }
    }

    /** Run nuevo con [text] justo detrás del campo que acaba en [endRun], con el formato de [ref]. */
    private fun insertAfterField(pos: RawPos, endRun: XmlElement, ref: XmlElement?, text: String): RawPos {
        val w = ns(pos.p)
        val run = OoxmlEdit.newRun(w, ref?.let { child(it, "rPr") })
        child(run, "rPr")?.let { rPr ->
            child(rPr, "noProof")?.let { rPr.removeChild(it) }
            if (rPr.childElements.isEmpty()) run.removeChild(rPr)
        }
        run.addChild(OoxmlEdit.newText(w, text))
        // Fuera de los marcadores que acaban con el campo (el de "Ilustración 1" de una referencia
        // cruzada), como Word: lo escrito al final de un marcador no entra en él.
        OoxmlEdit.insertAfter(afterBookmarkEnds(endRun), run)
        return RawPos(pos.p, pos.offset + text.length, pos.index)
    }

    /** Run nuevo con [text] al lado de un vínculo, con el formato de [ref] sin el estilo del vínculo. */
    private fun insertBesideHyperlink(pos: RawPos, link: XmlElement, ref: XmlElement?, text: String, after: Boolean): RawPos {
        val w = ns(pos.p)
        val run = OoxmlEdit.newRun(w, ref?.let { child(it, "rPr") })
        child(run, "rPr")?.let { rPr ->
            child(rPr, "rStyle")?.takeIf { attr(it, "val") == definitions().hyperlinkStyleId() }?.let { rPr.removeChild(it) }
            if (rPr.childElements.isEmpty()) run.removeChild(rPr)
        }
        run.addChild(OoxmlEdit.newText(w, text))
        if (after) OoxmlEdit.insertAfter(link, run) else OoxmlEdit.insertBefore(link, run)
        return RawPos(pos.p, pos.offset + text.length, pos.index)
    }

    /**
     * Inserta un run nuevo con [nodes] en [pos], con el formato del texto anterior (o del
     * siguiente, o de la marca de párrafo) más los cambios [format].
     */
    private fun insertNodesRaw(
        pos: RawPos,
        nodes: List<XmlElement>,
        length: Int,
        format: List<RunChange>,
        scanned: ParagraphSource? = null,
    ): RawPos {
        val p = pos.p
        val src = scanned ?: view.scan(p)
        val w = ns(p)
        val offset = pos.offset
        val prev = src.pieces.lastOrNull { it.start < offset && it.end >= offset }
        val next = src.pieces.firstOrNull { it.start >= offset && (prev == null || it.start >= prev.end) }
        val run: XmlElement
        when {
            prev != null && prev.kind != PieceKind.PROTECTED && OoxmlEdit.runOf(prev.node) != null -> {
                val ref = OoxmlEdit.runOf(prev.node)!!
                run = OoxmlEdit.newRun(w, child(ref, "rPr"))
                if (prev.kind == PieceKind.TEXT && offset < prev.end) {
                    OoxmlEdit.splitAtText(prev.node, offset - prev.start)
                } else {
                    OoxmlEdit.splitRunAfter(ref, prev.node)
                }
                OoxmlEdit.insertAfter(ref, run)
            }
            prev != null -> {
                // Detrás de una ecuación o de una llamada de nota: formato de la marca de párrafo.
                run = OoxmlEdit.newRun(w, OoxmlEdit.runPropsFromMark(p))
                val anchor = OoxmlEdit.runOf(prev.node) ?: prev.node
                OoxmlEdit.insertAfter(anchor, run)
            }
            next != null && next.kind != PieceKind.PROTECTED && OoxmlEdit.runOf(next.node) != null -> {
                val ref = OoxmlEdit.runOf(next.node)!!
                run = OoxmlEdit.newRun(w, child(ref, "rPr"))
                val startRun = if (next.kind == PieceKind.TEXT) OoxmlEdit.splitAtText(next.node, 0) ?: ref else OoxmlEdit.splitRunBefore(ref, next.node)
                OoxmlEdit.insertBefore(startRun, run)
            }
            next != null -> {
                run = OoxmlEdit.newRun(w, OoxmlEdit.runPropsFromMark(p))
                OoxmlEdit.insertBefore(OoxmlEdit.runOf(next.node) ?: next.node, run)
            }
            else -> {
                // Párrafo vacío: el texto toma el formato de la marca de párrafo, como Word.
                run = OoxmlEdit.newRun(w, OoxmlEdit.runPropsFromMark(p))
                p.addChild(run)
            }
        }
        for (n in nodes) run.addChild(n)
        for (c in format) applyChange(p, run, c)
        lastInsertedRun = run
        return RawPos(p, offset + length, pos.index)
    }

    /** Run que acaba de crear [insertNodesRaw] (para pegar runs con formato en su sitio). */
    private var lastInsertedRun: XmlElement? = null

    // ------------------------------------------------------------ Copiar y pegar con formato (RF-005, RF-039)

    /** Copia lo seleccionado con su formato: cada párrafo con su w:pPr y sus runs (solo el trozo elegido). */
    fun copyRich(): RichClip? {
        val s = selection
        if (s.isCollapsed || paragraphs.isEmpty()) return null
        val out = ArrayList<ClipParagraph>()
        for ((i, a, b) in segments(s)) {
            val p = element(i)
            val runs = ArrayList<XmlElement>()
            val lengths = ArrayList<Int>()
            for (piece in view.scan(p).pieces) {
                val from = maxOf(a, piece.start)
                val to = minOf(b, piece.end)
                if (to <= from) continue
                val run = OoxmlEdit.runOf(piece.node) ?: continue
                val w = ns(p)
                val copy = OoxmlEdit.newRun(w, child(run, "rPr"))
                when {
                    piece.kind == PieceKind.TEXT -> {
                        val text = OoxmlEdit.textOf(piece.node)
                        copy.addChild(OoxmlEdit.newText(w, text.substring(from - piece.start, to - piece.start)))
                    }
                    piece.kind == PieceKind.ATOM && piece.node.localName in COPYABLE_ATOMS -> copy.addChild(piece.node.deepCopy())
                    else -> continue
                }
                lengths += to - from
                runs += copy
            }
            val pPr = child(p, "pPr")?.deepCopy()?.also { pr -> child(pr, "sectPr")?.let { pr.removeChild(it) } }
            out += ClipParagraph(pPr, runs, lengths)
        }
        return RichClip(out, this)
    }

    /**
     * Pega [clip] en el cursor (en lugar de lo seleccionado). [keepSource] = "Mantener formato de
     * origen" (los runs con su formato y, en los párrafos copiados enteros, su formato de párrafo);
     * si no, "Combinar formato": el texto toma el formato del destino pero conserva negrita,
     * cursiva y subrayado, como Word.
     */
    fun pasteRich(clip: RichClip, keepSource: Boolean): Boolean {
        if (paragraphs.isEmpty() || clip.paragraphs.isEmpty()) return false
        val s = selection
        val same = clip.source === this
        return edit(selectionElements(s)) {
            var pos = deleteSelectionRaw(s) ?: return@edit null
            val destination = destinationPPr(pos.p)
            for ((k, cp) in clip.paragraphs.withIndex()) {
                if (k > 0) {
                    pos = splitRaw(pos)
                    if (keepSource) {
                        val parent = pos.p.parent
                        val first = parent?.children?.getOrNull(parent.indexOf(pos.p) - 1) as? XmlElement
                        if (first != null && first.localName == "p") {
                            val source = clip.paragraphs[k - 1]
                            if (same && source.runs.isNotEmpty() && source.runs.all { child(it, "drawing") != null }) {
                                applyObjectPPr(first, destination, source.pPr, first = k == 1)
                            } else {
                                setParagraphProps(first, source.pPr, same)
                            }
                        }
                    }
                }
                val keep = cp.runs.indices.filter { same || child(cp.runs[it], "drawing") == null }
                val runs = keep.map { cp.runs[it] }
                if (runs.isEmpty()) continue
                pos = insertNodesRaw(pos, emptyList(), 0, emptyList())
                val holder = lastInsertedRun ?: continue
                val w = ns(pos.p)
                for (r in runs) {
                    val copy = r.deepCopy()
                    if (!keepSource) {
                        val merged = OoxmlEdit.newRun(w, child(holder, "rPr"))
                        val pr = child(r, "rPr")
                        for (n in copy.children.toList()) if (n !is XmlElement || n.localName != "rPr") merged.addChild(n)
                        if (pr != null) for (keep in listOf("b", "bCs", "i", "iCs", "u")) {
                            child(pr, keep)?.let { e ->
                                val mpr = child(merged, "rPr") ?: XmlElement("${w}rPr").also { merged.addChild(it, 0) }
                                OoxmlEdit.setOrdered(mpr, e.deepCopy(), OoxmlEdit.RPR_ORDER)
                            }
                        }
                        OoxmlEdit.insertBefore(holder, merged)
                    } else {
                        if (!same) child(copy, "rPr")?.let { pr -> child(pr, "rStyle")?.takeIf { styleElementById(attr(it, "val")) == null }?.let { pr.removeChild(it) } }
                        OoxmlEdit.insertBefore(holder, copy)
                    }
                }
                holder.parent?.removeChild(holder)
                pos = RawPos(pos.p, pos.offset + keep.sumOf { cp.lengths[it] }, pos.index)
            }
            Selection(pos.docPos)
        }
    }

    /**
     * Pegar HTML de otra app (RF-005): [blocks] de [HtmlImport.convert] en el cursor, en lugar de
     * lo seleccionado, con los elementos de Word: párrafos, títulos (estilos Título 1-6), listas
     * (w:numPr), tablas (w:tbl), vínculos (w:hyperlink) e imágenes ([images]: bytes de cada
     * dirección ya descargada; las que falten no se pegan). [keepSource] = Mantener formato de
     * origen; si no, Combinar formato: el texto toma el formato del destino y conserva negrita,
     * cursiva, subrayado, vínculos, listas y tablas. Un paso de deshacer.
     */
    fun pasteHtml(blocks: List<HtmlImport.Block>, images: Map<String, ByteArray> = emptyMap(), keepSource: Boolean = true): Boolean {
        if (readOnly || paragraphs.isEmpty() || blocks.isEmpty()) return false
        val s = selection
        val w = ns(element(s.start.paragraph))
        // Lo que va fuera del paso de deshacer (como al insertar una imagen): estilos, listas, partes.
        val linkStyle = withDefinitions { it.ensureHyperlinkStyle() }
        val headingStyles = HashMap<Int, String?>()
        val listIds = HashMap<Int, String?>()
        val imageRefs = HashMap<String, Triple<String, Int, Int>?>()
        fun headingStyle(n: Int) = headingStyles.getOrPut(n) { withDefinitions { it.ensureStyle("heading $n") } }
        fun listNum(l: HtmlImport.ListRef) = listIds.getOrPut(l.id) { withDefinitions { it.createList(bullet = !l.ordered) } }
        fun imageRef(src: String): Triple<String, Int, Int>? = imageRefs.getOrPut(src) {
            val bytes = images[src] ?: dataUri(src) ?: return@getOrPut null
            val format = ImageFormats.format(bytes) ?: return@getOrPut null
            val px = ImageFormats.pixelSize(bytes) ?: return@getOrPut null
            val pkg = document.pkg
            var k = 1
            while (pkg.part("/word/media/image$k.${format.extension}") != null) k++
            val partName = "/word/media/image$k.${format.extension}"
            pkg.addPart(partName, format.contentType, bytes, storyPartName, "$REL_NS/image")
            extraParts += partName.removePrefix("/")
            extraParts += "[Content_Types].xml"
            extraParts += com.procesadortexto.shared.docx.opc.OpcPackage.relationshipsPartName(storyPartName).removePrefix("/")
            Triple(pkg.relationships(storyPartName).first { it.targetPartName.equals(partName, ignoreCase = true) }.id, px.first, px.second)
        }
        val linkIds = HashMap<String, String>()
        fun linkRel(address: String): String = linkIds.getOrPut(address) {
            extraParts += com.procesadortexto.shared.docx.opc.OpcPackage.relationshipsPartName(storyPartName).removePrefix("/")
            document.pkg.addExternalRelationship(storyPartName, HYPERLINK_REL, address)
        }
        val newDrawings = ArrayList<XmlElement>()
        val columnPt = currentSection().columnWidth

        fun rPrFor(f: HtmlImport.Format, base: XmlElement?): XmlElement? {
            val pr = base?.deepCopy() ?: XmlElement("${w}rPr")
            fun set(e: XmlElement) = OoxmlEdit.setOrdered(pr, e, OoxmlEdit.RPR_ORDER)
            fun on(n: String) = set(XmlElement("$w$n"))
            if (f.bold) { on("b"); on("bCs") }
            if (f.italic) { on("i"); on("iCs") }
            if (f.underline) set(OoxmlEdit.element("${w}u", "${w}val" to "single"))
            if (f.link != null && linkStyle != null) set(OoxmlEdit.element("${w}rStyle", "${w}val" to linkStyle))
            if (keepSource) {
                if (f.strike) on("strike")
                if (f.superscript || f.subscript) set(OoxmlEdit.element("${w}vertAlign", "${w}val" to if (f.superscript) "superscript" else "subscript"))
                f.font?.let { set(OoxmlEdit.element("${w}rFonts", "${w}ascii" to it, "${w}hAnsi" to it, "${w}cs" to it)) }
                f.color?.takeIf { f.link == null }?.let { set(OoxmlEdit.element("${w}color", "${w}val" to it)) }
                f.size?.let { pt ->
                    val half = (pt * 2).roundToInt().coerceIn(2, 3276).toString()
                    set(OoxmlEdit.element("${w}sz", "${w}val" to half)); set(OoxmlEdit.element("${w}szCs", "${w}val" to half))
                }
                f.highlight?.let { set(OoxmlEdit.element("${w}shd", "${w}val" to "clear", "${w}color" to "auto", "${w}fill" to it)) }
            }
            return pr.takeIf { it.children.isNotEmpty() }
        }

        /** Hijos del w:p (runs y vínculos) para [inlines] y cuántas posiciones ocupan. */
        fun content(inlines: List<HtmlImport.Inline>, base: XmlElement?): Pair<List<XmlElement>, Int> {
            val out = ArrayList<XmlElement>()
            var length = 0
            var link: Pair<String, XmlElement>? = null
            for (item in inlines) {
                val f = when (item) {
                    is HtmlImport.Text -> item.format
                    is HtmlImport.Break -> item.format
                    is HtmlImport.Image -> item.format
                }
                val run = OoxmlEdit.newRun(w, rPrFor(f, base))
                when (item) {
                    is HtmlImport.Text -> { run.addChild(OoxmlEdit.newText(w, item.text)); length += item.text.length }
                    is HtmlImport.Break -> { run.addChild(XmlElement("${w}br")); length += 1 }
                    is HtmlImport.Image -> {
                        val ref = imageRef(item.src) ?: continue
                        var wPt = item.width ?: (ref.second * 0.75f)
                        var hPt = item.height ?: if (item.width != null) item.width * ref.third / ref.second.coerceAtLeast(1) else ref.third * 0.75f
                        if (wPt > columnPt) { hPt *= columnPt / wPt; wPt = columnPt }
                        val d = drawingElement(w, ref.first, wPt, hPt, item.alt.ifBlank { "Imagen" })
                        newDrawings += d
                        run.addChild(d)
                        length += 1
                    }
                }
                val address = f.link?.let { normalizeAddress(it) }?.takeIf { it.isNotEmpty() }
                if (address == null) { link = null; out += run; continue }
                if (link?.first != address) {
                    val h = XmlElement("${w}hyperlink")
                    if (address.startsWith("#")) h.setAttribute("${w}anchor", address.substring(1))
                    else h.setAttribute("${relPrefix()}:id", linkRel(address))
                    h.setAttribute("${w}history", "1")
                    out += h
                    link = address to h
                }
                link!!.second.addChild(run)
            }
            return out to length
        }

        fun pPrFor(para: HtmlImport.Paragraph): XmlElement? {
            val pr = XmlElement("${w}pPr")
            fun set(e: XmlElement) = OoxmlEdit.setOrdered(pr, e, OoxmlEdit.PPR_ORDER)
            if (keepSource) para.heading?.let { headingStyle(it) }?.let { set(OoxmlEdit.element("${w}pStyle", "${w}val" to it)) }
            para.list?.let { l ->
                listNum(l)?.let { id ->
                    set(XmlElement("${w}numPr").apply {
                        addChild(OoxmlEdit.element("${w}ilvl", "${w}val" to l.level.toString()))
                        addChild(OoxmlEdit.element("${w}numId", "${w}val" to id))
                    })
                }
            }
            if (keepSource && para.quote && para.list == null) set(OoxmlEdit.element("${w}ind", "${w}left" to "720"))
            if (keepSource) para.align?.takeIf { it != "left" }?.let { set(OoxmlEdit.element("${w}jc", "${w}val" to it)) }
            return pr.takeIf { it.children.isNotEmpty() }
        }

        fun paragraphElement(para: HtmlImport.Paragraph): XmlElement = XmlElement("${w}p").apply {
            pPrFor(para)?.let { addChild(it) }
            for (c in content(para.inlines, null).first) addChild(c)
        }

        fun tableElement(t: HtmlImport.Table, widthDxa: Int): XmlElement {
            val cols = t.columns.coerceIn(1, 63)
            val colW = widthDxa / cols
            val tbl = XmlElement("${w}tbl")
            tbl.addChild(XmlElement("${w}tblPr").apply {
                withDefinitions { it.ensureTableGrid() }?.let { addChild(OoxmlEdit.element("${w}tblStyle", "${w}val" to it)) }
                addChild(OoxmlEdit.element("${w}tblW", "${w}w" to "0", "${w}type" to "auto"))
                addChild(OoxmlEdit.element("${w}tblLook", "${w}val" to "04A0", "${w}firstRow" to "1", "${w}lastRow" to "0", "${w}firstColumn" to "1", "${w}lastColumn" to "0", "${w}noHBand" to "0", "${w}noVBand" to "1"))
            })
            tbl.addChild(XmlElement("${w}tblGrid").apply { repeat(cols) { addChild(OoxmlEdit.element("${w}gridCol", "${w}w" to colW.toString())) } })
            for (row in t.rows) {
                val tr = XmlElement("${w}tr")
                var used = 0
                for (cell in row) {
                    if (used >= cols) break
                    val span = cell.colspan.coerceAtMost(cols - used)
                    used += span
                    val tc = XmlElement("${w}tc")
                    tc.addChild(XmlElement("${w}tcPr").apply {
                        addChild(OoxmlEdit.element("${w}tcW", "${w}w" to (colW * span).toString(), "${w}type" to "dxa"))
                        if (span > 1) addChild(OoxmlEdit.element("${w}gridSpan", "${w}val" to span.toString()))
                    })
                    var lastWasP = false
                    for (b in cell.blocks) when (b) {
                        is HtmlImport.Paragraph -> { tc.addChild(paragraphElement(b)); lastWasP = true }
                        is HtmlImport.Table -> { tc.addChild(tableElement(b, colW * span - 216)); lastWasP = false }
                    }
                    if (!lastWasP) tc.addChild(XmlElement("${w}p"))
                    tr.addChild(tc)
                }
                while (used < cols) { tr.addChild(newCell(w, colW)); used++ }
                tbl.addChild(tr)
            }
            return tbl
        }

        // Un solo párrafo sin lista ni título: se pega dentro de la línea, como un texto.
        val inline = blocks.size == 1 && (blocks[0] as? HtmlImport.Paragraph)?.let { it.list == null && it.heading == null } == true
        val ok = edit(selectionElements(s)) {
            var pos = deleteSelectionRaw(s) ?: return@edit null
            val destination = destinationPPr(pos.p)
            val inHeading = paragraphs.getOrNull(s.start.paragraph)?.props?.outlineLevel != null
            var previous: HtmlImport.Paragraph? = null
            /** Formato del párrafo pegado [k] en [p]: el de un objeto (imagen, junto a una tabla) es el del destino. */
            fun format(p: XmlElement, k: Int) {
                val para = blocks[k] as? HtmlImport.Paragraph ?: return
                val plain = para.list == null && para.heading == null
                val byTable = blocks.getOrNull(k - 1) is HtmlImport.Table || blocks.getOrNull(k + 1) is HtmlImport.Table
                if (keepSource && plain && (para.isOnlyImages || (byTable && !inHeading))) applyObjectPPr(p, destination, pPrFor(para), first = k == 0)
                else applyPastedPPr(p, pPrFor(para), keepSource)
            }
            for ((k, b) in blocks.withIndex()) {
                when (b) {
                    is HtmlImport.Paragraph -> {
                        if (k > 0 && previous != null) {
                            pos = splitRaw(pos)
                            val parent = pos.p.parent
                            (parent?.children?.getOrNull(parent.indexOf(pos.p) - 1) as? XmlElement)?.takeIf { it.localName == "p" }?.let { format(it, k - 1) }
                        }
                        pos = insertNodesRaw(pos, emptyList(), 0, emptyList())
                        val holder = lastInsertedRun
                        if (holder != null) {
                            val (nodes, length) = content(b.inlines, if (keepSource) null else child(holder, "rPr"))
                            for (n in nodes) OoxmlEdit.insertBefore(holder, n)
                            holder.parent?.removeChild(holder)
                            pos = RawPos(pos.p, pos.offset + length, pos.index)
                        }
                        previous = b
                    }
                    is HtmlImport.Table -> {
                        if (pos.offset > 0 || previous != null) {
                            pos = splitRaw(pos)
                            val parent = pos.p.parent
                            if (previous != null) (parent?.children?.getOrNull(parent.indexOf(pos.p) - 1) as? XmlElement)?.takeIf { it.localName == "p" }?.let { format(it, k - 1) }
                        }
                        val tbl = tableElement(b, availableWidth(pos.p))
                        OoxmlEdit.insertBefore(pos.p, tbl)
                        pos = RawPos(pos.p, 0, pos.index + tbl.descendantsAndSelf().count { it.localName == "p" })
                        previous = null
                    }
                }
            }
            // El último párrafo pegado también lleva su formato si era de una lista o un título.
            if (!inline) previous?.let { format(pos.p, blocks.lastIndex) }
            Selection(pos.docPos)
        }
        if (ok && newDrawings.isNotEmpty()) {
            // Cada imagen con su número de dibujo (wp:docPr id) distinto, como exige Word.
            val fresh = newDrawings.flatMap { it.descendantsAndSelf().filter { e -> e.localName == "docPr" }.toList() }.toSet()
            var next = (allRoots().flatMap { it.descendantsAndSelf().filter { e -> e.localName == "docPr" && e !in fresh }.toList() }
                .mapNotNull { attr(it, "id")?.toIntOrNull() }.maxOrNull() ?: 0) + 1
            for (d in fresh) d.setAttribute(d.attributes.first { it.localName == "id" }.name, (next++).toString())
        }
        return ok
    }

    /** Formato de párrafo pegado desde HTML; [replace] = sustituye el del destino (Mantener formato de origen). */
    private fun applyPastedPPr(p: XmlElement, pPr: XmlElement?, replace: Boolean = true) {
        if (replace) return setParagraphProps(p, pPr, same = true)
        if (pPr == null) return
        val target = OoxmlEdit.ensurePPr(p)
        for (e in pPr.childElements) OoxmlEdit.setOrdered(target, e.deepCopy(), OoxmlEdit.PPR_ORDER)
    }

    /** Formato de párrafo del sitio donde se pega, sin su salto de sección. */
    private fun destinationPPr(p: XmlElement): XmlElement? =
        child(p, "pPr")?.deepCopy()?.also { pr -> child(pr, "sectPr")?.let { pr.removeChild(it) } }

    /**
     * Párrafo de un objeto pegado (una imagen sola, o el que toca a una tabla): lleva el estilo y
     * el espaciado antes y después del sitio donde se pega ([destination]), y de lo pegado
     * ([source]) solo la alineación, la sangría y el "conservar con el siguiente" (RF-005,
     * RF-011, RF-012). Si no es el [first], no repite la viñeta o el número del destino.
     */
    private fun applyObjectPPr(p: XmlElement, destination: XmlElement?, source: XmlElement?, first: Boolean) {
        val pr = destination?.deepCopy()
        if (!first) pr?.let { d -> child(d, "numPr")?.let { d.removeChild(it) } }
        setParagraphProps(p, pr, same = true)
        for (name in listOf("jc", "ind", "keepNext")) {
            child(source ?: return, name)?.let { OoxmlEdit.setOrdered(OoxmlEdit.ensurePPr(p), it.deepCopy(), OoxmlEdit.PPR_ORDER) }
        }
    }

    /** Bytes de una imagen en una dirección data: (base64), o null. */
    private fun dataUri(src: String): ByteArray? {
        if (!src.startsWith("data:", ignoreCase = true)) return null
        val comma = src.indexOf(',')
        if (comma < 0 || !src.substring(0, comma).contains(";base64", ignoreCase = true)) return null
        return runCatching { kotlin.io.encoding.Base64.Default.decode(src.substring(comma + 1).filter { !it.isWhitespace() }) }.getOrNull()
    }

    /** Pone en [p] el formato de párrafo copiado (sin su salto de sección, que es del destino). */
    private fun setParagraphProps(p: XmlElement, pPr: XmlElement?, same: Boolean) {
        val old = child(p, "pPr")
        val sect = old?.let { child(it, "sectPr") }
        val fresh = pPr?.deepCopy()
        if (fresh != null && !same) child(fresh, "pStyle")?.takeIf { styleElementById(attr(it, "val")) == null }?.let { fresh.removeChild(it) }
        if (fresh != null && sect != null) OoxmlEdit.setOrdered(fresh, sect, OoxmlEdit.PPR_ORDER)
        if (old != null) p.removeChild(old)
        if (fresh != null && (fresh.children.isNotEmpty() || fresh.attributes.isNotEmpty())) p.addChild(fresh, 0)
    }

    /**
     * Parte el párrafo en [pos] (Intro): la primera mitad pasa a un w:p nuevo delante, con
     * una copia de w:pPr sin w:sectPr; el original conserva su marca (y su salto de sección),
     * como en Word. Devuelve el principio del segundo párrafo.
     */
    private fun splitRaw(pos: RawPos): RawPos {
        val p = pos.p
        val src = view.scan(p)
        val offset = pos.offset
        // Primer nodo (hijo de p) que pasa al segundo párrafo; null = ninguno.
        var firstSecond: XmlElement? = null
        val inside = src.pieces.firstOrNull { it.kind == PieceKind.TEXT && it.start < offset && offset < it.end }
        val next = src.pieces.firstOrNull { it.start >= offset }
        if (inside != null) {
            firstSecond = OoxmlEdit.splitAtText(inside.node, offset - inside.start)
        } else if (next != null) {
            val run = OoxmlEdit.runOf(next.node)
            firstSecond = if (run != null) OoxmlEdit.splitRunBefore(run, next.node) else next.node
        }
        var node = firstSecond
        while (node != null && node.parent !== p) {
            val container = node.parent ?: break
            if (container.localName in OoxmlEdit.SPLITTABLE && container.parent != null) {
                val copy = XmlElement(container.name, container.attributes.toList())
                val idx = container.indexOf(node)
                for (n in container.children.drop(idx)) copy.addChild(n)
                OoxmlEdit.insertAfter(container, copy)
                node = copy
            } else {
                node = container
            }
        }
        val first = OoxmlEdit.paragraphShell(p)
        val pPr = child(p, "pPr")
        val stop = node?.let { p.indexOf(it) } ?: p.children.size
        for (n in p.children.subList(0, stop).toList()) if (n !== pPr) first.addChild(n)
        OoxmlEdit.insertBefore(p, first)
        // Intro al final de un título: el párrafo nuevo usa el "estilo siguiente" (w:next), como Word.
        if (offset >= src.length && src.length > 0) {
            val v = view
            v.nextStyleId(p)?.let { next ->
                val current = child(child(p, "pPr") ?: p, "pStyle")
                if (current != null && current.attribute("${ns(p)}val") != next) {
                    if (next == v.defaultParagraphStyleId) {
                        child(p, "pPr")?.let { pPr ->
                            pPr.removeChild(current)
                            if (pPr.childElements.isEmpty() && pPr.attributes.isEmpty()) p.removeChild(pPr)
                        }
                    } else {
                        current.setAttribute("${ns(p)}val", next)
                    }
                }
            }
        }
        return RawPos(p, 0, pos.index + 1)
    }

    // ------------------------------------------------------------ Formato de carácter (RF-007)

    /**
     * Activa o desactiva un formato como Word: con selección, en todo lo seleccionado (si ya
     * estaba en todo, lo quita); sin selección dentro de una palabra, en la palabra; si no,
     * en lo próximo que se escriba.
     */
    fun toggle(t: Toggle): Boolean {
        val s = selection
        val range = if (s.isCollapsed) wordAt(s.focus) else s
        val on = if (range == null) !isActive(t) else !allOn(range, t)
        return formatRuns(RunChange.Switch(t, on))
    }

    /** Fuente (RF-007): como Word, en la selección, en la palabra o en lo próximo que se escriba. */
    fun setFont(name: String): Boolean = formatRuns(RunChange.Font(name))

    fun setSize(pt: Float): Boolean = formatRuns(RunChange.Size(pt))

    /** Aumentar (Ctrl+>) o reducir tamaño por los pasos de la lista de Word. */
    fun growFont(up: Boolean): Boolean {
        if (selection.isCollapsed && wordAt(selection.focus) == null) {
            val current = (pending["size"] as? RunChange.Size)?.pt ?: currentRunProps()?.sizePt ?: 11f
            return formatRuns(RunChange.Size(nextFontSize(current, up)))
        }
        return formatRuns(RunChange.Grow(up))
    }

    fun setColor(hex: String?): Boolean = formatRuns(RunChange.Color(hex))

    fun setHighlight(name: String?): Boolean = formatRuns(RunChange.Highlight(name))

    /**
     * Borrar formato (RF-016), como "Borrar todo el formato" de Word: quita el formato directo
     * del texto y devuelve los párrafos al estilo Normal sin alineación, sangría ni espaciado
     * propios (las listas y los saltos de sección se conservan).
     */
    fun clearFormatting(): Boolean {
        val s = selection
        val range = if (s.isCollapsed) wordAt(s.focus) ?: s else s
        val segs = segments(range)
        return edit(selectionElements(range)) {
            for ((i, a, b) in segs) {
                val p = element(i)
                for (run in isolateRuns(p, a, b)) applyChange(p, run, RunChange.Clear)
                child(p, "pPr")?.let { pPr ->
                    for (name in listOf("pStyle", "jc", "ind", "spacing", "contextualSpacing")) OoxmlEdit.removeChild(pPr, name)
                    if (pPr.childElements.isEmpty()) p.removeChild(pPr)
                }
            }
            s
        }
    }

    /**
     * Aplica un cambio de formato de carácter como Word: con selección, a lo seleccionado; sin
     * selección dentro de una palabra, a la palabra; si no, a lo próximo que se escriba.
     */
    private fun formatRuns(change: RunChange): Boolean {
        val s = selection
        var range = s
        if (s.isCollapsed) {
            val word = wordAt(s.focus)
            if (word == null) {
                val p = pending.toMutableMap()
                p[change.key] = change
                pending = p
                revision++
                return true
            }
            range = word
        }
        val segs = segments(range)
        return edit(selectionElements(range)) {
            for ((i, a, b) in segs) {
                val p = element(i)
                for (run in isolateRuns(p, a, b)) applyChange(p, run, change)
            }
            s
        }
    }

    /** Escribe un cambio en el w:rPr del run con los mismos elementos que Word. */
    private fun applyChange(p: XmlElement, run: XmlElement, change: RunChange) {
        val w = ns(run)
        when (change) {
            is RunChange.Switch -> applyToggle(p, run, change.toggle, change.on)
            is RunChange.Grow -> applyChange(p, run, RunChange.Size(nextFontSize(view.runProps(p, run).sizePt, change.up)))
            is RunChange.Clear -> {
                val rPr = child(run, "rPr") ?: return
                // Las marcas de revisión no son formato: se conservan (DOCX-010).
                val keep = rPr.childElements.filter { it.localName == "rPrChange" }
                if (keep.isEmpty()) run.removeChild(rPr) else rPr.childElements.filter { it !in keep }.forEach { rPr.removeChild(it) }
            }
            else -> {
                val rPr = OoxmlEdit.ensureRPr(run)
                fun set(name: String, vararg attrs: Pair<String, String>) =
                    OoxmlEdit.setOrdered(rPr, OoxmlEdit.element("$w$name", *attrs.map { "$w${it.first}" to it.second }.toTypedArray()), OoxmlEdit.RPR_ORDER)
                when (change) {
                    is RunChange.Size -> {
                        val half = (change.pt * 2).roundToInt().coerceIn(2, 3276).toString()
                        set("sz", "val" to half)
                        set("szCs", "val" to half)
                    }
                    is RunChange.Font -> {
                        // Las fuentes del tema (asciiTheme…) mandan sobre las explícitas: se quitan, como hace Word.
                        val old = child(rPr, "rFonts")
                        val e = XmlElement("${w}rFonts", old?.attributes?.filter {
                            it.localName !in setOf("ascii", "hAnsi", "cs", "asciiTheme", "hAnsiTheme", "cstheme")
                        } ?: emptyList())
                        e.setAttribute("${w}ascii", change.name)
                        e.setAttribute("${w}hAnsi", change.name)
                        e.setAttribute("${w}cs", change.name)
                        OoxmlEdit.setOrdered(rPr, e, OoxmlEdit.RPR_ORDER)
                    }
                    is RunChange.Color -> if (change.hex == null) OoxmlEdit.removeChild(rPr, "color") else set("color", "val" to change.hex)
                    is RunChange.Highlight -> if (change.name == null) OoxmlEdit.removeChild(rPr, "highlight") else set("highlight", "val" to change.name)
                    else -> {}
                }
                if (rPr.childElements.isEmpty()) run.removeChild(rPr)
            }
        }
    }

    private fun isOn(props: RunProps, t: Toggle): Boolean = when (t) {
        Toggle.BOLD -> props.bold
        Toggle.ITALIC -> props.italic
        Toggle.UNDERLINE -> props.underline != Underline.NONE
        Toggle.STRIKE -> props.strike
        Toggle.SUPERSCRIPT -> props.verticalPosition == VerticalPosition.SUPERSCRIPT
        Toggle.SUBSCRIPT -> props.verticalPosition == VerticalPosition.SUBSCRIPT
    }

    /** ¿Todo el texto del tramo tiene ya el formato? */
    private fun allOn(range: Selection, t: Toggle): Boolean {
        // Por segmentos: con una selección de celdas solo cuentan las celdas elegidas.
        for ((i, a, b) in segments(range)) {
            val para = paragraphs[i]
            var pos = 0
            for (inline in para.inlines) {
                val (len, props) = when (inline) {
                    is com.procesadortexto.shared.model.TextRun -> inline.text.length to inline.props
                    is com.procesadortexto.shared.model.TabChar -> 1 to inline.props
                    is com.procesadortexto.shared.model.InlineImage -> 1 to inline.props
                    else -> 1 to null
                }
                if (props != null && pos < b && pos + len > a && inline is com.procesadortexto.shared.model.TextRun && !isOn(props, t)) return false
                pos += len
            }
        }
        return true
    }

    /** Parte los runs para que [from, to) del párrafo quede en runs enteros, y los devuelve. */
    private fun isolateRuns(p: XmlElement, from: Int, to: Int): List<XmlElement> {
        if (to <= from) return emptyList()
        boundary(p, to)
        boundary(p, from)
        val src = view.scan(p)
        val runs = LinkedHashSet<XmlElement>()
        for (piece in src.pieces) {
            if (piece.kind == PieceKind.PROTECTED) continue
            if (piece.start >= from && piece.end <= to) OoxmlEdit.runOf(piece.node)?.let { runs += it }
        }
        return runs.toList()
    }

    /** Asegura que en la posición [offset] termina un run y empieza otro. */
    private fun boundary(p: XmlElement, offset: Int) {
        val src = view.scan(p)
        val inside = src.pieces.firstOrNull { it.kind == PieceKind.TEXT && it.start < offset && offset < it.end }
        if (inside != null) {
            OoxmlEdit.splitAtText(inside.node, offset - inside.start)
            return
        }
        val prev: TextPiece? = src.pieces.lastOrNull { it.end == offset }
        val next: TextPiece? = src.pieces.firstOrNull { it.start == offset }
        if (prev != null && next != null) {
            val run = OoxmlEdit.runOf(prev.node)
            if (run != null && run === OoxmlEdit.runOf(next.node)) OoxmlEdit.splitRunAfter(run, prev.node)
        }
    }

    /**
     * Escribe el formato en el w:rPr del run con los elementos de Word: <w:b/><w:bCs/>,
     * <w:i/><w:iCs/>, <w:u w:val="single"/>, <w:strike/>, <w:vertAlign w:val="superscript"/>.
     * Al quitarlo, se borra el formato directo; si el estilo lo sigue aplicando, se anula
     * con w:val="0" (o "none"), igual que Word.
     */
    private fun applyToggle(p: XmlElement, run: XmlElement, t: Toggle, on: Boolean) {
        val w = ns(run)
        val rPr = OoxmlEdit.ensureRPr(run)
        fun set(name: String, vararg attrs: Pair<String, String>) =
            OoxmlEdit.setOrdered(rPr, OoxmlEdit.element("$w$name", *attrs.map { "$w${it.first}" to it.second }.toTypedArray()), OoxmlEdit.RPR_ORDER)
        fun remove(name: String) = OoxmlEdit.removeChild(rPr, name)
        fun inherited(): RunProps = view.styleRunProps(p, run)
        when (t) {
            Toggle.BOLD, Toggle.ITALIC -> {
                val (a, b) = if (t == Toggle.BOLD) "b" to "bCs" else "i" to "iCs"
                if (on) {
                    set(a)
                    set(b)
                } else {
                    remove(a)
                    remove(b)
                    if (isOn(inherited(), t)) {
                        set(a, "val" to "0")
                        set(b, "val" to "0")
                    }
                }
            }
            Toggle.UNDERLINE -> if (on) {
                set("u", "val" to "single")
            } else {
                remove("u")
                if (isOn(inherited(), t)) set("u", "val" to "none")
            }
            Toggle.STRIKE -> if (on) {
                set("strike")
            } else {
                remove("strike")
                if (isOn(inherited(), t)) set("strike", "val" to "0")
            }
            Toggle.SUPERSCRIPT, Toggle.SUBSCRIPT -> if (on) {
                set("vertAlign", "val" to if (t == Toggle.SUPERSCRIPT) "superscript" else "subscript")
            } else {
                remove("vertAlign")
                if (isOn(inherited(), t)) set("vertAlign", "val" to "baseline")
            }
        }
        if (rPr.childElements.isEmpty()) run.removeChild(rPr)
    }

    // ------------------------------------------------------------ Formato de párrafo (RF-008)

    /** Alineación de los párrafos seleccionados con w:jc, como Word (left, center, right, both). */
    fun align(a: ParagraphAlign): Boolean {
        val s = selection
        return edit(selectionElements(s)) {
            for (i in selectedIndices(s)) {
                val p = element(i)
                val inherited = view.styleParagraphProps(p).alignment
                val target = when (a) {
                    ParagraphAlign.LEFT -> Alignment.LEFT
                    ParagraphAlign.CENTER -> Alignment.CENTER
                    ParagraphAlign.RIGHT -> Alignment.RIGHT
                    ParagraphAlign.JUSTIFY -> Alignment.JUSTIFY
                }
                val pPr = OoxmlEdit.ensurePPr(p)
                if (inherited == target) {
                    OoxmlEdit.removeChild(pPr, "jc")
                    if (pPr.childElements.isEmpty()) p.removeChild(pPr)
                } else {
                    OoxmlEdit.setOrdered(pPr, OoxmlEdit.element("${ns(p)}jc", "${ns(p)}val" to a.ooxml), OoxmlEdit.PPR_ORDER)
                }
            }
            s
        }
    }

    /** Aplica [block] a cada párrafo seleccionado, en una sola edición deshacible. */
    private fun forParagraphs(block: (XmlElement, Paragraph) -> Unit): Boolean {
        val s = selection
        return edit(selectionElements(s)) {
            for (i in selectedIndices(s)) block(element(i), paragraphs[i])
            s
        }
    }

    /**
     * Aumentar o disminuir sangría (RF-008): como Word, la sangría izquierda salta a la
     * siguiente (o anterior) posición de tabulación por omisión. Se escribe en w:ind w:left.
     */
    fun indent(increase: Boolean): Boolean {
        // En una lista, como Word, aumentar o disminuir sangría cambia de nivel (RF-010).
        if (selectedParagraphs().all { it.props.listNumId != null }) return changeListLevel(if (increase) 1 else -1)
        val step = model.defaultTabStop.takeIf { it > 1f } ?: 36f
        return forParagraphs { p, para ->
            val current = para.props.indentLeft
            val k = current / step
            val target = if (increase) (kotlin.math.floor(k + 0.01f) + 1) * step else maxOf(0f, (kotlin.math.ceil(k - 0.01f) - 1) * step)
            val w = ns(p)
            val pPr = OoxmlEdit.ensurePPr(p)
            val ind = child(pPr, "ind") ?: XmlElement("${w}ind").also { OoxmlEdit.setOrdered(pPr, it, OoxmlEdit.PPR_ORDER) }
            val attr = if (ind.attributes.any { it.localName == "start" }) "${w}start" else "${w}left"
            ind.setAttribute(attr, (target * 20).roundToInt().toString())
        }
    }

    /**
     * Sangrías desde la regla (RF-054), en puntos: izquierda, primera línea (negativa = francesa)
     * y derecha, en los párrafos seleccionados. Se escriben en w:ind como Word (w:left, w:firstLine
     * o w:hanging, w:right); un valor igual al del estilo se quita. null = no cambia.
     */
    fun setIndents(left: Float?, firstLine: Float?, right: Float?): Boolean = forParagraphs { p, _ -> writeIndents(p, left, firstLine, right) }

    private fun writeIndents(p: XmlElement, left: Float?, firstLine: Float?, right: Float?) {
        if (left == null && firstLine == null && right == null) return
        val w = ns(p)
        val style = view.styleParagraphProps(p)
        val pPr = OoxmlEdit.ensurePPr(p)
        val ind = child(pPr, "ind") ?: XmlElement("${w}ind").also { OoxmlEdit.setOrdered(pPr, it, OoxmlEdit.PPR_ORDER) }
        fun has(local: String) = ind.attributes.any { it.localName == local }
        fun drop(vararg locals: String) = locals.forEach { l -> if (has(l)) ind.removeAttribute("$w$l") }
        fun twips(v: Float) = (v * 20).roundToInt()
        fun side(value: Float?, inherited: Float, name: String, alias: String) {
            if (value == null) return
            val attr = if (has(alias)) alias else name
            drop("${name}Chars", "${alias}Chars")
            if (twips(value) == twips(inherited)) drop(name, alias) else ind.setAttribute("$w$attr", twips(value).toString())
        }
        side(left, style.indentLeft, "left", "start")
        side(right, style.indentRight, "right", "end")
        if (firstLine != null) {
            drop("firstLine", "hanging", "firstLineChars", "hangingChars")
            val t = twips(firstLine)
            when {
                t == twips(style.indentFirstLine) -> {}
                t > 0 -> ind.setAttribute("${w}firstLine", t.toString())
                t < 0 -> ind.setAttribute("${w}hanging", (-t).toString())
                else -> ind.setAttribute("${w}firstLine", "0")
            }
        }
        if (ind.attributes.isEmpty()) pPr.removeChild(ind)
        if (pPr.childElements.isEmpty() && pPr.attributes.isEmpty()) p.removeChild(pPr)
        }

    /** Interlineado múltiple (1,0; 1,15; 1,5; 2,0…), w:spacing w:line en 240 avos con w:lineRule="auto" (RF-008). */
    fun setLineSpacing(multiple: Float): Boolean = forParagraphs { p, _ ->
        val w = ns(p)
        val pPr = OoxmlEdit.ensurePPr(p)
        val spacing = child(pPr, "spacing") ?: XmlElement("${w}spacing").also { OoxmlEdit.setOrdered(pPr, it, OoxmlEdit.PPR_ORDER) }
        spacing.setAttribute("${w}line", (multiple * 240).roundToInt().toString())
        spacing.setAttribute("${w}lineRule", "auto")
    }

    /** Interlineado del párrafo del cursor si es múltiple, para marcar la opción en el menú. */
    fun currentLineSpacing(): Float? = paragraphs.getOrNull(selection.focus.paragraph)?.props
        ?.takeIf { it.lineRule == com.procesadortexto.shared.model.LineRule.AUTO }?.lineValue

    // ------------------------------------------------------------ Estilos y listas (RF-009, RF-010)

    private fun selectedParagraphs(): List<Paragraph> {
        val s = selection
        return selectedIndices(s).mapNotNull { paragraphs.getOrNull(it) }
    }

    /** Nombre interno de Word ("heading 1") del estilo del párrafo del cursor, para marcarlo en la galería. */
    fun currentStyleWordName(): String? {
        val p = paragraphs.getOrNull(selection.focus.paragraph) ?: return null
        return definitions().wordNameOf(p.props.styleId)
    }

    /**
     * Aplica un estilo de párrafo de la galería con w:pStyle, como Word (RF-009). Si el documento
     * no lo tiene, se añade a styles.xml desde estilos.json; si ya lo tiene (p. ej. un .docx de
     * Word), se usa el suyo. Los estilos de lista llevan su propia numeración (RF-010).
     */
    fun applyStyle(wordName: String): Boolean {
        if (readOnly || paragraphs.isEmpty()) return false
        val s = selection
        val (id, styleNum, oldNums) = withDefinitions { d ->
            val id = d.ensureStyle(wordName)
            Triple(id, id?.let { d.numIdOfStyle(it) }, selectedParagraphs().map { d.numIdOfStyle(it.props.styleId) })
        }
        if (id == null) {
            notice = "El estilo $wordName no está en estilos.json."
            return false
        }
        val defaultId = view.defaultParagraphStyleId
        val before = selectedParagraphs()
        return edit(selectionElements(s)) {
            for ((k, i) in selectedIndices(s).withIndex()) {
                val p = element(i)
                val w = ns(p)
                val pPr = OoxmlEdit.ensurePPr(p)
                if (id == defaultId && child(pPr, "pStyle") != null) {
                    OoxmlEdit.removeChild(pPr, "pStyle")
                } else if (id != defaultId) {
                    OoxmlEdit.setOrdered(pPr, OoxmlEdit.element("${w}pStyle", "${w}val" to id), OoxmlEdit.PPR_ORDER)
                }
                // La lista que venía del estilo anterior o de un estilo de lista deja paso a la del estilo nuevo.
                if (oldNums[k] != null || styleNum != null) OoxmlEdit.removeChild(pPr, "numPr")
                // Al cambiar de viñetas a números (o al revés) se conserva el nivel, como Word.
                val level = before[k].props.listLevel
                if (styleNum != null && before[k].props.listNumId != null && level > 0) {
                    OoxmlEdit.setOrdered(pPr, numPr(w, level, styleNum), OoxmlEdit.PPR_ORDER)
                }
                if (pPr.childElements.isEmpty() && pPr.attributes.isEmpty()) p.removeChild(pPr)
            }
            s
        }
    }

    private fun numPr(w: String, ilvl: Int, numId: String): XmlElement = XmlElement("${w}numPr").apply {
        addChild(OoxmlEdit.element("${w}ilvl", "${w}val" to ilvl.toString()))
        addChild(OoxmlEdit.element("${w}numId", "${w}val" to numId))
    }

    /** Los párrafos seleccionados son todos de una lista de viñetas ([bullet]) o numerada. */
    fun isList(bullet: Boolean): Boolean {
        val sel = selectedParagraphs()
        return sel.isNotEmpty() && sel.all { it.props.listNumId != null && it.props.listBullet == bullet }
    }

    /**
     * Botones Viñetas y Lista numerada (RF-010): si todo lo seleccionado ya es una lista de ese
     * tipo, la quita; si no, aplica el estilo "Lista con viñetas" o "Lista numerada".
     */
    fun toggleList(bullet: Boolean): Boolean =
        if (isList(bullet)) removeList() else applyStyle(if (bullet) "List Bullet" else "List Number")

    /**
     * Quita la lista de los párrafos seleccionados: fuera el w:numPr directo y, si la lista venía
     * de un estilo de lista, vuelven al estilo Normal; si venía de otro estilo (p. ej. títulos
     * numerados), se anula con numId 0, como hace Word.
     */
    fun removeList(): Boolean {
        val s = selection
        val sel = selectedParagraphs()
        if (sel.none { it.props.listNumId != null }) return false
        val info = withDefinitions { d -> sel.map { d.numIdOfStyle(it.props.styleId) to d.wordNameOf(it.props.styleId) } }
        return edit(selectionElements(s)) {
            for ((k, i) in selectedIndices(s).withIndex()) {
                if (sel[k].props.listNumId == null) continue
                val p = element(i)
                val w = ns(p)
                val pPr = OoxmlEdit.ensurePPr(p)
                OoxmlEdit.removeChild(pPr, "numPr")
                val (styleNum, styleName) = info[k]
                if (styleNum != null) {
                    if (styleName == "List Bullet" || (styleName != null && stylesConfig.numberedListFor(styleName) != null)) {
                        OoxmlEdit.removeChild(pPr, "pStyle")
                    } else {
                        OoxmlEdit.setOrdered(pPr, numPr(w, 0, "0"), OoxmlEdit.PPR_ORDER)
                    }
                }
                if (pPr.childElements.isEmpty() && pPr.attributes.isEmpty()) p.removeChild(pPr)
            }
            s
        }
    }

    /**
     * Cambia el nivel (w:ilvl, de 1 a 9) de los elementos de lista seleccionados (RF-010), como
     * Tab y Mayús+Tab en Word. Se escribe un w:numPr directo con la misma lista.
     */
    fun changeListLevel(delta: Int): Boolean {
        val s = selection
        val sel = selectedParagraphs()
        val targets = sel.map { p -> p.props.listNumId?.let { (p.props.listLevel + delta).coerceIn(0, 8) } }
        if (sel.indices.none { targets[it] != null && targets[it] != sel[it].props.listLevel }) return false
        return edit(selectionElements(s)) {
            for ((k, i) in selectedIndices(s).withIndex()) {
                val level = targets[k] ?: continue
                val p = element(i)
                OoxmlEdit.setOrdered(OoxmlEdit.ensurePPr(p), numPr(ns(p), level, sel[k].props.listNumId!!), OoxmlEdit.PPR_ORDER)
            }
            s
        }
    }

    /**
     * Tecla Tab: al principio de un elemento de lista (o con varios párrafos de lista
     * seleccionados) cambia de nivel, como Word; en una tabla pasa a la celda siguiente; si
     * no, escribe una tabulación.
     */
    fun tab(shift: Boolean): Boolean {
        val s = selection
        val inList = selectedParagraphs().let { it.isNotEmpty() && it.all { p -> p.props.listNumId != null } }
        // En una tabla, Tab pasa de celda (RF-011), como Word, aunque el párrafo sea de una lista.
        if (inTable()) return tableTab(shift)
        if (inList && ((s.isCollapsed && s.focus.offset == 0) || s.start.paragraph != s.end.paragraph)) {
            return changeListLevel(if (shift) -1 else 1)
        }
        return if (shift) false else type("\t")
    }

    // ------------------------------------------------------------ Tablas (RF-011, DOCX-005)

    private fun ancestor(e: XmlElement, localName: String): XmlElement? {
        var x = e.parent
        while (x != null && x.localName != localName) x = x.parent
        return x
    }

    private fun isInside(e: XmlElement, container: XmlElement): Boolean {
        var x: XmlElement? = e
        while (x != null) {
            if (x === container) return true
            x = x.parent
        }
        return false
    }

    /** Índices de los párrafos que hay dentro de [container] (una celda, una fila, una tabla). */
    private fun paragraphsIn(container: XmlElement): List<Int> = paragraphs.indices.filter { isInside(element(it), container) }

    /** El cursor está en una tabla (para mostrar la pestaña Tabla, como en Word). */
    fun inTable(): Boolean = paragraphs.getOrNull(selection.focus.paragraph)?.let { ancestor(it.source!!.element, "tc") } != null

    private fun focusCell(): XmlElement? = paragraphs.getOrNull(selection.focus.paragraph)?.let { ancestor(it.source!!.element, "tc") }

    /** Pone el cursor al principio de [p] (un w:p), o selecciona [p]..[last] enteros. */
    private fun focusOn(p: XmlElement, last: XmlElement? = null) {
        val i = paragraphs.indexOfFirst { it.source!!.element === p }
        if (i < 0) return
        selection = if (last == null) {
            Selection(DocPos(i, 0))
        } else {
            val j = paragraphs.indexOfFirst { it.source!!.element === last }.coerceAtLeast(i)
            Selection(DocPos(i, 0), DocPos(j, paragraphLength(j)))
        }
    }

    private fun attr(e: XmlElement?, local: String): String? = e?.attributes?.firstOrNull { it.localName == local }?.value

    /** Ancho disponible en twips: el de la celda que contiene [p] o el del texto de la página. */
    private fun availableWidth(p: XmlElement): Int {
        ancestor(p, "tc")?.let { tc ->
            val w = attr(child(child(tc, "tcPr") ?: tc, "tcW"), "w")?.toIntOrNull()
            if (w != null && w > 300) return w - 216
        }
        val body = root?.childElements?.firstOrNull { it.localName == "body" }
        val sect = body?.childElements?.lastOrNull { it.localName == "sectPr" }
        val page = attr(sect?.let { child(it, "pgSz") }, "w")?.toIntOrNull() ?: 11906
        val mar = sect?.let { child(it, "pgMar") }
        val left = attr(mar, "left")?.toIntOrNull() ?: 1701
        val right = attr(mar, "right")?.toIntOrNull() ?: 1701
        return (page - left - right).coerceAtLeast(720)
    }

    private fun emptyParagraphLike(w: String, model: XmlElement?): XmlElement {
        val p = XmlElement("${w}p")
        model?.let { child(it, "pPr") }?.let { pPr ->
            val c = pPr.deepCopy()
            child(c, "sectPr")?.let { c.removeChild(it) }
            child(c, "numPr")?.let { c.removeChild(it) }
            if (c.childElements.isNotEmpty()) p.addChild(c)
        }
        return p
    }

    private fun newCell(w: String, width: Int, model: XmlElement? = null): XmlElement {
        val tc = XmlElement("${w}tc")
        val tcPr = model?.let { child(it, "tcPr") }?.deepCopy() ?: XmlElement("${w}tcPr")
        for (name in listOf("gridSpan", "vMerge", "hMerge")) child(tcPr, name)?.let { tcPr.removeChild(it) }
        val tcW = child(tcPr, "tcW") ?: XmlElement("${w}tcW").also { tcPr.addChild(it, 0) }
        tcW.setAttribute("${w}w", width.toString())
        tcW.setAttribute("${w}type", "dxa")
        tc.addChild(tcPr)
        tc.addChild(emptyParagraphLike(w, model?.childElements?.firstOrNull { it.localName == "p" }))
        return tc
    }

    /**
     * Insertar tabla (RF-011) con [rows] filas y [cols] columnas, como Word: estilo "Tabla con
     * cuadrícula", columnas iguales que ocupan el ancho del texto y el cursor en la primera celda.
     * En medio de un párrafo, lo parte; detrás de la tabla siempre queda un párrafo.
     */
    fun insertTable(rows: Int, cols: Int): Boolean {
        if (readOnly || paragraphs.isEmpty() || rows !in 1..63 || cols !in 1..63) return false
        val styleId = withDefinitions { it.ensureTableGrid() }
        val s = selection
        if (!s.isCollapsed) deleteSelection()
        val pos = selection.focus
        val p = element(pos.paragraph)
        val w = ns(p)
        val container = p.parent ?: return false
        val index = container.indexOf(p)
        val colWidth = availableWidth(p) / cols
        var firstCell: XmlElement? = null
        val ok = editIn(container, index, index) {
            val tbl = XmlElement("${w}tbl")
            val tblPr = XmlElement("${w}tblPr")
            styleId?.let { tblPr.addChild(OoxmlEdit.element("${w}tblStyle", "${w}val" to it)) }
            tblPr.addChild(OoxmlEdit.element("${w}tblW", "${w}w" to "0", "${w}type" to "auto"))
            tblPr.addChild(
                OoxmlEdit.element(
                    "${w}tblLook", "${w}val" to "04A0", "${w}firstRow" to "1", "${w}lastRow" to "0",
                    "${w}firstColumn" to "1", "${w}lastColumn" to "0", "${w}noHBand" to "0", "${w}noVBand" to "1",
                ),
            )
            tbl.addChild(tblPr)
            tbl.addChild(XmlElement("${w}tblGrid").apply { repeat(cols) { addChild(OoxmlEdit.element("${w}gridCol", "${w}w" to colWidth.toString())) } })
            repeat(rows) {
                val tr = XmlElement("${w}tr")
                repeat(cols) { tr.addChild(newCell(w, colWidth)) }
                tbl.addChild(tr)
            }
            firstCell = tbl.childElements.first { it.localName == "tr" }.childElements.first { it.localName == "tc" }
            val length = view.scan(p).length
            when {
                pos.offset == 0 -> OoxmlEdit.insertBefore(p, tbl)
                pos.offset >= length -> {
                    OoxmlEdit.insertAfter(p, tbl)
                    val next = container.childElements.getOrNull(container.childElements.indexOf(tbl) + 1)
                    if (next == null || next.localName != "p") OoxmlEdit.insertAfter(tbl, emptyParagraphLike(w, p))
                }
                else -> {
                    splitRaw(RawPos(p, pos.offset, pos.paragraph))
                    OoxmlEdit.insertBefore(p, tbl)
                }
            }
            s
        }
        if (ok) firstCell?.childElements?.firstOrNull { it.localName == "p" }?.let { focusOn(it) }
        return ok
    }

    /** Fila del cursor y, para editarla, la tabla y su posición dentro de su contenedor. */
    private fun focusRowAndTable(): Triple<XmlElement, XmlElement, XmlElement>? {
        val tc = focusCell() ?: return null
        val tr = tc.parent?.takeIf { it.localName == "tr" } ?: return null
        val tbl = ancestor(tr, "tbl") ?: return null
        return Triple(tc, tr, tbl)
    }

    private fun editTable(tbl: XmlElement, block: () -> Unit): Boolean {
        val c = tbl.parent ?: return false
        val i = c.indexOf(tbl)
        val s = selection
        return editIn(c, i, i) { block(); s }
    }

    /** Columna de la rejilla en que empieza [tc] (sumando los w:gridSpan de las anteriores). */
    private fun gridColumn(tc: XmlElement): Int {
        val tr = tc.parent ?: return 0
        var col = attr(child(child(tr, "trPr") ?: tr, "gridBefore"), "val")?.toIntOrNull() ?: 0
        for (c in tr.childElements) {
            if (c === tc) return col
            if (c.localName == "tc") col += span(c)
        }
        return col
    }

    private fun span(tc: XmlElement): Int = attr(child(child(tc, "tcPr") ?: tc, "gridSpan"), "val")?.toIntOrNull() ?: 1

    /** Celda de la fila [tr] que cubre la columna [col] de la rejilla, o null. */
    private fun cellAt(tr: XmlElement, col: Int): XmlElement? {
        var c0 = attr(child(child(tr, "trPr") ?: tr, "gridBefore"), "val")?.toIntOrNull() ?: 0
        for (tc in tr.childElements.filter { it.localName == "tc" }) {
            val n = span(tc)
            if (col in c0 until c0 + n) return tc
            c0 += n
        }
        return null
    }

    /** Insertar fila encima o debajo de la del cursor, con las mismas celdas vacías, como Word. */
    fun insertRow(below: Boolean): Boolean {
        val (tc, tr, tbl) = focusRowAndTable() ?: return false
        val col = gridColumn(tc)
        val w = ns(tr)
        val copy = XmlElement(tr.name, tr.attributes.filter { it.localName !in setOf("paraId", "textId", "rsidR", "rsidTr") })
        child(tr, "tblPrEx")?.let { copy.addChild(it.deepCopy()) }
        child(tr, "trPr")?.let { copy.addChild(it.deepCopy()) }
        for (cell in tr.childElements.filter { it.localName == "tc" }) {
            val width = attr(child(child(cell, "tcPr") ?: cell, "tcW"), "w")?.toIntOrNull() ?: 0
            val n = newCell(w, width, cell)
            if (span(cell) > 1) child(n, "tcPr")?.let { OoxmlEdit.setOrdered(it, OoxmlEdit.element("${w}gridSpan", "${w}val" to span(cell).toString()), OoxmlEdit.TCPR_ORDER) }
            copy.addChild(n)
        }
        val ok = editTable(tbl) { if (below) OoxmlEdit.insertAfter(tr, copy) else OoxmlEdit.insertBefore(tr, copy) }
        if (ok) cellAt(copy, col)?.childElements?.firstOrNull { it.localName == "p" }?.let { focusOn(it) }
        return ok
    }

    /** Insertar columna a la izquierda o a la derecha de la del cursor, del mismo ancho, en todas las filas. */
    fun insertColumn(right: Boolean): Boolean {
        val (tc, tr, tbl) = focusRowAndTable() ?: return false
        val w = ns(tbl)
        val col = gridColumn(tc) + if (right) span(tc) - 1 else 0
        val grid = child(tbl, "tblGrid") ?: return false
        val gridCols = grid.childElements.filter { it.localName == "gridCol" }
        val width = attr(gridCols.getOrNull(col), "w")?.toIntOrNull()
            ?: attr(child(child(tc, "tcPr") ?: tc, "tcW"), "w")?.toIntOrNull() ?: 1000
        var target: XmlElement? = null
        val ok = editTable(tbl) {
            val gc = OoxmlEdit.element("${w}gridCol", "${w}w" to width.toString())
            gridCols.getOrNull(col)?.let { if (right) OoxmlEdit.insertAfter(it, gc) else OoxmlEdit.insertBefore(it, gc) } ?: grid.addChild(gc)
            for (row in tbl.childElements.filter { it.localName == "tr" }) {
                val ref = cellAt(row, col)
                val n = newCell(w, width, ref)
                when {
                    ref == null -> row.addChild(n)
                    right -> OoxmlEdit.insertAfter(ref, n)
                    else -> OoxmlEdit.insertBefore(ref, n)
                }
                if (row === tr) target = n
            }
        }
        if (ok) target?.childElements?.firstOrNull { it.localName == "p" }?.let { focusOn(it) }
        return ok
    }

    /** Eliminar las filas seleccionadas; si no queda ninguna, se elimina la tabla. */
    fun deleteRows(): Boolean {
        val (_, tr, tbl) = focusRowAndTable() ?: return false
        val s = selection
        val rows = (s.start.paragraph..s.end.paragraph).mapNotNull { i ->
            ancestor(element(i), "tr")?.takeIf { ancestor(it, "tbl") === tbl }
        }.distinct().ifEmpty { listOf(tr) }
        val all = tbl.childElements.filter { it.localName == "tr" }
        if (rows.size >= all.size) return deleteTable()
        val after = all.firstOrNull { it !in rows && all.indexOf(it) > all.indexOf(rows.last()) } ?: all.last { it !in rows }
        val col = focusCell()?.let { gridColumn(it) } ?: 0
        val ok = editTable(tbl) { rows.forEach { tbl.removeChild(it) } }
        if (ok) (cellAt(after, col) ?: after.childElements.firstOrNull { it.localName == "tc" })?.childElements?.firstOrNull { it.localName == "p" }?.let { focusOn(it) }
        return ok
    }

    /** Eliminar la columna del cursor; una celda combinada que la cruza solo pierde esa columna. */
    fun deleteColumn(): Boolean {
        val (tc, tr, tbl) = focusRowAndTable() ?: return false
        val col = gridColumn(tc)
        val grid = child(tbl, "tblGrid")
        val gridCols = grid?.childElements?.filter { it.localName == "gridCol" }.orEmpty()
        if (gridCols.size <= 1) return deleteTable()
        val w = ns(tbl)
        val ok = editTable(tbl) {
            gridCols.getOrNull(col)?.let { grid?.removeChild(it) }
            for (row in tbl.childElements.filter { it.localName == "tr" }) {
                val cell = cellAt(row, col) ?: continue
                val n = span(cell)
                if (n > 1) {
                    val tcPr = child(cell, "tcPr")!!
                    if (n == 2) OoxmlEdit.removeChild(tcPr, "gridSpan") else child(tcPr, "gridSpan")!!.setAttribute("${w}val", (n - 1).toString())
                    gridCols.getOrNull(col)?.let { gc ->
                        val tcW = child(tcPr, "tcW")
                        val cw = attr(tcW, "w")?.toIntOrNull()
                        val gw = attr(gc, "w")?.toIntOrNull()
                        if (cw != null && gw != null && attr(tcW, "type") == "dxa") tcW!!.setAttribute("${w}w", (cw - gw).coerceAtLeast(0).toString())
                    }
                } else {
                    row.removeChild(cell)
                }
            }
            // Una fila sin celdas no es válida: se quita.
            for (row in tbl.childElements.filter { it.localName == "tr" }) if (row.childElements.none { it.localName == "tc" }) tbl.removeChild(row)
        }
        if (ok) {
            val target = (cellAt(tr, col) ?: cellAt(tr, col - 1)) ?: tbl.childElements.firstOrNull { it.localName == "tr" }?.childElements?.firstOrNull { it.localName == "tc" }
            target?.childElements?.firstOrNull { it.localName == "p" }?.let { focusOn(it) }
        }
        return ok
    }

    /** Eliminar la tabla del cursor; el cursor pasa al párrafo que la sigue. */
    fun deleteTable(): Boolean = focusRowAndTable()?.let { deleteTable(it.third) } ?: false

    private fun deleteTable(tbl: XmlElement): Boolean {
        val c = tbl.parent ?: return false
        val i = c.indexOf(tbl)
        val w = ns(tbl)
        var next: XmlElement? = null
        val ok = editIn(c, i, i) {
            val siblings = c.childElements
            next = siblings.getOrNull(siblings.indexOf(tbl) + 1)?.takeIf { it.localName == "p" }
            c.removeChild(tbl)
            // Una celda tiene que terminar en un párrafo.
            if (c.localName == "tc" && c.childElements.lastOrNull()?.localName != "p") {
                next = XmlElement("${w}p").also { c.addChild(it) }
            }
            selection
        }
        if (ok) next?.let { focusOn(it) }
        return ok
    }

    /**
     * Tab dentro de una tabla, como Word: selecciona la celda siguiente (Mayús+Tab, la anterior);
     * en la última celda añade una fila debajo.
     */
    private fun tableTab(shift: Boolean): Boolean {
        val (tc, tr, tbl) = focusRowAndTable() ?: return false
        val cells = tbl.childElements.filter { it.localName == "tr" }.flatMap { r -> r.childElements.filter { it.localName == "tc" } }
        val k = cells.indexOf(tc)
        val target = cells.getOrNull(if (shift) k - 1 else k + 1)
        if (target == null) {
            if (shift) return true
            lastTyping = false
            if (!insertRow(below = true)) return false
            // Como Word: el cursor va a la primera celda de la fila nueva.
            tbl.childElements.getOrNull(tbl.childElements.indexOf(tr) + 1)?.childElements
                ?.firstOrNull { it.localName == "tc" }?.childElements?.firstOrNull { it.localName == "p" }?.let { focusOn(it) }
            return true
        }
        val ps = target.childElements.filter { it.localName == "p" }
        if (ps.isNotEmpty()) focusOn(ps.first(), ps.last())
        lastTyping = false
        revision++
        return true
    }

    // ------------------------------------------------------------ Tablas: celdas, bordes, tamaño (Fase 6)

    private fun rowsOf(tbl: XmlElement): List<XmlElement> = tbl.childElements.filter { it.localName == "tr" }

    private fun cellsOf(tr: XmlElement): List<XmlElement> = tr.childElements.filter { it.localName == "tc" }

    private fun tcPrOf(tc: XmlElement): XmlElement = child(tc, "tcPr") ?: XmlElement("${ns(tc)}tcPr").also { tc.addChild(it, 0) }

    private fun trPrOf(tr: XmlElement): XmlElement = child(tr, "trPr") ?: XmlElement("${ns(tr)}trPr").also { tr.addChild(it, if (child(tr, "tblPrEx") != null) 1 else 0) }

    private fun tblPrOf(tbl: XmlElement): XmlElement = child(tbl, "tblPr") ?: XmlElement("${ns(tbl)}tblPr").also { tbl.addChild(it, 0) }

    private fun vMergeOf(tc: XmlElement): String? = child(child(tc, "tcPr") ?: tc, "vMerge")?.let { attr(it, "val") ?: "continue" }

    /** Anchos de las columnas de la rejilla (w:gridCol), en twips. */
    private fun gridWidths(tbl: XmlElement): MutableList<Int> =
        child(tbl, "tblGrid")?.childElements?.filter { it.localName == "gridCol" }?.map { attr(it, "w")?.toIntOrNull() ?: 0 }.orEmpty().toMutableList()

    /** Escribe la rejilla y el ancho (w:tcW) de cada celda según las columnas que ocupa. */
    private fun writeGrid(tbl: XmlElement, widths: List<Int>) {
        val w = ns(tbl)
        val grid = child(tbl, "tblGrid") ?: XmlElement("${w}tblGrid").also { g ->
            child(tbl, "tblPr")?.let { OoxmlEdit.insertAfter(it, g) } ?: tbl.addChild(g, 0)
        }
        grid.childElements.filter { it.localName == "gridCol" }.forEach { grid.removeChild(it) }
        widths.reversed().forEach { grid.addChild(OoxmlEdit.element("${w}gridCol", "${w}w" to it.toString()), 0) }
        for (tr in rowsOf(tbl)) for (tc in cellsOf(tr)) {
            val s = gridColumn(tc)
            val width = (s until s + span(tc)).sumOf { widths.getOrElse(it) { 0 } }
            OoxmlEdit.setOrdered(tcPrOf(tc), OoxmlEdit.element("${w}tcW", "${w}w" to width.toString(), "${w}type" to "dxa"), OoxmlEdit.TCPR_ORDER)
        }
    }

    /** Celda de [tbl] (de sus filas directas) que contiene [e], aunque [e] esté en una tabla anidada. */
    private fun cellIn(e: XmlElement, tbl: XmlElement): XmlElement? {
        var x = e.parent
        while (x != null) {
            if (x.localName == "tc" && x.parent?.parent === tbl) return x
            x = x.parent
        }
        return null
    }

    /** Celdas seleccionadas: el rectángulo de filas [r0]..[r1] y columnas de la rejilla [c0]..[c1]. */
    private inner class CellRange(val tbl: XmlElement, val rows: List<XmlElement>, val r0: Int, val r1: Int, val c0: Int, val c1: Int) {
        fun inRange(tc: XmlElement): Boolean {
            val s = gridColumn(tc)
            return s <= c1 && s + span(tc) - 1 >= c0
        }

        fun cells(): List<XmlElement> = (r0..r1).flatMap { r -> cellsOf(rows[r]).filter(::inRange) }
    }

    /** Tabla más interna en la que están [a] y [b], cada uno en una de sus celdas. */
    private fun commonTable(a: XmlElement, b: XmlElement): XmlElement? {
        var x = b.parent
        while (x != null) {
            if (x.localName == "tbl" && cellIn(a, x) != null && cellIn(b, x) != null) return x
            x = x.parent
        }
        return null
    }

    /** Rectángulo de celdas entre [ca] y [cb] de [tbl], ampliado a las combinadas que cruzan sus bordes. */
    private fun rangeOf(tbl: XmlElement, ca: XmlElement, cb: XmlElement): CellRange? {
        val rows = rowsOf(tbl)
        val ra = rows.indexOf(ca.parent)
        val rb = rows.indexOf(cb.parent)
        if (ra < 0 || rb < 0) return null
        val r0 = minOf(ra, rb)
        val r1 = maxOf(ra, rb)
        var c0 = minOf(gridColumn(ca), gridColumn(cb))
        var c1 = maxOf(gridColumn(ca) + span(ca) - 1, gridColumn(cb) + span(cb) - 1)
        // Como en Word, la selección se amplía a las celdas combinadas que cruzan sus bordes.
        var changed = true
        while (changed) {
            changed = false
            for (r in r0..r1) for (c in cellsOf(rows[r])) {
                val st = gridColumn(c)
                val e = st + span(c) - 1
                if (e >= c0 && st <= c1) {
                    if (st < c0) { c0 = st; changed = true }
                    if (e > c1) { c1 = e; changed = true }
                }
            }
        }
        return CellRange(tbl, rows, r0, r1, c0, c1)
    }

    /**
     * Selección de celdas (RF-011): si los extremos de [s] están en celdas distintas de una misma
     * tabla, como en Word se seleccionan celdas enteras en rectángulo, no el texto seguido.
     */
    private fun cellSelection(s: Selection): CellRange? {
        if (s.isCollapsed) return null
        val a = paragraphs.getOrNull(s.anchor.paragraph)?.source?.element ?: return null
        val b = paragraphs.getOrNull(s.focus.paragraph)?.source?.element ?: return null
        val tbl = commonTable(a, b) ?: return null
        val ca = cellIn(a, tbl) ?: return null
        val cb = cellIn(b, tbl) ?: return null
        if (ca === cb) return null
        return rangeOf(tbl, ca, cb)
    }

    /** Párrafos de las celdas seleccionadas, si la selección es de celdas (para dibujarlas enteras). */
    fun selectedCellParagraphs(): Set<Int>? = cellSelection(selection)?.cells()?.flatMap { paragraphsIn(it) }?.toSet()

    private fun selectedCells(): CellRange? {
        cellSelection(selection)?.let { return it }
        val (tc, _, tbl) = focusRowAndTable() ?: return null
        return rangeOf(tbl, tc, tc)
    }

    /** Tramos seleccionados (párrafo, desde, hasta); en una selección de celdas, sus párrafos enteros. */
    private fun segments(s: Selection): List<Triple<Int, Int, Int>> {
        cellSelection(s)?.let { r -> return r.cells().flatMap { paragraphsIn(it) }.sorted().map { Triple(it, 0, paragraphLength(it)) } }
        return (s.start.paragraph..s.end.paragraph).map { i ->
            Triple(i, if (i == s.start.paragraph) s.start.offset else 0, if (i == s.end.paragraph) s.end.offset else paragraphLength(i))
        }
    }

    private fun selectedIndices(s: Selection = selection): List<Int> = segments(s).map { it.first }

    /** Vacía las celdas de una selección de celdas (Supr, Retroceso o escribir encima), como Word. */
    private fun clearCells(r: CellRange): RawPos {
        var first: XmlElement? = null
        var firstIndex = 0
        for (tc in r.cells()) {
            val kids = tc.childElements.filter { it.localName != "tcPr" }
            val keep = kids.firstOrNull { it.localName == "p" }
            if (first == null && keep != null) {
                val removedBefore = kids.takeWhile { it !== keep }.sumOf { paragraphsIn(it).size }
                firstIndex = paragraphs.indexOfFirst { it.source!!.element === keep } - removedBefore
            }
            for (k in kids) if (k !== keep) tc.removeChild(k)
            val p = keep ?: XmlElement("${ns(tc)}p").also { tc.addChild(it) }
            deleteInParagraph(p, 0, view.scan(p).length)
            if (first == null) first = p
        }
        return RawPos(first!!, 0, firstIndex)
    }

    /** Celda, fila y tabla (las más internas) del párrafo [i]. */
    private fun cellOfParagraph(i: Int): Triple<XmlElement, XmlElement, XmlElement>? {
        val p = paragraphs.getOrNull(i)?.source?.element ?: return null
        val tc = ancestor(p, "tc") ?: return null
        val tr = tc.parent?.takeIf { it.localName == "tr" } ?: return null
        val tbl = tr.parent?.takeIf { it.localName == "tbl" } ?: return null
        return Triple(tc, tr, tbl)
    }

    private fun cellStart(tc: XmlElement) = DocPos(paragraphsIn(tc).first(), 0)

    private fun cellEnd(tc: XmlElement) = paragraphsIn(tc).last().let { DocPos(it, paragraphLength(it)) }

    /** Primer párrafo de la tabla (la más interna) del párrafo [paragraph]: la reconoce en la maquetación. */
    fun tableKeyOf(paragraph: Int): Int? = cellOfParagraph(paragraph)?.third?.let { paragraphsIn(it).firstOrNull() }

    /** La de la tabla del cursor. */
    fun focusTableKey(): Int? = tableKeyOf(selection.focus.paragraph)

    /** Toda la tabla del párrafo [paragraph] (icono de la esquina de la tabla, RF-011). */
    fun tableSelection(paragraph: Int): Selection? {
        val (_, _, tbl) = cellOfParagraph(paragraph) ?: return null
        val cells = rowsOf(tbl).flatMap { cellsOf(it) }
        val all = Selection(cellStart(cells.first()), cellEnd(cells.last()))
        oneCellTable = if (cells.size == 1) Triple(revision, all, tbl) else null
        return all
    }

    /**
     * Última tabla de una sola celda elegida por su icono: en ella, la tabla entera y todo el texto de
     * la celda son la misma selección.
     */
    private var oneCellTable: Triple<Int, Selection, XmlElement>? = null

    /** La tabla que [s] selecciona entera, o null. */
    private fun wholeTable(s: Selection): XmlElement? {
        oneCellTable?.let { (rev, all, tbl) -> if (rev == revision && all == s && !s.isCollapsed) return tbl }
        val r = cellSelection(s) ?: return null
        return r.tbl.takeIf { r.cells().size == r.rows.sumOf { cellsOf(it).size } }
    }

    /** Filas enteras desde la del párrafo [from] hasta la de [to] (selector de fila, RF-011). */
    fun rowSelection(from: Int, to: Int = from): Selection? {
        val (_, trA, tbl) = cellOfParagraph(from) ?: return null
        val trB = cellOfParagraph(to)?.takeIf { it.third === tbl }?.second ?: trA
        val rows = rowsOf(tbl)
        val ra = rows.indexOf(trA)
        val rb = rows.indexOf(trB)
        val a = cellsOf(rows[ra])
        val b = cellsOf(rows[rb])
        return if (rb >= ra) Selection(cellStart(a.first()), cellEnd(b.last())) else Selection(cellEnd(a.last()), cellStart(b.first()))
    }

    /** Columnas enteras desde la del párrafo [from] hasta la de [to] (selector de columna, RF-011). */
    fun columnSelection(from: Int, to: Int = from): Selection? {
        val (tcA, _, tbl) = cellOfParagraph(from) ?: return null
        val tcB = cellOfParagraph(to)?.takeIf { it.third === tbl }?.first ?: tcA
        val rows = rowsOf(tbl)
        val top = cellAt(rows.first(), gridColumn(tcA)) ?: cellsOf(rows.first()).last()
        val bottom = cellAt(rows.last(), gridColumn(tcB)) ?: cellsOf(rows.last()).last()
        return Selection(cellStart(top), cellEnd(bottom))
    }

    /**
     * Flecha arriba o abajo dentro de una tabla (RF-011): si el cursor iba a salir de la celda
     * del párrafo [from] hacia [to], devuelve el párrafo de la celda de abajo (el primero) o de
     * arriba (el último) en la misma columna; fuera de la tabla, el párrafo de antes o de después.
     */
    fun verticalCellTarget(from: Int, to: Int, down: Boolean): Int? {
        val (tc, tr, tbl) = cellOfParagraph(from) ?: return null
        val toEl = paragraphs.getOrNull(to)?.source?.element ?: return null
        if (to == from || isInside(toEl, tc)) return null
        val rows = rowsOf(tbl)
        val col = gridColumn(tc)
        val r = if (down) rows.indexOf(tr) + verticalExtent(tc, tr, tbl) else rows.indexOf(tr) - 1
        val inTable = paragraphsIn(tbl)
        if (r < 0) return (inTable.first() - 1).takeIf { it >= 0 }
        if (r >= rows.size) return (inTable.last() + 1).takeIf { it < paragraphs.size }
        var k = r
        var target = cellAt(rows[k], col) ?: cellsOf(rows[k]).lastOrNull() ?: return null
        // Al subir a una celda combinada verticalmente, se va a su principio.
        while (!down && vMergeOf(target) == "continue" && k > 0) {
            k--
            target = cellAt(rows[k], gridColumn(target)) ?: break
        }
        val ps = paragraphsIn(target)
        return if (down) ps.first() else ps.last()
    }

    private fun isEmptyCell(tc: XmlElement): Boolean =
        tc.childElements.filter { it.localName != "tcPr" }.all { it.localName == "p" && view.scan(it).length == 0 }

    /** Pasa el contenido de [from] al final de [to], como Word al combinar (las celdas vacías no aportan nada). */
    private fun moveContent(from: XmlElement, to: XmlElement) {
        if (isEmptyCell(from)) return
        if (isEmptyCell(to)) to.childElements.filter { it.localName != "tcPr" }.forEach { to.removeChild(it) }
        from.childElements.filter { it.localName != "tcPr" }.forEach { from.removeChild(it); to.addChild(it) }
        from.addChild(XmlElement("${ns(from)}p"))
    }

    private fun focusCellStart(tc: XmlElement?) {
        tc?.childElements?.firstOrNull { it.localName == "p" }?.let { focusOn(it) }
    }

    /** Hay más de una celda seleccionada (para activar "Combinar celdas"). */
    fun canMergeCells(): Boolean = selectedCells()?.let { it.cells().size > 1 } == true

    /**
     * Combinar celdas (RF-011, DOCX-005), como Word: en cada fila, una celda con w:gridSpan; si hay
     * varias filas, combinación vertical con w:vMerge. El texto de todas pasa a la primera.
     */
    fun mergeCells(): Boolean {
        val range = selectedCells() ?: return false
        if (range.cells().size < 2) return false
        val w = ns(range.tbl)
        val widths = gridWidths(range.tbl)
        val n = range.c1 - range.c0 + 1
        val total = (range.c0..range.c1).sumOf { widths.getOrElse(it) { 0 } }
        var target: XmlElement? = null
        val ok = editTable(range.tbl) {
            val firsts = ArrayList<XmlElement>()
            for (r in range.r0..range.r1) {
                val row = range.rows[r]
                val inRow = cellsOf(row).filter(range::inRange)
                val first = inRow.firstOrNull() ?: continue
                for (other in inRow.drop(1)) {
                    moveContent(other, first)
                    row.removeChild(other)
                }
                val tcPr = tcPrOf(first)
                OoxmlEdit.setOrdered(tcPr, OoxmlEdit.element("${w}tcW", "${w}w" to total.toString(), "${w}type" to "dxa"), OoxmlEdit.TCPR_ORDER)
                if (n > 1) OoxmlEdit.setOrdered(tcPr, OoxmlEdit.element("${w}gridSpan", "${w}val" to n.toString()), OoxmlEdit.TCPR_ORDER)
                else OoxmlEdit.removeChild(tcPr, "gridSpan")
                firsts += first
            }
            if (firsts.size > 1) {
                val top = firsts.first()
                OoxmlEdit.setOrdered(tcPrOf(top), OoxmlEdit.element("${w}vMerge", "${w}val" to "restart"), OoxmlEdit.TCPR_ORDER)
                for (c in firsts.drop(1)) {
                    moveContent(c, top)
                    OoxmlEdit.setOrdered(tcPrOf(c), XmlElement("${w}vMerge"), OoxmlEdit.TCPR_ORDER)
                }
            }
            target = firsts.firstOrNull()
        }
        if (ok) focusCellStart(target)
        return ok
    }

    /** Valores que propone "Dividir celdas": columnas y filas de la celda combinada, o 2 × 1 como Word. */
    fun splitCellsDefaults(): Pair<Int, Int> {
        val (tc, tr, tbl) = focusRowAndTable() ?: return 2 to 1
        val rows = verticalExtent(tc, tr, tbl)
        val n = span(tc)
        return if (n > 1 || rows > 1) n to rows else 2 to 1
    }

    /** Filas que ocupa [tc] si empieza una combinación vertical (1 si no). */
    private fun verticalExtent(tc: XmlElement, tr: XmlElement, tbl: XmlElement): Int {
        if (vMergeOf(tc) != "restart") return 1
        val rows = rowsOf(tbl)
        val col = gridColumn(tc)
        var last = rows.indexOf(tr)
        while (last + 1 < rows.size) {
            val c = cellAt(rows[last + 1], col) ?: break
            if (gridColumn(c) != col || vMergeOf(c) != "continue") break
            last++
        }
        return last - rows.indexOf(tr) + 1
    }

    /**
     * Dividir la celda del cursor en [cols] columnas y [rows] filas (RF-011), como Word. Una celda
     * combinada verticalmente solo se puede dividir en sus mismas filas (se separa) o en una.
     */
    fun splitCells(cols: Int, rows: Int): Boolean {
        val (tc, tr, tbl) = focusRowAndTable() ?: return false
        if (cols !in 1..63 || rows !in 1..63 || (cols == 1 && rows == 1 && span(tc) == 1 && vMergeOf(tc) == null)) return false
        val k = verticalExtent(tc, tr, tbl)
        if (k > 1 && rows != 1 && rows != k) return false
        if (k == 1 && vMergeOf(tc) == "continue") return false
        val w = ns(tbl)
        val allRows = rowsOf(tbl)
        val r = allRows.indexOf(tr)
        val start = gridColumn(tc)
        val n = span(tc)
        val old = gridWidths(tbl)
        while (old.size < start + n) old += 0
        val x0 = old.take(start).sum()
        val width = old.subList(start, start + n).sum()
        // Bordes de columna nuevos: los de las piezas, además de los que ya hay.
        val oldBounds = old.runningFold(0) { a, b -> a + b }
        val pieceBounds = (0..cols).map { x0 + width * it / cols }
        val bounds = (oldBounds + pieceBounds).distinct().sorted()
        val newWidths = bounds.zipWithNext { a, b -> b - a }
        fun spanOf(a: Int, b: Int) = bounds.count { it > a && it <= b }.coerceAtLeast(1)
        val oldCells = (r until r + k).map { allRows[it] to cellAt(allRows[it], start)!! }
        var target: XmlElement? = null
        val ok = editTable(tbl) {
            // Las demás celdas conservan su sitio: se recalcula cuántas columnas nuevas ocupan.
            val spans = HashMap<XmlElement, Int>()
            for (row in allRows) for (c in cellsOf(row)) {
                val s = gridColumn(c)
                spans[c] = spanOf(oldBounds[s], oldBounds[(s + span(c)).coerceAtMost(oldBounds.size - 1)])
            }
            for (row in allRows) {
                val trPr = child(row, "trPr")
                for (name in listOf("gridBefore", "gridAfter")) {
                    val e = trPr?.let { child(it, name) } ?: continue
                    val m = attr(e, "val")?.toIntOrNull() ?: continue
                    val (a, b) = if (name == "gridBefore") 0 to m else (old.size - m) to old.size
                    e.setAttribute("${w}val", spanOf(oldBounds[a], oldBounds[b.coerceAtMost(oldBounds.size - 1)]).toString())
                }
            }
            for ((c, sp) in spans) {
                val tcPr = tcPrOf(c)
                if (sp > 1) OoxmlEdit.setOrdered(tcPr, OoxmlEdit.element("${w}gridSpan", "${w}val" to sp.toString()), OoxmlEdit.TCPR_ORDER)
                else OoxmlEdit.removeChild(tcPr, "gridSpan")
            }
            // Cada celda dividida se sustituye por sus piezas.
            val piecesByRow = ArrayList<List<XmlElement>>()
            for ((_, cell) in oldCells) {
                val pieces = arrayListOf(cell)
                val sp0 = spanOf(pieceBounds[0], pieceBounds[1])
                if (sp0 > 1) OoxmlEdit.setOrdered(tcPrOf(cell), OoxmlEdit.element("${w}gridSpan", "${w}val" to sp0.toString()), OoxmlEdit.TCPR_ORDER)
                else OoxmlEdit.removeChild(tcPrOf(cell), "gridSpan")
                for (j in 1 until cols) {
                    val piece = newCell(w, 0, cell)
                    val sp = spanOf(pieceBounds[j], pieceBounds[j + 1])
                    if (sp > 1) OoxmlEdit.setOrdered(tcPrOf(piece), OoxmlEdit.element("${w}gridSpan", "${w}val" to sp.toString()), OoxmlEdit.TCPR_ORDER)
                    child(child(cell, "tcPr") ?: cell, "vMerge")?.let { OoxmlEdit.setOrdered(tcPrOf(piece), it.deepCopy(), OoxmlEdit.TCPR_ORDER) }
                    OoxmlEdit.insertAfter(pieces.last(), piece)
                    pieces += piece
                }
                piecesByRow += pieces
            }
            // Una celda combinada verticalmente dividida en sus filas se separa.
            if (k > 1 && rows == k) piecesByRow.flatten().forEach { OoxmlEdit.removeChild(tcPrOf(it), "vMerge") }
            if (k == 1 && rows > 1) {
                // Filas nuevas debajo: las piezas, vacías; el resto de celdas se combinan hacia abajo.
                val pieces = piecesByRow.first()
                for (c in cellsOf(tr)) if (c !in pieces && vMergeOf(c) == null) {
                    OoxmlEdit.setOrdered(tcPrOf(c), OoxmlEdit.element("${w}vMerge", "${w}val" to "restart"), OoxmlEdit.TCPR_ORDER)
                }
                var prevRow = tr
                repeat(rows - 1) {
                    val copy = XmlElement(tr.name, tr.attributes.filter { it.localName !in setOf("paraId", "textId", "rsidR", "rsidTr") })
                    child(tr, "tblPrEx")?.let { copy.addChild(it.deepCopy()) }
                    child(tr, "trPr")?.let { copy.addChild(it.deepCopy()) }
                    for (c in cellsOf(tr)) {
                        val nc = newCell(w, 0, c)
                        if (span(c) > 1) OoxmlEdit.setOrdered(tcPrOf(nc), OoxmlEdit.element("${w}gridSpan", "${w}val" to span(c).toString()), OoxmlEdit.TCPR_ORDER)
                        if (c !in pieces) OoxmlEdit.setOrdered(tcPrOf(nc), XmlElement("${w}vMerge"), OoxmlEdit.TCPR_ORDER)
                        copy.addChild(nc)
                    }
                    OoxmlEdit.insertAfter(prevRow, copy)
                    prevRow = copy
                }
            }
            val firstPieces = piecesByRow.map { it.first() }
            writeGrid(tbl, newWidths)
            target = firstPieces.firstOrNull()
        }
        if (ok) focusCellStart(target)
        return ok
    }

    /** Alineación de las celdas seleccionadas (RF-011): vertical (w:vAlign) y horizontal (w:jc de sus párrafos). */
    fun setCellAlignment(vertical: String, horizontal: String): Boolean {
        val range = selectedCells() ?: return false
        val w = ns(range.tbl)
        val s = selection
        return editTable(range.tbl) {
            for (tc in range.cells()) {
                val tcPr = tcPrOf(tc)
                if (vertical == "top") OoxmlEdit.removeChild(tcPr, "vAlign")
                else OoxmlEdit.setOrdered(tcPr, OoxmlEdit.element("${w}vAlign", "${w}val" to vertical), OoxmlEdit.TCPR_ORDER)
                for (p in tc.childElements.filter { it.localName == "p" }) {
                    val pPr = OoxmlEdit.ensurePPr(p)
                    if (horizontal == "left") OoxmlEdit.removeChild(pPr, "jc")
                    else OoxmlEdit.setOrdered(pPr, OoxmlEdit.element("${w}jc", "${w}val" to horizontal), OoxmlEdit.PPR_ORDER)
                    if (pPr.childElements.isEmpty() && pPr.attributes.isEmpty()) p.removeChild(pPr)
                }
            }
        }.also { if (it) selection = s }
    }

    /** Alineación vertical y horizontal de la celda del cursor, para marcar la opción del menú. */
    fun cellAlignment(): Pair<String, String>? {
        val tc = focusCell() ?: return null
        val v = attr(child(child(tc, "tcPr") ?: tc, "vAlign"), "val") ?: "top"
        val p = paragraphs.getOrNull(selection.focus.paragraph)?.props?.alignment
        val h = when (p) {
            com.procesadortexto.shared.model.Alignment.CENTER -> "center"
            com.procesadortexto.shared.model.Alignment.RIGHT -> "right"
            else -> "left"
        }
        return v to h
    }

    /** Sombreado de las celdas seleccionadas (w:shd, RF-011); null = sin color. */
    fun setCellShading(hex: String?): Boolean {
        val range = selectedCells() ?: return false
        val w = ns(range.tbl)
        val s = selection
        return editTable(range.tbl) {
            for (tc in range.cells()) {
                val tcPr = tcPrOf(tc)
                if (hex == null) OoxmlEdit.removeChild(tcPr, "shd")
                else OoxmlEdit.setOrdered(tcPr, OoxmlEdit.element("${w}shd", "${w}val" to "clear", "${w}color" to "auto", "${w}fill" to hex), OoxmlEdit.TCPR_ORDER)
            }
        }.also { if (it) selection = s }
    }

    /** Color de relleno de la celda del cursor (RRGGBB), o null. */
    fun cellShading(): String? = focusCell()?.let { attr(child(child(it, "tcPr") ?: it, "shd"), "fill") }?.takeIf { it != "auto" }

    /** Pluma de bordes (Bordes > estilo, grosor y color): w:val, w:sz en octavos de punto y w:color. */
    data class BorderPen(val style: String = "single", val size: Int = 4, val color: String = "auto")

    enum class BorderTarget { ALL, NONE, OUTSIDE, INSIDE, INSIDE_H, INSIDE_V, TOP, BOTTOM, LEFT, RIGHT }

    private fun borderElement(w: String, side: String, pen: BorderPen?): XmlElement =
        if (pen == null) OoxmlEdit.element("$w$side", "${w}val" to "nil")
        else OoxmlEdit.element("$w$side", "${w}val" to pen.style, "${w}sz" to pen.size.toString(), "${w}space" to "0", "${w}color" to pen.color)

    private fun setCellBorder(tc: XmlElement, side: String, pen: BorderPen?) {
        val w = ns(tc)
        val tcPr = tcPrOf(tc)
        val borders = child(tcPr, "tcBorders") ?: XmlElement("${w}tcBorders").also { OoxmlEdit.setOrdered(tcPr, it, OoxmlEdit.TCPR_ORDER) }
        when (side) {
            "left" -> OoxmlEdit.removeChild(borders, "start")
            "right" -> OoxmlEdit.removeChild(borders, "end")
        }
        OoxmlEdit.setOrdered(borders, borderElement(w, side, pen), OoxmlEdit.BORDERS_ORDER)
    }

    /**
     * Bordes de las celdas seleccionadas (RF-011) con la pluma [pen], como Word: se escriben en
     * w:tcBorders de cada celda, y en la vecina el lado que toca, para que se vea igual en todas partes.
     */
    fun applyCellBorders(target: BorderTarget, pen: BorderPen): Boolean {
        val range = selectedCells() ?: return false
        val s = selection
        return editTable(range.tbl) {
            for (r in range.r0..range.r1) for (tc in cellsOf(range.rows[r]).filter(range::inRange)) {
                val c0 = gridColumn(tc)
                val c1 = c0 + span(tc) - 1
                val top = r == range.r0
                val bottom = r == range.r1
                val left = c0 <= range.c0
                val right = c1 >= range.c1
                val sides = when (target) {
                    BorderTarget.ALL, BorderTarget.NONE -> listOf("top", "bottom", "left", "right")
                    BorderTarget.OUTSIDE -> listOfNotNull("top".takeIf { top }, "bottom".takeIf { bottom }, "left".takeIf { left }, "right".takeIf { right })
                    BorderTarget.INSIDE -> listOfNotNull("top".takeIf { !top }, "bottom".takeIf { !bottom }, "left".takeIf { !left }, "right".takeIf { !right })
                    BorderTarget.INSIDE_H -> listOfNotNull("top".takeIf { !top }, "bottom".takeIf { !bottom })
                    BorderTarget.INSIDE_V -> listOfNotNull("left".takeIf { !left }, "right".takeIf { !right })
                    BorderTarget.TOP -> listOfNotNull("top".takeIf { top })
                    BorderTarget.BOTTOM -> listOfNotNull("bottom".takeIf { bottom })
                    BorderTarget.LEFT -> listOfNotNull("left".takeIf { left })
                    BorderTarget.RIGHT -> listOfNotNull("right".takeIf { right })
                }
                val p = if (target == BorderTarget.NONE) null else pen
                for (side in sides) {
                    setCellBorder(tc, side, p)
                    // La celda de al lado, fuera de la selección, comparte ese borde.
                    val neighbours = when (side) {
                        "top" -> if (top && r > 0) cellsOf(range.rows[r - 1]).filter { overlaps(it, c0, c1) } else emptyList()
                        "bottom" -> if (bottom && r + 1 < range.rows.size) cellsOf(range.rows[r + 1]).filter { overlaps(it, c0, c1) } else emptyList()
                        "left" -> if (left) listOfNotNull(cellsOf(range.rows[r]).firstOrNull { gridColumn(it) + span(it) == c0 }) else emptyList()
                        else -> if (right) listOfNotNull(cellsOf(range.rows[r]).firstOrNull { gridColumn(it) == c1 + 1 }) else emptyList()
                    }
                    val opposite = mapOf("top" to "bottom", "bottom" to "top", "left" to "right", "right" to "left").getValue(side)
                    neighbours.forEach { setCellBorder(it, opposite, p) }
                }
            }
        }.also { if (it) selection = s }
    }

    private fun overlaps(tc: XmlElement, c0: Int, c1: Int): Boolean {
        val s = gridColumn(tc)
        return s <= c1 && s + span(tc) - 1 >= c0
    }

    /**
     * Bordes de toda la tabla (RF-011): todos con la pluma [pen] o, con null, ninguno. Se escriben en
     * w:tblBorders y se quitan los de las celdas, para que la tabla quede uniforme.
     */
    fun applyTableBorders(pen: BorderPen?): Boolean {
        val (_, _, tbl) = focusRowAndTable() ?: return false
        val w = ns(tbl)
        val s = selection
        return editTable(tbl) {
            val borders = XmlElement("${w}tblBorders")
            for (side in listOf("top", "left", "bottom", "right", "insideH", "insideV")) borders.addChild(borderElement(w, side, pen))
            OoxmlEdit.setOrdered(tblPrOf(tbl), borders, OoxmlEdit.TBLPR_ORDER)
            for (tr in rowsOf(tbl)) for (tc in cellsOf(tr)) child(tc, "tcPr")?.let { OoxmlEdit.removeChild(it, "tcBorders") }
        }.also { if (it) selection = s }
    }

    private fun twipsOfCm(cm: Float): Int = kotlin.math.round(cm * 1440f / 2.54f).toInt()

    /** Ancho de la columna del cursor en cm (para proponerlo en el cuadro). */
    fun columnWidthCm(): Float? {
        val (tc, _, tbl) = focusRowAndTable() ?: return null
        val widths = gridWidths(tbl)
        val s = gridColumn(tc)
        return (s until s + span(tc)).sumOf { widths.getOrElse(it) { 0 } } * 2.54f / 1440f
    }

    /** Ancho de las columnas seleccionadas (RF-011): cada una pasa a medir [cm]; la tabla crece o mengua. */
    fun setColumnWidth(cm: Float): Boolean {
        val range = selectedCells() ?: return false
        val tw = twipsOfCm(cm)
        if (tw < 30) return false
        val widths = gridWidths(range.tbl)
        val n = range.c1 - range.c0 + 1
        // Una celda combinada que se selecciona sola reparte el ancho entre sus columnas.
        val single = range.cells().size == 1 && n > 1
        for (c in range.c0..range.c1) if (c < widths.size) widths[c] = if (single) tw / n + if (c == range.c1) tw % n else 0 else tw
        val s = selection
        return editTable(range.tbl) { writeGrid(range.tbl, widths) }.also { if (it) selection = s }
    }

    /** Alto de la fila del cursor en cm (w:trHeight), o null si es automático. */
    fun rowHeightCm(): Float? {
        val (_, tr, _) = focusRowAndTable() ?: return null
        return attr(child(child(tr, "trPr") ?: tr, "trHeight"), "val")?.toIntOrNull()?.let { it * 2.54f / 1440f }
    }

    /** Alto de las filas seleccionadas (RF-011): "al menos" [cm], como el cuadro de la cinta de Word; 0 = automático. */
    fun setRowHeight(cm: Float): Boolean {
        val range = selectedCells() ?: return false
        val w = ns(range.tbl)
        val tw = twipsOfCm(cm)
        val s = selection
        return editTable(range.tbl) {
            for (r in range.r0..range.r1) {
                val tr = range.rows[r]
                if (tw <= 0) {
                    child(tr, "trPr")?.let { trPr ->
                        OoxmlEdit.removeChild(trPr, "trHeight")
                        if (trPr.childElements.isEmpty()) tr.removeChild(trPr)
                    }
                } else {
                    OoxmlEdit.setOrdered(trPrOf(tr), OoxmlEdit.element("${w}trHeight", "${w}val" to tw.toString()), OoxmlEdit.TRPR_ORDER)
                }
            }
        }.also { if (it) selection = s }
    }

    /** Distribuir columnas (RF-011): las seleccionadas, o todas si solo está el cursor, pasan a medir lo mismo. */
    fun distributeColumns(): Boolean {
        val range = selectedCells() ?: return false
        val widths = gridWidths(range.tbl)
        if (widths.isEmpty()) return false
        val (a, b) = if (range.cells().size <= 1) 0 to widths.size - 1 else range.c0 to minOf(range.c1, widths.size - 1)
        val total = (a..b).sumOf { widths[it] }
        val n = b - a + 1
        for (c in a..b) widths[c] = total / n + if (c == b) total % n else 0
        val s = selection
        return editTable(range.tbl) { writeGrid(range.tbl, widths) }.also { if (it) selection = s }
    }

    /**
     * Ajustar al contenido (RF-011), como Autoajustar de Word: cada columna mide lo que su texto
     * necesita sin partirse, sin pasar del ancho disponible; si no cabe, se reparte sin bajar del
     * de la palabra más larga. La tabla queda con ancho automático (w:tblW auto, w:tblLayout autofit).
     */
    fun autofitContents(): Boolean {
        val (_, _, tbl) = focusRowAndTable() ?: return false
        val w = ns(tbl)
        val cols = gridWidths(tbl).size
        if (cols == 0) return false
        val tblPr = child(tbl, "tblPr")
        val mar = tblPr?.let { child(it, "tblCellMar") }
        val margins = listOf("left", "start", "right", "end").mapNotNull { side ->
            mar?.let { child(it, side) }?.let { attr(it, "w")?.toIntOrNull() }
        }.take(2).let { if (it.size == 2) it.sum() else 216 }
        val engine = LayoutEngine(fonts)
        val min = IntArray(cols)
        val max = IntArray(cols)
        for (tr in rowsOf(tbl)) for (tc in cellsOf(tr)) {
            if (span(tc) != 1) continue
            val c = gridColumn(tc)
            if (c >= cols) continue
            var lo = 0f
            var hi = 0f
            for (i in paragraphsIn(tc)) {
                val (a, b) = engine.paragraphWidths(model, paragraphs[i])
                lo = maxOf(lo, a)
                hi = maxOf(hi, b)
            }
            // [SUP-T1] Una columna vacía mide como un carácter (unos 0,2 cm) más los márgenes.
            min[c] = maxOf(min[c], (lo * 20).toInt() + margins, margins + 115)
            max[c] = maxOf(max[c], (hi * 20).toInt() + margins + 15, margins + 115)
        }
        val available = availableWidth(tbl)
        val sumMin = min.sum()
        val sumMax = max.sum()
        val widths = when {
            sumMax <= available -> max.toList()
            sumMin >= available -> min.toList()
            else -> (0 until cols).map { min[it] + ((max[it] - min[it]).toLong() * (available - sumMin) / (sumMax - sumMin)).toInt() }
        }
        val s = selection
        return editTable(tbl) {
            val pr = tblPrOf(tbl)
            OoxmlEdit.setOrdered(pr, OoxmlEdit.element("${w}tblW", "${w}w" to "0", "${w}type" to "auto"), OoxmlEdit.TBLPR_ORDER)
            OoxmlEdit.removeChild(pr, "tblLayout")
            writeGrid(tbl, widths)
        }.also { if (it) selection = s }
    }

    /** Alineación de la tabla en la página (w:jc de w:tblPr): "left", "center" o "right". */
    fun tableAlignment(): String? {
        val (_, _, tbl) = focusRowAndTable() ?: return null
        return when (attr(child(child(tbl, "tblPr") ?: tbl, "jc"), "val")) {
            "center" -> "center"
            "right", "end" -> "right"
            else -> "left"
        }
    }

    fun setTableAlignment(value: String): Boolean {
        val (_, _, tbl) = focusRowAndTable() ?: return false
        val w = ns(tbl)
        val s = selection
        return editTable(tbl) {
            val pr = tblPrOf(tbl)
            if (value == "left") OoxmlEdit.removeChild(pr, "jc")
            else OoxmlEdit.setOrdered(pr, OoxmlEdit.element("${w}jc", "${w}val" to value), OoxmlEdit.TBLPR_ORDER)
        }.also { if (it) selection = s }
    }

    /** Sangría de la tabla desde el margen izquierdo, en cm (w:tblInd). */
    fun tableIndentCm(): Float {
        val (_, _, tbl) = focusRowAndTable() ?: return 0f
        val ind = child(child(tbl, "tblPr") ?: tbl, "tblInd")
        return if (attr(ind, "type") == "pct") 0f else (attr(ind, "w")?.toIntOrNull() ?: 0) * 2.54f / 1440f
    }

    fun setTableIndent(cm: Float): Boolean {
        val (_, _, tbl) = focusRowAndTable() ?: return false
        val w = ns(tbl)
        val tw = twipsOfCm(cm)
        val s = selection
        return editTable(tbl) {
            val pr = tblPrOf(tbl)
            if (tw == 0) OoxmlEdit.removeChild(pr, "tblInd")
            else OoxmlEdit.setOrdered(pr, OoxmlEdit.element("${w}tblInd", "${w}w" to tw.toString(), "${w}type" to "dxa"), OoxmlEdit.TBLPR_ORDER)
        }.also { if (it) selection = s }
    }

    /** La fila del cursor es de encabezado (w:tblHeader). */
    fun isHeaderRow(): Boolean {
        val (_, tr, _) = focusRowAndTable() ?: return false
        return child(child(tr, "trPr") ?: return false, "tblHeader")?.let { attr(it, "val") ?: "true" }?.let { it in setOf("1", "true", "on") } == true
    }

    /**
     * Repetir filas de encabezado (RF-011): activa o quita w:tblHeader en las filas seleccionadas.
     * Como en Word, solo se repiten en cada página las que van seguidas desde la primera.
     */
    fun toggleHeaderRows(): Boolean {
        val range = selectedCells() ?: return false
        val w = ns(range.tbl)
        val on = !isHeaderRow()
        val s = selection
        return editTable(range.tbl) {
            for (r in range.r0..range.r1) {
                val tr = range.rows[r]
                if (on) {
                    OoxmlEdit.setOrdered(trPrOf(tr), XmlElement("${w}tblHeader"), OoxmlEdit.TRPR_ORDER)
                } else {
                    child(tr, "trPr")?.let { trPr ->
                        OoxmlEdit.removeChild(trPr, "tblHeader")
                        if (trPr.childElements.isEmpty()) tr.removeChild(trPr)
                    }
                }
            }
        }.also { if (it) selection = s }
    }

    // ------------------------------------------------------------ Buscar y reemplazar (RF-013)

    /** Coincidencias de [query] en el cuerpo y las tablas, en orden; [wholeWord] = solo palabras completas. */
    fun findAll(query: String, matchCase: Boolean = false, wholeWord: Boolean = false): List<Selection> {
        if (query.isEmpty()) return emptyList()
        val out = ArrayList<Selection>()
        for (i in paragraphs.indices) {
            val text = source(i).text
            var k = text.indexOf(query, 0, ignoreCase = !matchCase)
            while (k >= 0) {
                val end = k + query.length
                val ok = !wholeWord || ((k == 0 || !text[k - 1].isLetterOrDigit()) && (end >= text.length || !text[end].isLetterOrDigit()))
                if (ok) out += Selection(DocPos(i, k), DocPos(i, end))
                k = text.indexOf(query, k + 1, ignoreCase = !matchCase)
            }
        }
        return out
    }

    /** Siguiente (o anterior) coincidencia desde la selección, dando la vuelta al documento como Word. */
    fun findNext(query: String, matchCase: Boolean = false, wholeWord: Boolean = false, backward: Boolean = false): Selection? {
        val all = findAll(query, matchCase, wholeWord)
        if (all.isEmpty()) return null
        val s = selection
        val next = if (backward) all.lastOrNull { it.start < s.start } ?: all.last()
        else all.firstOrNull { it.start > s.start || (it.start == s.start && s.isCollapsed) } ?: all.first()
        select(next)
        return next
    }

    /**
     * Reemplazar (RF-013): si la selección es una coincidencia, la cambia por [replacement]
     * (con el formato de su primer carácter, como Word) y pasa a la siguiente.
     */
    fun replaceCurrent(query: String, replacement: String, matchCase: Boolean = false, wholeWord: Boolean = false): Boolean {
        val s = selection
        val current = findAll(query, matchCase, wholeWord).firstOrNull { it.start == s.start && it.end == s.end }
        if (current == null) {
            findNext(query, matchCase, wholeWord)
            return false
        }
        val ok = replaceRanges(listOf(current), replacement)
        findNext(query, matchCase, wholeWord)
        return ok
    }

    /** Reemplazar todo (RF-013) en un solo paso de deshacer; devuelve cuántas se han cambiado. */
    fun replaceAll(query: String, replacement: String, matchCase: Boolean = false, wholeWord: Boolean = false): Int {
        val all = findAll(query, matchCase, wholeWord)
        if (all.isEmpty()) return 0
        return if (replaceRanges(all, replacement)) all.size else 0
    }

    /**
     * Sustituye el texto del párrafo [paragraph] entre [start] y [end] por [text] (un paso de
     * deshacer): los arreglos del revisor (RF-034). Si el rango está vacío, inserta.
     */
    fun replaceText(paragraph: Int, start: Int, end: Int, text: String): Boolean {
        if (readOnly) return false
        if (start < end) return replaceRanges(listOf(Selection(DocPos(paragraph, start), DocPos(paragraph, end))), text)
        if (text.isEmpty()) return false
        val p = element(paragraph)
        return edit(listOf(p)) {
            insertRaw(RawPos(element(paragraph), start, paragraph), text, emptyList())
            Selection(DocPos(paragraph, start + text.length))
        }
    }

    private fun replaceRanges(ranges: List<Selection>, replacement: String): Boolean {
        if (readOnly) return false
        val els = ranges.map { it.start.paragraph }.distinct().map { element(it) }
        val first = ranges.first()
        return edit(els) {
            // De atrás hacia delante, para que las posiciones de las anteriores sigan valiendo.
            for (r in ranges.asReversed()) {
                val p = element(r.start.paragraph)
                if (replacement.isNotEmpty()) {
                    // El texto nuevo entra en el run del primer carácter: conserva su formato.
                    insertRaw(RawPos(p, r.start.offset + 1, r.start.paragraph), replacement, emptyList())
                    deleteInParagraph(p, r.start.offset + 1 + replacement.length, r.end.offset + replacement.length)
                    deleteInParagraph(p, r.start.offset, r.start.offset + 1)
                } else {
                    deleteInParagraph(p, r.start.offset, r.end.offset)
                }
            }
            Selection(DocPos(first.start.paragraph, first.start.offset), DocPos(first.start.paragraph, first.start.offset + replacement.length))
        }
    }

    // ------------------------------------------------------------ Cuadro Párrafo (RF-008)

    /** Valores del cuadro Párrafo, en puntos; null = no cambia. [lineRule]: "auto" (múltiple), "atLeast" o "exact". */
    data class ParagraphFormat(
        val alignment: ParagraphAlign? = null,
        val left: Float? = null,
        val right: Float? = null,
        val firstLine: Float? = null,
        val before: Float? = null,
        val after: Float? = null,
        val lineRule: String? = null,
        val lineValue: Float? = null,
    )

    /** Formato del párrafo del cursor, para rellenar el cuadro. */
    fun currentParagraphFormat(): ParagraphFormat? {
        val p = paragraphs.getOrNull(selection.focus.paragraph)?.props ?: return null
        return ParagraphFormat(
            alignment = when (p.alignment) {
                Alignment.CENTER -> ParagraphAlign.CENTER
                Alignment.RIGHT -> ParagraphAlign.RIGHT
                Alignment.JUSTIFY, Alignment.DISTRIBUTE -> ParagraphAlign.JUSTIFY
                else -> ParagraphAlign.LEFT
            },
            left = p.indentLeft, right = p.indentRight, firstLine = p.indentFirstLine,
            before = p.spaceBefore, after = p.spaceAfter,
            lineRule = when (p.lineRule) {
                com.procesadortexto.shared.model.LineRule.AUTO -> "auto"
                com.procesadortexto.shared.model.LineRule.AT_LEAST -> "atLeast"
                com.procesadortexto.shared.model.LineRule.EXACT -> "exact"
            },
            lineValue = p.lineValue,
        )
    }

    /** Aplica el cuadro Párrafo a los párrafos seleccionados en un solo paso de deshacer, con w:jc, w:ind y w:spacing como Word. */
    fun applyParagraphFormat(f: ParagraphFormat): Boolean = forParagraphs { p, _ ->
        val w = ns(p)
        val style = view.styleParagraphProps(p)
        f.alignment?.let { a ->
            val target = when (a) {
                ParagraphAlign.LEFT -> Alignment.LEFT
                ParagraphAlign.CENTER -> Alignment.CENTER
                ParagraphAlign.RIGHT -> Alignment.RIGHT
                ParagraphAlign.JUSTIFY -> Alignment.JUSTIFY
            }
            val pPr = OoxmlEdit.ensurePPr(p)
            if (style.alignment == target) OoxmlEdit.removeChild(pPr, "jc")
            else OoxmlEdit.setOrdered(pPr, OoxmlEdit.element("${w}jc", "${w}val" to a.ooxml), OoxmlEdit.PPR_ORDER)
        }
        writeIndents(p, f.left, f.firstLine, f.right)
        if (f.before != null || f.after != null || f.lineRule != null) {
            val pPr = OoxmlEdit.ensurePPr(p)
            val sp = child(pPr, "spacing") ?: XmlElement("${w}spacing").also { OoxmlEdit.setOrdered(pPr, it, OoxmlEdit.PPR_ORDER) }
            fun put(name: String, v: String?) {
                if (v != null) sp.setAttribute("$w$name", v) else if (sp.attributes.any { it.localName == name }) sp.removeAttribute("$w$name")
            }
            f.before?.let { v ->
                put("beforeAutospacing", null)
                put("beforeLines", null)
                put("before", if ((v * 20).roundToInt() == (style.spaceBefore * 20).roundToInt()) null else (v * 20).roundToInt().toString())
            }
            f.after?.let { v ->
                put("afterAutospacing", null)
                put("afterLines", null)
                put("after", if ((v * 20).roundToInt() == (style.spaceAfter * 20).roundToInt()) null else (v * 20).roundToInt().toString())
            }
            if (f.lineRule != null && f.lineValue != null) {
                // Múltiple en 240 avos de línea; mínimo y exacto en twips, como Word.
                val value = if (f.lineRule == "auto") (f.lineValue * 240).roundToInt() else (f.lineValue * 20).roundToInt()
                put("line", value.toString())
                put("lineRule", f.lineRule)
            }
            if (sp.attributes.isEmpty()) pPr.removeChild(sp)
        }
        child(p, "pPr")?.let { if (it.childElements.isEmpty() && it.attributes.isEmpty()) p.removeChild(it) }
    }

    // ------------------------------------------------------------ Copiar formato (RF-039)

    private var copiedRunFormat: XmlElement? = null
    private var copiedParagraphFormat: XmlElement? = null
    private var copiedHasParagraph = false

    /** Hay un formato copiado con la brocha o con Ctrl+Mayús+C. */
    val hasCopiedFormat: Boolean get() = copiedHasParagraph || copiedRunFormat != null

    /**
     * Copiar formato (brocha, Ctrl+Mayús+C), como Word: el de carácter del primer carácter
     * seleccionado (o del anterior al cursor) y, si no hay selección o incluye la marca de
     * párrafo, también el del párrafo.
     */
    fun copyFormat(): Boolean {
        val s = selection
        val i = s.start.paragraph
        val p = element(i)
        val offset = if (s.isCollapsed) (s.start.offset - 1).coerceAtLeast(0) else s.start.offset
        val src = view.scan(p)
        val piece = src.pieces.firstOrNull { it.kind != PieceKind.PROTECTED && it.start <= offset && offset < it.end }
            ?: src.pieces.lastOrNull { it.kind != PieceKind.PROTECTED }
        val run = piece?.let { OoxmlEdit.runOf(it.node) }
        copiedRunFormat = (run?.let { child(it, "rPr") } ?: OoxmlEdit.runPropsFromMark(p))?.deepCopy()
            ?.also { r -> r.childElements.filter { it.localName in setOf("rPrChange", "ins", "del") }.forEach { r.removeChild(it) } }
            ?: XmlElement("${ns(p)}rPr")
        copiedHasParagraph = s.isCollapsed || s.end.offset >= paragraphLength(s.end.paragraph) && s.end.paragraph > s.start.paragraph
        copiedParagraphFormat = child(p, "pPr")?.deepCopy()?.also { c ->
            c.childElements.filter { it.localName in setOf("sectPr", "rPr", "pPrChange") }.forEach { c.removeChild(it) }
        }
        notice = null
        return true
    }

    /** Pegar formato (brocha o Ctrl+Mayús+V) en la selección, o en la palabra del cursor, en un paso de deshacer. */
    fun pasteFormat(): Boolean {
        if (!hasCopiedFormat) return false
        val s = selection
        val range = if (s.isCollapsed) wordAt(s.focus) ?: s else s
        val segs = segments(range)
        val rPr = copiedRunFormat
        return edit(selectionElements(range)) {
            for ((i, a, b) in segs) {
                val p = element(i)
                if (rPr != null) for (run in isolateRuns(p, a, b)) {
                    val old = child(run, "rPr")
                    val keep = old?.childElements?.filter { it.localName == "rPrChange" }.orEmpty()
                    old?.let { run.removeChild(it) }
                    val copy = rPr.deepCopy()
                    keep.forEach { copy.addChild(it) }
                    if (copy.childElements.isNotEmpty()) run.addChild(copy, 0)
                }
                if (copiedHasParagraph) {
                    val old = child(p, "pPr")
                    // Se conservan el salto de sección y la marca de párrafo del destino.
                    val sect = old?.let { child(it, "sectPr") }
                    val mark = old?.let { child(it, "rPr") }
                    old?.let { p.removeChild(it) }
                    val copy = copiedParagraphFormat?.deepCopy() ?: XmlElement("${ns(p)}pPr")
                    mark?.let { OoxmlEdit.setOrdered(copy, it, OoxmlEdit.PPR_ORDER) }
                    sect?.let { OoxmlEdit.setOrdered(copy, it, OoxmlEdit.PPR_ORDER) }
                    if (copy.childElements.isNotEmpty()) p.addChild(copy, 0)
                }
            }
            s
        }
    }

    // ------------------------------------------------------------ Panel de navegación (RF-017)

    /** Título del panel de navegación: párrafo, nivel (1 = Título 1) y texto. */
    data class Heading(val paragraph: Int, val level: Int, val text: String)

    /**
     * Títulos del documento, como el panel de navegación de Word: los párrafos con nivel de
     * esquema 1-9 (w:outlineLvl directo o del estilo; los estilos "heading N" de Word lo llevan).
     * Los títulos vacíos no aparecen.
     */
    fun headings(): List<Heading> {
        val defs = definitions()
        val out = ArrayList<Heading>()
        for ((i, para) in paragraphs.withIndex()) {
            val outline = para.props.outlineLevel
            val level = (if (outline != null) outline.takeIf { it in 0..8 }?.plus(1) else defs.wordNameOf(para.props.styleId)?.lowercase()?.let { n ->
                    if (n.startsWith("heading ")) n.removePrefix("heading ").toIntOrNull()?.takeIf { it in 1..9 } else null
                })
                ?: continue
            val text = (para.source ?: continue).text
                .replace('\t', ' ').replace('\n', ' ').replace("\uFFFC", "").trim()
            if (text.isNotEmpty()) out += Heading(i, level, text)
        }
        return out
    }

    /** Título en el que está el cursor (el último que empieza antes o en su párrafo), o null. */
    fun currentHeading(list: List<Heading> = headings()): Heading? =
        list.lastOrNull { it.paragraph <= selection.focus.paragraph }

    // ------------------------------------------------------------ Insertar símbolo (RF-042)

    /** Inserta un símbolo como texto normal con el formato del cursor, como Word con "(texto normal)". */
    fun insertSymbol(symbol: String): Boolean = symbol.isNotEmpty() && type(symbol)

    // ------------------------------------------------------------ Copiar estilo (RF-055)

    /** Estilo copiado: nombre de Word del estilo de párrafo y styleId del de carácter (null = ninguno). */
    private var copiedParagraphStyle: String? = null
    private var copiedCharacterStyle: String? = null
    private var hasCopiedStyleValue = false

    val hasCopiedStyle: Boolean get() = hasCopiedStyleValue

    /** Nombre del estilo copiado, para el aviso de la barra de estado. */
    val copiedStyleName: String? get() = copiedParagraphStyle

    /**
     * Copiar estilo (RF-055): como la brocha, pero copia los estilos con nombre (el de párrafo y,
     * si lo hay, el de carácter del primer carácter seleccionado o del anterior al cursor), no
     * el formato directo.
     */
    /** styleId del estilo de carácter (w:rStyle) del texto del cursor, o null. */
    fun currentCharacterStyleId(): String? {
        val s = selection
        if (s.start.paragraph !in paragraphs.indices) return null
        val p = element(s.start.paragraph)
        val offset = if (s.isCollapsed) (s.start.offset - 1).coerceAtLeast(0) else s.start.offset
        val piece = view.scan(p).pieces.firstOrNull { it.kind != PieceKind.PROTECTED && it.start <= offset && offset < it.end }
        return piece?.let { OoxmlEdit.runOf(it.node) }?.let { run -> child(run, "rPr")?.let { attr(child(it, "rStyle"), "val") } }
    }

    fun copyStyle(): Boolean {
        val s = selection
        val para = paragraphs.getOrNull(s.start.paragraph) ?: return false
        copiedParagraphStyle = definitions().wordNameOf(para.props.styleId) ?: "Normal"
        val p = element(s.start.paragraph)
        val offset = if (s.isCollapsed) (s.start.offset - 1).coerceAtLeast(0) else s.start.offset
        val piece = view.scan(p).pieces.firstOrNull { it.kind != PieceKind.PROTECTED && it.start <= offset && offset < it.end }
        copiedCharacterStyle = piece?.let { OoxmlEdit.runOf(it.node) }?.let { run -> child(run, "rPr")?.let { attr(child(it, "rStyle"), "val") } }
        hasCopiedStyleValue = true
        return true
    }

    /**
     * Pegar estilo: el de párrafo va a los párrafos de la selección (o al del cursor) con
     * w:pStyle, como al elegirlo en la galería; el de carácter, a la selección o a la palabra
     * del cursor con w:rStyle (si no se copió ninguno, se quita el que hubiera). El formato
     * directo se conserva, como en Word.
     */
    fun pasteStyle(): Boolean {
        if (!hasCopiedStyleValue || readOnly) return false
        val s = selection
        var changed = copiedParagraphStyle?.let { applyStyle(it) } ?: false
        select(s)
        val range = if (s.isCollapsed) wordAt(s.focus) ?: return changed else s
        val segs = segments(range)
        val style = copiedCharacterStyle
        // Solo se toca el estilo de carácter si hay uno copiado o alguno que quitar.
        val needed = style != null || segs.any { (i, a, b) ->
            view.scan(element(i)).pieces.any { it.start < b && it.end > a && OoxmlEdit.runOf(it.node)?.let { r -> child(r, "rPr")?.let { pr -> child(pr, "rStyle") } } != null }
        }
        if (needed) changed = edit(selectionElements(range)) {
            for ((i, a, b) in segs) {
                val p = element(i)
                for (run in isolateRuns(p, a, b)) {
                    val rPr = child(run, "rPr")
                    if (style == null) {
                        rPr?.let { pr -> child(pr, "rStyle")?.let { pr.removeChild(it) }; if (pr.childElements.isEmpty()) run.removeChild(pr) }
                    } else {
                        val pr = rPr ?: XmlElement("${ns(p)}rPr").also { run.addChild(it, 0) }
                        OoxmlEdit.setOrdered(pr, OoxmlEdit.element("${ns(p)}rStyle", "${ns(p)}val" to style), OoxmlEdit.RPR_ORDER)
                    }
                }
            }
            s
        } || changed
        return changed
    }

    // ------------------------------------------------------------ Cuadro Estilos (RF-062)

    private val styleSheet get() = view.styleSheet

    private fun stylesXml(create: Boolean = false): XmlElement? = withDefinitions { it.root(create) }

    private fun styleElementById(id: String?): XmlElement? =
        id?.let { stylesXml()?.childElements?.firstOrNull { s -> s.localName == "style" && attr(s, "styleId") == id } }

    private fun styleWordName(s: XmlElement): String = attr(child(s, "name"), "val") ?: attr(s, "styleId") ?: ""

    /** Estilos de párrafo y de carácter que se usan en el texto (w:pStyle y w:rStyle). */
    private fun usedStyleIds(): Set<String> {
        val out = HashSet<String>()
        fun visit(e: XmlElement) {
            if (e.localName == "pStyle" || e.localName == "rStyle") attr(e, "val")?.let { out += it }
            e.childElements.forEach(::visit)
        }
        allRoots().forEach(::visit)
        view.defaultParagraphStyleId?.let { out += it }
        return out
    }

    /**
     * Estilos del cuadro Estilos, como el panel de Word: los de párrafo y carácter que no están
     * ocultos, los que se usan y los propios. Los de párrafo primero, por nombre.
     */
    fun styleList(): List<StyleEntry> {
        val root = stylesXml() ?: return emptyList()
        val used = usedStyleIds()

        val list = root.childElements.filter { it.localName == "style" }.mapNotNull { s ->
            val type = attr(s, "type")
            if (type != "paragraph" && type != "character") return@mapNotNull null
            val id = attr(s, "styleId") ?: return@mapNotNull null
            val word = styleWordName(s)
            val hidden = child(s, "semiHidden") != null || child(s, "hidden") != null
            val custom = attr(s, "customStyle").let { it == "1" || it == "true" }
            if (word.equals("Default Paragraph Font", ignoreCase = true)) return@mapNotNull null
            if (hidden && id !in used && !custom) return@mapNotNull null
            StyleEntry(id, StyleNames.display(word, stylesConfig), word, type == "character", !custom && StyleNames.isBuiltIn(word), id in used)
        }
        // Los de estilos.json que el documento aún no tiene también se ofrecen (se añaden al usarlos).
        val have = list.map { it.wordName.lowercase() }.toSet()
        val missing = stylesConfig.styles.filter { it.wordName.lowercase() !in have }.map {
            StyleEntry(CONFIG_STYLE + it.wordName, it.name, it.wordName, it.character, StyleNames.isBuiltIn(it.wordName), false)
        }
        return (list + missing).sortedWith(compareBy<StyleEntry>({ it.character }, { it.name.lowercase() }))
    }

    /** styleId real de una entrada de [styleList]: las de estilos.json se añaden al documento al usarlas. */
    fun resolveStyleId(id: String): String? =
        if (id.startsWith(CONFIG_STYLE)) withDefinitions { it.ensureStyle(id.removePrefix(CONFIG_STYLE)) } else id

    /** styleId del estilo de párrafo del cursor (el predeterminado si no tiene). */
    fun currentStyleId(): String? = paragraphs.getOrNull(selection.focus.paragraph)?.props?.styleId ?: view.defaultParagraphStyleId

    /** Formato de las propiedades ya resueltas, en el formulario del cuadro. */
    private fun formOf(
        name: String, character: Boolean, basedOn: String?, next: String?,
        r: RunProps, p: com.procesadortexto.shared.model.ParagraphProps,
    ) = StyleForm(
        name = name, character = character, basedOn = basedOn, next = next,
        font = r.fontName, sizePt = r.sizePt, bold = r.bold, italic = r.italic, underline = r.underline != Underline.NONE,
        color = r.color?.let { hexColor(it) },
        alignment = when (p.alignment) {
            Alignment.CENTER -> ParagraphAlign.CENTER
            Alignment.RIGHT -> ParagraphAlign.RIGHT
            Alignment.JUSTIFY, Alignment.DISTRIBUTE -> ParagraphAlign.JUSTIFY
            else -> ParagraphAlign.LEFT
        },
        left = p.indentLeft, right = p.indentRight, firstLine = p.indentFirstLine,
        before = p.spaceBefore, after = p.spaceAfter,
        lineRule = when (p.lineRule) {
            com.procesadortexto.shared.model.LineRule.EXACT -> "exact"
            com.procesadortexto.shared.model.LineRule.AT_LEAST -> "atLeast"
            else -> "auto"
        },
        lineValue = p.lineValue,
        borderTop = p.borderTop != null, borderBottom = p.borderBottom != null,
    )

    private fun hexColor(argb: Long): String = (argb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

    /** Propiedades efectivas del estilo [id] (con lo que hereda); un estilo de carácter va sobre el párrafo predeterminado. */
    private fun effective(id: String?, character: Boolean): Pair<RunProps, com.procesadortexto.shared.model.ParagraphProps> {
        val sheet = styleSheet
        var r = sheet.baseRunProps()
        var p = sheet.baseParagraphProps()
        val chain = if (character) sheet.chain(view.defaultParagraphStyleId) + sheet.chain(id) else sheet.chain(id)
        for (s in chain) {
            r = sheet.applyRunProps(r, s.rPr)
            if (!character) p = sheet.applyParagraphProps(p, s.pPr)
        }
        return r to p
    }

    /** Lo que muestra Modificar estilo para el estilo [id]. */
    fun styleForm(id: String): StyleForm? {
        val s = styleElementById(id) ?: return null
        val character = attr(s, "type") == "character"
        val (r, p) = effective(id, character)
        return formOf(
            StyleNames.display(styleWordName(s), stylesConfig), character,
            attr(child(s, "basedOn"), "val"), attr(child(s, "next"), "val") ?: id, r, p,
        )
    }

    /** Formulario de un estilo nuevo a partir del texto del cursor (como Nuevo estilo de Word). */
    fun newStyleForm(character: Boolean = false): StyleForm {
        val para = paragraphs.getOrNull(selection.focus.paragraph)
        val base = if (character) null else para?.props?.styleId ?: view.defaultParagraphStyleId
        val (r, p) = effective(base, character)
        val taken = styleList().map { it.name.lowercase() }.toSet()
        var k = 1
        while ("estilo$k" in taken) k++
        return formOf("Estilo$k", character, base, null, r, p)
    }

    /** Lo que tiene la selección (párrafo y primer carácter), para "Actualizar para que coincida con la selección". */
    private fun selectionForm(base: StyleForm): StyleForm {
        val para = paragraphs.getOrNull(selection.start.paragraph) ?: return base
        val run = para.inlines.filterIsInstance<com.procesadortexto.shared.model.TextRun>().firstOrNull { it.text.isNotBlank() }?.props ?: para.markProps
        val f = formOf(base.name, base.character, base.basedOn, base.next, run, para.props)
        return if (base.character) base.copy(font = f.font, sizePt = f.sizePt, bold = f.bold, italic = f.italic, underline = f.underline, color = f.color) else f
    }

    /**
     * Guarda el estilo [id] con [form] (o crea uno nuevo si [id] es null), como Aceptar en
     * Modificar estilo de Word: en styles.xml, solo lo que difiere del estilo base, y en un paso
     * de deshacer. Todos los párrafos con el estilo cambian. Devuelve el styleId, o null.
     */
    /** Estilo (distinto de [exceptId]) que ya se llama [name], por su nombre visible o el de Word. */
    fun styleNamed(name: String, exceptId: String? = null): StyleEntry? {
        val n = name.trim()
        return styleList().firstOrNull { it.id != exceptId && (it.name.equals(n, ignoreCase = true) || it.wordName.equals(n, ignoreCase = true)) }
    }

    /**
     * Duplicar estilo (RF-062): uno nuevo igual (mismo tipo, base, formato y estilo siguiente) con
     * un número añadido al nombre ("Título 1 2", "Título 1 3"…). Devuelve su styleId.
     */
    fun duplicateStyle(id: String): String? {
        val real = resolveStyleId(id) ?: return null
        val form = styleForm(real) ?: return null
        var k = 2
        while (styleNamed("${form.name} $k") != null) k++
        return saveStyle(null, form.copy(name = "${form.name} $k", next = form.next?.takeIf { it != real }))
    }

    fun saveStyle(id: String?, form: StyleForm, ignoreClash: Boolean = false): String? {
        if (readOnly) return null
        val root = stylesXml(create = true) ?: return null
        val name = form.name.trim()
        if (name.isEmpty()) return null
        val old = styleElementById(id)
        if (id != null && old == null) return null
        // No puede haber dos estilos con el mismo nombre.
        val clash = styleList().any { it.id != id && (it.name.equals(name, ignoreCase = true) || it.wordName.equals(name, ignoreCase = true)) }
        if (clash && !ignoreClash) {
            notice = "Ya hay un estilo que se llama $name."
            return null
        }
        val w = ns(root)
        val styleId = id ?: withDefinitions { it.newStyleId(root, name) }
        val s = selection
        val ok = editIn(root, 0, root.children.size - 1) {
            val st = old ?: XmlElement("${w}style").also {
                it.setAttribute("${w}type", if (form.character) "character" else "paragraph")
                it.setAttribute("${w}customStyle", "1")
                it.setAttribute("${w}styleId", styleId)
                root.addChild(it)
            }
            writeStyle(st, styleId, form)
            s
        }
        if (!ok) return null
        extraParts += (document.pkg.parts.firstOrNull { it.xml?.root === root }?.name ?: "/word/styles.xml").removePrefix("/")
        return styleId
    }

    private fun writeStyle(st: XmlElement, id: String, form: StyleForm) {
        val w = ns(st)
        val builtIn = attr(st, "customStyle") == null && StyleNames.isBuiltIn(styleWordName(st))
        // Los estilos de Word conservan su nombre interno (Word los muestra traducidos).
        if (!builtIn) OoxmlEdit.setOrdered(st, OoxmlEdit.element("${w}name", "${w}val" to form.name.trim()), STYLE_ORDER)
        val basedOn = form.basedOn?.takeIf { it != id && !basesOn(it, id) }
        if (basedOn != null) OoxmlEdit.setOrdered(st, OoxmlEdit.element("${w}basedOn", "${w}val" to basedOn), STYLE_ORDER)
        else OoxmlEdit.removeChild(st, "basedOn")
        if (!form.character && form.next != null && form.next != id) OoxmlEdit.setOrdered(st, OoxmlEdit.element("${w}next", "${w}val" to form.next), STYLE_ORDER)
        else OoxmlEdit.removeChild(st, "next")
        if (child(st, "qFormat") == null) OoxmlEdit.setOrdered(st, XmlElement("${w}qFormat"), STYLE_ORDER)
        OoxmlEdit.removeChild(st, "semiHidden")
        // Lo que hereda: el estilo base (y, en uno de carácter, el párrafo predeterminado).
        val (br, bp) = effective(basedOn, form.character)
        val baseR = if (basedOn == null && !form.character) styleSheet.baseRunProps() else br
        val baseP = if (basedOn == null) styleSheet.baseParagraphProps() else bp
        val rPr = child(st, "rPr") ?: XmlElement("${w}rPr")
        fun setR(name: String, value: XmlElement?) {
            if (value == null) OoxmlEdit.removeChild(rPr, name) else OoxmlEdit.setOrdered(rPr, value, OoxmlEdit.RPR_ORDER)
        }
        val font = form.font.trim().ifEmpty { baseR.fontName }
        setR("rFonts", if (font != baseR.fontName) OoxmlEdit.element("${w}rFonts", "${w}ascii" to font, "${w}hAnsi" to font, "${w}eastAsia" to font, "${w}cs" to font) else null)
        for ((tag, on, was) in listOf(Triple("b", form.bold, baseR.bold), Triple("i", form.italic, baseR.italic))) {
            val e = if (on == was) null else if (on) XmlElement("$w$tag") else OoxmlEdit.element("$w$tag", "${w}val" to "0")
            setR(tag, e)
            setR("${tag}Cs", e?.let { if (on) XmlElement("$w${tag}Cs") else OoxmlEdit.element("$w${tag}Cs", "${w}val" to "0") })
        }
        val wasU = baseR.underline != Underline.NONE
        setR("u", if (form.underline == wasU) null else OoxmlEdit.element("${w}u", "${w}val" to if (form.underline) "single" else "none"))
        val baseColor = baseR.color?.let { hexColor(it) }
        setR("color", if (form.color == baseColor) null else OoxmlEdit.element("${w}color", "${w}val" to (form.color ?: "auto")))
        val half = (form.sizePt * 2).roundToInt()
        val same = half == (baseR.sizePt * 2).roundToInt()
        setR("sz", if (same) null else OoxmlEdit.element("${w}sz", "${w}val" to half.toString()))
        setR("szCs", if (same) null else OoxmlEdit.element("${w}szCs", "${w}val" to half.toString()))

        val pPr = child(st, "pPr") ?: XmlElement("${w}pPr")
        if (!form.character) {
            fun setP(name: String, value: XmlElement?) {
                if (value == null) OoxmlEdit.removeChild(pPr, name) else OoxmlEdit.setOrdered(pPr, value, OoxmlEdit.PPR_ORDER)
            }
            fun tw(pt: Float) = (pt * 20f).roundToInt()
            val bdr = child(pPr, "pBdr") ?: XmlElement("${w}pBdr")
            for ((side, on, was) in listOf(Triple("top", form.borderTop, baseP.borderTop != null), Triple("bottom", form.borderBottom, baseP.borderBottom != null))) {
                val e = if (on == was) null else if (on) OoxmlEdit.element("$w$side", "${w}val" to "single", "${w}sz" to "4", "${w}space" to "1", "${w}color" to "auto")
                    else OoxmlEdit.element("$w$side", "${w}val" to "nil")
                if (e == null) OoxmlEdit.removeChild(bdr, side) else OoxmlEdit.setOrdered(bdr, e, OoxmlEdit.BORDERS_ORDER)
            }
            setP("pBdr", bdr.takeIf { it.childElements.isNotEmpty() })
            val sameSpacing = tw(form.before) == tw(baseP.spaceBefore) && tw(form.after) == tw(baseP.spaceAfter) &&
                formOf("", false, null, null, baseR, baseP).let { it.lineRule == form.lineRule && abs(it.lineValue - form.lineValue) < 0.005f }
            setP(
                "spacing",
                if (sameSpacing) null else OoxmlEdit.element(
                    "${w}spacing", "${w}before" to tw(form.before).toString(), "${w}after" to tw(form.after).toString(),
                    "${w}line" to (if (form.lineRule == "auto") (form.lineValue * 240f).roundToInt() else tw(form.lineValue)).toString(),
                    "${w}lineRule" to form.lineRule,
                ),
            )
            val sameInd = tw(form.left) == tw(baseP.indentLeft) && tw(form.right) == tw(baseP.indentRight) && tw(form.firstLine) == tw(baseP.indentFirstLine)
            setP(
                "ind",
                if (sameInd) null else OoxmlEdit.element(
                    "${w}ind", "${w}left" to tw(form.left).toString(), "${w}right" to tw(form.right).toString(),
                    if (form.firstLine < 0f) "${w}hanging" to tw(-form.firstLine).toString() else "${w}firstLine" to tw(form.firstLine).toString(),
                ),
            )
            val baseAlign = formOf("", false, null, null, baseR, baseP).alignment
            setP("jc", if (form.alignment == baseAlign) null else OoxmlEdit.element("${w}jc", "${w}val" to form.alignment.ooxml))
        }
        if (pPr.childElements.isEmpty()) child(st, "pPr")?.let { st.removeChild(it) } else if (pPr.parent == null) OoxmlEdit.setOrdered(st, pPr, STYLE_ORDER)
        if (rPr.childElements.isEmpty()) child(st, "rPr")?.let { st.removeChild(it) } else if (rPr.parent == null) OoxmlEdit.setOrdered(st, rPr, STYLE_ORDER)
    }

    /** [id] se basa (directa o indirectamente) en [other]: no se puede basar [other] en [id]. */
    private fun basesOn(id: String, other: String): Boolean = styleSheet.chain(id).any { it.id == other }

    /**
     * Elimina un estilo propio, como Word: sus párrafos pasan a Normal, el texto con el estilo de
     * carácter lo pierde y los estilos basados en él pasan a basarse en su base. Un paso de deshacer.
     */
    /**
     * Sobrescribir con un estilo de otro tipo (Ocram, 2026-12-11): se borra el que tenía ese nombre
     * (su texto pasa a Normal) y se crea el nuevo; un solo Ctrl+Z lo devuelve todo.
     */
    fun replaceStyle(oldId: String, editId: String?, form: StyleForm): String? {
        val deleted = !oldId.startsWith(CONFIG_STYLE) && deleteStyle(oldId, force = true)
        val id = saveStyle(editId, form, ignoreClash = true) ?: return null
        if (deleted) undoStack.last().linked = true
        return id
    }

    fun deleteStyle(id: String, force: Boolean = false): Boolean {
        if (readOnly) return false
        val st = styleElementById(id) ?: return false
        if ((!force && !StyleNames.deletable(styleWordName(st))) || id == view.defaultParagraphStyleId) return false
        val root = stylesXml() ?: return false
        val parent = attr(child(st, "basedOn"), "val")
        val s = selection
        var steps = 0
        // Primero el texto de cada parte (cuerpo, encabezados y pies) que lo use.
        for (part in allRoots()) {
            val refs = ArrayList<XmlElement>()
            fun visit(e: XmlElement) {
                if ((e.localName == "pStyle" || e.localName == "rStyle") && attr(e, "val") == id) refs += e
                e.childElements.forEach(::visit)
            }
            visit(part)
            if (refs.isEmpty()) continue
            if (editIn(part, 0, part.children.size - 1) {
                    for (r in refs) {
                        val pr = r.parent ?: continue
                        pr.removeChild(r)
                        if (pr.childElements.isEmpty() && pr.attributes.isEmpty()) pr.parent?.removeChild(pr)
                    }
                    s
                }
            ) {
                if (steps++ > 0) undoStack.last().linked = true
            }
        }
        val ok = editIn(root, 0, root.children.size - 1) {
            for (other in root.childElements.filter { it.localName == "style" }) {
                child(other, "basedOn")?.takeIf { attr(it, "val") == id }?.let { b ->
                    if (parent != null) b.setAttribute(b.attributes.first { it.localName == "val" }.name, parent) else other.removeChild(b)
                }
                child(other, "next")?.takeIf { attr(it, "val") == id }?.let { other.removeChild(it) }
            }
            root.removeChild(st)
            s
        }
        if (ok && steps > 0) undoStack.last().linked = true
        if (ok) extraParts += (document.pkg.parts.firstOrNull { it.xml?.root === root }?.name ?: "/word/styles.xml").removePrefix("/")
        return ok
    }

    /**
     * "Actualizar para que coincida con la selección" (RF-062, como Word): el estilo toma el formato
     * del texto seleccionado y los párrafos de la selección pierden ese formato directo.
     */
    fun updateStyleToMatchSelection(id: String): Boolean {
        val form = styleForm(id) ?: return false
        val wanted = selectionForm(form)
        val s = selection
        val styleOk = saveStyle(id, wanted) != null
        if (!styleOk) return false
        // El formato directo de la selección ya está en el estilo: se quita, como Word.
        val paraTags = if (form.character) emptySet() else setOf("jc", "ind", "spacing", "pBdr")
        val runTags = setOf("rFonts", "sz", "szCs", "b", "bCs", "i", "iCs", "u", "color")
        val cleaned = edit(selectionElements(s)) {
            for (i in selectedIndices(s)) {
                val p = element(i)
                child(p, "pPr")?.let { pPr -> paraTags.forEach { OoxmlEdit.removeChild(pPr, it) } }
                for (run in p.childElements.filter { it.localName == "r" }) {
                    child(run, "rPr")?.let { rPr ->
                        runTags.forEach { OoxmlEdit.removeChild(rPr, it) }
                        if (rPr.childElements.isEmpty()) run.removeChild(rPr)
                    }
                }
            }
            s
        }
        if (cleaned) undoStack.last().linked = true
        select(s)
        return true
    }

    /** Aplica un estilo de la lista: de párrafo a los párrafos de la selección, de carácter a la selección o la palabra. */
    fun applyStyleById(id: String): Boolean {
        val st = styleElementById(id) ?: return false
        if (attr(st, "type") != "character") return applyStyle(styleWordName(st))
        val s = selection
        val range = if (s.isCollapsed) wordAt(s.focus) ?: return false else s
        return edit(selectionElements(range)) {
            for ((i, a, b) in segments(range)) {
                val p = element(i)
                for (run in isolateRuns(p, a, b)) {
                    val pr = child(run, "rPr") ?: XmlElement("${ns(p)}rPr").also { run.addChild(it, 0) }
                    OoxmlEdit.setOrdered(pr, OoxmlEdit.element("${ns(p)}rStyle", "${ns(p)}val" to id), OoxmlEdit.RPR_ORDER)
                }
            }
            s
        }
    }

    /** El estilo [id] como entrada de estilos.json (para documentos nuevos, RF-062). */
    fun styleSpecOf(id: String): com.procesadortexto.shared.config.StyleSpec? {
        val st = styleElementById(id) ?: return null
        val f = styleForm(id) ?: return null
        val word = styleWordName(st)
        val config = stylesConfig.byWordName(word)
        fun wordOf(ref: String?) = styleElementById(ref)?.let { styleWordName(it) }
        val cm = 2.54f / 72f
        return com.procesadortexto.shared.config.StyleSpec(
            name = config?.name ?: f.name, wordName = word, font = f.font, sizePt = f.sizePt, bold = f.bold, italic = f.italic,
            color = f.color, alignment = f.alignment.ooxml, lineSpacing = f.lineValue, spaceBeforePt = f.before, spaceAfterPt = f.after,
            character = f.character, underline = f.underline,
            indentLeftCm = kotlin.math.round(f.left * cm * 100f) / 100f, indentRightCm = kotlin.math.round(f.right * cm * 100f) / 100f,
            firstLineCm = kotlin.math.round(f.firstLine * cm * 100f) / 100f, lineRule = f.lineRule,
            borderTop = f.borderTop, borderBottom = f.borderBottom,
            basedOn = wordOf(f.basedOn)?.takeIf { !it.equals("Normal", ignoreCase = true) },
            next = when {
                f.character -> null
                f.next == null || f.next == id -> word.takeIf { it != "Normal" }
                else -> wordOf(f.next)?.takeIf { !it.equals("Normal", ignoreCase = true) }
            },
        )
    }

    // ------------------------------------------------------------ Página y secciones (DOCX-007, RF-029, RF-030)

    /** Formato de página de la sección del párrafo [i]. */
    fun sectionOf(i: Int): SectionSetup {
        for (k in i until paragraphs.size) paragraphs[k].sectionEnd?.let { return it }
        return model.finalSection
    }

    /** Formato de página de la sección del cursor (la que cierra el primer w:sectPr desde el cursor). */
    fun currentSection(): SectionSetup {
        val from = selection.focus.paragraph
        for (i in from until paragraphs.size) paragraphs[i].sectionEnd?.let { return it }
        return model.finalSection
    }

    /** w:sectPr de la sección del cursor: el de un párrafo de cuerpo o el último del cuerpo. */
    private fun sectPrAtCursor(): XmlElement? {
        val body = root?.childElements?.firstOrNull { it.localName == "body" } ?: return null
        val from = selection.focus.paragraph
        for (i in from until paragraphs.size) {
            val p = element(i)
            if (p.parent !== body) continue
            child(child(p, "pPr") ?: continue, "sectPr")?.let { return it }
        }
        return body.childElements.lastOrNull { it.localName == "sectPr" }
            ?: XmlElement("${ns(body)}sectPr").also { body.addChild(it) }
    }

    /** Cambia el w:sectPr de la sección del cursor en un paso de deshacer. */
    private fun editSection(change: (XmlElement) -> Unit): Boolean {
        if (readOnly) return false
        val sect = sectPrAtCursor() ?: return false
        val owner = sect.parent?.takeIf { it.localName == "pPr" }?.parent ?: sect
        val s = selection
        return edit(listOf(owner)) {
            change(sect)
            s
        }
    }

    private fun sectChild(sect: XmlElement, name: String): XmlElement =
        child(sect, name) ?: XmlElement("${ns(sect)}$name").also { OoxmlEdit.setOrdered(sect, it, OoxmlEdit.SECTPR_ORDER) }

    private fun twips(pt: Float): String = (pt * 20f).roundToInt().toString()

    /** Márgenes de la sección en puntos (w:pgMar), como Disposición > Márgenes de Word. */
    fun setMargins(top: Float, bottom: Float, left: Float, right: Float): Boolean = editSection { sect ->
        val mar = sectChild(sect, "pgMar")
        val w = ns(sect)
        mar.setAttribute("${w}top", twips(top))
        mar.setAttribute("${w}right", twips(right))
        mar.setAttribute("${w}bottom", twips(bottom))
        mar.setAttribute("${w}left", twips(left))
        // Word siempre escribe los siete atributos.
        if (mar.attributes.none { it.localName == "header" }) mar.setAttribute("${w}header", "708")
        if (mar.attributes.none { it.localName == "footer" }) mar.setAttribute("${w}footer", "708")
        if (mar.attributes.none { it.localName == "gutter" }) mar.setAttribute("${w}gutter", "0")
    }

    /** Orientación (w:pgSz w:orient): intercambia ancho y alto y gira los márgenes, como Word. */
    fun setLandscape(landscape: Boolean): Boolean {
        val cur = currentSection()
        if ((cur.pageWidth > cur.pageHeight) == landscape) return false
        return editSection { sect ->
            val w = ns(sect)
            val sz = sectChild(sect, "pgSz")
            sz.setAttribute("${w}w", twips(cur.pageHeight))
            sz.setAttribute("${w}h", twips(cur.pageWidth))
            if (landscape) sz.setAttribute("${w}orient", "landscape")
            else if (sz.attributes.any { it.localName == "orient" }) sz.removeAttribute("${w}orient")
            val mar = sectChild(sect, "pgMar")
            // Al girar la hoja, cada margen pasa al lado siguiente.
            val (t, r, b, l) = listOf(cur.marginTop, cur.marginRight, cur.marginBottom, cur.marginLeft)
            if (landscape) {
                mar.setAttribute("${w}top", twips(l)); mar.setAttribute("${w}right", twips(t))
                mar.setAttribute("${w}bottom", twips(r)); mar.setAttribute("${w}left", twips(b))
            } else {
                mar.setAttribute("${w}top", twips(r)); mar.setAttribute("${w}right", twips(b))
                mar.setAttribute("${w}bottom", twips(l)); mar.setAttribute("${w}left", twips(t))
            }
        }
    }

    /** Tamaño de papel en puntos (vertical); se respeta la orientación actual. */
    fun setPaperSize(width: Float, height: Float): Boolean {
        val landscape = currentSection().let { it.pageWidth > it.pageHeight }
        return editSection { sect ->
            val w = ns(sect)
            val sz = sectChild(sect, "pgSz")
            sz.setAttribute("${w}w", twips(if (landscape) maxOf(width, height) else minOf(width, height)))
            sz.setAttribute("${w}h", twips(if (landscape) minOf(width, height) else maxOf(width, height)))
        }
    }

    /**
     * Salto de sección (RF-030), como Word: el párrafo se parte en el cursor y el de antes
     * cierra una sección con una copia del w:sectPr actual; la sección que sigue empieza en
     * página nueva o a continuación ([continuous], w:type="continuous").
     */
    fun insertSectionBreak(continuous: Boolean): Boolean {
        if (paragraphs.isEmpty() || readOnly) return false
        val body = root?.childElements?.firstOrNull { it.localName == "body" } ?: return false
        val s = selection
        val p = element(s.start.paragraph)
        if (p.parent !== body) {
            notice = "Los saltos de sección no se pueden poner dentro de una tabla."
            return false
        }
        val sect = sectPrAtCursor() ?: return false
        val owner = sect.parent?.takeIf { it.localName == "pPr" }?.parent ?: sect
        return edit(listOf(p, owner)) {
            var pos = deleteSelectionRaw(s) ?: return@edit null
            val copy = sect.deepCopy()
            pos = splitRaw(pos)
            // El primer párrafo (el de antes del cursor) cierra la sección nueva.
            val first = pos.p.parent!!.childElements.let { it[it.indexOf(pos.p) - 1] }
            OoxmlEdit.setOrdered(OoxmlEdit.ensurePPr(first), copy, OoxmlEdit.PPR_ORDER)
            val w = ns(sect)
            if (continuous) OoxmlEdit.setOrdered(sect, OoxmlEdit.element("${w}type", "${w}val" to "continuous"), OoxmlEdit.SECTPR_ORDER)
            else child(sect, "type")?.let { sect.removeChild(it) }
            Selection(pos.docPos)
        }
    }

    /** w:sectPr de todas las secciones en orden: los de los párrafos del cuerpo y el final. */
    private fun sectionList(): List<XmlElement> {
        val b = body ?: return emptyList()
        val out = ArrayList<XmlElement>()
        for (e in b.childElements) {
            if (e.localName == "p") child(child(e, "pPr") ?: continue, "sectPr")?.let { out += it }
            if (e.localName == "sectPr") out += e
        }
        return out
    }

    /**
     * Quita el salto de sección [sect] (un w:sectPr de párrafo), como al borrarlo en Word: lo
     * de antes se une a la sección siguiente, que conserva su formato pero empieza donde
     * empezaba la quitada (su w:type).
     */
    private fun removeSectionBreak(sect: XmlElement) {
        val list = sectionList()
        val next = list.getOrNull(list.indexOf(sect) + 1) ?: return
        child(next, "type")?.let { next.removeChild(it) }
        child(sect, "type")?.let { OoxmlEdit.setOrdered(next, it.deepCopy(), OoxmlEdit.SECTPR_ORDER) }
        val pPr = sect.parent ?: return
        pPr.removeChild(sect)
        if (pPr.childElements.isEmpty() && pPr.attributes.isEmpty()) pPr.parent?.removeChild(pPr)
    }

    /** Formato de la sección sin su w:type ni marcas de revisión, para comparar secciones. */
    private fun sectionKey(sect: XmlElement): String {
        val c = sect.deepCopy()
        c.childElements.filter { it.localName == "type" }.forEach { c.removeChild(it) }
        c.attributes.filter { it.localName.startsWith("rsid") }.forEach { c.removeAttribute(it.name) }
        return c.toXmlString()
    }

    /**
     * Quita los saltos continuos que ya no separan nada: alrededor de [sect], si dos secciones
     * seguidas tienen el mismo formato y la segunda empieza a continuación, sobra el salto.
     */
    private fun dropRedundantBreaks(sect: XmlElement) {
        var ref = sect
        repeat(3) {
            val list = sectionList()
            val k = list.indexOf(ref)
            if (k < 0) return
            var changed = false
            for (i in listOf(k, k - 1)) {
                val a = list.getOrNull(i) ?: continue
                val b = list.getOrNull(i + 1) ?: continue
                if (a.parent?.localName != "pPr") continue
                if (attr(child(b, "type"), "val") != "continuous") continue
                if (sectionKey(a) != sectionKey(b)) continue
                removeSectionBreak(a)
                if (a === ref) ref = b
                changed = true
                break
            }
            if (!changed) return
        }
    }

    /** Columnas de la sección del cursor (RF-030). */
    fun currentColumns(): Int = currentSection().columns

    private fun setCols(sect: XmlElement, n: Int) {
        val w = ns(sect)
        val cols = sectChild(sect, "cols")
        cols.setAttribute("${w}space", "708")
        if (n > 1) cols.setAttribute("${w}num", n.toString())
        else if (cols.attributes.any { it.localName == "num" }) cols.removeAttribute("${w}num")
    }

    /**
     * Columnas (RF-030), como Disposición > Columnas de Word: sin selección cambian toda la
     * sección del cursor; con selección, los párrafos seleccionados pasan a una sección propia
     * entre dos saltos de sección continuos (w:type="continuous"), y así el resto de la página
     * sigue como estaba.
     */
    fun setColumns(n: Int): Boolean {
        if (readOnly || paragraphs.isEmpty()) return false
        val s = selection
        if (s.isCollapsed) {
            val sect = sectPrAtCursor() ?: return false
            val b = body ?: return false
            return editIn(b, 0, b.children.size - 1) {
                setCols(sect, n)
                // Volver a una columna (o igualar con la sección de al lado) quita los saltos que sobran.
                dropRedundantBreaks(sect)
                s
            }
        }
        val body = root?.childElements?.firstOrNull { it.localName == "body" } ?: return false
        val p0 = element(s.start.paragraph)
        val p1 = element(s.end.paragraph)
        if (p0.parent !== body || p1.parent !== body) {
            notice = "Para poner columnas, la selección tiene que empezar y acabar fuera de una tabla."
            return false
        }
        select(Selection(s.end))
        val sect = sectPrAtCursor() ?: return false
        select(s)
        val owner = sect.parent?.takeIf { it.localName == "pPr" }?.parent ?: sect
        val siblings = body.childElements
        val prev = siblings.getOrNull(siblings.indexOf(p0) - 1)?.takeIf { it.localName == "p" }
        val prevHasSection = prev?.let { child(child(it, "pPr") ?: it, "sectPr") } != null
        val w = ns(body)
        val continuous = { e: XmlElement ->
            OoxmlEdit.setOrdered(e, OoxmlEdit.element("${w}type", "${w}val" to "continuous"), OoxmlEdit.SECTPR_ORDER)
        }
        return editIn(body, 0, body.children.size - 1) {
            val original = sect.deepCopy()
            // Antes de la selección: un salto continuo que cierra lo anterior como estaba.
            if (prev != null && !prevHasSection) {
                OoxmlEdit.setOrdered(OoxmlEdit.ensurePPr(prev), original.deepCopy(), OoxmlEdit.PPR_ORDER)
            }
            val target: XmlElement
            if (owner === p1) {
                // La selección ya acaba donde acaba su sección.
                setCols(sect, n)
                if (prev != null) continuous(sect)
                target = sect
            } else {
                val middle = original.deepCopy()
                setCols(middle, n)
                if (prev != null) continuous(middle)
                OoxmlEdit.setOrdered(OoxmlEdit.ensurePPr(p1), middle, OoxmlEdit.PPR_ORDER)
                // Lo que sigue a la selección empieza a continuación, en la misma página.
                continuous(sect)
                target = middle
            }
            // Si la selección queda igual que lo de alrededor (p. ej. de dos columnas a una), sobran los saltos.
            dropRedundantBreaks(target)
            s
        }
    }

    /** Salto de columna (Ctrl+Mayús+Intro, w:br w:type="column"), como el salto de página. */
    fun insertColumnBreak(): Boolean {
        if (paragraphs.isEmpty()) return false
        val s = selection
        return edit(selectionElements(s)) {
            var pos = deleteSelectionRaw(s) ?: return@edit null
            val w = ns(pos.p)
            pos = insertNodesRaw(pos, listOf(OoxmlEdit.element("${w}br", "${w}type" to "column")), 1, emptyList())
            pos = splitRaw(pos)
            Selection(pos.docPos)
        }
    }

    // ------------------------------------------------------------ Hipervínculos (RF-037, DOCX-008)

    /** Vínculo del documento: texto, dirección (web, correo) o marcador ("#nombre"), y su tramo. */
    data class HyperlinkInfo(val text: String, val address: String, val range: Selection)

    /** Parte que se está editando: el documento o el encabezado o pie abierto (RF-033). */
    private val storyPartName: String get() = story ?: document.mainPart.name

    /** w:hyperlink que contiene [node] dentro del párrafo [p], o null. */
    private fun enclosingHyperlink(node: XmlElement, p: XmlElement): XmlElement? {
        var n: XmlElement? = node
        while (n != null && n !== p) {
            if (n.localName == "hyperlink") return n
            n = n.parent
        }
        return null
    }

    private fun hyperlinkElementAt(pos: DocPos): XmlElement? {
        if (pos.paragraph !in paragraphs.indices) return null
        val p = element(pos.paragraph)
        val pieces = view.scan(p).pieces
        val piece = pieces.firstOrNull { it.start <= pos.offset && pos.offset < it.end }?.takeIf { enclosingHyperlink(it.node, p) != null }
            ?: pieces.lastOrNull { it.end == pos.offset && it.length > 0 }
            ?: return null
        return enclosingHyperlink(piece.node, p)
    }

    private fun addressOf(h: XmlElement): String {
        val id = h.attributes.firstOrNull { it.localName == "id" && it.prefix.isNotEmpty() && it.prefix != h.prefix }?.value
        val anchor = attr(h, "anchor")
        val target = id?.let { rid -> document.pkg.relationships(storyPartName).firstOrNull { it.id == rid }?.target } ?: ""
        return when {
            anchor != null && target.isEmpty() -> "#$anchor"
            anchor != null -> "$target#$anchor"
            else -> target
        }
    }

    /** Vínculo en [pos] (dentro o justo al final), o null. */
    fun hyperlinkAt(pos: DocPos = selection.focus): HyperlinkInfo? {
        val h = hyperlinkElementAt(pos) ?: return null
        val p = element(pos.paragraph)
        val src = view.scan(p)
        val inside = src.pieces.filter { enclosingHyperlink(it.node, p) === h }
        if (inside.isEmpty()) return null
        val a = inside.minOf { it.start }
        val b = inside.maxOf { it.end }
        return HyperlinkInfo(src.text.substring(a, b), addressOf(h), Selection(DocPos(pos.paragraph, a), DocPos(pos.paragraph, b)))
    }

    /** Prefijo del espacio de nombres de las relaciones en el documento (lo declara si falta). */
    private fun relPrefix(): String {
        val r = root ?: return "r"
        r.attributes.firstOrNull { it.name.startsWith("xmlns:") && it.value == REL_NS }?.let { return it.name.removePrefix("xmlns:") }
        r.setAttribute("xmlns:r", REL_NS)
        return "r"
    }

    private fun setHyperlinkTarget(h: XmlElement, address: String) {
        val w = ns(h)
        h.attributes.filter { it.localName == "id" && it.prefix.isNotEmpty() && it.prefix != h.prefix }.forEach { h.removeAttribute(it.name) }
        h.attributes.filter { it.localName == "anchor" || it.localName == "history" }.forEach { h.removeAttribute(it.name) }
        if (address.startsWith("#")) {
            h.setAttribute("${w}anchor", address.substring(1))
        } else {
            val rid = document.pkg.addExternalRelationship(storyPartName, HYPERLINK_REL, address)
            extraParts += com.procesadortexto.shared.docx.opc.OpcPackage.relationshipsPartName(storyPartName).removePrefix("/")
            h.setAttribute("${relPrefix()}:id", rid)
        }
        h.setAttribute("${w}history", "1")
    }

    private fun setRunStyle(run: XmlElement, styleId: String?) {
        if (styleId == null) return
        val w = ns(run)
        OoxmlEdit.setOrdered(OoxmlEdit.ensureRPr(run), OoxmlEdit.element("${w}rStyle", "${w}val" to styleId), OoxmlEdit.RPR_ORDER)
    }

    /**
     * Insertar o modificar un vínculo (Ctrl+K, RF-037), como Word: con el cursor en un vínculo,
     * cambia su dirección y su texto; si no, convierte la selección (o el texto nuevo) en un
     * w:hyperlink con su relación externa (o w:anchor para un marcador) y el estilo Hipervínculo.
     */
    fun setHyperlink(display: String, address: String): Boolean {
        if (readOnly || paragraphs.isEmpty()) return false
        val addr = normalizeAddress(address)
        if (addr.isEmpty()) return false
        val s = selection
        val existing = hyperlinkAt(s.start)?.takeIf {
            s.isCollapsed || (s.start.paragraph == s.end.paragraph && it.range.start <= s.start && s.end <= it.range.end)
        }
        val styleId = withDefinitions { it.ensureHyperlinkStyle() }
        if (existing != null) {
            val i = existing.range.start.paragraph
            val h = hyperlinkElementAt(existing.range.start) ?: return false
            val text = display.ifEmpty { existing.text }
            return edit(listOf(element(i))) {
                setHyperlinkTarget(h, addr)
                if (text != existing.text) {
                    val w = ns(h)
                    val first = h.descendantsAndSelf().firstOrNull { it.localName == "r" }
                    val run = OoxmlEdit.newRun(w, first?.let { child(it, "rPr") })
                    run.addChild(OoxmlEdit.newText(w, text))
                    for (n in h.childElements) if (n.localName != "bookmarkStart" && n.localName != "bookmarkEnd") h.removeChild(n)
                    h.addChild(run)
                    setRunStyle(run, styleId)
                }
                Selection(DocPos(i, existing.range.start.offset + text.length))
            }
        }
        if (s.start.paragraph != s.end.paragraph || cellSelection(s) != null) {
            notice = "Para crear un vínculo, selecciona texto de un solo párrafo."
            return false
        }
        val i = s.start.paragraph
        val selected = source(i).text.substring(s.start.offset, s.end.offset)
        val text = display.ifEmpty { selected.ifEmpty { address.trim() } }
        return edit(listOf(element(i))) {
            val p = element(i)
            val w = ns(p)
            val h = XmlElement("${w}hyperlink")
            setHyperlinkTarget(h, addr)
            if (!s.isCollapsed && text == selected) {
                // Se envuelven los runs seleccionados: conservan su formato, como en Word.
                val runs = isolateRuns(p, s.start.offset, s.end.offset)
                val parent = runs.firstOrNull()?.parent
                if (parent != null && runs.all { it.parent === parent } && enclosingHyperlink(runs.first(), p) == null) {
                    val idx = runs.map { parent.indexOf(it) }
                    val slice = parent.children.subList(idx.min(), idx.max() + 1).toList()
                    parent.addChild(h, idx.min())
                    for (n in slice) h.addChild(n)
                    for (r in runs) setRunStyle(r, styleId)
                    return@edit Selection(s.end)
                }
            }
            val pos = deleteSelectionRaw(s) ?: return@edit null
            val t = OoxmlEdit.newText(w, text)
            insertNodesRaw(pos, listOf(t), text.length, emptyList())
            val run = t.parent ?: return@edit null
            enclosingHyperlink(run, p)?.let { outer ->
                // Dentro de otro vínculo no puede ir uno nuevo: se pone detrás.
                OoxmlEdit.insertAfter(outer, run)
            }
            OoxmlEdit.insertBefore(run, h)
            h.addChild(run)
            setRunStyle(run, styleId)
            Selection(DocPos(i, s.start.offset + text.length))
        }
    }

    /** Quitar vínculo: el texto se queda, sin el w:hyperlink ni el estilo Hipervínculo. */
    fun removeHyperlink(): Boolean {
        if (readOnly) return false
        val info = hyperlinkAt(selection.start) ?: return false
        val i = info.range.start.paragraph
        val h = hyperlinkElementAt(info.range.start) ?: return false
        val styleId = definitions().hyperlinkStyleId()
        val s = selection
        return edit(listOf(element(i))) {
            val parent = h.parent ?: return@edit null
            var idx = parent.indexOf(h)
            val moved = h.children.toList()
            for (n in moved) parent.addChild(n, idx++)
            parent.removeChild(h)
            for (n in moved) if (n is XmlElement) for (r in n.descendantsAndSelf().filter { it.localName == "r" }) {
                val rPr = child(r, "rPr") ?: continue
                child(rPr, "rStyle")?.takeIf { attr(it, "val") == styleId }?.let { rPr.removeChild(it) }
                if (rPr.childElements.isEmpty()) r.removeChild(rPr)
            }
            s
        }
    }

    /** Posición del marcador [name] (w:bookmarkStart), para seguir vínculos internos (DOCX-008). */
    fun bookmarkPosition(name: String): DocPos? {
        for (i in paragraphs.indices) {
            val p = element(i)
            if (p.descendantsAndSelf().any { it.localName == "bookmarkStart" && attr(it, "name") == name }) return DocPos(i, 0)
        }
        return null
    }

    // ------------------------------------------------------------ Títulos y referencias cruzadas (RF-043)

    /** Qué muestra una referencia cruzada, como en el cuadro de Word. */
    enum class RefContent { TEXT, LABEL_NUMBER, PAGE }

    /** Elemento al que se puede hacer referencia: párrafo y texto que se ve en la lista. */
    data class RefTarget(val paragraph: Int, val text: String, val element: XmlElement? = null)

    /** Campo SEQ de un título: rótulo, párrafo, w:t de su resultado y run de su w:fldChar end. */
    private class SeqField(val label: String, val p: XmlElement, val results: List<XmlElement>, val endRun: XmlElement?)

    private class OpenField(val instr: StringBuilder = StringBuilder(), var separated: Boolean = false, val results: ArrayList<XmlElement> = ArrayList(), val beginRun: XmlElement? = null)

    /** Campo complejo de [container]: instrucción, w:t de su resultado, run de su w:fldChar end y párrafo. */
    private class FieldInfo(val instr: String, val results: List<XmlElement>, val endRun: XmlElement?, val p: XmlElement, val beginRun: XmlElement? = null) {
        val parts: List<String> get() = instr.trim().split(Regex("\\s+"))
        val kind: String get() = parts.firstOrNull()?.uppercase() ?: ""
    }

    /** Campos complejos (solo los de primer nivel) de cada párrafo de [container], en orden. */
    private fun fieldsIn(container: XmlElement): List<FieldInfo> {
        val out = ArrayList<FieldInfo>()
        for (p in container.descendantsAndSelf().filter { it.localName == "p" }.toList()) {
            val stack = ArrayList<OpenField>()
            for (e in ownNodes(p)) {
                when (e.localName) {
                    "fldChar" -> when (attr(e, "fldCharType")) {
                        "begin" -> stack += OpenField(beginRun = OoxmlEdit.runOf(e))
                        "separate" -> stack.lastOrNull()?.separated = true
                        "end" -> stack.removeLastOrNull()?.let { f -> if (stack.isEmpty()) out += FieldInfo(f.instr.toString(), f.results, OoxmlEdit.runOf(e), p, f.beginRun) }
                    }
                    "instrText" -> stack.lastOrNull()?.takeIf { !it.separated }?.instr?.append(OoxmlEdit.textOf(e))
                    "t" -> if (stack.size == 1 && stack[0].separated) stack[0].results += e
                }
            }
        }
        return out
    }

    /**
     * [p] y sus descendientes sin entrar en los párrafos de otros cuadros de texto que tenga dentro
     * (wps:txbx de un grupo, p. ej. el título de una imagen flotante, RF-043): esos son otro párrafo.
     */
    private fun ownNodes(p: XmlElement): Sequence<XmlElement> = sequence {
        val stack = ArrayDeque<XmlElement>()
        stack.addLast(p)
        while (stack.isNotEmpty()) {
            val e = stack.removeLast()
            yield(e)
            val kids = e.childElements
            for (k in kids.indices.reversed()) kids[k].takeIf { it.localName != "p" && it.localName != "txbxContent" }?.let { stack.addLast(it) }
        }
    }

    /** Campos SEQ de [container], en el orden del documento. */
    private fun seqFields(container: XmlElement): List<SeqField> =
        fieldsIn(container).filter { it.kind == "SEQ" && it.parts.size >= 2 }.map { SeqField(it.parts[1].trim('"'), it.p, it.results, it.endRun) }

    /** Marcador al que apunta el campo REF o PAGEREF que hay en [pos] (Ctrl+clic lo sigue, como Word), o null. */
    fun fieldBookmarkAt(pos: DocPos): String? {
        val p = paragraphs.getOrNull(pos.paragraph)?.source?.element ?: return null
        val fields = fieldsIn(p).filter { (it.kind == "REF" || it.kind == "PAGEREF") && it.parts.size >= 2 }
        if (fields.isEmpty()) return null
        val pieces = view.scan(p).pieces
        for (f in fields) {
            val ranges = pieces.filter { pc -> f.results.any { it === pc.node } }
            if (ranges.isEmpty()) continue
            if (pos.offset >= ranges.minOf { it.start } && pos.offset <= ranges.maxOf { it.end }) return f.parts[1]
        }
        return null
    }

    /** El cursor está en un campo que se puede actualizar (SEQ, REF o PAGEREF). */
    fun inUpdatableField(pos: DocPos = selection.focus): Boolean {
        val p = paragraphs.getOrNull(pos.paragraph)?.source?.element ?: return false
        val pieces = view.scan(p).pieces
        return fieldsIn(p).filter { it.kind in UPDATABLE_FIELDS }.any { f ->
            val r = pieces.filter { pc -> f.results.any { it === pc.node } }
            r.isNotEmpty() && pos.offset >= r.minOf { it.start } && pos.offset <= r.maxOf { it.end }
        }
    }

    /** Texto que hay dentro del marcador [name] (como el resultado de un campo REF de Word), o null si no existe. */
    private fun bookmarkText(name: String): String? {
        val r = root ?: return null
        val start = r.descendantsAndSelf().firstOrNull { it.localName == "bookmarkStart" && attr(it, "name") == name } ?: return null
        val id = attr(start, "id")
        val sb = StringBuilder()
        var inside = false
        for (e in r.descendantsAndSelf()) {
            if (e === start) { inside = true; continue }
            if (!inside) continue
            if (e.localName == "bookmarkEnd" && attr(e, "id") == id) break
            if (e.localName == "t") sb.append(OoxmlEdit.textOf(e))
            else if (e.localName == "tab") sb.append(' ')
        }
        return sb.toString().trim()
    }

    /**
     * Actualizar campos (F9, RF-043): vuelve a numerar los títulos y pone al día las referencias
     * cruzadas (REF con el texto del marcador, PAGEREF con su página). Un marcador que ya no existe
     * deja el aviso de Word "¡Error! No se encuentra el origen de la referencia.". Un paso de deshacer.
     */
    fun updateFields(): Boolean {
        if (readOnly || paragraphs.isEmpty()) return false
        val b = body ?: return false
        val pageOfParagraph = HashMap<Int, Int>()
        for ((k, pg) in pages.withIndex()) for (item in pg.items) if (item is CaretLine) pageOfParagraph.putIfAbsent(item.paragraph, k + 1)
        val s = selection
        var changed = false
        val ok = editIn(b, 0, b.children.size - 1) {
            changed = renumberCaptions()
            for (f in fieldsIn(b).filter { (it.kind == "REF" || it.kind == "PAGEREF") && it.parts.size >= 2 }) {
                val name = f.parts[1]
                // Un marcador que se ha quedado vacío (se borró el título al que apuntaba) cuenta como perdido:
                // la referencia muestra el error en vez de desaparecer (revisión 8 de la 0.30.0).
                val alive = !bookmarkText(name).isNullOrEmpty()
                val value = if (!alive) null else if (f.kind == "PAGEREF") {
                    bookmarkPosition(name)?.let { pos -> (pageOfParagraph[pos.paragraph] ?: 1).toString() }
                } else {
                    bookmarkText(name)
                }
                val first = f.results.firstOrNull() ?: continue
                val text = value ?: REF_ERROR
                if (OoxmlEdit.textOf(first) != text) { OoxmlEdit.setText(first, text); changed = true }
                for (t in f.results.drop(1)) if (OoxmlEdit.textOf(t).isNotEmpty()) { OoxmlEdit.setText(t, ""); changed = true }
                // En rojo y negrita mientras no se arregle o se elimine (Ocram, 2026-12-15).
                if (markFieldError(first, value == null)) changed = true
            }
            s
        }
        // Ya estaba al día: sin paso de deshacer vacío.
        if (ok && !changed) undoStack.removeLastOrNull()
        return ok && changed
    }

    /**
     * Cambia el nombre de un rótulo de título (Ilustración → Figura, RF-043): el texto delante del
     * número y la instrucción { SEQ … } de todos sus títulos; las referencias se actualizan después.
     */
    fun renameCaptionLabel(old: String, new: String): Boolean {
        val name = new.trim()
        if (readOnly || name.isEmpty() || name.any { it.isWhitespace() } || name == old) return false
        val b = body ?: return false
        val fields = fieldsIn(b).filter { it.kind == "SEQ" && it.parts.size >= 2 && it.parts[1].trim('"').equals(old, ignoreCase = true) }
        if (fields.isEmpty()) return false
        val s = selection
        val ok = editIn(b, 0, b.children.size - 1) {
            for (f in fields) relabel(f, old, name)
            s
        }
        if (ok && updateFields()) undoStack.last().linked = true
        return ok
    }

    /**
     * Pone (o quita) el formato de error, rojo y negrita, al run del resultado [t] de una
     * referencia cruzada. Solo quita el que puso la app: color FF0000 con negrita. true si cambia.
     */
    private fun markFieldError(t: XmlElement, error: Boolean): Boolean {
        val run = OoxmlEdit.runOf(t) ?: return false
        val w = ns(run)
        val rPr = child(run, "rPr")
        val red = rPr?.let { child(it, "color") }?.let { attr(it, "val")?.equals(ERROR_COLOR, ignoreCase = true) } == true
        val bold = rPr?.let { child(it, "b") } != null
        if (error) {
            if (red && bold) return false
            val pr = rPr ?: XmlElement("${w}rPr").also { run.addChild(it, 0) }
            if (!bold) OoxmlEdit.setOrdered(pr, XmlElement("${w}b"), OoxmlEdit.RPR_ORDER)
            if (!red) OoxmlEdit.setOrdered(pr, XmlElement("${w}color").also { it.setAttribute("${w}val", ERROR_COLOR) }, OoxmlEdit.RPR_ORDER)
            return true
        }
        if (!(red && bold) || rPr == null) return false
        child(rPr, "color")?.let { rPr.removeChild(it) }
        child(rPr, "b")?.let { rPr.removeChild(it) }
        if (rPr.childElements.isEmpty()) run.removeChild(rPr)
        return true
    }

    /** Vuelve a numerar los títulos (campos SEQ) de cada rótulo en el orden del documento. */
    private fun renumberCaptions(): Boolean {
        val b = body ?: return false
        val counters = HashMap<String, Int>()
        var changed = false
        for (f in seqFields(b)) {
            val n = (counters[f.label.lowercase()] ?: 0) + 1
            counters[f.label.lowercase()] = n
            val first = f.results.firstOrNull() ?: continue
            // Texto escrito dentro del resultado por versiones anteriores (antes de la 0.29.0 lo
            // escrito tras el número entraba en el campo): se saca detrás del campo para que
            // actualizar no lo borre (revisión 6 de la 0.29.0).
            val old = f.results.joinToString("") { OoxmlEdit.textOf(it) }
            val extra = Regex("^\\s*[0-9]+(.*)$", RegexOption.DOT_MATCHES_ALL).find(old)?.groupValues?.get(1).orEmpty()
            if (extra.isNotEmpty() && f.endRun != null) { moveOutOfField(f.endRun, f.results.last(), extra); changed = true }
            if (OoxmlEdit.textOf(first) != n.toString()) { OoxmlEdit.setText(first, n.toString()); changed = true }
            for (t in f.results.drop(1)) if (OoxmlEdit.textOf(t).isNotEmpty()) { OoxmlEdit.setText(t, ""); changed = true }
        }
        return changed
    }

    /** Run con [text] detrás del campo que acaba en [endRun] (y de los finales de marcador pegados a él). */
    private fun moveOutOfField(endRun: XmlElement, styleFrom: XmlElement, text: String) {
        val w = ns(endRun)
        val run = OoxmlEdit.newRun(w, OoxmlEdit.runOf(styleFrom)?.let { child(it, "rPr") })
        run.addChild(OoxmlEdit.newText(w, text))
        if (endRun.parent == null) return
        OoxmlEdit.insertAfter(afterBookmarkEnds(endRun), run)
    }

    /** [node] o el último w:bookmarkEnd que lo sigue sin nada en medio. */
    private fun afterBookmarkEnds(node: XmlElement): XmlElement {
        val parent = node.parent ?: return node
        var after = node
        while (true) {
            val next = parent.children.getOrNull(parent.children.indexOf(after) + 1) as? XmlElement ?: break
            if (next.localName != "bookmarkEnd") break
            after = next
        }
        return after
    }

    /** Número que llevaría un título nuevo de [label] detrás del cursor (para la vista previa del cuadro). */
    fun nextCaptionNumber(label: String, above: Boolean = false): Int {
        val b = body ?: return 1
        val top = paragraphs.getOrNull(selection.focus.paragraph)?.let { topLevel(element(selection.focus.paragraph)) } ?: return 1
        val limit = b.indexOf(top) + if (above) 0 else 1
        return 1 + seqFields(b).count { f -> f.label.equals(label, ignoreCase = true) && topLevel(f.p)?.let { b.indexOf(it) < limit } == true }
    }

    /**
     * Insertar título (RF-043): párrafo con estilo Descripción debajo (o encima) del párrafo, la
     * tabla o la imagen del cursor, con "Rótulo " + campo { SEQ Rótulo \* ARABIC } + [extra], como
     * Word. Los títulos siguientes del mismo rótulo se renumeran.
     */
    fun insertCaption(label: String, typed: String, above: Boolean): Boolean {
        val extra = captionTail(typed)
        if (readOnly || story != null || paragraphs.isEmpty()) return false
        val b = body ?: return false
        val top = topLevel(element(selection.focus.paragraph)) ?: return false
        val idx = b.indexOf(top)
        val styleId = withDefinitions { it.ensureCaptionStyle() }
        val w = ns(b)
        var created: XmlElement? = null
        val s = selection
        val ok = editIn(b, idx, b.children.size - 1) {
            fun run(vararg c: XmlElement) = XmlElement("${w}r").apply { c.forEach { addChild(it) } }
            fun fld(type: String) = OoxmlEdit.element("${w}fldChar", "${w}fldCharType" to type)
            val p = XmlElement("${w}p").apply {
                if (styleId != null) addChild(XmlElement("${w}pPr").apply { addChild(OoxmlEdit.element("${w}pStyle", "${w}val" to styleId)) })
                addChild(run(OoxmlEdit.newText(w, "$label ")))
                addChild(run(fld("begin")))
                addChild(run(XmlElement("${w}instrText").also { OoxmlEdit.setText(it, " SEQ $label \\* ARABIC ") }))
                addChild(run(fld("separate")))
                addChild(XmlElement("${w}r").apply {
                    addChild(XmlElement("${w}rPr").apply { addChild(XmlElement("${w}noProof")) })
                    addChild(OoxmlEdit.newText(w, "1"))
                })
                addChild(run(fld("end")))
                if (extra.isNotEmpty()) addChild(run(OoxmlEdit.newText(w, extra)))
            }
            // Imagen seleccionada con más contenido en su párrafo (otra imagen detrás o delante, quizá
            // tras un salto de línea): el párrafo se parte para que el título quede justo debajo (o
            // encima) de ella, como pidió Ocram (2026-12-11).
            val i = s.start.paragraph
            val objectSelected = !s.isCollapsed && s.start.paragraph == s.end.paragraph && s.end.offset - s.start.offset == 1 &&
                source(i).text.getOrNull(s.start.offset) == '\uFFFC'
            val imageSelected = objectSelected && element(i).parent === b
            // Imagen flotante: el título va en un cuadro de texto agrupado con ella, para que se mueva
            // con la imagen, como hace Word al agruparlos (revisión de la 0.30.1).
            val floating = if (objectSelected) drawingAt(i, s.start.offset)?.takeIf { frameOf(it)?.localName == "anchor" } else null
            if (floating != null) {
                // Solo es un título si tiene su campo SEQ: un cuadro de texto cualquiera del dibujo no lo es.
                if (fieldsIn(floating).any { it.kind == "SEQ" && it.parts.size >= 2 }) {
                    notice = "Esta imagen ya tiene un título."
                    return@editIn null
                }
                if (!fillEmptyTextBox(floating, p) && !groupWithCaption(floating, p, above, label.length + 3 + extra.length)) {
                    notice = "No se puede poner un título a este dibujo."
                    return@editIn null
                }
                created = p
                renumberCaptions()
                return@editIn s
            }
            var at = idx + if (above) 0 else 1
            if (imageSelected) {
                val pe = element(i)
                val len = paragraphLength(i)
                if (!above && s.end.offset < len) {
                    if (source(i).text.getOrNull(s.end.offset) == '\n') deleteInParagraph(pe, s.end.offset, s.end.offset + 1)
                    splitRaw(RawPos(pe, s.end.offset, i))
                    at = b.indexOf(pe)
                } else if (above && s.start.offset > 0) {
                    var cut = s.start.offset
                    if (source(i).text.getOrNull(cut - 1) == '\n') { deleteInParagraph(pe, cut - 1, cut); cut-- }
                    splitRaw(RawPos(pe, cut, i))
                    at = b.indexOf(pe)
                }
            }
            b.addChild(p, at)
            created = p
            renumberCaptions()
            s
        }
        if (!ok) return false
        val i = paragraphs.indexOfFirst { it.source?.element === created }
        if (i >= 0) select(Selection(DocPos(i, paragraphLength(i))))
        return true
    }

    /**
     * Cuadro de texto sin texto dentro del grupo [d] (el que queda al borrar a mano un título): el
     * título nuevo [caption] ocupa su sitio. false si no hay ninguno.
     */
    private fun fillEmptyTextBox(d: XmlElement, caption: XmlElement): Boolean {
        val content = d.descendantsAndSelf().firstOrNull { c ->
            c.localName == "txbxContent" && ancestor(c, "wgp") != null &&
                ancestor(c, "wsp")?.childElements?.firstOrNull { it.localName == "cNvSpPr" }?.let { attr(it, "txBox") } == "1" &&
                c.descendantsAndSelf().none { it.localName == "drawing" || it.localName == "pict" || it.localName == "tbl" || it.localName == "oMath" } &&
                c.descendantsAndSelf().filter { it.localName == "t" }.all { OoxmlEdit.textOf(it).isBlank() }
        } ?: return false
        val at = content.childElements.firstOrNull { it.localName == "p" }?.let { content.indexOf(it) } ?: 0
        content.childElements.filter { it.localName == "p" }.toList().forEach { content.removeChild(it) }
        content.addChild(caption, at)
        return true
    }

    /**
     * Agrupa el dibujo flotante [d] (w:drawing con wp:anchor) con un cuadro de texto (wps:wsp con
     * wps:txbx) que lleva el párrafo [caption] debajo (o encima), como hace Word: una imagen o una
     * forma suelta pasan a un grupo (wpg:wgp) dentro de mc:AlternateContent; en un grupo que ya
     * existe se añade el cuadro y el grupo crece. Se mueve y ajusta todo como una sola imagen.
     * [chars] es la longitud aproximada del título, para el alto del cuadro. false si no se puede.
     */
    private fun groupWithCaption(d: XmlElement, caption: XmlElement, above: Boolean, chars: Int): Boolean {
        val anchor = frameOf(d) ?: return false
        val graphic = anchor.childElements.firstOrNull { it.localName == "graphic" } ?: return false
        val data = graphic.childElements.firstOrNull { it.localName == "graphicData" } ?: return false
        val shown = data.childElements.firstOrNull { it.localName == "pic" || it.localName == "wsp" || it.localName == "wgp" } ?: return false
        val extent = anchor.childElements.firstOrNull { it.localName == "extent" } ?: return false
        val cx = attr(extent, "cx")?.toLongOrNull() ?: return false
        val oldH = attr(extent, "cy")?.toLongOrNull() ?: return false
        // Alto del cuadro: las líneas que ocupará el título con la letra de Descripción (9 pt).
        val widthPt = cx / 12700f
        val perLine = (widthPt / 4.6f).toInt().coerceAtLeast(1)
        val lines = (chars + perLine - 1) / perLine
        val boxH = (lines.coerceAtLeast(1) * 9f * 1.25f * 12700f + 3f * 12700f).roundToInt().toLong()
        val totalH = oldH + boxH
        val a = prefixFor(A_NS, "a")
        val wpg = prefixFor(WPG_NS, "wpg")
        val wps = prefixFor(WPS_NS, "wps")
        val mc = prefixFor(MC_NS, "mc")
        fun e(n: String, vararg at: Pair<String, String>) = OoxmlEdit.element(n, *at)
        fun XmlElement.kid(n: String) = childElements.firstOrNull { it.localName == n }
        fun put(el: XmlElement, n: String, v: Long) = el.setAttribute(el.attributes.firstOrNull { it.localName == n }?.name ?: n, v.toString())
        fun num(el: XmlElement?, n: String): Long? = el?.let { attr(it, n)?.toDoubleOrNull()?.toLong() }
        val ids = allRoots().flatMap { it.descendantsAndSelf().filter { x -> x.localName == "docPr" || x.localName == "cNvPr" } }.mapNotNull { attr(it, "id")?.toIntOrNull() }
        var nextId = (ids.maxOrNull() ?: 0) + 1

        fun captionBox(x: Long, y: Long, w: Long, h: Long): XmlElement {
            val id = (nextId++).toString()
            return e("$wps:wsp").apply {
                addChild(e("$wps:cNvPr", "id" to id, "name" to "Cuadro de texto $id"))
                addChild(e("$wps:cNvSpPr", "txBox" to "1"))
                addChild(e("$wps:spPr").apply {
                    addChild(e("$a:xfrm").apply {
                        addChild(e("$a:off", "x" to x.toString(), "y" to y.toString()))
                        addChild(e("$a:ext", "cx" to w.toString(), "cy" to h.toString()))
                    })
                    addChild(e("$a:prstGeom", "prst" to "rect").apply { addChild(e("$a:avLst")) })
                    addChild(e("$a:noFill"))
                    addChild(e("$a:ln").apply { addChild(e("$a:noFill")) })
                })
                addChild(e("$wps:txbx").apply {
                    addChild(XmlElement("${ns(caption)}txbxContent").apply { addChild(caption) })
                })
                addChild(e("$wps:bodyPr", "rot" to "0", "vert" to "horz", "wrap" to "square", "lIns" to "0", "tIns" to "0", "rIns" to "0", "bIns" to "0", "anchor" to "t", "anchorCtr" to "0").apply {
                    addChild(e("$a:spAutoFit"))
                })
            }
        }

        if (shown.localName == "wgp") {
            // Grupo que ya existe: el cuadro va en las coordenadas de sus hijos (chOff/chExt).
            val xfrm = shown.kid("grpSpPr")?.kid("xfrm") ?: return false
            val ext = xfrm.kid("ext") ?: return false
            val extH = num(ext, "cy") ?: return false
            val chExt = xfrm.kid("chExt")
            val chOff = xfrm.kid("chOff")
            val childW = num(chExt ?: ext, "cx")?.takeIf { it > 0 } ?: return false
            val childH = num(chExt ?: ext, "cy")?.takeIf { it > 0 } ?: return false
            val x0 = num(chOff, "x") ?: 0L
            val y0 = num(chOff, "y") ?: 0L
            fun scaled(total: Long) = (boxH.toDouble() * total / oldH.coerceAtLeast(1)).toLong().coerceAtLeast(1)
            val h = scaled(childH)
            shown.addChild(captionBox(x0, if (above) y0 - h else y0 + childH, childW, h))
            if (above) {
                if (chOff != null) put(chOff, "y", y0 - h)
                else xfrm.addChild(e("$a:chOff", "x" to x0.toString(), "y" to (y0 - h).toString()), xfrm.indexOf(ext) + 1)
            }
            if (chExt != null) put(chExt, "cy", childH + h)
            else xfrm.addChild(e("$a:chExt", "cx" to childW.toString(), "cy" to (childH + h).toString()))
            put(ext, "cy", extH + scaled(extH))
        } else {
            // La imagen o la forma, dentro del grupo, en su sitio; conserva su giro y sus volteos.
            val spPr = shown.kid("spPr") ?: return false
            val old = spPr.kid("xfrm")
            val xfrm = e("$a:xfrm").apply {
                for (n in listOf("rot", "flipH", "flipV")) old?.let { attr(it, n) }?.let { setAttribute(n, it) }
                addChild(e("$a:off", "x" to "0", "y" to (if (above) boxH else 0L).toString()))
                addChild(e("$a:ext", "cx" to cx.toString(), "cy" to oldH.toString()))
            }
            old?.let { spPr.removeChild(it) }
            spPr.addChild(xfrm, 0)
            if (shown.localName == "wsp" && shown.kid("cNvPr") == null) {
                val id = (nextId++).toString()
                shown.addChild(e("${shown.name.substringBefore(':', wps)}:cNvPr", "id" to id, "name" to "Forma $id"), 0)
            }
            val group = e("$wpg:wgp").apply {
                addChild(e("$wpg:cNvGrpSpPr"))
                addChild(e("$wpg:grpSpPr").apply {
                    addChild(e("$a:xfrm").apply {
                        addChild(e("$a:off", "x" to "0", "y" to "0"))
                        addChild(e("$a:ext", "cx" to cx.toString(), "cy" to totalH.toString()))
                        addChild(e("$a:chOff", "x" to "0", "y" to "0"))
                        addChild(e("$a:chExt", "cx" to cx.toString(), "cy" to totalH.toString()))
                    })
                })
            }
            for (c in data.children.toList()) data.removeChild(c)
            group.addChild(shown)
            group.addChild(captionBox(0L, if (above) 0L else oldH, cx, boxH))
            data.setAttribute("uri", WPG_NS)
            data.addChild(group)
        }
        put(extent, "cy", totalH)
        // Como Word: mc:AlternateContent con la opción que exige wpg.
        val run = d.parent ?: return true
        if (run.localName == "Choice") {
            run.setAttribute("Requires", wpg)
        } else {
            val i = run.indexOf(d)
            val alt = e("$mc:AlternateContent").apply {
                addChild(e("$mc:Choice", "Requires" to wpg).apply { addChild(d) })
            }
            run.addChild(alt, i)
        }
        return true
    }

    /**
     * Quita del dibujo el cuadro del título [captionP]. Si en el grupo solo queda una imagen o una
     * forma, se deshace el grupo; si hay más cosas, se quedan como estaban y el grupo encoge.
     */
    private fun ungroupCaption(captionP: XmlElement): Boolean {
        fun XmlElement.kid(n: String) = childElements.firstOrNull { it.localName == n }
        fun num(el: XmlElement?, n: String): Float? = el?.let { attr(it, n)?.toFloatOrNull() }
        fun put(el: XmlElement, n: String, v: Float) = el.setAttribute(el.attributes.firstOrNull { it.localName == n }?.name ?: n, v.roundToInt().toString())
        val box = generateSequence(captionP) { it.parent }.firstOrNull { it.localName == "wsp" } ?: return false
        val content = captionP.parent ?: return false
        // El cuadro tiene más texto que el título: se quita solo su párrafo.
        if (content.childElements.any { it !== captionP && it.localName != "sectPr" && paragraphHasContent(it) }) {
            content.removeChild(captionP)
            return true
        }
        val group = box.parent?.takeIf { it.localName == "wgp" }
        if (group == null) {
            // Cuadro de texto suelto (o en un grupo interior): se queda, vacío.
            val w = ns(captionP)
            val at = content.indexOf(captionP)
            content.removeChild(captionP)
            if (content.childElements.none { it.localName == "p" }) content.addChild(XmlElement("${w}p"), at)
            return true
        }
        val data = group.parent?.takeIf { it.localName == "graphicData" } ?: return false
        val anchor = generateSequence(data) { it.parent }.firstOrNull { it.localName == "anchor" || it.localName == "inline" } ?: return false
        val extent = anchor.kid("extent") ?: return false
        val gx = group.kid("grpSpPr")?.kid("xfrm")
        val gext = gx?.kid("ext")
        val chOff = gx?.kid("chOff")
        val chExt = gx?.kid("chExt")
        val ecx = num(extent, "cx") ?: return false
        val ecy = num(extent, "cy") ?: return false
        val childW = num(chExt ?: gext, "cx")?.takeIf { it > 0f } ?: ecx
        val childH = num(chExt ?: gext, "cy")?.takeIf { it > 0f } ?: ecy
        val others = group.childElements.filter { it !== box && it.localName !in setOf("cNvPr", "cNvGrpSpPr", "grpSpPr", "extLst") }
        val only = others.singleOrNull()?.takeIf { it.localName == "pic" || it.localName == "wsp" }
        if (only == null) {
            // Quedan varias cosas: el grupo encoge si el cuadro ocupaba su borde de arriba o de abajo.
            val bx = box.kid("spPr")?.kid("xfrm")
            val top = num(bx?.kid("off"), "y")
            val h = num(bx?.kid("ext"), "cy")
            val y0 = num(chOff, "y") ?: 0f
            group.removeChild(box)
            if (top != null && h != null && chExt != null && gext != null && h < childH) {
                val atTop = abs(top - y0) < 2f
                val atBottom = abs(top + h - y0 - childH) < 2f
                val free = others.all { o ->
                    val x = (o.kid("spPr") ?: o.kid("grpSpPr"))?.kid("xfrm")
                    val oy = num(x?.kid("off"), "y")
                    val oh = num(x?.kid("ext"), "cy")
                    oy != null && oh != null && (if (atTop) oy >= y0 + h - 2f else oy + oh <= y0 + childH - h + 2f)
                }
                if ((atTop || atBottom) && free) {
                    val k = (childH - h) / childH
                    put(chExt, "cy", childH - h)
                    if (atTop && chOff != null) put(chOff, "y", y0 + h)
                    put(gext, "cy", (num(gext, "cy") ?: ecy) * k)
                    put(extent, "cy", ecy * k)
                }
            }
            return true
        }
        val pxfrm = only.kid("spPr")?.kid("xfrm")
        val pext = pxfrm?.kid("ext")
        val w = (num(pext, "cx") ?: childW) * ecx / childW
        val h = (num(pext, "cy") ?: childH) * ecy / childH
        pxfrm?.kid("off")?.let { it.setAttribute("x", "0"); it.setAttribute("y", "0") }
        pext?.let { put(it, "cx", w); put(it, "cy", h) }
        data.removeChild(group)
        data.setAttribute("uri", if (only.localName == "pic") PIC_NS else WPS_NS)
        data.addChild(only)
        put(extent, "cx", w)
        put(extent, "cy", h)
        val drawing = anchor.parent ?: return true
        val choice = drawing.parent?.takeIf { it.localName == "Choice" } ?: return true
        if (only.localName == "wsp") {
            choice.setAttribute("Requires", prefixFor(WPS_NS, "wps"))
            return true
        }
        // Una imagen, fuera de mc:AlternateContent: vuelve a ser un w:drawing normal.
        val alt = choice.parent?.takeIf { it.localName == "AlternateContent" } ?: return true
        val run = alt.parent ?: return true
        run.addChild(drawing, run.indexOf(alt))
        run.removeChild(alt)
        return true
    }

    /** Un párrafo (o tabla) con texto u objetos, aunque no se vea su formato. */
    private fun paragraphHasContent(p: XmlElement): Boolean = p.descendantsAndSelf().any {
        it.localName == "drawing" || it.localName == "pict" || it.localName == "oMath" || (it.localName == "t" && OoxmlEdit.textOf(it).isNotEmpty())
    }

    /** Elementos a los que se puede hacer referencia: títulos del documento ("Título") o títulos de un rótulo. */
    fun crossRefTargets(kind: String): List<RefTarget> {
        if (kind == HEADING_KIND) return headings().map { RefTarget(it.paragraph, it.text) }
        val b = body ?: return emptyList()
        return seqFields(b).filter { it.label.equals(kind, ignoreCase = true) }.mapNotNull { f ->
            val i = paragraphOf(f.p)
            if (i >= 0 && !inTextBox(f.p)) return@mapNotNull RefTarget(i, source(i).text.replace('\t', ' ').replace('\n', ' ').replace("\uFFFC", "").trim())
            // Título en el cuadro de texto de una imagen flotante.
            val host = hostParagraph(f.p).takeIf { it >= 0 } ?: return@mapNotNull null
            RefTarget(host, paragraphText(f.p), f.p)
        }
    }

    // ---------------------------------------- Gestores de títulos y referencias (RF-043, revisión de la 0.29.0)

    /**
     * Título del documento: rótulo, número que se ve, texto tras el número, párrafo y posición del
     * número. [index] es su orden entre todos los títulos; [empty] marca los que no tienen texto
     * visible (campos que quedaron al borrar un título con versiones anteriores).
     */
    data class CaptionEntry(
        val index: Int, val label: String, val number: String, val text: String, val paragraph: Int,
        val start: Int, val end: Int, val empty: Boolean,
        /** Título en un cuadro de texto agrupado con una imagen flotante: [start]..[end] es la imagen. */
        val boxed: Boolean = false,
        /** Párrafo del propio título (en un cuadro de texto, distinto de [paragraph]); -1 si no se sabe. */
        val own: Int = paragraph,
    ) {
        val display: String get() = if (empty) "$label (título vacío)" else "$label $number$text".trim()
    }

    /** Referencia cruzada: campo REF o PAGEREF, lo que muestra y adónde apunta ([targetParagraph] null = destino perdido). */
    data class RefEntry(
        val index: Int, val paragraph: Int, val start: Int, val end: Int, val bookmark: String, val shown: String,
        val content: RefContent, val targetParagraph: Int?, val targetText: String?, val targetKind: String?,
    ) {
        val broken: Boolean get() = targetParagraph == null
    }

    /** Aviso de Actualizar campos: dónde está ([paragraph], [offset]) y qué pasa. */
    data class FieldProblem(val paragraph: Int, val offset: Int, val message: String)

    /** Posición (inicio, fin) del resultado del campo [f] en el párrafo [i]. */
    private fun fieldRange(i: Int, f: FieldInfo): Pair<Int, Int> {
        val src = source(i)
        val r = src.pieces.filter { pc -> f.results.any { it === pc.node } }
        if (r.isNotEmpty()) return r.minOf { it.start } to r.maxOf { it.end }
        // Resultado vacío: donde está el campo, tras el texto que lo precede.
        val order = HashMap<XmlElement, Int>()
        for ((k, e) in src.element.descendantsAndSelf().withIndex()) order[e] = k
        val at = f.beginRun?.let { order[it] } ?: return src.length to src.length
        val before = src.pieces.filter { (order[it.node] ?: Int.MAX_VALUE) < at }
        val off = before.maxOfOrNull { it.end } ?: 0
        return off to off
    }

    private fun paragraphOf(e: XmlElement): Int = paragraphs.indexOfFirst { it.source?.element === e }

    /** Párrafo del documento donde está [p]: el suyo o, en un cuadro de texto, el de su ancla (-1 si ninguno). */
    private fun hostParagraph(p: XmlElement): Int {
        var n: XmlElement? = p.parent
        while (n != null) {
            if (n.localName == "p") paragraphOf(n).let { if (it >= 0) return it }
            n = n.parent
        }
        return -1
    }

    /** Posición, en el párrafo [i], del objeto (imagen flotante agrupada) que contiene [e]. */
    private fun objectOffset(i: Int, e: XmlElement): Int {
        val ancestors = generateSequence(e) { it.parent }.toList()
        return source(i).pieces.firstOrNull { pc -> ancestors.any { it === pc.node } }?.start ?: 0
    }

    /** Texto de los w:t (y tabulaciones) de [p] sin sus cuadros de texto, a partir de [after] si se da. */
    private fun xmlText(p: XmlElement, after: XmlElement? = null): String {
        val sb = StringBuilder()
        var on = after == null
        for (e in ownNodes(p)) {
            if (!on) { if (e === after) on = true; continue }
            when (e.localName) {
                "t" -> sb.append(OoxmlEdit.textOf(e))
                "tab" -> if (e.parent?.localName == "r") sb.append(' ')
            }
        }
        return sb.toString()
    }

    /** Texto limpio de un párrafo, esté en el documento o en un cuadro de texto. */
    private fun paragraphText(p: XmlElement): String {
        val i = paragraphOf(p)
        val raw = if (i >= 0) source(i).text else xmlText(p)
        return raw.replace("\uFFFC", "").replace('\t', ' ').replace('\n', ' ').trim()
    }

    /** Todos los títulos (campos SEQ) del documento, en orden. */
    fun captions(): List<CaptionEntry> {
        val b = body ?: return emptyList()
        val out = ArrayList<CaptionEntry>()
        for ((k, f) in fieldsIn(b).filter { it.kind == "SEQ" && it.parts.size >= 2 }.withIndex()) {
            if (inTextBox(f.p) || paragraphOf(f.p) < 0) {
                // Título en el cuadro de texto de una imagen flotante (se mueve con ella).
                val host = hostParagraph(f.p).takeIf { it >= 0 } ?: continue
                val at = objectOffset(host, f.p)
                val number = f.results.joinToString("") { OoxmlEdit.textOf(it) }
                val after = f.endRun?.let { xmlText(f.p, it) }.orEmpty().trimEnd()
                out += CaptionEntry(k, f.parts[1].trim('"'), number, after, host, at, at + 1, empty = number.isBlank(), boxed = true, own = paragraphOf(f.p))
                continue
            }
            val i = paragraphOf(f.p)
            val (a, z) = fieldRange(i, f)
            val text = source(i).text
            val after = text.substring(z).replace("\uFFFC", "").replace('\t', ' ').replace('\n', ' ')
            val number = text.substring(a, z)
            out += CaptionEntry(k, f.parts[1].trim('"'), number, after.trimEnd(), i, a, z, empty = number.isBlank())
        }
        return out
    }

    /** Título del párrafo de [pos] (el primero si hay varios), o null. */
    fun captionAt(pos: DocPos = selection.focus): CaptionEntry? =
        captions().let { all -> all.firstOrNull { it.boxed && it.own == pos.paragraph } ?: all.firstOrNull { !it.boxed && it.paragraph == pos.paragraph } ?: all.firstOrNull { it.paragraph == pos.paragraph } }

    /** [p] está en un cuadro de texto (w:txbxContent), p. ej. el título de una imagen flotante. */
    private fun inTextBox(p: XmlElement): Boolean = generateSequence(p.parent) { it.parent }.any { it.localName == "txbxContent" }

    /** El cursor está en el párrafo de un cuadro de texto (título de una imagen flotante, RF-043). */
    fun inTextBox(): Boolean = paragraphs.getOrNull(selection.focus.paragraph)?.source?.element?.let { inTextBox(it) } == true

    private fun refContentOf(f: FieldInfo, bookmark: String, targetText: String?): RefContent = when {
        f.kind == "PAGEREF" -> RefContent.PAGE
        targetText == null -> RefContent.TEXT
        else -> if (bookmarkText(bookmark) == targetText) RefContent.TEXT else RefContent.LABEL_NUMBER
    }

    /** w:p donde empieza el marcador [name] (también dentro de un cuadro de texto), o null. */
    private fun bookmarkParagraph(name: String): XmlElement? {
        val start = root?.descendantsAndSelf()?.firstOrNull { it.localName == "bookmarkStart" && attr(it, "name") == name } ?: return null
        var n: XmlElement? = start.parent
        while (n != null && n.localName != "p") n = n.parent
        return n
    }

    /** Todas las referencias cruzadas (campos REF y PAGEREF a marcadores) del documento, en orden. */
    fun crossReferences(): List<RefEntry> {
        val b = body ?: return emptyList()
        val seqParagraphs = seqFields(b).associate { it.p to it.label }
        val out = ArrayList<RefEntry>()
        for ((k, f) in fieldsIn(b).filter { (it.kind == "REF" || it.kind == "PAGEREF") && it.parts.size >= 2 }.withIndex()) {
            val i = paragraphOf(f.p).takeIf { it >= 0 } ?: continue
            val (a, z) = fieldRange(i, f)
            val name = f.parts[1]
            val target = bookmarkPosition(name)?.paragraph?.takeIf { !bookmarkText(name).isNullOrEmpty() }
            // El párrafo del marcador: el del documento o el del cuadro de texto de una imagen.
            val bp = target?.let { bookmarkParagraph(name) }
            val kind = target?.let { t -> seqParagraphs[bp ?: element(t)] ?: HEADING_KIND }
            val targetText = target?.let { t -> bp?.let { paragraphText(it) } ?: source(t).text.replace("\uFFFC", "").replace('\t', ' ').replace('\n', ' ').trim() }
            out += RefEntry(k, i, a, z, name, source(i).text.substring(a, z), refContentOf(f, name, targetText), target, targetText, kind)
        }
        return out
    }

    /** Referencia cruzada que hay en [pos], o null. */
    fun crossRefAt(pos: DocPos = selection.focus): RefEntry? =
        crossReferences().firstOrNull { it.paragraph == pos.paragraph && pos.offset >= it.start && pos.offset <= it.end }

    /** Referencias sin destino y títulos vacíos: lo que Actualizar campos no puede arreglar. */
    fun fieldProblems(): List<FieldProblem> {
        val out = ArrayList<FieldProblem>()
        for (c in captions()) if (c.empty) out += FieldProblem(c.paragraph, c.start, "Título de ${c.label} vacío")
        for (r in crossReferences()) if (r.broken) out += FieldProblem(r.paragraph, r.start, "Referencia sin destino (${r.shown.ifBlank { r.bookmark }})")
        return out.sortedWith(compareBy({ it.paragraph }, { it.offset }))
    }

    /**
     * Modifica el título [c]: rótulo (solo el de este título) y texto tras el número, y vuelve a
     * numerar. Un paso de deshacer.
     */
    fun editCaption(c: CaptionEntry, label: String, text: String, styleId: String? = null, align: String? = null): Boolean {
        if (readOnly || story != null) return false
        val name = label.trim()
        if (name.isEmpty() || name.any { it.isWhitespace() || it == '"' || it == '\\' }) return false
        val changed = editCaptionText(c, name, text, 0)
        // Estilo y alineación: a todos los títulos del rótulo (Ocram, 2026-12-18), en el mismo paso de deshacer.
        if ((styleId != null || align != null) && formatCaptions(name, styleId, align)) {
            if (changed) undoStack.last().linked = true
            return true
        }
        return changed
    }

    /**
     * Estilo de párrafo y alineación (left, center, right) de un título; null si no se encuentra.
     * La alineación es la del párrafo, que en un título debajo de una imagen la centra respecto a ella.
     */
    fun captionFormat(c: CaptionEntry): Pair<String?, String>? {
        val b = body ?: return null
        val f = fieldsIn(b).filter { it.kind == "SEQ" && it.parts.size >= 2 }.getOrNull(c.index) ?: return null
        val own = paragraphOf(f.p)
        val props = paragraphs.getOrNull(own)?.props
        val style = props?.styleId ?: attr(child(child(f.p, "pPr") ?: f.p, "pStyle"), "val")
        val align = when (props?.alignment) {
            com.procesadortexto.shared.model.Alignment.CENTER -> "center"
            com.procesadortexto.shared.model.Alignment.RIGHT -> "right"
            com.procesadortexto.shared.model.Alignment.JUSTIFY, com.procesadortexto.shared.model.Alignment.DISTRIBUTE -> "both"
            else -> when (attr(child(child(f.p, "pPr") ?: f.p, "jc"), "val")) {
                "center" -> "center"
                "right", "end" -> "right"
                else -> "left"
            }
        }
        return style to align
    }

    /**
     * Pone el estilo [styleId] (id de [styleList]) y la alineación [align] (left, center, right,
     * both; w:jc como Word) a todos los títulos del rótulo [label]. Un paso de deshacer.
     */
    fun formatCaptions(label: String, styleId: String?, align: String?): Boolean {
        if (readOnly || story != null) return false
        val b = body ?: return false
        val targets = seqFields(b).filter { it.label.equals(label, ignoreCase = true) }.map { it.p }.distinct()
        if (targets.isEmpty()) return false
        val real = styleId?.let { resolveStyleId(it) ?: return false }
        val s = selection
        return editIn(b, 0, b.children.size - 1) {
            for (p in targets) {
                val w = ns(p)
                val pPr = OoxmlEdit.ensurePPr(p)
                if (real != null) OoxmlEdit.setOrdered(pPr, OoxmlEdit.element("${w}pStyle", "${w}val" to real), OoxmlEdit.PPR_ORDER)
                if (align != null) OoxmlEdit.setOrdered(pPr, OoxmlEdit.element("${w}jc", "${w}val" to align), OoxmlEdit.PPR_ORDER)
            }
            s
        }
    }

    private fun editCaptionText(c: CaptionEntry, name: String, text: String, stepsBefore: Int): Boolean {
        val b = body ?: return false
        var steps = stepsBefore
        if (!name.equals(c.label, ignoreCase = false)) {
            val f = fieldsIn(b).filter { it.kind == "SEQ" && it.parts.size >= 2 }.getOrNull(c.index) ?: return false
            val s = selection
            if (editIn(b, 0, b.children.size - 1) { relabel(f, c.label, name); s }) steps++
        }
        val cur = captions().getOrNull(c.index) ?: return steps > 0
        if (cur.boxed) {
            if (cur.text != text) {
                val f = fieldsIn(b).filter { it.kind == "SEQ" && it.parts.size >= 2 }.getOrNull(c.index) ?: return steps > 0
                val top = topLevel(f.p) ?: return steps > 0
                val i0 = b.indexOf(top)
                val s = selection
                if (editIn(b, i0, i0) { setTextAfterField(f, text); s }) { if (steps++ > 0) undoStack.last().linked = true }
            }
            if (steps > 0 && updateFields()) undoStack.last().linked = true
            return steps > 0
        }
        val len = paragraphLength(cur.paragraph)
        val now = source(cur.paragraph).text.substring(cur.end)
        if (now != text) {
            // Marcadores de "Todo el título" (referencias cruzadas de tipo texto): siguen abarcando el párrafo entero.
            val p = element(cur.paragraph)
            val whole = source(cur.paragraph).text.replace("\uFFFC", "").replace('\t', ' ').replace('\n', ' ').trim()
            val wholeIds = p.descendantsAndSelf().filter { it.localName == "bookmarkStart" }
                .filter { bm -> attr(bm, "name")?.let { bookmarkText(it) } == whole }.mapNotNull { attr(it, "id") }.toSet()
            select(Selection(DocPos(cur.paragraph, cur.end), DocPos(cur.paragraph, len)))
            val ok = if (text.isEmpty()) deleteSelection() else type(text)
            if (ok) { if (steps++ > 0) undoStack.last().linked = true }
            val ends = p.descendantsAndSelf().filter { it.localName == "bookmarkEnd" && attr(it, "id") in wholeIds }.toList()
            if (ok && ends.isNotEmpty() && p.parent != null) {
                val parent = p.parent!!
                val i0 = parent.indexOf(p)
                val sel = selection
                if (editIn(parent, i0, i0) {
                        for (e in ends) { e.parent?.removeChild(e); p.addChild(e) }
                        sel
                    }) undoStack.last().linked = true
            }
        }
        if (steps > 0 && updateFields()) undoStack.last().linked = true
        return steps > 0
    }

    /**
     * Cambia lo que va detrás del campo [f] en su párrafo (título en un cuadro de texto) por [text]:
     * los finales de marcador se quedan al final, para que "todo el título" lo siga abarcando.
     */
    private fun setTextAfterField(f: FieldInfo, text: String) {
        val end = f.endRun ?: return
        val p = end.parent ?: return
        val w = ns(p)
        val after = p.children.drop(p.indexOf(end) + 1).filterIsInstance<XmlElement>()
        val ends = after.filter { it.localName == "bookmarkEnd" }
        val style = after.firstOrNull { it.localName == "r" && child(it, "t") != null } ?: f.results.firstOrNull()?.let { OoxmlEdit.runOf(it) }
        val rPr = style?.let { child(it, "rPr") }?.deepCopy()
        for (e in after) if (e.localName == "r" || e.localName == "bookmarkEnd" || e.localName == "proofErr") p.removeChild(e)
        if (text.isNotEmpty()) p.addChild(OoxmlEdit.newRun(w, rPr).apply { addChild(OoxmlEdit.newText(w, text)) })
        for (e in ends) p.addChild(e)
    }

    /** Cambia el rótulo del campo SEQ [f] de [old] a [name]: instrucción y texto delante del número. */
    private fun relabel(f: FieldInfo, old: String, name: String) {
        val instrs = f.p.descendantsAndSelf().filter { it.localName == "instrText" }.toList()
        instrs.firstOrNull { Regex("\\bSEQ\\s+\"?" + Regex.escape(old) + "\"?", RegexOption.IGNORE_CASE).containsMatchIn(OoxmlEdit.textOf(it)) }?.let { t ->
            OoxmlEdit.setText(t, OoxmlEdit.textOf(t).replace(Regex("(SEQ\\s+)\"?" + Regex.escape(old) + "\"?", RegexOption.IGNORE_CASE), "$1$name"))
        }
        val texts = f.p.descendantsAndSelf().filter { it.localName == "t" }.toList()
        val firstResult = f.results.firstOrNull() ?: f.beginRun
        val before = texts.takeWhile { t -> firstResult == null || t !== firstResult }.let { all ->
            // Solo los w:t anteriores al campo (no los de dentro ni los de después).
            val order = f.p.descendantsAndSelf().toList()
            val at = f.beginRun?.let { order.indexOf(it) } ?: Int.MAX_VALUE
            all.filter { order.indexOf(it) < at }
        }
        before.lastOrNull { OoxmlEdit.textOf(it).trimEnd().endsWith(old, ignoreCase = true) }?.let { t ->
            val v = OoxmlEdit.textOf(t)
            val trimmed = v.trimEnd()
            OoxmlEdit.setText(t, trimmed.dropLast(old.length) + name + v.substring(trimmed.length))
        }
    }

    /**
     * Elimina el título [c]: su párrafo si no tiene nada más (sin imágenes ni otro texto), o solo
     * el rótulo y el número. Después vuelve a numerar.
     */
    fun deleteCaption(c: CaptionEntry): Boolean {
        if (readOnly || story != null) return false
        val b = body ?: return false
        val f = fieldsIn(b).filter { it.kind == "SEQ" && it.parts.size >= 2 }.getOrNull(c.index) ?: return false
        if (c.boxed) {
            // Título de una imagen flotante: se deshace el grupo y queda la imagen sola.
            val top = topLevel(f.p) ?: return false
            val i0 = b.indexOf(top)
            val s = selection
            val ok = editIn(b, i0, i0) { if (ungroupCaption(f.p)) s else null }
            if (ok && updateFields()) undoStack.last().linked = true
            return ok
        }
        val p = f.p
        val parent = p.parent ?: return false
        val src = source(c.paragraph)
        val onlyCaption = src.text.none { it == '\uFFFC' } && parent.childElements.count { it.localName == "p" } > 1
        val s = selection
        val i0 = parent.indexOf(p)
        val ok = editIn(parent, i0, i0) {
            if (onlyCaption) parent.removeChild(p)
            else {
                // Rótulo delante del número ("Ilustración ") y el campo.
                val order = p.descendantsAndSelf().toList()
                val at = f.beginRun?.let { order.indexOf(it) } ?: -1
                p.descendantsAndSelf().filter { it.localName == "t" && order.indexOf(it) < at }.toList()
                    .lastOrNull { OoxmlEdit.textOf(it).trimEnd().endsWith(c.label, ignoreCase = true) }?.let { t ->
                        val v = OoxmlEdit.textOf(t).trimEnd()
                        OoxmlEdit.setText(t, v.dropLast(c.label.length))
                    }
                removeFieldRuns(f)
            }
            val n = c.paragraph.coerceAtMost(paragraphs.size - 1 - if (onlyCaption) 1 else 0).coerceAtLeast(0)
            if (s.focus.paragraph == c.paragraph || s.anchor.paragraph == c.paragraph || onlyCaption) Selection(DocPos(n, 0)) else s
        }
        if (ok && updateFields()) undoStack.last().linked = true
        return ok
    }

    /** Elimina la referencia cruzada [r] (el campo entero). */
    fun deleteCrossReference(r: RefEntry): Boolean {
        if (readOnly || story != null) return false
        val b = body ?: return false
        if (r.end > r.start) {
            select(Selection(DocPos(r.paragraph, r.start), DocPos(r.paragraph, r.end)))
            return deleteSelection()
        }
        val f = fieldsIn(b).filter { (it.kind == "REF" || it.kind == "PAGEREF") && it.parts.size >= 2 }.getOrNull(r.index) ?: return false
        val parent = f.p.parent ?: return false
        val i0 = parent.indexOf(f.p)
        val s = selection
        return editIn(parent, i0, i0) { removeFieldRuns(f); s }
    }

    /** Cambia la referencia cruzada [r] por otra a [target] con [content], en el mismo sitio. */
    fun replaceCrossReference(r: RefEntry, kind: String, target: RefTarget, content: RefContent): Boolean {
        if (!deleteCrossReference(r)) return false
        select(Selection(DocPos(r.paragraph, r.start)))
        val ok = insertCrossReference(kind, target, content)
        if (ok) undoStack.last().linked = true
        return ok
    }

    /** Rótulos de título que hay en el documento, además de los de Word. */
    fun captionLabels(): List<String> {
        val used = body?.let { b -> seqFields(b).map { it.label } }.orEmpty()
        return (CAPTION_LABELS + used).distinctBy { it.lowercase() }
    }

    /**
     * Referencia cruzada (RF-043): campo REF (o PAGEREF) en el cursor hacia un marcador _Ref
     * oculto alrededor del título o del rótulo y número, con el resultado ya puesto, como Word.
     */
    fun insertCrossReference(kind: String, target: RefTarget, content: RefContent): Boolean {
        if (readOnly || story != null || paragraphs.isEmpty()) return false
        val b = body ?: return false
        val tp = target.element ?: element(target.paragraph)
        val s = selection
        val at = s.start
        val cur = element(at.paragraph)
        val tops = listOfNotNull(topLevel(tp), topLevel(cur)).map { b.indexOf(it) }
        if (tops.size < 2) return false
        val labelOnly = kind != HEADING_KIND && content == RefContent.LABEL_NUMBER
        val seq = if (kind != HEADING_KIND) seqFields(tp).firstOrNull() else null
        val result = when (content) {
            RefContent.TEXT -> target.text
            RefContent.LABEL_NUMBER -> if (seq != null) "${seq.label} ${seq.results.joinToString("") { OoxmlEdit.textOf(it) }}" else target.text
            RefContent.PAGE -> {
                var page = 1
                for ((k, pg) in pages.withIndex()) if (pg.items.any { it is CaretLine && it.paragraph == target.paragraph }) { page = k + 1; break }
                page.toString()
            }
        }
        val ok = editIn(b, tops.min(), tops.max()) {
            val name = refBookmark(tp, if (labelOnly) seq?.endRun else null)
            val instr = if (content == RefContent.PAGE) " PAGEREF $name \\h " else " REF $name \\h "
            val pos = insertNodesRaw(raw(at), emptyList(), 0, emptyList())
            val holder = lastInsertedRun ?: return@editIn null
            val w = ns(cur)
            val rPr = child(holder, "rPr")
            fun run(vararg c: XmlElement) = OoxmlEdit.newRun(w, rPr).apply { c.forEach { addChild(it) } }
            fun fld(type: String) = OoxmlEdit.element("${w}fldChar", "${w}fldCharType" to type)
            for (r in listOf(
                run(fld("begin")),
                run(XmlElement("${w}instrText").also { OoxmlEdit.setText(it, instr) }),
                run(fld("separate")),
                run(OoxmlEdit.newText(w, result)),
                run(fld("end")),
            )) OoxmlEdit.insertBefore(holder, r)
            holder.parent?.removeChild(holder)
            Selection(DocPos(pos.index, at.offset + result.length))
        }
        return ok
    }

    /**
     * Marcador _Ref oculto en [p]: desde el principio del párrafo hasta el final, o hasta [endRun]
     * (rótulo y número solamente). Si ya hay uno igual, se reutiliza.
     */
    private fun refBookmark(p: XmlElement, endRun: XmlElement?): String {
        val w = ns(p)
        val starts = p.childElements.filter { it.localName == "bookmarkStart" && attr(it, "name")?.startsWith("_Ref") == true }
        for (st in starts) {
            val end = p.childElements.firstOrNull { it.localName == "bookmarkEnd" && attr(it, "id") == attr(st, "id") } ?: continue
            val prev = p.children.getOrNull(p.indexOf(end) - 1)
            val matches = if (endRun != null) prev === endRun else p.childElements.lastOrNull { it.localName != "bookmarkEnd" } === prev
            if (matches) return attr(st, "name")!!
        }
        val all = root!!.descendantsAndSelf().filter { it.localName == "bookmarkStart" }.toList()
        val id = (all.mapNotNull { attr(it, "id")?.toIntOrNull() }.maxOrNull() ?: -1) + 1
        val names = all.mapNotNull { attr(it, "name") }.toSet()
        var name: String
        do {
            name = "_Ref" + (100000000 + (revision * 7919 + ++bookmarkCounter * 104729) % 900000000)
        } while (name in names)
        p.addChild(OoxmlEdit.element("${w}bookmarkStart", "${w}id" to id.toString(), "${w}name" to name), child(p, "pPr")?.let { p.indexOf(it) + 1 } ?: 0)
        val end = OoxmlEdit.element("${w}bookmarkEnd", "${w}id" to id.toString())
        if (endRun != null && endRun.parent === p) OoxmlEdit.insertAfter(endRun, end) else p.addChild(end)
        return name
    }

    // ------------------------------------------------------------ Índice (RF-018, DOCX-012)

    private val body: XmlElement? get() = root?.childElements?.firstOrNull { it.localName == "body" }

    /** Hijo directo de w:body que contiene [e]. */
    private fun topLevel(e: XmlElement): XmlElement? {
        val b = body ?: return null
        var n: XmlElement? = e
        while (n != null && n.parent !== b) n = n.parent
        return n
    }

    private fun fieldChars(e: XmlElement) = e.descendantsAndSelf().filter { it.localName == "fldChar" }

    private fun isTocInstruction(t: String) = t.trim().startsWith("TOC ") || t.trim() == "TOC"

    /** Párrafos del campo TOC del documento: del que tiene su w:fldChar begin al de su end. */
    private fun tocParagraphs(): List<XmlElement>? {
        val b = body ?: return null
        val first = b.descendantsAndSelf().firstOrNull { it.localName == "instrText" && isTocInstruction(OoxmlEdit.textOf(it)) } ?: return null
        var p0: XmlElement? = first
        while (p0 != null && p0.localName != "p") p0 = p0.parent
        val container = p0?.parent ?: return null
        val siblings = container.childElements
        val out = ArrayList<XmlElement>()
        var depth = 0
        for (sib in siblings.subList(siblings.indexOf(p0), siblings.size)) {
            out += sib
            for (f in fieldChars(sib)) when (attr(f, "fldCharType")) {
                "begin" -> depth++
                "end" -> depth--
            }
            if (depth <= 0) break
        }
        return out
    }

    /** El párrafo [i] es parte del índice: su campo TOC o el w:sdt de tabla de contenido que lo contiene. */
    fun isInTableOfContents(i: Int): Boolean {
        if (i !in paragraphs.indices) return false
        val p = element(i)
        if (tocParagraphs()?.any { it === p } == true) return true
        var n: XmlElement? = p.parent
        while (n != null) {
            if (n.localName == "sdt" && n.descendantsAndSelf().any { it.localName == "docPartGallery" && attr(it, "val") == "Table of Contents" }) return true
            n = n.parent
        }
        return false
    }

    /** El documento tiene un índice (campo TOC) que se puede actualizar. */
    fun hasTableOfContents(): Boolean = tocParagraphs() != null

    /** Niveles del modificador \o "1-3" de la instrucción TOC (1-3 si no lo lleva, como Word). */
    private fun tocLevels(instruction: String): IntRange {
        val m = Regex("\\\\o\\s*\"(\\d)-(\\d)\"").find(instruction) ?: return 1..3
        return m.groupValues[1].toInt()..m.groupValues[2].toInt()
    }

    private var bookmarkCounter = 0

    /** Marcador _Toc del título [p] (lo crea alrededor de su texto si no lo tiene, como Word). */
    private fun tocBookmark(p: XmlElement): String {
        p.childElements.firstOrNull { it.localName == "bookmarkStart" && attr(it, "name")?.startsWith("_Toc") == true }?.let { return attr(it, "name")!! }
        val w = ns(p)
        val all = root!!.descendantsAndSelf().filter { it.localName == "bookmarkStart" }.toList()
        val id = (all.mapNotNull { attr(it, "id")?.toIntOrNull() }.maxOrNull() ?: -1) + 1
        val names = all.mapNotNull { attr(it, "name") }.toSet()
        var name: String
        do {
            name = "_Toc" + (100000000 + (revision * 7919 + ++bookmarkCounter * 104729) % 900000000)
        } while (name in names)
        val start = OoxmlEdit.element("${w}bookmarkStart", "${w}id" to id.toString(), "${w}name" to name)
        p.addChild(start, child(p, "pPr")?.let { p.indexOf(it) + 1 } ?: 0)
        p.addChild(OoxmlEdit.element("${w}bookmarkEnd", "${w}id" to id.toString()))
        return name
    }

    /** Resultado (w:t) del número de página de cada entrada, con su marcador. */
    private var tocPageTexts: List<Pair<String, XmlElement>> = emptyList()

    /**
     * Párrafos del campo TOC como los escribe Word: el primero abre el campo, cada entrada es
     * un vínculo al marcador del título con tabulación derecha de puntos y un campo PAGEREF,
     * y el último cierra el campo.
     */
    private fun buildTocParagraphs(w: String, instruction: String, levels: IntRange, styles: List<String?>, tabPos: Float): List<XmlElement> {
        val entries = headings().filter { it.level in levels }
        val pageTexts = ArrayList<Pair<String, XmlElement>>()
        fun run(vararg children: XmlElement, webHidden: Boolean = false): XmlElement = XmlElement("${w}r").apply {
            addChild(XmlElement("${w}rPr").apply {
                addChild(XmlElement("${w}noProof"))
                if (webHidden) addChild(XmlElement("${w}webHidden"))
            })
            children.forEach { addChild(it) }
        }
        fun fld(type: String) = OoxmlEdit.element("${w}fldChar", "${w}fldCharType" to type)
        fun instr(t: String) = XmlElement("${w}instrText").also { OoxmlEdit.setText(it, t) }
        fun paragraph(level: Int): XmlElement = XmlElement("${w}p").apply {
            addChild(XmlElement("${w}pPr").apply {
                styles.getOrNull(level)?.let { addChild(OoxmlEdit.element("${w}pStyle", "${w}val" to it)) }
                addChild(XmlElement("${w}tabs").apply {
                    addChild(OoxmlEdit.element("${w}tab", "${w}val" to "right", "${w}leader" to "dot", "${w}pos" to twips(tabPos)))
                })
                addChild(XmlElement("${w}rPr").apply { addChild(XmlElement("${w}noProof")) })
            })
        }
        val open = listOf(run(fld("begin")), run(instr(instruction)), run(fld("separate")))
        val out = ArrayList<XmlElement>()
        if (entries.isEmpty()) {
            val p = paragraph(1)
            open.forEach { p.addChild(it) }
            p.addChild(XmlElement("${w}r").apply { addChild(OoxmlEdit.newText(w, "No se encontraron entradas de tabla de contenido.")) })
            p.addChild(run(fld("end")))
            tocPageTexts = emptyList()
            return listOf(p)
        }
        for ((k, h) in entries.withIndex()) {
            val bookmark = tocBookmark(element(h.paragraph))
            val p = paragraph(h.level - levels.first + 1)
            if (k == 0) open.forEach { p.addChild(it) }
            val page = OoxmlEdit.newText(w, "1")
            pageTexts += bookmark to page
            p.addChild(OoxmlEdit.element("${w}hyperlink", "${w}anchor" to bookmark, "${w}history" to "1").apply {
                addChild(run(OoxmlEdit.newText(w, h.text)))
                addChild(run(XmlElement("${w}tab"), webHidden = true))
                addChild(run(fld("begin"), webHidden = true))
                addChild(run(instr(" PAGEREF $bookmark \\h "), webHidden = true))
                addChild(run(fld("separate"), webHidden = true))
                addChild(run(page, webHidden = true))
                addChild(run(fld("end"), webHidden = true))
            })
            out += p
        }
        // El campo TOC se cierra en un párrafo propio, como Word.
        out += XmlElement("${w}p").apply { addChild(run(fld("end"))) }
        tocPageTexts = pageTexts
        return out
    }

    /** Pone en las entradas el número de página de cada título; repite hasta que no cambia. */
    private fun fixTocPageNumbers() {
        repeat(3) {
            var changed = false
            val pageOf = HashMap<Int, Int>()
            for ((i, page) in pages.withIndex()) for (item in page.items) if (item is CaretLine) pageOf.putIfAbsent(item.paragraph, i + 1)
            for ((bookmark, t) in tocPageTexts) {
                val pos = bookmarkPosition(bookmark) ?: continue
                val n = (pageOf[pos.paragraph] ?: continue).toString()
                if (OoxmlEdit.textOf(t) != n) {
                    OoxmlEdit.setText(t, n)
                    changed = true
                }
            }
            if (!changed) return
            refresh()
        }
    }

    /**
     * Referencias > Índice (RF-018): inserta en el cursor una tabla de contenido como la
     * "Tabla automática" de Word (w:sdt de galería "Table of Contents" con el campo
     * TOC \o "1-3" \h \z \u), con los títulos 1-3 y sus números de página. Si ya hay un
     * índice, lo actualiza.
     */
    fun insertTableOfContents(): Boolean {
        if (readOnly || paragraphs.isEmpty()) return false
        if (hasTableOfContents()) return updateTableOfContents()
        val b = body ?: return false
        val s = selection
        val cursorTop = topLevel(element(s.start.paragraph)) ?: return false
        val before = s.start.offset == 0 && cursorTop === element(s.start.paragraph)
        val insertAt = b.indexOf(cursorTop) + if (before) 0 else 1
        val headingTops = headings().mapNotNull { topLevel(element(it.paragraph)) }.map { b.indexOf(it) }
        val i0 = (headingTops + insertAt).min()
        val i1 = (headingTops + (insertAt - 1)).max().coerceAtLeast(i0)
        val w = ns(b)
        val instruction = " TOC \\o \"1-3\" \\h \\z \\u "
        val styles = withDefinitions { it.ensureTocStyles(3) }
        val tabPos = currentSection().columnWidth
        var sdt: XmlElement? = null
        val ok = editIn(b, i0, i1) {
            val content = XmlElement("${w}sdtContent")
            content.addChild(XmlElement("${w}p").apply {
                addChild(XmlElement("${w}pPr").apply { styles[0]?.let { addChild(OoxmlEdit.element("${w}pStyle", "${w}val" to it)) } })
                addChild(XmlElement("${w}r").apply { addChild(OoxmlEdit.newText(w, "Contenido")) })
            })
            buildTocParagraphs(w, instruction, 1..3, styles, tabPos).forEach { content.addChild(it) }
            sdt = XmlElement("${w}sdt").apply {
                addChild(XmlElement("${w}sdtPr").apply {
                    addChild(OoxmlEdit.element("${w}id", "${w}val" to (-1000000000 - revision).toString()))
                    addChild(XmlElement("${w}docPartObj").apply {
                        addChild(OoxmlEdit.element("${w}docPartGallery", "${w}val" to "Table of Contents"))
                        addChild(XmlElement("${w}docPartUnique"))
                    })
                })
                addChild(content)
            }
            b.addChild(sdt!!, insertAt)
            s
        }
        if (!ok) return false
        fixTocPageNumbers()
        // El cursor queda en el párrafo que sigue al índice.
        val after = sdt?.let { e -> b.childElements.getOrNull(b.indexOf(e) + 1) }
        val i = paragraphs.indexOfFirst { p -> p.source?.element?.let { topLevel(it) } === after }
        if (i >= 0) select(Selection(DocPos(i, 0)))
        return true
    }

    /** Actualizar índice (RF-018): rehace las entradas y los números de página, como "Actualizar toda la tabla". */
    fun updateTableOfContents(): Boolean {
        if (readOnly) return false
        val old = tocParagraphs() ?: return false
        val b = body ?: return false
        val instruction = old.first().descendantsAndSelf().first { it.localName == "instrText" && isTocInstruction(OoxmlEdit.textOf(it)) }.let { OoxmlEdit.textOf(it) }
        val levels = tocLevels(instruction)
        val tops = (old.mapNotNull { topLevel(it) } + headings().mapNotNull { topLevel(element(it.paragraph)) }).map { b.indexOf(it) }
        val styles = withDefinitions { it.ensureTocStyles(levels.last - levels.first + 1) }
        val tabPos = old.first().descendantsAndSelf().firstOrNull { it.localName == "tab" && attr(it, "val") == "right" && it.parent?.localName == "tabs" }
            ?.let { attr(it, "pos")?.toFloatOrNull()?.div(20f) } ?: currentSection().columnWidth
        val s = selection
        val ok = editIn(b, tops.min(), tops.max()) {
            val container = old.first().parent!!
            val at = container.indexOf(old.first())
            val fresh = buildTocParagraphs(ns(b), instruction, levels, styles, tabPos)
            old.forEach { container.removeChild(it) }
            fresh.forEachIndexed { k, p -> container.addChild(p, at + k) }
            s
        }
        if (ok) fixTocPageNumbers()
        return ok
    }

    // ------------------------------------------------------------ Imágenes (RF-012, RF-027, DOCX-006)

    /** Imagen seleccionada (la selección abarca justo una imagen en línea), con su tamaño en puntos. */
    data class SelectedImage(val paragraph: Int, val offset: Int, val width: Float, val height: Float)

    private fun prefixFor(uri: String, preferred: String): String {
        val r = root ?: return preferred
        r.attributes.firstOrNull { it.name.startsWith("xmlns:") && it.value == uri }?.let { return it.name.removePrefix("xmlns:") }
        r.setAttribute("xmlns:$preferred", uri)
        return preferred
    }

    private fun emu(pt: Float): String = (pt * 12700f).roundToInt().toString()

    /**
     * Inserta una imagen en línea en el cursor (Insertar > Imagen, pegar o arrastrar), como Word:
     * la imagen va a word/media con su relación y en el texto un w:drawing/wp:inline con
     * pic:pic. Su tamaño es el de sus píxeles a 96 ppp, reducido al ancho de la columna si no cabe.
     */
    fun insertImage(bytes: ByteArray, name: String = "Imagen"): Boolean {
        if (readOnly || paragraphs.isEmpty()) return false
        val format = ImageFormats.format(bytes)
        val px = ImageFormats.pixelSize(bytes)
        if (format == null || px == null) {
            notice = "Solo se pueden insertar imágenes PNG, JPEG o GIF."
            return false
        }
        var w = px.first * 72f / 96f
        var h = px.second * 72f / 96f
        val maxW = currentSection().columnWidth
        if (w > maxW) { h *= maxW / w; w = maxW }
        // La imagen va a su parte del paquete (no se deshace, como los estilos: sin uso, no molesta).
        val pkg = document.pkg
        var k = 1
        while (pkg.part("/word/media/image$k.${format.extension}") != null) k++
        val partName = "/word/media/image$k.${format.extension}"
        pkg.addPart(partName, format.contentType, bytes, storyPartName, "$REL_NS/image")
        val rid = pkg.relationships(storyPartName).first { it.targetPartName.equals(partName, ignoreCase = true) }.id
        extraParts += partName.removePrefix("/")
        extraParts += "[Content_Types].xml"
        extraParts += com.procesadortexto.shared.docx.opc.OpcPackage.relationshipsPartName(storyPartName).removePrefix("/")
        val s = selection
        return edit(selectionElements(s)) {
            val pos = deleteSelectionRaw(s) ?: return@edit null
            val drawing = drawingElement(ns(pos.p), rid, w, h, name)
            Selection(insertNodesRaw(pos, listOf(drawing), 1, emptyList()).docPos)
        }
    }

    private fun drawingElement(w: String, rid: String, width: Float, height: Float, name: String): XmlElement {
        val wp = prefixFor(WP_NS, "wp")
        val r = relPrefix()
        val all = allRoots().flatMap { it.descendantsAndSelf().filter { e -> e.localName == "docPr" } }.mapNotNull { attr(it, "id")?.toIntOrNull() }
        val id = ((all.maxOrNull() ?: 0) + 1).toString()
        val cx = emu(width)
        val cy = emu(height)
        fun e(n: String, vararg a: Pair<String, String>) = OoxmlEdit.element(n, *a)
        val graphic = e("a:graphic", "xmlns:a" to A_NS).apply {
            addChild(e("a:graphicData", "uri" to PIC_NS).apply {
                addChild(e("pic:pic", "xmlns:pic" to PIC_NS).apply {
                    addChild(e("pic:nvPicPr").apply {
                        addChild(e("pic:cNvPr", "id" to "0", "name" to name))
                        addChild(e("pic:cNvPicPr"))
                    })
                    addChild(e("pic:blipFill").apply {
                        addChild(e("a:blip", "$r:embed" to rid))
                        addChild(e("a:stretch").apply { addChild(e("a:fillRect")) })
                    })
                    addChild(e("pic:spPr").apply {
                        addChild(e("a:xfrm").apply {
                            addChild(e("a:off", "x" to "0", "y" to "0"))
                            addChild(e("a:ext", "cx" to cx, "cy" to cy))
                        })
                        addChild(e("a:prstGeom", "prst" to "rect").apply { addChild(e("a:avLst")) })
                    })
                })
            })
        }
        return e("${w}drawing").apply {
            addChild(e("$wp:inline", "distT" to "0", "distB" to "0", "distL" to "0", "distR" to "0").apply {
                addChild(e("$wp:extent", "cx" to cx, "cy" to cy))
                addChild(e("$wp:effectExtent", "l" to "0", "t" to "0", "r" to "0", "b" to "0"))
                addChild(e("$wp:docPr", "id" to id, "name" to "$name $id"))
                addChild(e("$wp:cNvGraphicFramePr").apply {
                    addChild(e("a:graphicFrameLocks", "xmlns:a" to A_NS, "noChangeAspect" to "1"))
                })
                addChild(graphic)
            })
        }
    }

    // ------------------------------------------------------------ Ecuaciones (RF-019, DOCX-014)

    /** Una ecuación del documento: en qué párrafo y posición está y su contenido. */
    class EquationRef(val paragraph: Int, val offset: Int, val equation: com.procesadortexto.shared.math.MathEquation)

    /** m:oMath o m:oMathPara que ocupa la posición [offset] del párrafo [i], o null. */
    private fun equationElementAt(i: Int, offset: Int): XmlElement? {
        if (i !in paragraphs.indices) return null
        return view.scan(element(i)).pieces.firstOrNull {
            it.start == offset && it.kind == PieceKind.ATOM && (it.node.localName == "oMath" || it.node.localName == "oMathPara")
        }?.node
    }

    fun equationAt(i: Int, offset: Int): EquationRef? {
        val e = equationElementAt(i, offset) ?: return null
        val eq = com.procesadortexto.shared.math.OmmlReader.equation(e)
        val alone = view.scan(element(i)).length == 1
        return EquationRef(i, offset, if (alone) eq.copy(display = true) else eq)
    }

    /** Ecuación seleccionada (la selección es justo una ecuación), o null. */
    fun selectedEquation(): EquationRef? {
        val s = selection
        if (s.start.paragraph != s.end.paragraph || s.end.offset - s.start.offset != 1) return null
        return equationAt(s.start.paragraph, s.start.offset)
    }

    /** Selecciona la ecuación de [paragraph] en [offset] (clic sobre ella). */
    fun equationSelection(paragraph: Int, offset: Int): Selection? =
        equationElementAt(paragraph, offset)?.let { Selection(DocPos(paragraph, offset), DocPos(paragraph, offset + 1)) }

    private fun equationElement(p: XmlElement, eq: com.procesadortexto.shared.math.MathEquation): XmlElement {
        val m = prefixFor(MATH_NS, "m")
        val w = ns(p).removeSuffix(":").ifEmpty { "w" }
        return com.procesadortexto.shared.math.OmmlWriter(m, w).equation(eq)
    }

    /** Pone [node] como hermano de las w:r del párrafo, en la posición [pos] (partiendo el texto si hace falta). */
    private fun insertSiblingRaw(pos: RawPos, node: XmlElement) {
        val p = pos.p
        val src = view.scan(p)
        val offset = pos.offset
        val inside = src.pieces.firstOrNull { it.kind == PieceKind.TEXT && it.start < offset && offset < it.end }
        val before: XmlElement? = if (inside != null) {
            OoxmlEdit.splitAtText(inside.node, offset - inside.start)
        } else {
            src.pieces.firstOrNull { it.start >= offset }?.let { next ->
                val run = OoxmlEdit.runOf(next.node)
                if (run != null) OoxmlEdit.splitRunBefore(run, next.node) else next.node
            }
        }
        if (before?.parent != null) OoxmlEdit.insertBefore(before, node) else p.addChild(node)
    }

    /**
     * Inserta una ecuación en el cursor (Insertar > Ecuación, RF-019), en lugar de lo seleccionado.
     * En un párrafo vacío va en su propia línea (m:oMathPara), como en Word. Queda seleccionada.
     */
    fun insertEquation(row: com.procesadortexto.shared.math.MathRow): Boolean {
        if (readOnly || paragraphs.isEmpty()) return false
        val s = selection
        return edit(selectionElements(s)) {
            val pos = deleteSelectionRaw(s) ?: return@edit null
            val alone = view.scan(pos.p).length == 0
            insertSiblingRaw(pos, equationElement(pos.p, com.procesadortexto.shared.math.MathEquation(row, display = alone)))
            Selection(DocPos(pos.index, pos.offset), DocPos(pos.index, pos.offset + 1))
        }
    }

    /** Cambia el contenido de la ecuación [ref] (editor de ecuaciones); conserva si va en su propia línea. */
    fun replaceEquation(ref: EquationRef, row: com.procesadortexto.shared.math.MathRow): Boolean {
        val old = equationElementAt(ref.paragraph, ref.offset) ?: return false
        val p = element(ref.paragraph)
        return edit(listOf(p)) {
            val para = old.localName == "oMathPara"
            val jc = if (para) com.procesadortexto.shared.math.OmmlReader.equation(old).justification else null
            val e = equationElement(p, com.procesadortexto.shared.math.MathEquation(row, display = para, justification = jc))
            OoxmlEdit.insertBefore(old, e)
            old.parent?.removeChild(old)
            Selection(DocPos(ref.paragraph, ref.offset), DocPos(ref.paragraph, ref.offset + 1))
        }
    }

    /** Copia del XML de la ecuación seleccionada, para pegarla igual (con sus propiedades) en el mismo documento. */
    fun selectedEquationCopy(): XmlElement? {
        val ref = selectedEquation() ?: return null
        return equationElementAt(ref.paragraph, ref.offset)?.deepCopy()
    }

    /** Pega una ecuación copiada con [selectedEquationCopy] en el cursor. */
    fun pasteEquation(copy: XmlElement): Boolean {
        if (readOnly || paragraphs.isEmpty()) return false
        val s = selection
        return edit(selectionElements(s)) {
            val pos = deleteSelectionRaw(s) ?: return@edit null
            val alone = view.scan(pos.p).length == 0
            val e = copy.deepCopy()
            val node = when {
                e.localName == "oMathPara" && !alone -> e.childElements.firstOrNull { it.localName == "oMath" } ?: e
                e.localName == "oMath" && alone -> XmlElement(e.prefix.let { if (it.isEmpty()) "oMathPara" else "$it:oMathPara" }).apply { addChild(e) }
                else -> e
            }
            insertSiblingRaw(pos, node)
            Selection(DocPos(pos.index, pos.offset + 1))
        }
    }

    /** w:drawing con una imagen, una forma o un grupo (en línea o flotante, DOCX-013) que ocupa la posición [offset] del párrafo [i], o null. */
    private fun drawingAt(i: Int, offset: Int): XmlElement? {
        if (i !in paragraphs.indices) return null
        val piece = view.scan(element(i)).pieces.firstOrNull { it.start == offset && it.length == 1 && it.kind == PieceKind.ATOM } ?: return null
        val d = piece.node.descendantsAndSelf().firstOrNull { it.localName == "drawing" } ?: return null
        return d.takeIf { frameOf(it) != null && it.descendantsAndSelf().any { c -> c.localName == "pic" || c.localName == "wsp" || c.localName == "wgp" } }
    }

    /** wp:inline o wp:anchor de un w:drawing. */
    private fun frameOf(d: XmlElement): XmlElement? = d.childElements.firstOrNull { it.localName == "inline" || it.localName == "anchor" }

    /** Imagen seleccionada, o null si la selección no es exactamente una imagen en línea. */
    fun selectedImage(): SelectedImage? {
        val s = selection
        if (s.start.paragraph != s.end.paragraph || s.end.offset - s.start.offset != 1) return null
        val d = drawingAt(s.start.paragraph, s.start.offset) ?: return null
        val ext = d.descendantsAndSelf().firstOrNull { it.localName == "extent" } ?: return null
        val cx = attr(ext, "cx")?.toFloatOrNull() ?: return null
        val cy = attr(ext, "cy")?.toFloatOrNull() ?: return null
        return SelectedImage(s.start.paragraph, s.start.offset, cx / 12700f, cy / 12700f)
    }

    /** Selecciona la imagen de [paragraph] en [offset] (clic sobre ella, como Word). */
    fun imageSelection(paragraph: Int, offset: Int): Selection? =
        drawingAt(paragraph, offset)?.let { Selection(DocPos(paragraph, offset), DocPos(paragraph, offset + 1)) }

    /**
     * Cambia el tamaño de la imagen o la forma seleccionada (wp:extent y a:ext), en puntos. Con
     * [corner], una flotante queda con su esquina ahí: el lado contrario al que se arrastra no se mueve.
     */
    fun resizeImage(width: Float, height: Float, corner: Pair<Float, Float>? = null): Boolean {
        val img = selectedImage() ?: return false
        if (width < 1f || height < 1f) return false
        val d = drawingAt(img.paragraph, img.offset) ?: return false
        val s = selection
        val page = if (frameOf(d)?.localName == "anchor") imageBox(img.paragraph, img.offset)?.page else null
        return edit(listOf(element(img.paragraph))) {
            setExtent(d, width, height)
            s
        }.also { ok ->
            if (ok && corner != null && page != null) placeAnchorAt(img.paragraph, img.offset, page, corner.first, corner.second)
        }
    }

    /** Ajuste del texto de la imagen seleccionada (RF-027), o null si no hay imagen seleccionada. */
    fun selectedImageWrap(): com.procesadortexto.shared.model.ImageWrap? {
        val img = selectedImage() ?: return null
        val f = frameOf(drawingAt(img.paragraph, img.offset) ?: return null) ?: return null
        return wrapOf(f)
    }

    private fun wrapOf(f: XmlElement): com.procesadortexto.shared.model.ImageWrap {
        if (f.localName == "inline") return com.procesadortexto.shared.model.ImageWrap.INLINE
        val names = f.childElements.map { it.localName }
        return when {
            "wrapSquare" in names -> com.procesadortexto.shared.model.ImageWrap.SQUARE
            "wrapTight" in names || "wrapThrough" in names -> com.procesadortexto.shared.model.ImageWrap.TIGHT
            "wrapTopAndBottom" in names -> com.procesadortexto.shared.model.ImageWrap.TOP_AND_BOTTOM
            attr(f, "behindDoc").let { it == "1" || it == "true" } -> com.procesadortexto.shared.model.ImageWrap.BEHIND
            else -> com.procesadortexto.shared.model.ImageWrap.IN_FRONT
        }
    }

    /** Dónde está dibujada una imagen: página, esquina y referencias con las que la colocó la maquetación. */
    private class ImageBox(val page: Int, val sec: SectionSetup, val x: Float, val y: Float, val ref: FloatArray?)

    private fun imageBox(i: Int, offset: Int): ImageBox? {
        for ((k, page) in pages.withIndex()) {
            val item = page.items.firstOrNull { it is com.procesadortexto.shared.layout.ImageItem && it.paragraph == i && it.offset == offset }
                as com.procesadortexto.shared.layout.ImageItem? ?: continue
            return ImageBox(k, sectionOf(i), item.x, item.y, item.anchorRef)
        }
        return null
    }

    /** Inicio de la zona de referencia horizontal de Word ("column", "margin", "page", "character"…). */
    private fun hReference(rel: String, sec: SectionSetup, ref: FloatArray?, x: Float): Float = when (rel) {
        "page", "leftMargin" -> 0f
        "rightMargin" -> sec.pageWidth - sec.marginRight
        "margin", "insideMargin", "outsideMargin" -> sec.marginLeft + sec.gutter
        "character" -> ref?.get(3) ?: (sec.marginLeft + sec.gutter)
        else -> ref?.get(0) ?: run {
            val start = sec.marginLeft + sec.gutter
            val step = sec.columnWidth + sec.columnSpace
            val col = if (sec.columns <= 1) 0 else ((x - start) / step).toInt().coerceIn(0, sec.columns - 1)
            start + col * step
        }
    }

    private fun vReference(rel: String, sec: SectionSetup, ref: FloatArray?): Float = when (rel) {
        "page", "topMargin" -> 0f
        "margin" -> sec.marginTop
        "bottomMargin" -> sec.pageHeight - sec.marginBottom
        "line" -> ref?.get(2) ?: 0f
        else -> ref?.get(1) ?: 0f
    }

    /**
     * Escribe en wp:positionH/V de la imagen flotante del párrafo [i] en [offset] el desplazamiento
     * que la deja en ([x], [y]) según cómo la coloca la maquetación (sus referencias), y repite hasta
     * que cuadra. Se llama justo después de un [edit] y forma parte de él (el deshacer copia el XML
     * al deshacer). Devuelve false si la imagen no se coloca donde se pedía (p. ej. en otra página).
     */
    private fun placeAnchorAt(i: Int, offset: Int, page: Int, x: Float, y: Float): Boolean {
        repeat(3) {
            val box = imageBox(i, offset) ?: return false
            val ref = box.ref ?: return false
            if (abs(box.x - x) < 0.05f && abs(box.y - y) < 0.05f && box.page == page) return true
            val d = drawingAt(i, offset) ?: return false
            val f = frameOf(d)?.takeIf { it.localName == "anchor" } ?: return false
            val wp = f.name.substringBefore(':', "wp")
            for (axis in listOf("positionH", "positionV")) {
                val pos = f.childElements.firstOrNull { it.localName == axis } ?: continue
                val horizontal = axis == "positionH"
                val rel = attr(pos, "relativeFrom") ?: if (horizontal) "column" else "paragraph"
                val target = if (horizontal) x - hReference(rel, box.sec, ref, box.x) else y - vReference(rel, box.sec, ref)
                pos.childElements.toList().forEach { pos.removeChild(it) }
                pos.addChild(OoxmlEdit.element("$wp:posOffset").apply { addChild(com.procesadortexto.shared.docx.xml.XmlText(emu(target))) })
            }
            refresh()
        }
        val box = imageBox(i, offset) ?: return false
        return box.page == page && abs(box.x - x) < 0.5f && abs(box.y - y) < 0.5f
    }

    /**
     * Ajuste del texto de la imagen seleccionada (RF-027), como "Ajustar texto" de Word: en línea
     * es wp:inline; los demás, wp:anchor con wrapSquare, wrapTight, wrapTopAndBottom o wrapNone
     * (detrás o delante del texto). Al pasar a flotante se queda donde estaba.
     */
    fun setImageWrap(wrap: com.procesadortexto.shared.model.ImageWrap): Boolean {
        val img = selectedImage() ?: return false
        if (readOnly) return false
        val d = drawingAt(img.paragraph, img.offset) ?: return false
        val f = frameOf(d) ?: return false
        if (wrapOf(f) == wrap) return false
        val box = imageBox(img.paragraph, img.offset)
        val s = selection
        val wp = f.name.substringBefore(':', "wp")
        val contour = if (wrap == com.procesadortexto.shared.model.ImageWrap.TIGHT) contourOf(d) else null
        fun e(n: String, vararg a: Pair<String, String>) = OoxmlEdit.element(n, *a)
        return edit(listOf(element(img.paragraph))) {
            val keep = f.childElements.filter { it.localName in setOf("extent", "effectExtent", "docPr", "cNvGraphicFramePr", "graphic") }
            val nf: XmlElement
            if (wrap == com.procesadortexto.shared.model.ImageWrap.INLINE) {
                nf = e("$wp:inline", "distT" to "0", "distB" to "0", "distL" to "0", "distR" to "0")
                keep.forEach { f.removeChild(it); nf.addChild(it) }
            } else if (f.localName == "anchor") {
                nf = f
                f.childElements.filter { it.localName.startsWith("wrap") }.forEach { f.removeChild(it) }
                OoxmlEdit.setOrdered(f, wrapElement(wp, wrap, contour), ANCHOR_ORDER)
                f.setAttribute("behindDoc", if (wrap == com.procesadortexto.shared.model.ImageWrap.BEHIND) "1" else "0")
            } else {
                // Desplazamientos provisionales: placeAnchorAt los ajusta tras maquetar.
                val hOff = 0f
                val vOff = 0f
                val all = root!!.descendantsAndSelf().filter { it.localName == "anchor" }.mapNotNull { attr(it, "relativeHeight")?.toLongOrNull() }
                val z = ((all.maxOrNull() ?: 251658239L) + 1).toString()
                nf = e(
                    "$wp:anchor", "distT" to "0", "distB" to "0", "distL" to "114300", "distR" to "114300", "simplePos" to "0",
                    "relativeHeight" to z, "behindDoc" to if (wrap == com.procesadortexto.shared.model.ImageWrap.BEHIND) "1" else "0",
                    "locked" to "0", "layoutInCell" to "1", "allowOverlap" to "1",
                )
                nf.addChild(e("$wp:simplePos", "x" to "0", "y" to "0"))
                nf.addChild(e("$wp:positionH", "relativeFrom" to "column").apply { addChild(e("$wp:posOffset").apply { addChild(com.procesadortexto.shared.docx.xml.XmlText(emu(hOff))) }) })
                nf.addChild(e("$wp:positionV", "relativeFrom" to "paragraph").apply { addChild(e("$wp:posOffset").apply { addChild(com.procesadortexto.shared.docx.xml.XmlText(emu(vOff))) }) })
                keep.forEach { f.removeChild(it) }
                keep.filter { it.localName == "extent" || it.localName == "effectExtent" }.forEach { nf.addChild(it) }
                if (nf.childElements.none { it.localName == "effectExtent" }) nf.addChild(e("$wp:effectExtent", "l" to "0", "t" to "0", "r" to "0", "b" to "0"))
                nf.addChild(wrapElement(wp, wrap, contour))
                keep.filter { it.localName != "extent" && it.localName != "effectExtent" }.forEach { nf.addChild(it) }
            }
            if (nf !== f) {
                val at = d.indexOf(f)
                d.removeChild(f)
                d.addChild(nf, at)
            }
            s
        }.also { ok ->
            // Al pasar de en línea a flotante se queda donde estaba, como en Word.
            if (ok && box != null && f.localName == "inline" && wrap != com.procesadortexto.shared.model.ImageWrap.INLINE) {
                placeAnchorAt(img.paragraph, img.offset, box.page, box.x, box.y)
            }
        }
    }

    /** wp:wrapPolygon con el contorno [points] (unidades de 21600 del tamaño de la imagen), como Word. */
    private fun wrapPolygonElement(wp: String, points: List<Pair<Int, Int>>): XmlElement =
        OoxmlEdit.element("$wp:wrapPolygon", "edited" to "0").apply {
            for ((k, pt) in points.withIndex()) {
                addChild(OoxmlEdit.element(if (k == 0) "$wp:start" else "$wp:lineTo", "x" to pt.first.toString(), "y" to pt.second.toString()))
            }
        }

    /** Contorno de la imagen del w:drawing [d] (sus zonas no transparentes, con su recorte), para "Estrecho". */
    private fun contourOf(d: XmlElement): List<Pair<Int, Int>> {
        val blip = d.descendantsAndSelf().firstOrNull { it.localName == "blip" }
        val rid = blip?.attributes?.firstOrNull { it.localName == "embed" }?.value
        val name = rid?.let { r -> document.pkg.relationships(storyPartName).firstOrNull { it.id == r }?.targetPartName }
        val bytes = name?.let { document.pkg.part(it)?.originalContent }
        val r = d.descendantsAndSelf().firstOrNull { it.localName == "srcRect" }
        fun frac(n: String) = (attr(r, n)?.toFloatOrNull() ?: 0f) / 100000f
        return ImageContour.polygon(bytes, com.procesadortexto.shared.model.ImageCrop(frac("l"), frac("t"), frac("r"), frac("b")))
    }

    private fun wrapElement(wp: String, wrap: com.procesadortexto.shared.model.ImageWrap, polygon: List<Pair<Int, Int>>? = null): XmlElement {
        fun e(n: String, vararg a: Pair<String, String>) = OoxmlEdit.element(n, *a)
        return when (wrap) {
            com.procesadortexto.shared.model.ImageWrap.SQUARE -> e("$wp:wrapSquare", "wrapText" to "bothSides")
            com.procesadortexto.shared.model.ImageWrap.TIGHT -> e("$wp:wrapTight", "wrapText" to "bothSides").apply {
                addChild(wrapPolygonElement(wp, polygon ?: ImageContour.RECTANGLE))
            }
            com.procesadortexto.shared.model.ImageWrap.TOP_AND_BOTTOM -> e("$wp:wrapTopAndBottom")
            else -> e("$wp:wrapNone")
        }
    }

    /** Mueve la imagen flotante seleccionada [dx], [dy] puntos en su página (flechas del teclado, RF-027). */
    fun moveFloatingImage(dx: Float, dy: Float): Boolean {
        val img = selectedImage() ?: return false
        val box = imageBox(img.paragraph, img.offset) ?: return false
        return moveFloatingImageTo(box.page, box.x + dx, box.y + dy)
    }

    /**
     * Lleva la imagen flotante seleccionada a ([x], [y]) de la página [page] (arrastrándola, RF-027).
     * Como Word, el ancla pasa al principio del párrafo que queda a la altura de la imagen, y la
     * posición se guarda respecto a lo que indique su wp:positionH/V, para que Word la vea igual.
     */
    fun moveFloatingImageTo(page: Int, x: Float, y: Float): Boolean {
        val img = selectedImage() ?: return false
        if (readOnly) return false
        val d = drawingAt(img.paragraph, img.offset) ?: return false
        frameOf(d)?.takeIf { it.localName == "anchor" } ?: return false
        val pg = pages.getOrNull(page) ?: return false
        // Dentro de la página: así Word y LibreOffice la dibujan en el mismo sitio.
        val nx = x.coerceIn(0f, maxOf(0f, pg.width - img.width))
        val ny = y.coerceIn(0f, maxOf(0f, pg.height - img.height))
        // Sin un párrafo que empiece en esa página no hay dónde anclarla (Word la dibuja en la página de su ancla).
        val target = anchorParagraphAt(page, nx, ny) ?: img.paragraph.takeIf { imageBox(it, img.offset)?.page == page } ?: return false
        var at = DocPos(img.paragraph, img.offset)
        val boxParagraphs = d.descendantsAndSelf().count { it.localName == "p" && ancestor(it, "txbxContent") != null }
        val ok = edit(listOf(element(img.paragraph), element(target)).distinct()) {
            if (target != img.paragraph) at = relocateDrawingRaw(img.paragraph, img.offset, DocPos(target, 0)) ?: return@edit null
            Selection(at, DocPos(at.paragraph, at.offset + 1))
        }
        if (!ok) return false
        // Con un título agrupado, su párrafo va detrás del del ancla y los números cambian al
        // moverla: se busca otra vez dónde ha quedado el dibujo.
        if (boxParagraphs > 0 && target > img.paragraph) {
            at = DocPos(at.paragraph - boxParagraphs, at.offset)
            selection = Selection(at, DocPos(at.paragraph, at.offset + 1))
        }
        placeAnchorAt(at.paragraph, at.offset, page, nx, ny)
        return true
    }

    /**
     * Párrafo al que se ancla una imagen soltada en ([x], [y]) de la página [page]: el último que
     * empieza en esa página por encima de [y] (en la columna de [x]), o el primero de la página.
     * Fuera de las tablas, como Word por omisión.
     */
    private fun anchorParagraphAt(page: Int, x: Float, y: Float): Int? {
        val lines = pages.getOrNull(page)?.items?.filterIsInstance<CaretLine>() ?: return null
        val starts = HashMap<Int, CaretLine>()
        val earlier = HashSet<Int>()
        for (k in 0 until page) for (item in pages[k].items) if (item is CaretLine) earlier += item.paragraph
        for (l in lines) if (l.paragraph !in earlier && l.paragraph !in starts && l.paragraph in paragraphs.indices &&
            ancestor(element(l.paragraph), "tc") == null && ancestor(element(l.paragraph), "txbxContent") == null) starts[l.paragraph] = l
        if (starts.isEmpty()) return null
        val sec = sectionOf(starts.keys.first())
        fun column(px: Float): Int {
            if (sec.columns <= 1) return 0
            val step = sec.columnWidth + sec.columnSpace
            return ((px - sec.marginLeft - sec.gutter) / step).toInt().coerceIn(0, sec.columns - 1)
        }
        val col = column(x)
        val sameColumn = starts.filter { (_, l) -> column(l.xs.firstOrNull() ?: 0f) == col }.ifEmpty { starts }
        return sameColumn.filter { it.value.top <= y }.maxByOrNull { it.key }?.key ?: sameColumn.minByOrNull { it.key }?.key
    }

    /**
     * Quita la imagen (su w:drawing, o el nodo que la contiene) de [paragraph] en [offset] y la pone en
     * [to], con el formato del texto de allí. Devuelve dónde ha quedado. Solo dentro de un [edit].
     */
    private fun relocateDrawingRaw(paragraph: Int, offset: Int, to: DocPos): DocPos? {
        val piece = view.scan(element(paragraph)).pieces.firstOrNull { it.start == offset && it.length == 1 && it.kind == PieceKind.ATOM } ?: return null
        val copy = piece.node.deepCopy()
        deleteInParagraph(element(paragraph), offset, offset + 1)
        val dest = if (to.paragraph == paragraph && to.offset > offset) DocPos(paragraph, to.offset - 1) else to
        insertNodesRaw(raw(dest), listOf(copy), 1, emptyList())
        return dest
    }

    /**
     * Arrastrar una imagen en línea (RF-012): como en Word, se quita de donde estaba y se pone en
     * [to], la posición del texto donde se suelta. Queda seleccionada.
     */
    fun moveInlineImage(to: DocPos): Boolean {
        val img = selectedImage() ?: return false
        if (readOnly) return false
        val d = drawingAt(img.paragraph, img.offset) ?: return false
        if (frameOf(d)?.localName != "inline") return false
        if (to.paragraph == img.paragraph && (to.offset == img.offset || to.offset == img.offset + 1)) return false
        if (to.paragraph !in paragraphs.indices) return false
        return edit(listOf(element(img.paragraph), element(to.paragraph)).distinct()) {
            val at = relocateDrawingRaw(img.paragraph, img.offset, to) ?: return@edit null
            Selection(at, DocPos(at.paragraph, at.offset + 1))
        }
    }

    /**
     * Recorta la imagen seleccionada (RF-027) como Word: a:srcRect con lo que se quita de cada lado
     * (en milésimas de porcentaje) y el tamaño visible cambia en proporción, sin deformarla.
     */
    fun setImageCrop(crop: com.procesadortexto.shared.model.ImageCrop, shift: Pair<Float, Float>? = null): Boolean {
        val img = selectedImage() ?: return false
        if (readOnly) return false
        if (crop.left < 0 || crop.top < 0 || crop.right < 0 || crop.bottom < 0 || crop.left + crop.right >= 0.99f || crop.top + crop.bottom >= 0.99f) return false
        val d = drawingAt(img.paragraph, img.offset) ?: return false
        val blipFill = d.descendantsAndSelf().firstOrNull { it.localName == "blipFill" && it.parent?.localName == "pic" } ?: return false
        val old = blipFill.childElements.firstOrNull { it.localName == "srcRect" }
        fun frac(n: String) = (attr(old, n)?.toFloatOrNull() ?: 0f) / 100000f
        val fullW = img.width / (1f - frac("l") - frac("r"))
        val fullH = img.height / (1f - frac("t") - frac("b"))
        val w = fullW * (1f - crop.left - crop.right)
        val h = fullH * (1f - crop.top - crop.bottom)
        val s = selection
        val a = blipFill.name.substringBefore(':', "a").let { if (it == "pic") prefixFor(A_NS, "a") else it }
        val box = if (shift != null) imageBox(img.paragraph, img.offset) else null
        return edit(listOf(element(img.paragraph))) {
            // Al recortar por la izquierda o por arriba, la imagen flotante se desplaza lo recortado.
            val anchor = frameOf(d)?.takeIf { it.localName == "anchor" }
            if (shift != null && box != null && anchor != null) {
                val wp = anchor.name.substringBefore(':', "wp")
                for ((axis, delta) in listOf("positionH" to shift.first, "positionV" to shift.second)) {
                    if (abs(delta) < 0.01f) continue
                    val pos = anchor.childElements.firstOrNull { it.localName == axis } ?: continue
                    val horizontal = axis == "positionH"
                    val rel = attr(pos, "relativeFrom") ?: if (horizontal) "column" else "paragraph"
                    val now = if (horizontal) box.x - hReference(rel, box.sec, box.ref, box.x) else box.y - vReference(rel, box.sec, box.ref)
                    pos.childElements.toList().forEach { pos.removeChild(it) }
                    pos.addChild(OoxmlEdit.element("$wp:posOffset").apply { addChild(com.procesadortexto.shared.docx.xml.XmlText(emu(now + delta))) })
                }
            }
            old?.let { blipFill.removeChild(it) }
            if (!crop.isEmpty) {
                fun v(x: Float) = (x * 100000f).roundToInt().toString()
                val rect = OoxmlEdit.element("$a:srcRect", "l" to v(crop.left), "t" to v(crop.top), "r" to v(crop.right), "b" to v(crop.bottom))
                val blip = blipFill.childElements.indexOfFirst { it.localName == "blip" }
                blipFill.addChild(rect, blipFill.indexOf(blipFill.childElements[blip]) + 1)
            }
            setExtent(d, w, h)
            // "Estrecho": el contorno sigue a la parte que queda visible.
            frameOf(d)?.childElements?.firstOrNull { it.localName == "wrapTight" }?.let { tight ->
                val wp = tight.name.substringBefore(':', "wp")
                tight.childElements.filter { it.localName == "wrapPolygon" }.forEach { tight.removeChild(it) }
                tight.addChild(wrapPolygonElement(wp, contourOf(d)))
            }
            s
        }
    }

    /** Contorno (borde) de la imagen seleccionada, o null si no tiene (RF-027). */
    fun selectedImageBorder(): com.procesadortexto.shared.model.ImageBorder? {
        val img = selectedImage() ?: return null
        val d = drawingAt(img.paragraph, img.offset) ?: return null
        selectedShape()?.let { sp ->
            val line = com.procesadortexto.shared.model.DocxModelReader.shapeOf(document, sp).line ?: return null
            val cmpd = sp.childElements.firstOrNull { it.localName == "spPr" }?.childElements?.firstOrNull { it.localName == "ln" }?.let { attr(it, "cmpd") }
            return com.procesadortexto.shared.model.ImageBorder(line.width, line.color, line.dash, cmpd ?: "sng")
        }
        val ln = picShapeProps(d)?.childElements?.firstOrNull { it.localName == "ln" } ?: return null
        if (ln.childElements.any { it.localName == "noFill" }) return null
        val rgb = ln.descendantsAndSelf().firstOrNull { it.localName == "srgbClr" }?.let { attr(it, "val")?.toLongOrNull(16) } ?: 0L
        val width = (attr(ln, "w")?.toFloatOrNull() ?: 9525f) / 12700f
        val dash = ln.childElements.firstOrNull { it.localName == "prstDash" }?.let { attr(it, "val") } ?: "solid"
        return com.procesadortexto.shared.model.ImageBorder(width, 0xFF000000L or rgb, dash, attr(ln, "cmpd") ?: "sng")
    }

    private fun picShapeProps(d: XmlElement): XmlElement? =
        d.descendantsAndSelf().firstOrNull { it.localName == "spPr" && it.parent?.localName == "pic" }

    /** Forma seleccionada (wps:wsp), si el dibujo es una sola forma y no un grupo ni una imagen (DOCX-013). */
    private fun selectedShape(): XmlElement? {
        val img = selectedImage() ?: return null
        val all = drawingAt(img.paragraph, img.offset)?.descendantsAndSelf()?.filter { it.localName == "pic" || it.localName == "wsp" || it.localName == "wgp" }?.toList() ?: return null
        return all.singleOrNull()?.takeIf { it.localName == "wsp" }
    }

    /** Lo seleccionado es un dibujo de Word con formas, no solo una imagen (DOCX-013). */
    fun shapeSelected(): Boolean {
        val img = selectedImage() ?: return false
        return drawingAt(img.paragraph, img.offset)?.descendantsAndSelf()?.none { it.localName == "pic" } == true
    }

    /** Se puede poner contorno a lo seleccionado: una imagen o una forma suelta (un grupo, no). */
    fun canOutlineSelected(): Boolean {
        val img = selectedImage() ?: return false
        return selectedShape() != null || drawingAt(img.paragraph, img.offset)?.let(::picShapeProps) != null
    }

    /** La forma seleccionada admite relleno: no es una línea. */
    fun canFillShape(): Boolean = selectedShape()?.descendantsAndSelf()?.firstOrNull { it.localName == "prstGeom" }
        .let { g -> selectedShape() != null && (g == null || attr(g, "prst").orEmpty().let { it != "line" && it != "lineInv" && "Connector" !in it || it == "flowChartConnector" }) }

    /** Color de relleno de la forma seleccionada (ARGB), o null si no tiene. */
    fun shapeFill(): Long? = selectedShape()?.let { com.procesadortexto.shared.model.DocxModelReader.shapeOf(document, it).fill }

    /** "Relleno de forma" de Word (DOCX-013): a:solidFill con [hex] (RRGGBB), o a:noFill si es null. */
    fun setShapeFill(hex: String?): Boolean {
        if (readOnly || !canFillShape()) return false
        val sp = selectedShape() ?: return false
        val img = selectedImage() ?: return false
        val spPr = sp.childElements.firstOrNull { it.localName == "spPr" } ?: return false
        val s = selection
        val a = prefixFor(A_NS, "a")
        return edit(listOf(element(img.paragraph))) {
            spPr.childElements.filter { it.localName in FILLS }.forEach { spPr.removeChild(it) }
            val fill = if (hex == null) OoxmlEdit.element("$a:noFill") else OoxmlEdit.element("$a:solidFill").apply { addChild(OoxmlEdit.element("$a:srgbClr", "val" to hex.uppercase())) }
            // Tras la geometría y antes del contorno (orden de CT_ShapeProperties).
            val last = spPr.childElements.lastOrNull { it.localName == "xfrm" || it.localName == "custGeom" || it.localName == "prstGeom" }
            spPr.addChild(fill, if (last == null) 0 else spPr.indexOf(last) + 1)
            s
        }
    }

    private val FILLS = setOf("noFill", "solidFill", "gradFill", "blipFill", "pattFill", "grpFill")

    /**
     * Contorno de la imagen seleccionada (RF-027), como "Contorno de imagen" de Word: a:ln en
     * pic:spPr con su grosor (EMU), línea compuesta, color (a:solidFill) y trazo (a:prstDash).
     * null lo quita.
     */
    fun setImageBorder(border: com.procesadortexto.shared.model.ImageBorder?): Boolean {
        val img = selectedImage() ?: return false
        if (readOnly) return false
        val d = drawingAt(img.paragraph, img.offset) ?: return false
        val shape = selectedShape()
        val spPr = picShapeProps(d) ?: shape?.childElements?.firstOrNull { it.localName == "spPr" } ?: return false
        if (border == selectedImageBorder()) return false
        val s = selection
        val a = spPr.name.substringBefore(':', "a").let { if (it == "pic" || it == "wps") prefixFor(A_NS, "a") else it }
        fun e(n: String, vararg at: Pair<String, String>) = OoxmlEdit.element(n, *at)
        return edit(listOf(element(img.paragraph))) {
            val old = spPr.childElements.filter { it.localName == "ln" }
            old.forEach { spPr.removeChild(it) }
            // Una forma puede llevar el contorno de su estilo: "sin contorno" hay que decirlo (a:noFill).
            if (border == null && shape != null) {
                val last = spPr.childElements.lastOrNull { it.localName in FILLS || it.localName == "prstGeom" || it.localName == "custGeom" || it.localName == "xfrm" }
                spPr.addChild(e("$a:ln").apply { addChild(e("$a:noFill")) }, if (last == null) 0 else spPr.indexOf(last) + 1)
            }
            if (border != null) {
                val ln = e("$a:ln", "w" to emu(border.width))
                if (border.compound != "sng") ln.setAttribute("cmpd", border.compound)
                ln.addChild(e("$a:solidFill").apply {
                    addChild(e("$a:srgbClr", "val" to (border.color and 0xFFFFFFL).toString(16).uppercase().padStart(6, '0')))
                })
                if (border.dash != "solid") ln.addChild(e("$a:prstDash", "val" to border.dash))
                // Las puntas de una flecha siguen como estaban.
                old.firstOrNull()?.childElements?.filter { it.localName == "headEnd" || it.localName == "tailEnd" }?.forEach { ln.addChild(it.deepCopy()) }
                // Tras la geometría y el relleno, antes de los efectos (orden de CT_ShapeProperties).
                val before = setOf("xfrm", "custGeom", "prstGeom", "noFill", "solidFill", "gradFill", "blipFill", "pattFill", "grpFill")
                val last = spPr.childElements.lastOrNull { it.localName in before }
                spPr.addChild(ln, if (last == null) 0 else spPr.indexOf(last) + 1)
            }
            s
        }
    }

    /** Recorte actual de la imagen seleccionada (fracciones de la original). */
    fun selectedImageCrop(): com.procesadortexto.shared.model.ImageCrop? {
        val img = selectedImage() ?: return null
        val d = drawingAt(img.paragraph, img.offset) ?: return null
        val r = d.descendantsAndSelf().firstOrNull { it.localName == "srcRect" } ?: return com.procesadortexto.shared.model.ImageCrop(0f, 0f, 0f, 0f)
        fun frac(n: String) = (attr(r, n)?.toFloatOrNull() ?: 0f) / 100000f
        return com.procesadortexto.shared.model.ImageCrop(frac("l"), frac("t"), frac("r"), frac("b"))
    }

    private fun setExtent(d: XmlElement, width: Float, height: Float) {
        val cx = emu(width)
        val cy = emu(height)
        d.descendantsAndSelf().firstOrNull { it.localName == "extent" }?.let {
            it.setAttribute(it.attributes.first { a -> a.localName == "cx" }.name, cx)
            it.setAttribute(it.attributes.first { a -> a.localName == "cy" }.name, cy)
        }
        d.descendantsAndSelf().firstOrNull { it.localName == "xfrm" }?.childElements?.firstOrNull { it.localName == "ext" }?.let {
            it.setAttribute("cx", cx)
            it.setAttribute("cy", cy)
        }
    }

    /** Copia del w:drawing de la imagen seleccionada, con su tamaño, recorte y ajuste (para duplicarla). */
    fun selectedDrawingCopy(): XmlElement? {
        val img = selectedImage() ?: return null
        return drawingAt(img.paragraph, img.offset)?.deepCopy()
    }

    /**
     * Pega en el cursor una imagen copiada de este documento (RF-012): el mismo w:drawing, con
     * todos sus cambios, y la misma imagen de word/media; solo cambia su número (wp:docPr id).
     */
    fun pasteDrawing(copy: XmlElement): Boolean {
        if (readOnly || paragraphs.isEmpty()) return false
        val d = copy.deepCopy()
        val all = allRoots().flatMap { it.descendantsAndSelf().filter { e -> e.localName == "docPr" } }.mapNotNull { attr(it, "id")?.toIntOrNull() }
        d.descendantsAndSelf().firstOrNull { it.localName == "docPr" }?.let { dp ->
            val id = ((all.maxOrNull() ?: 0) + 1).toString()
            dp.setAttribute(dp.attributes.first { it.localName == "id" }.name, id)
        }
        val s = selection
        return edit(selectionElements(s)) {
            val pos = deleteSelectionRaw(s) ?: return@edit null
            Selection(insertNodesRaw(pos, listOf(d), 1, emptyList()).docPos)
        }
    }

    /** Tamaño original de la imagen seleccionada (sus píxeles a 96 ppp, menos lo recortado), en puntos. */
    fun selectedImageOriginalSize(): Pair<Float, Float>? {
        val bytes = selectedImageData() ?: return null
        val px = ImageFormats.pixelSize(bytes) ?: return null
        val img = selectedImage() ?: return null
        val r = drawingAt(img.paragraph, img.offset)?.descendantsAndSelf()?.firstOrNull { it.localName == "srcRect" }
        fun frac(n: String) = (attr(r, n)?.toFloatOrNull() ?: 0f) / 100000f
        return px.first * 0.75f * (1f - frac("l") - frac("r")) to px.second * 0.75f * (1f - frac("t") - frac("b"))
    }

    /** Bytes de la imagen seleccionada, para copiarla y pegarla dentro de la app. */
    fun selectedImageData(): ByteArray? {
        val img = selectedImage() ?: return null
        val d = drawingAt(img.paragraph, img.offset) ?: return null
        val blip = d.descendantsAndSelf().firstOrNull { it.localName == "blip" } ?: return null
        val rid = blip.attributes.firstOrNull { it.localName == "embed" }?.value ?: return null
        val name = document.pkg.relationships(storyPartName).firstOrNull { it.id == rid }?.targetPartName ?: return null
        return document.pkg.part(name)?.originalContent
    }

    // ------------------------------------------------------------ Movimiento por texto

    private fun isSurrogatePairAt(text: String, i: Int) = i > 0 && i < text.length && text[i].isLowSurrogate() && text[i - 1].isHighSurrogate()

    fun previousOffset(paragraph: Int, offset: Int): Int {
        val text = source(paragraph).text
        var o = (offset - 1).coerceAtLeast(0)
        if (isSurrogatePairAt(text, o)) o--
        return o
    }

    fun nextOffset(paragraph: Int, offset: Int): Int {
        val text = source(paragraph).text
        var o = (offset + 1).coerceAtMost(text.length)
        if (isSurrogatePairAt(text, o)) o++
        return o
    }

    /** Carácter siguiente o anterior, pasando de párrafo (flechas). */
    fun step(pos: DocPos, forward: Boolean): DocPos = if (forward) {
        if (pos.offset < paragraphLength(pos.paragraph)) DocPos(pos.paragraph, nextOffset(pos.paragraph, pos.offset))
        else if (pos.paragraph + 1 < paragraphs.size) DocPos(pos.paragraph + 1, 0) else pos
    } else {
        if (pos.offset > 0) DocPos(pos.paragraph, previousOffset(pos.paragraph, pos.offset))
        else if (pos.paragraph > 0) DocPos(pos.paragraph - 1, paragraphLength(pos.paragraph - 1)) else pos
    }

    /** Ctrl+→: principio de la palabra siguiente (como Word, salta también los espacios). */
    fun wordRight(pos: DocPos): DocPos {
        val text = source(pos.paragraph).text
        if (pos.offset >= text.length) return step(pos, true)
        var i = pos.offset
        val kind = charClass(text[i])
        if (kind != CharClass.SPACE) while (i < text.length && charClass(text[i]) == kind) i++
        while (i < text.length && charClass(text[i]) == CharClass.SPACE) i++
        return DocPos(pos.paragraph, i)
    }

    /** Ctrl+←: principio de la palabra actual o anterior. */
    fun wordLeft(pos: DocPos): DocPos {
        val text = source(pos.paragraph).text
        if (pos.offset == 0) return step(pos, false)
        var i = pos.offset
        while (i > 0 && charClass(text[i - 1]) == CharClass.SPACE) i--
        if (i > 0) {
            val kind = charClass(text[i - 1])
            while (i > 0 && charClass(text[i - 1]) == kind) i--
        }
        return DocPos(pos.paragraph, i)
    }

    /** Palabra que contiene la posición (sin incluir sus bordes), o null. Para el formato sin selección. */
    fun wordAt(pos: DocPos): Selection? {
        val text = source(pos.paragraph).text
        val o = pos.offset
        if (o <= 0 || o >= text.length) return null
        if (charClass(text[o - 1]) != CharClass.WORD || charClass(text[o]) != CharClass.WORD) return null
        var a = o
        while (a > 0 && charClass(text[a - 1]) == CharClass.WORD) a--
        var b = o
        while (b < text.length && charClass(text[b]) == CharClass.WORD) b++
        return Selection(DocPos(pos.paragraph, a), DocPos(pos.paragraph, b))
    }

    /** Doble clic: la palabra y sus espacios finales, como Word. */
    fun wordSelection(pos: DocPos): Selection {
        val text = source(pos.paragraph).text
        if (text.isEmpty()) return Selection(pos)
        var o = pos.offset.coerceAtMost(text.length - 1)
        if (o > 0 && o == text.length) o--
        val kind = charClass(text[o])
        var a = o
        while (a > 0 && charClass(text[a - 1]) == kind) a--
        var b = o
        while (b < text.length && charClass(text[b]) == kind) b++
        if (kind == CharClass.WORD) while (b < text.length && text[b] == ' ') b++
        return Selection(DocPos(pos.paragraph, a), DocPos(pos.paragraph, b))
    }

    /** Ctrl+clic: la frase, hasta el punto y los espacios que lo siguen, como Word. */
    fun sentenceSelection(pos: DocPos): Selection {
        val text = source(pos.paragraph).text
        val enders = ".!?…"
        var a = pos.offset.coerceAtMost(text.length)
        while (a > 0) {
            val c = text[a - 1]
            if (c in enders || c == '\n') {
                var k = a
                while (k < text.length && text[k] == ' ') k++
                if (k <= pos.offset) break
            }
            a--
        }
        while (a < text.length && text[a] == ' ' && a < pos.offset) a++
        var b = pos.offset
        while (b < text.length && text[b] !in enders && text[b] != '\n') b++
        while (b < text.length && text[b] in enders) b++
        while (b < text.length && text[b] == ' ') b++
        return Selection(DocPos(pos.paragraph, a), DocPos(pos.paragraph, b))
    }

    /** Triple clic: el párrafo entero, incluida su marca (como Word: la selección llega al siguiente). */
    fun paragraphSelection(pos: DocPos): Selection {
        val end = if (pos.paragraph + 1 < paragraphs.size) DocPos(pos.paragraph + 1, 0) else DocPos(pos.paragraph, paragraphLength(pos.paragraph))
        return Selection(DocPos(pos.paragraph, 0), end)
    }

    fun selectAll(): Selection = Selection(DocPos(0, 0), lastPosition())

    private enum class CharClass { WORD, SPACE, PUNCT }

    private fun charClass(c: Char): CharClass = when {
        c == ' ' || c == '\t' || c == ' ' || c == '\n' -> CharClass.SPACE
        c.isLetterOrDigit() || c == '_' || c == '\'' || c == '’' || c.isSurrogate() -> CharClass.WORD
        else -> CharClass.PUNCT
    }

    // ------------------------------------------------------------ Recuento (RF-035)

    /** Palabras del documento o de la selección: secuencias sin espacios, como cuenta Word. */
    fun wordCount(selectionOnly: Boolean): Int {
        if (selectionOnly) return countWords(selectedText())
        return paragraphs.sumOf { countWords(it.source!!.text) }
    }

    private fun countWords(s: String): Int {
        var n = 0
        var inWord = false
        for (c in s) {
            val word = !(c.isWhitespace() || c == ' ' || c == '￼')
            if (word && !inWord) n++
            inWord = word
        }
        return n
    }

    // ------------------------------------------------------------ Encabezados y pies (RF-033, DOCX-007)

    /** Parte del paquete a la que pertenece [node]: null = el documento. */
    private fun partOf(node: XmlElement): String? {
        var top = node
        while (true) top = top.parent ?: break
        if (top === mainRoot) return null
        story?.let { if (storyRootOf(it) === top) return it }
        return document.pkg.parts.firstOrNull { it.name.endsWith(".xml") && it.xml?.root === top }?.name
    }

    private fun allRoots(): List<XmlElement> = listOfNotNull(mainRoot) + listOfNotNull(notesPart?.let { storyRootOf(it) }, endnotesPart?.let { storyRootOf(it) }) + model.let { m ->
        sectionSetups(m).flatMap { listOf(it.headers.default, it.headers.first, it.headers.even, it.footers.default, it.footers.first, it.footers.even) }
            .filterNotNull().map { it.partName }.distinct().mapNotNull { storyRootOf(it) }
    }

    private fun sectionSetups(m: DocumentModel): List<SectionSetup> =
        m.blocks.mapNotNull { (it as? Paragraph)?.sectionEnd } + m.finalSection

    /** Encabezado o pie del documento con ese nombre de parte. */
    fun headerFooter(part: String): HeaderFooter? {
        for (sec in sectionSetups(model)) {
            for (hf in listOf(sec.headers.default, sec.headers.first, sec.headers.even, sec.footers.default, sec.footers.first, sec.footers.even)) {
                if (hf?.partName == part) return hf
            }
        }
        return null
    }

    /** Se edita un encabezado (true), un pie (false) o el cuerpo (null). */
    val storyIsHeader: Boolean? get() = story?.takeIf { !editingNotes }?.let { storyRootOf(it)?.localName == "hdr" }

    /** Contenido de una parte que se edita en su sitio: un encabezado o pie, o las notas al pie. */
    private fun storyBlocks(part: String): List<Block>? =
        headerFooter(part)?.blocks ?: model.footnotes?.takeIf { it.partName == part }?.blocks
            ?: model.endnotes?.takeIf { it.partName == part }?.blocks

    // ------------------------------------------------------------ Notas al pie (RF-038, DOCX-011)

    /** Parte de las notas al pie (footnotes.xml), o null. */
    val notesPart: String? get() = model.footnotes?.partName

    /** Parte de las notas al final (endnotes.xml), o null. */
    val endnotesPart: String? get() = model.endnotes?.partName

    /** Se están escribiendo las notas al pie o al final (en su sitio). */
    val editingNotes: Boolean get() = story != null && (story == notesPart || story == endnotesPart)

    /** Se están escribiendo las notas al final. */
    val editingEndnotes: Boolean get() = story != null && story == endnotesPart

    /**
     * Pasa a escribir en las notas al pie (o al final, con [endnote]), como el doble clic de Word
     * en una nota: con el cursor al final de la nota [id] (o en el punto [at] de las notas, si se da).
     */
    fun enterNotes(id: String? = null, at: DocPos? = null, endnote: Boolean = false): Boolean {
        val part = (if (endnote) endnotesPart else notesPart) ?: return false
        if (story == null) bodySelection = selection
        story = part
        pending = emptyMap()
        lastTyping = false
        refresh()
        val target = at ?: id?.let { noteEnd(it, endnote) } ?: DocPos(0, 0)
        selection = Selection(clamp(target))
        return true
    }

    /** Final del texto de la nota [id] en las notas al pie (o al final). */
    private fun noteEnd(id: String, endnote: Boolean): DocPos? {
        val blocks = (if (endnote) model.endnotes else model.footnotes)?.notes?.get(id) ?: return null
        val last = flatten(blocks).lastOrNull()?.source ?: return null
        val i = paragraphs.indexOfFirst { it.source?.element === last.element }
        return if (i < 0) null else DocPos(i, last.length)
    }

    /**
     * footnotes.xml o endnotes.xml del documento ([tag] = footnote o endnote); si no tiene, se crea
     * como Word (notas de separación y footnotePr / endnotePr en settings.xml).
     */
    private fun ensureNotesPart(tag: String): XmlElement? {
        (if (tag == "endnote") endnotesPart else notesPart)?.let { return storyRootOf(it) }
        val main = mainRoot ?: return null
        val pkg = document.pkg
        val name = "/word/${tag}s.xml"
        if (pkg.part(name) != null) return null
        val w = ns(main)
        val decl = main.attributes.filter { it.name.startsWith("xmlns") || it.localName == "Ignorable" }
            .joinToString(" ") { "${it.name}=\"${it.value.replace("&", "&amp;").replace("\"", "&quot;")}\"" }
        val sep = "<${w}pPr><${w}spacing ${w}after=\"0\" ${w}line=\"240\" ${w}lineRule=\"auto\"/></${w}pPr>"
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n<${w}${tag}s $decl>" +
            "<${w}$tag ${w}type=\"separator\" ${w}id=\"-1\"><${w}p>$sep<${w}r><${w}separator/></${w}r></${w}p></${w}$tag>" +
            "<${w}$tag ${w}type=\"continuationSeparator\" ${w}id=\"0\"><${w}p>$sep<${w}r><${w}continuationSeparator/></${w}r></${w}p></${w}$tag>" +
            "</${w}${tag}s>"
        pkg.addPart(name, "application/vnd.openxmlformats-officedocument.wordprocessingml.${tag}s+xml", xml.encodeToByteArray(), document.mainPart.name, "$REL_NS/${tag}s")
        extraParts += name.removePrefix("/")
        extraParts += "[Content_Types].xml"
        extraParts += com.procesadortexto.shared.docx.opc.OpcPackage.relationshipsPartName(document.mainPart.name).removePrefix("/")
        // Word anota en settings.xml cuáles son las notas de separación.
        val settingsPart = pkg.relationships(document.mainPart.name).firstOrNull { it.type.endsWith("/settings") && !it.isExternal }
            ?.targetPartName?.let { pkg.part(it) }
        settingsPart?.xml?.root?.let { root ->
            if (child(root, "${tag}Pr") == null) {
                val sw = ns(root)
                val pr = XmlElement("${sw}${tag}Pr")
                pr.addChild(OoxmlEdit.element("${sw}$tag", "${sw}id" to "-1"))
                pr.addChild(OoxmlEdit.element("${sw}$tag", "${sw}id" to "0"))
                OoxmlEdit.setOrdered(root, pr, SETTINGS_ORDER)
                extraParts += settingsPart.name.removePrefix("/")
            }
        }
        return pkg.part(name)?.xml?.root
    }

    /**
     * Insertar nota al pie (Referencias > Insertar nota al pie, RF-038), como Word: la llamada
     * (w:footnoteReference con el estilo Ref. de nota al pie) va en el cursor, la nota nueva en
     * footnotes.xml con su número (w:footnoteRef) y un espacio, y el cursor pasa a escribirla.
     * Los números se ponen solos por orden en el texto. Un paso de deshacer.
     */
    fun insertFootnote(): Boolean = insertNote("footnote")

    /**
     * Insertar nota al final (Ctrl+Alt+D, RF-038): igual que la nota al pie, en endnotes.xml
     * (w:endnoteReference / w:endnoteRef); se ve al final del documento, numerada i, ii, iii.
     */
    fun insertEndnote(): Boolean = insertNote("endnote")

    private fun insertNote(tag: String): Boolean {
        if (readOnly || story != null || paragraphs.isEmpty()) return false
        val end = tag == "endnote"
        val root = ensureNotesPart(tag) ?: return false
        val (textStyle, refStyle) = withDefinitions { if (end) it.ensureEndnoteStyles() else it.ensureFootnoteStyles() }
        val id = ((root.childElements.filter { it.localName == tag }.mapNotNull { attr(it, "id")?.toIntOrNull() }.maxOrNull() ?: 0) + 1)
            .coerceAtLeast(1).toString()
        val s = selection
        val at = if (s.isCollapsed) s else Selection(s.end)
        val inserted = edit(selectionElements(at)) {
            val pos = raw(at.focus)
            val w = ns(pos.p)
            val ref = OoxmlEdit.element("${w}${tag}Reference", "${w}id" to id)
            val after = insertNodesRaw(pos, listOf(ref), 1, emptyList())
            val run = ref.parent ?: return@edit null
            child(run, "rPr")?.let { run.removeChild(it) }
            refStyle?.let { run.addChild(XmlElement("${w}rPr").apply { addChild(OoxmlEdit.element("${w}rStyle", "${w}val" to it)) }, 0) }
            Selection(after.docPos)
        }
        if (!inserted) return false
        val bodyAfter = selection
        val w = ns(root)
        val ok = editIn(root, 0, root.children.size - 1) {
            val note = OoxmlEdit.element("${w}$tag", "${w}id" to id)
            val p = XmlElement("${w}p")
            textStyle?.let { p.addChild(XmlElement("${w}pPr").apply { addChild(OoxmlEdit.element("${w}pStyle", "${w}val" to it)) }) }
            val r1 = XmlElement("${w}r")
            refStyle?.let { r1.addChild(XmlElement("${w}rPr").apply { addChild(OoxmlEdit.element("${w}rStyle", "${w}val" to it)) }) }
            r1.addChild(XmlElement("${w}${tag}Ref"))
            p.addChild(r1)
            p.addChild(XmlElement("${w}r").apply { addChild(OoxmlEdit.newText(w, " ")) })
            note.addChild(p)
            root.addChild(note)
            bodyAfter
        }
        if (!ok) return false
        undoStack.last().linked = true
        extraParts += ((if (end) endnotesPart else notesPart) ?: "/word/${tag}s.xml").removePrefix("/")
        enterNotes(id, endnote = end)
        bodySelection = bodyAfter
        return true
    }

    /** Ids de las notas ([tag] = footnote o endnote) cuyas llamadas hay en [nodes] (para quitarlas con su llamada). */
    private fun noteIdsIn(nodes: List<XmlElement>, tag: String): Set<String> =
        nodes.flatMap { n -> n.descendantsAndSelf().filter { it.localName == "${tag}Reference" }.mapNotNull { attr(it, "id") }.toList() }.toSet()

    /** Quita de su parte las notas [ids] que ya no tienen llamada (como Word al borrar la llamada). */
    private fun dropOrphanNotes(ids: Set<String>, tag: String) {
        if (ids.isEmpty()) return
        val root = (if (tag == "endnote") endnotesPart else notesPart)?.let { storyRootOf(it) } ?: return
        val main = mainRoot ?: return
        val still = main.descendantsAndSelf().filter { it.localName == "${tag}Reference" }.mapNotNull { attr(it, "id") }.toSet()
        val gone = ids - still
        val doomed = root.childElements.filter { it.localName == tag && attr(it, "id") in gone }
        if (doomed.isEmpty()) return
        val sel = selection
        if (editIn(root, 0, root.children.size - 1) { doomed.forEach { root.removeChild(it) }; sel }) undoStack.last().linked = true
    }

    /** Página donde se ve el encabezado o pie que se edita. */
    private fun storyPageIndex(): Int {
        val st = story ?: return -1
        if (pages.getOrNull(storyPage)?.stories?.any { it.partName == st } == true) return storyPage
        return pages.indexOfFirst { pg -> pg.stories.any { it.partName == st } }
    }

    private var caretPagesCache: Pair<Int, List<PageLayout>>? = null

    /**
     * Páginas para el cursor y los clics: las del documento o, al editar un encabezado o pie,
     * solo sus líneas en la página donde se edita.
     */
    val caretPages: List<PageLayout>
        get() {
            val st = story ?: return pages
            val key = revision * 4096 + storyPage
            caretPagesCache?.takeIf { it.first == key }?.let { return it.second }
            val k = storyPageIndex()
            val out = pages.mapIndexed { i, p ->
                // Las notas al pie se escriben en todas las páginas donde están.
                val area = if (editingEndnotes) p.endnotes else if (editingNotes) p.notes else if (i == k) p.stories.firstOrNull { it.partName == st } else null
                PageLayout(p.width, p.height, area?.items ?: emptyList(), p.contentLeft, p.contentRight)
            }
            caretPagesCache = key to out
            return out
        }

    private var bodySelection: Selection? = null

    /**
     * Abre el encabezado (o pie) de la página [page] para escribir en él, como el doble clic de
     * Word. Si la página no tiene, lo crea vacío con el estilo Encabezado o Pie de página.
     */
    fun enterStory(page: Int, header: Boolean): Boolean {
        if (readOnly) return false
        val pg = pages.getOrNull(page) ?: return false
        val existing = pg.stories.firstOrNull { it.header == header }?.partName
        if (story != null && existing == story) {
            storyPage = page
            revision++
            return true
        }
        if (story == null) bodySelection = selection
        val wasStory = story
        story = null
        val part = existing ?: createStory(pg.section, header, pg.storyKind)
        if (part == null) {
            story = wasStory
            return false
        }
        story = part
        storyPage = page
        pending = emptyMap()
        lastTyping = false
        refresh()
        selection = Selection(DocPos(0, 0))
        return true
    }

    /** Cierra el encabezado o pie y vuelve al cuerpo, con el cursor donde estaba. */
    fun exitStory() {
        if (story == null) return
        story = null
        pending = emptyMap()
        lastTyping = false
        refresh()
        val b = bodySelection ?: Selection(firstPosition())
        selection = Selection(clamp(b.anchor), clamp(b.focus))
    }

    /** w:sectPr de la sección número [section] (en orden; la última es la del cuerpo). */
    private fun sectPrOfSection(section: Int): XmlElement? {
        val body = mainRoot?.childElements?.firstOrNull { it.localName == "body" } ?: return null
        val list = body.childElements.filter { it.localName == "p" }.mapNotNull { p -> child(p, "pPr")?.let { child(it, "sectPr") } }
        val last = body.childElements.lastOrNull { it.localName == "sectPr" }
            ?: XmlElement("${ns(body)}sectPr").also { body.addChild(it) }
        return (list + last).getOrNull(section) ?: last
    }

    /** Crea un encabezado o pie vacío como Word (parte, relación y w:headerReference). Devuelve su parte. */
    private fun createStory(section: Int, header: Boolean, kind: String): String? {
        val main = mainRoot ?: return null
        val sect = sectPrOfSection(section) ?: return null
        val pkg = document.pkg
        val base = if (header) "header" else "footer"
        var k = 1
        while (pkg.part("/word/$base$k.xml") != null) k++
        val name = "/word/$base$k.xml"
        val setup = sectionSetups(model).getOrNull(section) ?: model.finalSection
        val styleId = withDefinitions { it.ensureHeaderFooterStyle(header, (setup.contentWidth * 20f).roundToInt()) }
        val w = ns(main)
        val decl = main.attributes.filter { it.name.startsWith("xmlns") || it.localName == "Ignorable" }
            .joinToString(" ") { "${it.name}=\"${it.value.replace("&", "&amp;").replace("\"", "&quot;")}\"" }
        val tag = if (header) "hdr" else "ftr"
        val style = styleId?.let { "<${w}pPr><${w}pStyle ${w}val=\"$it\"/></${w}pPr>" } ?: ""
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n<$w$tag $decl><${w}p>$style</${w}p></$w$tag>"
        val type = "application/vnd.openxmlformats-officedocument.wordprocessingml.$base+xml"
        pkg.addPart(name, type, xml.encodeToByteArray(), document.mainPart.name, "$REL_NS/$base")
        val rid = pkg.relationships(document.mainPart.name).first { it.targetPartName.equals(name, ignoreCase = true) }.id
        extraParts += name.removePrefix("/")
        extraParts += "[Content_Types].xml"
        extraParts += com.procesadortexto.shared.docx.opc.OpcPackage.relationshipsPartName(document.mainPart.name).removePrefix("/")
        val r = relPrefix()
        val owner = sect.parent?.takeIf { it.localName == "pPr" }?.parent ?: sect
        val s = selection
        val ok = edit(listOf(owner)) {
            val sw = ns(sect)
            val ref = OoxmlEdit.element("$sw${base}Reference", "${sw}type" to kind, "$r:id" to rid)
            // Las referencias van antes que todo lo demás; la del mismo tipo se sustituye.
            sect.childElements.firstOrNull { it.localName == "${base}Reference" && (attr(it, "type") ?: "default") == kind }?.let { sect.removeChild(it) }
            val at = sect.children.indexOfFirst { it is XmlElement && it.localName != "headerReference" && it.localName != "footerReference" }
            sect.addChild(ref, if (at < 0) sect.children.size else at)
            s
        }
        return name.takeIf { ok }
    }

    /** Sección de la página donde se edita el encabezado o pie, o la del cursor en el cuerpo. */
    private fun storySectPr(): XmlElement? =
        if (story != null) pages.getOrNull(storyPageIndex())?.let { sectPrOfSection(it.section) } else sectPrAtCursor()

    /** ¿La sección tiene primera página diferente (w:titlePg)? */
    fun differentFirstPage(): Boolean =
        storySectPr()?.let { child(it, "titlePg") }?.let { attr(it, "val") !in setOf("0", "false", "off") } == true

    fun differentOddEven(): Boolean = model.evenAndOddHeaders

    /** Primera página diferente (w:titlePg en la sección), como la casilla de Word. */
    fun setDifferentFirstPage(on: Boolean): Boolean {
        if (readOnly || differentFirstPage() == on) return false
        val sect = storySectPr() ?: return false
        val owner = sect.parent?.takeIf { it.localName == "pPr" }?.parent ?: sect
        val s = selection
        val ok = edit(listOf(owner)) {
            if (on) OoxmlEdit.setOrdered(sect, XmlElement("${ns(sect)}titlePg"), OoxmlEdit.SECTPR_ORDER)
            else OoxmlEdit.removeChild(sect, "titlePg")
            s
        }
        if (ok) {
            reenterStory()
            keepPageNumbers()
        }
        return ok
    }

    /** Pares e impares diferentes (w:evenAndOddHeaders de settings.xml): vale para todo el documento. */
    fun setDifferentOddEven(on: Boolean): Boolean {
        if (readOnly || differentOddEven() == on) return false
        val rel = document.pkg.relationships(document.mainPart.name).firstOrNull { it.type.endsWith("/settings") && !it.isExternal }
        val settingsPart = rel?.targetPartName?.let { document.pkg.part(it) } ?: return false
        val root = settingsPart.xml?.root ?: return false
        val s = selection
        val n = root.children.size
        val ok = editIn(root, 0, n - 1) {
            if (on) OoxmlEdit.setOrdered(root, XmlElement("${ns(root)}evenAndOddHeaders"), SETTINGS_ORDER)
            else OoxmlEdit.removeChild(root, "evenAndOddHeaders")
            s
        }
        if (ok) {
            extraParts += settingsPart.name.removePrefix("/")
            reenterStory()
            keepPageNumbers()
        }
        return ok
    }

    /** Tras cambiar qué encabezado toca a cada página, se abre el que ahora tiene la misma página (como Word). */
    private fun reenterStory() {
        val header = storyIsHeader ?: return
        val page = storyPage
        val shown = pages.getOrNull(page)?.stories?.firstOrNull { it.header == header }?.partName
        if (shown == story) return
        enterStory(page, header)
    }

    /**
     * Número de página en el cursor: un campo PAGE como el de Word
     * (begin, instrText " PAGE   \* MERGEFORMAT ", separate, resultado, end).
     */
    fun insertPageNumber(): Boolean {
        if (readOnly || paragraphs.isEmpty()) return false
        val s = selection
        return edit(selectionElements(s)) {
            val pos = deleteSelectionRaw(s) ?: return@edit null
            val w = ns(pos.p)
            val begin = OoxmlEdit.element("${w}fldChar", "${w}fldCharType" to "begin")
            val after = insertNodesRaw(pos, listOf(begin), 1, emptyList())
            val run = begin.parent ?: return@edit null
            val rPr = child(run, "rPr")
            fun r(vararg kids: XmlElement) = OoxmlEdit.newRun(w, rPr).also { nr -> kids.forEach { nr.addChild(it) } }
            val instr = XmlElement("${w}instrText").also {
                it.setAttribute("xml:space", "preserve")
                OoxmlEdit.setText(it, " PAGE   \\* MERGEFORMAT ")
            }
            val runs = listOf(
                r(instr),
                r(OoxmlEdit.element("${w}fldChar", "${w}fldCharType" to "separate")),
                r(OoxmlEdit.newText(w, "1")),
                r(OoxmlEdit.element("${w}fldChar", "${w}fldCharType" to "end")),
            )
            var prev: XmlElement = run
            for (nr in runs) {
                OoxmlEdit.insertAfter(prev, nr)
                prev = nr
            }
            Selection(after.docPos)
        }
    }

    /** Partes de todos los encabezados y pies del documento. */
    private fun storyParts(): List<String> = sectionSetups(model)
        .flatMap { listOf(it.headers.default, it.headers.first, it.headers.even, it.footers.default, it.footers.first, it.footers.even) }
        .filterNotNull().map { it.partName }.distinct()

    /** Campos PAGE de [root]: los elementos que forman cada uno (runs de begin a end, o w:fldSimple). */
    private fun pageFields(root: XmlElement): List<List<XmlElement>> {
        val out = ArrayList<List<XmlElement>>()
        for (p in root.descendantsAndSelf().filter { it.localName == "p" }.toList()) {
            val kids = p.childElements
            var k = 0
            while (k < kids.size) {
                val e = kids[k]
                if (e.localName == "fldSimple" && attr(e, "instr")?.trim()?.substringBefore(' ')?.uppercase() == "PAGE") {
                    out += listOf(e)
                    k++
                    continue
                }
                val begin = e.takeIf { it.localName == "r" }?.childElements?.any { it.localName == "fldChar" && attr(it, "fldCharType") == "begin" } == true
                if (!begin) {
                    k++
                    continue
                }
                // Del begin al end del mismo campo, contando los campos anidados.
                val group = ArrayList<XmlElement>()
                val instr = StringBuilder()
                var depth = 0
                var j = k
                while (j < kids.size) {
                    val r = kids[j]
                    group += r
                    for (c in r.childElements) {
                        when {
                            c.localName == "fldChar" && attr(c, "fldCharType") == "begin" -> depth++
                            c.localName == "fldChar" && attr(c, "fldCharType") == "end" -> depth--
                            c.localName == "instrText" && depth == 1 -> instr.append(OoxmlEdit.textOf(c))
                        }
                    }
                    if (depth <= 0) break
                    j++
                }
                if (instr.toString().trim().substringBefore(' ').uppercase() == "PAGE") out += group
                k = j + 1
            }
        }
        return out
    }

    /** Dónde está el número de página: true = encabezado, false = pie, null = no hay (RF-033). */
    fun pageNumberPosition(): Boolean? {
        for (part in storyParts()) {
            val root = storyRootOf(part) ?: continue
            if (pageFields(root).isNotEmpty()) return root.localName == "hdr"
        }
        return null
    }

    /** Quita los números de página de todos los encabezados y pies (y los párrafos que se quedan vacíos). */
    fun removePageNumbers(): Boolean {
        if (readOnly) return false
        var changed = false
        for (part in storyParts()) {
            val root = storyRootOf(part) ?: continue
            val fields = pageFields(root)
            if (fields.isEmpty()) continue
            val s = selection
            changed = editIn(root, 0, root.children.size - 1) {
                for (f in fields) {
                    val p = f.first().parent ?: continue
                    f.forEach { p.removeChild(it) }
                    val empty = p.childElements.none { it.localName != "pPr" }
                    val paras = root.childElements.filter { it.localName == "p" || it.localName == "tbl" }
                    if (empty && p.parent === root && paras.size > 1) root.removeChild(p)
                }
                s
            } || changed
        }
        return changed
    }

    /**
     * Número de página > Principio o Final de página: el número centrado en el encabezado o el pie
     * de todas las páginas (los crea si faltan), como "Número sin formato 2" de Word. Solo hay uno:
     * el que hubiera en otro sitio se quita. Deja abierto el encabezado o pie de la página [page].
     */
    fun addPageNumber(page: Int, top: Boolean): Boolean {
        if (readOnly) return false
        removePageNumbers()
        val done = HashSet<String>()
        var k = 0
        while (k < pages.size) {
            val shown = pages[k].stories.firstOrNull { it.header == top }?.partName
            if (shown == null || shown !in done) {
                if (!enterStory(k, top)) return false
                val part = story!!
                if (done.add(part)) {
                    val last = paragraphs.size - 1
                    select(Selection(DocPos(last, paragraphLength(last))))
                    if (paragraphLength(last) > 0) type("\n")
                    align(ParagraphAlign.CENTER)
                    insertPageNumber()
                }
            }
            k++
        }
        return enterStory(page.coerceIn(0, pages.size - 1), top)
    }

    /** Número de página en la posición del cursor (dentro de un encabezado o pie), quitando el que hubiera. */
    fun pageNumberAtCursor(): Boolean {
        if (readOnly || story == null) return false
        val at = selection
        val p = source(at.focus.paragraph).element
        val before = pageFields(root ?: return false).any { f -> f.first().parent === p }
        removePageNumbers()
        // Si el campo quitado estaba antes del cursor en su párrafo, el cursor se habrá corrido; se deja al final como mínimo.
        if (before) select(Selection(clamp(at.focus)))
        return insertPageNumber()
    }

    /** Tras cambiar qué encabezado o pie toca a cada página, el número de página sigue en todas. */
    private fun keepPageNumbers() {
        val pos = pageNumberPosition() ?: return
        val header = storyIsHeader
        val page = storyPage
        addPageNumber(page, pos)
        if (header != null && header != pos) enterStory(page, header)
    }

    /** Lo copiado con formato (RF-039): párrafos con su w:pPr y sus runs. */
    class RichClip(val paragraphs: List<ClipParagraph>, internal val source: DocxEditor) {
        /** Texto sin formato de lo copiado (para comprobar que el portapapeles no ha cambiado). */
        val text: String get() = paragraphs.joinToString("\n") { cp -> cp.runs.joinToString("") { r -> r.childElements.filter { it.localName == "t" }.joinToString("") { OoxmlEdit.textOf(it) } } }
    }

    class ClipParagraph(val pPr: XmlElement?, val runs: List<XmlElement>, val lengths: List<Int>)

    companion object {
        /**
         * Texto que sigue al número de un título nuevo (RF-043): siempre hay un espacio entre el
         * rótulo y lo que escribe el usuario (Ocram, 2026-12-18), salvo si empieza por un signo
         * que va pegado al número (": texto", ". texto").
         */
        fun captionTail(typed: String): String = when {
            typed.isEmpty() -> typed
            typed.first().isWhitespace() || typed.first() in ".,:;)]}»”’-–—" -> typed
            else -> " $typed"
        }
        /** Rótulos de título de Word en español (RF-043). */
        val CAPTION_LABELS = listOf("Ilustración", "Tabla", "Ecuación")

        /** Texto de una referencia cruzada sin destino, como el de Word en español. */
        const val REF_ERROR = "¡Error! No se encuentra el origen de la referencia."
        private const val ERROR_COLOR = "FF0000"

        /** Campos que Actualizar campos pone al día. */
        private val UPDATABLE_FIELDS = setOf("SEQ", "REF", "PAGEREF")

        /** Tipo de referencia cruzada a los títulos del documento (Título 1, 2…). */
        const val HEADING_KIND = "Título"

        /** Elementos sueltos de un run que se copian con formato (no las llamadas de nota ni las ecuaciones). */
        private val COPYABLE_ATOMS = setOf("tab", "br", "cr", "sym", "noBreakHyphen", "softHyphen", "drawing")

        /** Pasos de deshacer que se guardan (RF-006 pide al menos 100). */
        const val MAX_UNDO = 300

        /** Orden de los hijos de w:settings (CT_Settings) alrededor de w:evenAndOddHeaders. */
        /** Prefijo de las entradas de [styleList] que vienen de estilos.json y el documento aún no tiene. */
        const val CONFIG_STYLE = "?"

        /** Orden de los hijos de w:style (ECMA-376, CT_Style). */
        private val STYLE_ORDER = listOf(
            "name", "aliases", "basedOn", "next", "link", "autoRedefine", "hidden", "uiPriority", "semiHidden", "unhideWhenUsed",
            "qFormat", "locked", "personal", "personalCompose", "personalReply", "rsid", "pPr", "rPr", "tblPr", "trPr", "tcPr", "tblStylePr",
        )

        private val SETTINGS_ORDER = listOf(
            "writeProtection", "view", "zoom", "removePersonalInformation", "removeDateAndTime", "doNotDisplayPageBoundaries",
            "displayBackgroundShape", "printPostScriptOverText", "printFractionalCharacterWidth", "printFormsData",
            "embedTrueTypeFonts", "embedSystemFonts", "saveSubsetFonts", "saveFormsData", "mirrorMargins",
            "alignBordersAndEdges", "bordersDoNotSurroundHeader", "bordersDoNotSurroundFooter", "gutterAtTop",
            "hideSpellingErrors", "hideGrammaticalErrors", "activeWritingStyle", "proofState", "formsDesign",
            "attachedTemplate", "linkStyles", "stylePaneFormatFilter", "stylePaneSortMethod", "documentType", "mailMerge",
            "revisionView", "trackRevisions", "doNotTrackMoves", "doNotTrackFormatting", "documentProtection",
            "autoFormatOverride", "styleLockTheme", "styleLockQFSet", "defaultTabStop", "autoHyphenation",
            "consecutiveHyphenLimit", "hyphenationZone", "doNotHyphenateCaps", "showEnvelope", "summaryLength",
            "clickAndTypeStyle", "defaultTableStyle", "evenAndOddHeaders", "bookFoldRevPrinting", "bookFoldPrinting",
            "bookFoldPrintingSheets", "drawingGridHorizontalSpacing", "drawingGridVerticalSpacing",
            "displayHorizontalDrawingGridEvery", "displayVerticalDrawingGridEvery", "doNotUseMarginsForDrawingGridOrigin",
            "drawingGridHorizontalOrigin", "drawingGridVerticalOrigin", "doNotShadeFormData", "noPunctuationKerning",
            "characterSpacingControl", "printTwoOnOne", "strictFirstAndLastChars", "noLineBreaksAfter", "noLineBreaksBefore",
            "savePreviewPicture", "doNotValidateAgainstSchema", "saveInvalidXml", "ignoreMixedContent",
            "alwaysShowPlaceholderText", "doNotDemarcateInvalidXml", "saveXmlDataOnly", "useXSLTWhenSaving",
            "saveThroughXslt", "showXMLTags", "alwaysMergeEmptyNamespace", "updateFields", "hdrShapeDefaults", "footnotePr",
            "endnotePr", "compat", "docVars", "rsids", "mathPr", "attachedSchema", "themeFontLang", "clrSchemeMapping",
            "doNotIncludeSubdocsInStats", "doNotAutoCompressPictures", "forceUpgrade", "captions", "readModeInkLockDown",
            "smartTagType", "schemaLibrary", "shapeDefaults", "doNotEmbedSmartTags", "decimalSymbol", "listSeparator",
        )

        const val REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        const val HYPERLINK_REL = "$REL_NS/hyperlink"
        const val MATH_NS = "http://schemas.openxmlformats.org/officeDocument/2006/math"
        const val WP_NS = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
        const val A_NS = "http://schemas.openxmlformats.org/drawingml/2006/main"
        /** Orden de los hijos de wp:anchor (CT_Anchor). */
        val ANCHOR_ORDER = listOf(
            "simplePos", "positionH", "positionV", "extent", "effectExtent",
            "wrapNone", "wrapSquare", "wrapTight", "wrapThrough", "wrapTopAndBottom",
            "docPr", "cNvGraphicFramePr", "graphic",
        )
        const val PIC_NS = "http://schemas.openxmlformats.org/drawingml/2006/picture"
        const val WPG_NS = "http://schemas.microsoft.com/office/word/2010/wordprocessingGroup"
        const val WPS_NS = "http://schemas.microsoft.com/office/word/2010/wordprocessingShape"
        const val MC_NS = "http://schemas.openxmlformats.org/markup-compatibility/2006"

        /**
         * Dirección como la completa Word: "www.x.com" → "http://www.x.com", "a@b.es" →
         * "mailto:a@b.es"; "#nombre" es un marcador del documento.
         */
        fun normalizeAddress(address: String): String {
            val a = address.trim()
            if (a.isEmpty() || a.startsWith("#")) return a
            if (Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(a)) return a
            if ('@' in a && '/' !in a && ' ' !in a) return "mailto:$a"
            return "http://$a"
        }
    }
}
