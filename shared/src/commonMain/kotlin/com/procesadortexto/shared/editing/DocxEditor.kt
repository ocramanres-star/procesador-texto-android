package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.StylesConfig
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.docx.xml.XmlNode
import com.procesadortexto.shared.editing.OoxmlEdit.child
import com.procesadortexto.shared.editing.OoxmlEdit.ns
import com.procesadortexto.shared.fonts.FontCatalog
import com.procesadortexto.shared.layout.LayoutEngine
import com.procesadortexto.shared.layout.PageLayout
import com.procesadortexto.shared.model.Alignment
import com.procesadortexto.shared.model.Block
import com.procesadortexto.shared.model.DocumentModel
import com.procesadortexto.shared.model.DocxModelReader
import com.procesadortexto.shared.model.Paragraph
import com.procesadortexto.shared.model.ParagraphSource
import com.procesadortexto.shared.model.PieceKind
import com.procesadortexto.shared.model.RunProps
import com.procesadortexto.shared.model.Table
import com.procesadortexto.shared.model.TextPiece
import com.procesadortexto.shared.model.Underline
import com.procesadortexto.shared.model.VerticalPosition
import kotlin.math.roundToInt

/**
 * Editor de un .docx (Fase 3: RF-005, RF-006, RF-007, RF-008, RF-029).
 *
 * El árbol XML del documento es la única fuente de verdad: cada edición modifica solo
 * los elementos afectados (lo demás se guarda byte a byte igual, DOCX-001) y después se
 * vuelven a leer el modelo y la maquetación. Deshacer guarda copias de los párrafos
 * tocados, no del documento entero.
 */
class DocxEditor(val document: DocxDocument, private val fonts: FontCatalog) {
    private val root: XmlElement? = document.mainDocument?.root

    /** El documento no se puede editar (su XML no se ha podido interpretar sin pérdidas). */
    val readOnly: Boolean get() = root == null

    var model: DocumentModel = DocxModelReader.read(document)
        private set
    var pages: List<PageLayout> = LayoutEngine(fonts).layout(model)
        private set

    /** Párrafos en orden de lectura (incluidos los de las tablas), por [ParagraphSource.index]. */
    var paragraphs: List<Paragraph> = flatten(model)
        private set

    var selection: Selection = Selection(firstPosition())
        private set

    /** Hay cambios sin guardar. */
    var modified: Boolean = false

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
        get() = (if (everEdited) setOf(document.mainPart.name.removePrefix("/")) else emptySet()) + extraParts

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
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    // ------------------------------------------------------------ Lectura

    private fun flatten(m: DocumentModel): List<Paragraph> {
        val out = ArrayList<Paragraph>()
        fun visit(blocks: List<Block>) {
            for (b in blocks) when (b) {
                is Paragraph -> if (b.source != null) out += b
                is Table -> b.rows.forEach { r -> r.cells.forEach { c -> visit(c.blocks) } }
            }
        }
        visit(m.blocks)
        out.sortBy { it.source!!.index }
        return out
    }

    private fun refresh() {
        model = DocxModelReader.read(document)
        pages = LayoutEngine(fonts).layout(model)
        paragraphs = flatten(model)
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
    fun selectedText(): String {
        val s = selection
        if (s.isCollapsed || paragraphs.isEmpty()) return ""
        val sb = StringBuilder()
        for (i in s.start.paragraph..s.end.paragraph) {
            val text = source(i).text
            val a = if (i == s.start.paragraph) s.start.offset else 0
            val b = if (i == s.end.paragraph) s.end.offset else text.length
            sb.append(text.substring(a.coerceAtMost(text.length), b.coerceIn(a, text.length)).replace("￼", ""))
            if (i != s.end.paragraph) sb.append('\n')
        }
        return sb.toString()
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
        val containerPath: List<Int>,
        val index: Int,
        val before: List<XmlNode>,
        var afterCount: Int,
        val selectionBefore: Selection,
        var selectionAfter: Selection,
        val typing: Boolean,
        var after: List<XmlNode> = emptyList(),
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

    private fun nodeAt(path: List<Int>): XmlElement {
        var e = root!!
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
        val last = undoStack.lastOrNull()
        val coalesce = typing && lastTyping && last != null && last.typing && last.containerPath == path &&
            last.index == i0 && last.afterCount == i1 - i0 + 1 && last.selectionAfter == selection
        val before = if (coalesce) emptyList() else container.children.subList(i0, i1 + 1).map { it.deepCopy() }
        val countBefore = container.children.size
        val selBefore = selection
        val result = block() ?: return false
        val afterCount = (i1 - i0 + 1) + (container.children.size - countBefore)
        if (coalesce) {
            last!!.afterCount = afterCount
            last.selectionAfter = result
        } else {
            undoStack.addLast(UndoRecord(path, i0, before, afterCount, selBefore, result, typing))
            while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        }
        redoStack.clear()
        modified = true
        everEdited = true
        refresh()
        selection = clamp(result.anchor).let { a -> Selection(a, clamp(result.focus)) }
        lastTyping = typing
        return true
    }

    fun undo(): Boolean {
        val rec = undoStack.removeLastOrNull() ?: return false
        val c = nodeAt(rec.containerPath)
        val current = c.children.subList(rec.index, rec.index + rec.afterCount).toList()
        rec.after = current.map { it.deepCopy() }
        replace(c, rec.index, current, rec.before)
        redoStack.addLast(rec)
        afterHistory(rec.selectionBefore)
        return true
    }

    fun redo(): Boolean {
        val rec = redoStack.removeLastOrNull() ?: return false
        val c = nodeAt(rec.containerPath)
        val current = c.children.subList(rec.index, rec.index + rec.before.size).toList()
        replace(c, rec.index, current, rec.after)
        undoStack.addLast(rec)
        afterHistory(rec.selectionAfter)
        return true
    }

    private fun replace(c: XmlElement, index: Int, current: List<XmlNode>, with: List<XmlNode>) {
        current.forEach { c.removeChild(it) }
        with.forEachIndexed { k, n -> c.addChild(n.deepCopy(), index + k) }
    }

    private fun afterHistory(sel: Selection) {
        modified = true
        everEdited = true
        lastTyping = false
        pending = emptyMap()
        refresh()
        selection = Selection(clamp(sel.anchor), clamp(sel.focus))
    }

    // ------------------------------------------------------------ Escribir y borrar (RF-005)

    private val view get() = DocxModelReader.editingView(document)

    private fun element(i: Int): XmlElement = source(i).element

    private fun selectionElements(s: Selection): List<XmlElement> = (s.start.paragraph..s.end.paragraph).map { element(it) }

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
        val para = paragraphs.getOrNull(s.focus.paragraph)
        if (s.isCollapsed && para != null && para.props.listNumId != null && paragraphLength(s.focus.paragraph) == 0) {
            return if (para.props.listLevel > 0) changeListLevel(-1) else removeList()
        }
        return type("\n")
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

    /** Retroceso: borra la selección o el carácter anterior; al principio, une con el párrafo anterior. */
    fun backspace(word: Boolean = false): Boolean {
        val s = selection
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
    private fun areMergeable(a: XmlElement, b: XmlElement): Boolean {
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
        return aPPr == null || child(aPPr, "sectPr") == null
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
     * mismo contenedor, los une; si cruza tablas, solo vacía el texto de cada párrafo.
     */
    private fun deleteSelectionRaw(s: Selection): RawPos? {
        if (s.isCollapsed) return raw(s.start)
        val a = s.start
        val b = s.end
        if (a.paragraph == b.paragraph) {
            deleteInParagraph(element(a.paragraph), a.offset, b.offset)
            return raw(a)
        }
        val elements = (a.paragraph..b.paragraph).map { element(it) }
        val first = elements.first()
        val lastEl = elements.last()
        val simple = elements.all { it.parent === first.parent } &&
            elements.zipWithNext().all { (x, y) -> areMergeable(x, y) }
        if (simple) {
            deleteInParagraph(lastEl, 0, b.offset)
            deleteInParagraph(first, a.offset, paragraphLength(a.paragraph))
            for (e in elements.subList(1, elements.size - 1)) e.parent?.removeChild(e)
            mergeRaw(first, lastEl)
        } else {
            for ((k, i) in (a.paragraph..b.paragraph).withIndex()) {
                val from = if (i == a.paragraph) a.offset else 0
                val to = if (i == b.paragraph) b.offset else paragraphLength(i)
                deleteInParagraph(elements[k], from, to)
            }
        }
        return RawPos(first, a.offset, a.paragraph)
    }

    /** Borra [from, to) del texto de un párrafo. Lo protegido (ecuaciones, notas) se conserva. */
    private fun deleteInParagraph(p: XmlElement, from: Int, to: Int) {
        if (to <= from) return
        val src = view.scan(p)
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
        if (skipped) notice = "Las ecuaciones y las llamadas de nota al pie no se borran todavía: se editarán en una fase posterior."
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
            prev != null && prev.kind != PieceKind.PROTECTED -> {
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
            next != null && next.kind != PieceKind.PROTECTED -> {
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
        return RawPos(p, offset + length, pos.index)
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
        return edit(selectionElements(range)) {
            for (i in range.start.paragraph..range.end.paragraph) {
                val p = element(i)
                val a = if (i == range.start.paragraph) range.start.offset else 0
                val b = if (i == range.end.paragraph) range.end.offset else paragraphLength(i)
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
        return edit(selectionElements(range)) {
            for (i in range.start.paragraph..range.end.paragraph) {
                val p = element(i)
                val a = if (i == range.start.paragraph) range.start.offset else 0
                val b = if (i == range.end.paragraph) range.end.offset else paragraphLength(i)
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
        for (i in range.start.paragraph..range.end.paragraph) {
            val para = paragraphs[i]
            val a = if (i == range.start.paragraph) range.start.offset else 0
            val b = if (i == range.end.paragraph) range.end.offset else paragraphLength(i)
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
            for (i in s.start.paragraph..s.end.paragraph) {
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
            for (i in s.start.paragraph..s.end.paragraph) block(element(i), paragraphs[i])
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
        return (s.start.paragraph..s.end.paragraph).mapNotNull { paragraphs.getOrNull(it) }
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
            for ((k, i) in (s.start.paragraph..s.end.paragraph).withIndex()) {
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
            for ((k, i) in (s.start.paragraph..s.end.paragraph).withIndex()) {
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
            for ((k, i) in (s.start.paragraph..s.end.paragraph).withIndex()) {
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
    fun deleteTable(): Boolean {
        val (_, _, tbl) = focusRowAndTable() ?: return false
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

    companion object {
        /** Pasos de deshacer que se guardan (RF-006 pide al menos 100). */
        const val MAX_UNDO = 300
    }
}
