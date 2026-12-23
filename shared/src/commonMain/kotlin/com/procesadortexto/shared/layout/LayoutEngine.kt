package com.procesadortexto.shared.layout

import com.procesadortexto.shared.fonts.FontCatalog
import com.procesadortexto.shared.model.Alignment
import com.procesadortexto.shared.model.Block
import com.procesadortexto.shared.model.Border
import com.procesadortexto.shared.model.DocumentModel
import com.procesadortexto.shared.model.FloatingImage
import com.procesadortexto.shared.model.HeaderFooter
import com.procesadortexto.shared.model.Numbering
import com.procesadortexto.shared.model.PageField
import com.procesadortexto.shared.model.TableRow
import com.procesadortexto.shared.model.TextRun
import com.procesadortexto.shared.model.ImageWrap
import com.procesadortexto.shared.model.Paragraph
import com.procesadortexto.shared.model.SectionSetup
import com.procesadortexto.shared.model.SectionStart
import com.procesadortexto.shared.model.TabLeader
import com.procesadortexto.shared.model.BorderPattern
import com.procesadortexto.shared.model.Table
import com.procesadortexto.shared.model.TableCell
import com.procesadortexto.shared.model.Underline
import com.procesadortexto.shared.model.VerticalAlign
import com.procesadortexto.shared.model.VerticalMerge

/**
 * Motor de maquetación y paginación propio (DT-003, RF-014, RNF-001).
 *
 * Coloca el documento en páginas imitando a Word: márgenes y tamaño de cada sección,
 * espaciado antes y después, espaciado contextual, saltos de página
 * manuales y "salto de página anterior", control de viudas y huérfanas, "conservar con
 * el siguiente" y "conservar líneas juntas", y tablas con filas que no se parten.
 *
 * Todo se mide en puntos con las medidas de las fuentes ([com.procesadortexto.shared.fonts.TrueTypeFont]),
 * así que el resultado no depende del dispositivo ni del zoom (RF-036).
 */
/**
 * Párrafos ya partidos en líneas en la maquetación anterior, para no volver a medirlos (RNF-001:
 * con documentos de cientos de páginas, medir todo en cada tecla es lo que más tarda). Se usa un
 * párrafo guardado solo si es el mismo w:p y su contenido, formato y ancho son iguales.
 */
class MeasureCache(
    /**
     * Piezas colocadas (palabras y espacios) que puede guardar como mucho: cada una ocupa unos
     * 200 bytes. Por omisión, una sexta parte de la memoria de la app, para que un documento
     * enorme no la agote (revisión 34 de la 0.29.0); lo que no cabe se mide cada vez.
     */
    private val budget: Long = maxOf(100_000L, com.procesadortexto.shared.maxMemoryBytes() / 6 / 200),
) {
    internal class Entry(val key: List<Any?>, val width: Float, val lines: List<LineBox>) {
        val size: Int = lines.sumOf { it.items.size } + lines.size
    }

    internal var settings: Any? = null
    internal var entries = HashMap<Any, Entry>()
    internal var next = HashMap<Any, Entry>()
    internal var nextSize = 0L

    /** Guarda [e] para la próxima maquetación si cabe en el presupuesto. */
    internal fun keep(key: Any, e: Entry) {
        if (nextSize + e.size > budget) return
        next[key] = e
        nextSize += e.size
    }
    var hits = 0
        internal set
}

class LayoutEngine(private val fonts: FontCatalog, private val cache: MeasureCache? = null) {

    fun layout(model: DocumentModel): List<PageLayout> = Run(model).execute()

    // ------------------------------------------------------------ Encabezados y pies (RF-033)

    /** Datos de una página para elegir y rellenar su encabezado y pie. */
    private class PageInfo(val setup: SectionSetup, val number: Int, val firstOfSection: Boolean, val section: Int) {
        fun kind(evenAndOdd: Boolean): String = when {
            firstOfSection && setup.titlePage -> "first"
            evenAndOdd && number % 2 == 0 -> "even"
            else -> "default"
        }
    }

    private class StoryLayout(val items: List<PageItem>, val top: Float, val bottom: Float)

    private val storyLayouts = HashMap<String, StoryLayout>()
    private val storyFields = HashMap<String, Boolean>()

    private fun storyFor(model: DocumentModel, info: PageInfo, header: Boolean): HeaderFooter? {
        val set = if (header) info.setup.headers else info.setup.footers
        return when (info.kind(model.evenAndOddHeaders)) {
            "first" -> set.first
            "even" -> set.even
            else -> set.default
        }
    }

    private fun hasPageFields(hf: HeaderFooter): Boolean = storyFields.getOrPut(hf.partName) {
        fun any(blocks: List<Block>): Boolean = blocks.any { b ->
            when (b) {
                is Paragraph -> b.inlines.any { it is TextRun && it.pageField != null }
                is Table -> b.rows.any { r -> r.cells.any { any(it.blocks) } }
            }
        }
        any(hf.blocks)
    }

    /** Copia de los bloques con el texto de los campos de página ya puesto. */
    private fun withFields(blocks: List<Block>, text: (PageField) -> String): List<Block> = blocks.map { b ->
        when (b) {
            is Paragraph -> Paragraph(
                b.props,
                b.inlines.map { if (it is TextRun && it.pageField != null) TextRun(text(it.pageField), it.props, it.pageField) else it },
                b.markProps, b.listLabel, null, b.source,
            )
            is Table -> Table(
                b.rows.map { r -> TableRow(r.cells.map { c -> TableCell(withFields(c.blocks, text), c.gridSpan, c.verticalMerge, c.borders, c.fill, c.verticalAlign) }, r.height, r.heightExact, r.header) },
                b.gridColumns, b.props,
            )
        }
    }

    /**
     * Maqueta un encabezado (desde w:pgMar w:header hacia abajo) o un pie (que acaba en
     * w:pgMar w:footer desde abajo), como Word. [numbers] = página, total y páginas de la sección.
     */
    private fun layoutStory(model: DocumentModel, hf: HeaderFooter, setup: SectionSetup, header: Boolean, numbers: Triple<String, String, String>): StoryLayout {
        val fields = hasPageFields(hf)
        val key = buildString {
            append(hf.partName).append('|').append(header).append('|').append(setup.pageWidth).append('x').append(setup.pageHeight)
            append('|').append(setup.marginLeft).append(',').append(setup.marginRight).append(',').append(setup.gutter)
            append('|').append(setup.headerDistance).append(',').append(setup.footerDistance)
            append('|').append(setup.marginTop).append(',').append(setup.marginBottom)
            if (fields) append('|').append(numbers)
        }
        return storyLayouts.getOrPut(key) {
            val blocks = if (fields) withFields(hf.blocks) {
                when (it) {
                    PageField.PAGE -> numbers.first
                    PageField.NUMPAGES -> numbers.second
                    PageField.SECTIONPAGES -> numbers.third
                }
            } else hf.blocks
            val frame = setup.copy(
                headers = com.procesadortexto.shared.model.HeaderFooterSet(),
                footers = com.procesadortexto.shared.model.HeaderFooterSet(),
                columns = 1, start = SectionStart.NEXT_PAGE, titlePage = false,
            )
            val sub = DocumentModel(blocks, frame, emptyList(), model.defaultTabStop, model.fontGenerics, model.compatibilityMode)
            fun run(top: Float): Pair<List<PageItem>, Float> {
                val r = Run(sub, top, setup.pageHeight)
                val pages = r.execute()
                return (pages.firstOrNull()?.items ?: emptyList()) to r.endY
            }
            if (header) {
                val top = setup.headerDistance
                val (items, end) = run(top)
                StoryLayout(items, top, end)
            } else {
                val (_, end0) = run(0f)
                val top = (setup.pageHeight - setup.footerDistance - end0).coerceAtLeast(0f)
                val (items, end) = run(top)
                StoryLayout(items, top, end)
            }
        }
    }

    /** Una nota al pie (RF-038) a lo ancho de la columna, desde [top]: lo dibujado y dónde acaba. */
    private fun layoutNote(model: DocumentModel, blocks: List<Block>, setup: SectionSetup, top: Float): Pair<List<PageItem>, Float> {
        val frame = setup.copy(
            headers = com.procesadortexto.shared.model.HeaderFooterSet(),
            footers = com.procesadortexto.shared.model.HeaderFooterSet(),
            columns = 1, start = SectionStart.NEXT_PAGE, titlePage = false,
        )
        val sub = DocumentModel(blocks, frame, emptyList(), model.defaultTabStop, model.fontGenerics, model.compatibilityMode)
        val r = Run(sub, top, 1_000_000f)
        val pages = r.execute()
        return (pages.firstOrNull()?.items ?: emptyList()) to r.endY
    }

    private fun pageNumberText(info: PageInfo): String = Numbering.format(info.number, info.setup.pageNumberFormat)

    /**
     * Anchos de un párrafo en puntos, para "Ajustar al contenido" (RF-011): el de la palabra más
     * larga (por debajo, Word parte palabras) y el del texto sin partir en líneas, con sus sangrías.
     */
    fun paragraphWidths(model: DocumentModel, p: Paragraph): Pair<Float, Float> {
        val tokens = LineBreaker(fonts, model.defaultTabStop, model.fontGenerics).tokens(p)
        var line = 0f
        var widest = 0f
        var word = 0f
        var longest = 0f
        var spaces = 0f
        for (t in tokens) {
            when (t.kind) {
                TokenKind.LINE_BREAK, TokenKind.PAGE_BREAK, TokenKind.COLUMN_BREAK -> {
                    widest = maxOf(widest, line)
                    line = 0f
                    word = 0f
                    spaces = 0f
                }
                TokenKind.SPACE -> {
                    spaces += t.width
                    word = 0f
                }
                else -> {
                    // Las tabulaciones miden 0 hasta colocarse: se cuenta una posición de tabulación.
                    val width = if (t.kind == TokenKind.TAB) model.defaultTabStop else t.width
                    line += spaces + width
                    spaces = 0f
                    word += width
                    longest = maxOf(longest, word)
                    if (t.breakAfter) word = 0f
                }
            }
        }
        widest = maxOf(widest, line)
        val indents = maxOf(0f, p.props.indentLeft) + maxOf(0f, p.props.indentRight)
        val first = maxOf(0f, p.props.indentFirstLine)
        return (longest + indents + first) to (widest + indents + first)
    }

    // ------------------------------------------------------------ Bloques medidos

    private sealed interface Measured

    private class MParagraph(val para: Paragraph, val lines: List<LineBox>) : Measured {
        val props get() = para.props
        val linesHeight: Float = lines.sumOf { it.height.toDouble() }.toFloat()
    }

    /** Una línea (o fila de tabla anidada) del contenido de una celda, con el espacio que la precede. */
    private class FlowItem(val gap: Float, val height: Float, val draw: (originX: Float, top: Float, out: MutableList<PageItem>) -> Unit)

    private class MCell(
        val cell: TableCell,
        val x: Float,
        val width: Float,
        val flow: List<FlowItem>,
        /** Espacio después del último párrafo de la celda. */
        val trailing: Float,
        val gridStart: Int,
    ) {
        val contentHeight: Float = flow.sumOf { (it.gap + it.height).toDouble() }.toFloat() + trailing

        /** Alto total de una celda combinada verticalmente (se calcula después). */
        var spanHeight = 0f
    }

    /** Zona de una imagen flotante (con su distancia al texto) que las líneas no pisan. */
    private class FloatBox(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val wrap: ImageWrap,
        /** "Estrecho" (RF-027): contorno en coordenadas de la página y distancia lateral al texto. */
        val polygon: List<Pair<Float, Float>>? = null,
        val sideGap: Pair<Float, Float> = 0f to 0f,
    ) {
        /** Parte que ocupa entre [y1] y [y2]: izquierda y derecha, o null si ahí no ocupa nada. */
        fun span(y1: Float, y2: Float): Pair<Float, Float>? {
            val poly = polygon ?: return left to right
            var l = Float.MAX_VALUE
            var r = -Float.MAX_VALUE
            for (k in 0 until poly.size - 1) {
                val (ax, ay) = poly[k]
                val (bx, by) = poly[k + 1]
                if (maxOf(ay, by) < y1 || minOf(ay, by) > y2) continue
                // Tramo de la arista dentro de la franja.
                if (ay == by) {
                    l = minOf(l, ax, bx); r = maxOf(r, ax, bx)
                    continue
                }
                fun xAt(y: Float) = ax + (bx - ax) * (y - ay) / (by - ay)
                val ya = maxOf(minOf(ay, by), y1)
                val yb = minOf(maxOf(ay, by), y2)
                for (x in listOf(xAt(ya), xAt(yb))) { l = minOf(l, x); r = maxOf(r, x) }
            }
            if (r < l) return null
            return (l - sideGap.first) to (r + sideGap.second)
        }
    }

    private class MRow(val cells: List<MCell>, var height: Float)

    private class MTable(val table: Table, val rows: List<MRow>, val offsetX: Float, val width: Float) : Measured {
        val height: Float get() = rows.sumOf { it.height.toDouble() }.toFloat()
    }

    /**
     * Una maquetación. [storyTop] y [storyBottom] solo en encabezados y pies: dónde empieza y
     * hasta dónde puede llegar su texto (sin encabezados propios).
     */
    private inner class Run(private val model: DocumentModel, private val storyTop: Float? = null, private val storyBottom: Float? = null) {
        private val breaker = LineBreaker(fonts, model.defaultTabStop, model.fontGenerics)

        // Estado de la paginación.
        private val pages = ArrayList<PageLayout>()
        private var items = ArrayList<PageItem>()
        private var setup = model.finalSection
        private var y = 0f
        private var fresh = true
        // La página empezó por un salto manual o de sección (o es la primera): se respeta el espacio anterior.
        private var forcedTop = true
        private var pendingAfter = 0f
        private var previous: Paragraph? = null

        // Columnas (RF-030): la que se está llenando, dónde empiezan en esta página y hasta dónde
        // ha llegado la más larga. [limit] es el alto de columnas equilibradas (sección continua).
        private var colIndex = 0
        private var colTop = 0f
        private var colMaxY = 0f
        private var limit: Float? = null
        private var overflowed = false

        // Imágenes flotantes de la página (RF-027): zonas que el texto rodea y las que van delante del texto.
        private var floats = ArrayList<FloatBox>()
        private var front = ArrayList<PageItem>()

        // Encabezados y pies (RF-033): número de la página actual, zona del cuerpo que dejan libre y datos de cada página.
        private var pageNumber = 0
        private var sectionIndex = 0
        private var bodyTop = 0f
        private var bodyBottom = 0f
        private var info: PageInfo? = null
        private val infos = ArrayList<PageInfo>()

        /** Dónde ha acabado el texto (para medir un encabezado o pie). */
        val endY: Float get() = y

        // Notas al pie (RF-038): las de la página y lo que ocupan (sin la raya de separación).
        private val notes = if (storyTop == null) model.footnotes else null
        private var pageNotes = ArrayList<String>()
        private var notesHeight = 0f
        private val noteHeights = HashMap<String, Float>()

        /** Notas al pie con referencia en cada párrafo del cuerpo: posición en su texto y w:id. */
        private val noteRefs: Map<Int, List<Pair<Int, String>>> by lazy {
            val out = HashMap<Int, List<Pair<Int, String>>>()
            if (notes == null) return@lazy out
            fun visit(blocks: List<Block>) {
                for (b in blocks) when (b) {
                    is Paragraph -> b.source?.let { src ->
                        val refs = src.pieces.filter { it.node.localName == "footnoteReference" }.mapNotNull { pc ->
                            pc.node.attributes.firstOrNull { it.localName == "id" }?.value?.takeIf { it in notes.notes }?.let { pc.start to it }
                        }
                        if (refs.isNotEmpty()) out[src.index] = refs
                    }
                    is Table -> b.rows.forEach { r -> r.cells.forEach { c -> visit(c.blocks) } }
                }
            }
            visit(model.blocks)
            out
        }

        // Notas al final (RF-038): van detrás del último párrafo, con la raya de separación de Word,
        // y siguen en páginas nuevas si no caben. Sus líneas forman una zona aparte en cada página.
        private val endnotes = if (storyTop == null) model.endnotes?.takeIf { it.notes.isNotEmpty() } else null
        private var inEndnotes = false
        private var endnoteFrom = 0
        private var endnoteTop = 0f

        private fun placeEndnotes(all: com.procesadortexto.shared.model.NotesStory) {
            colMaxY = maxOf(colMaxY, y)
            if (colIndex > 0) y = colMaxY
            var top = y + pendingAfter
            if (top + NOTE_SEPARATOR > bodyBottom - notesReserve()) {
                newPage(forced = false)
                top = y
            }
            inEndnotes = true
            endnoteFrom = items.size
            endnoteTop = top
            val x = setup.marginLeft + setup.gutter
            val lineY = top + NOTE_SEPARATOR / 2
            items += LineItem(x, lineY, x + minOf(NOTE_SEPARATOR_WIDTH, setup.columnWidth), lineY, 0.5f, 0xFF000000)
            y = top + NOTE_SEPARATOR
            colTop = y
            colMaxY = y
            colIndex = 0
            fresh = false
            forcedTop = true
            pendingAfter = 0f
            previous = null
            val width = setup.columnWidth
            placeAll(all.blocks.map { measure(it, width) })
        }

        /** Saca de la página las líneas de las notas al final, que forman su propia zona. */
        private fun takeEndnotes(): StoryArea? {
            val all = endnotes ?: return null
            if (!inEndnotes) return null
            val from = endnoteFrom.coerceIn(0, items.size)
            val taken = items.subList(from, items.size).toList()
            while (items.size > from) items.removeAt(items.size - 1)
            val area = StoryArea(all.partName, false, endnoteTop, bodyBottom, taken)
            endnoteFrom = 0
            endnoteTop = bodyTop
            return area
        }

        private fun notesIn(paragraph: Int, from: Int, to: Int): List<String> =
            if (inEndnotes) emptyList() else noteRefs[paragraph]?.filter { it.first in from until to }?.map { it.second } ?: emptyList()

        private fun noteHeight(id: String): Float = noteHeights.getOrPut("$id|${setup.columnWidth}") {
            layoutNote(model, notes!!.notes[id]!!, setup, 0f).second
        }

        /** Lo que ocupan las notas de la página más [extra] (con la raya), o 0 si no hay ninguna. */
        private fun notesReserve(extra: List<String> = emptyList()): Float {
            val more = extra.filter { it !in pageNotes }.distinct()
            if (pageNotes.isEmpty() && more.isEmpty()) return 0f
            return notesHeight + more.sumOf { noteHeight(it).toDouble() }.toFloat() + NOTE_SEPARATOR
        }

        private fun addNotes(ids: List<String>) {
            for (id in ids) if (id !in pageNotes) {
                pageNotes += id
                notesHeight += noteHeight(id)
            }
        }

        private val left get() = setup.marginLeft + setup.gutter + colIndex * (setup.columnWidth + setup.columnSpace)
        private val bottom get() = (limit ?: bodyBottom) - notesReserve()
        private val pageContentHeight get() = bodyBottom - bodyTop

        /**
         * Empieza una página: su número, y la zona del cuerpo, que el encabezado y el pie empujan
         * si no caben en los márgenes (como Word).
         */
        private fun preparePage(firstOfSection: Boolean) {
            val start = setup.pageNumberStart
            pageNumber = if (firstOfSection && start != null) start else pageNumber + 1
            val pi = PageInfo(setup, pageNumber, firstOfSection, sectionIndex)
            info = pi
            if (storyTop != null) {
                bodyTop = storyTop
                bodyBottom = storyBottom ?: (setup.pageHeight - setup.marginBottom)
                return
            }
            bodyTop = setup.marginTop
            bodyBottom = setup.pageHeight - setup.marginBottom
            // Para medir, NUMPAGES aún no se sabe: se usa un número de la misma anchura aproximada.
            val guess = Triple(pageNumberText(pi), (pages.size + 1).toString(), "1")
            storyFor(model, pi, true)?.let { hf ->
                bodyTop = maxOf(bodyTop, layoutStory(model, hf, setup, true, guess).bottom)
            }
            storyFor(model, pi, false)?.let { hf ->
                bodyBottom = minOf(bodyBottom, layoutStory(model, hf, setup, false, guess).top)
            }
        }

        /** Pone en cada página su encabezado y su pie, ya con el número total de páginas. */
        private fun addStories() {
            if (storyTop != null) return
            val total = pages.size.toString()
            val perSection = infos.groupingBy { it.section }.eachCount()
            for (i in pages.indices) {
                val pi = infos.getOrNull(i) ?: continue
                val numbers = Triple(pageNumberText(pi), total, (perSection[pi.section] ?: 1).toString())
                val areas = ArrayList<StoryArea>()
                for (header in listOf(true, false)) {
                    val hf = storyFor(model, pi, header) ?: continue
                    val l = layoutStory(model, hf, pi.setup, header, numbers)
                    areas += StoryArea(hf.partName, header, l.top, l.bottom, l.items)
                }
                if (areas.isEmpty()) continue
                pages[i] = pages[i].withStories(areas)
            }
        }

        fun execute(): List<PageLayout> {
            // Lo guardado solo vale con los mismos ajustes del documento (tabulaciones, fuentes, modo).
            cache?.takeIf { storyTop == null }?.let { c ->
                val settings = listOf(model.defaultTabStop, model.fontGenerics, model.compatibilityMode, fonts)
                if (c.settings != settings) { c.entries.clear(); c.settings = settings }
                c.next = HashMap()
                c.nextSize = 0
                c.hits = 0
            }
            val groups = sections()
            for ((index, group) in groups.withIndex()) {
                val (section, blocks) = group
                if (index == 0) {
                    setup = section
                    preparePage(firstOfSection = true)
                    y = bodyTop
                    colTop = y
                    colMaxY = y
                } else {
                    sectionIndex = index
                    startSection(section)
                }
                val measured = blocks.map { measure(it, section.columnWidth) }
                // Como Word: las columnas de una sección seguida de un salto continuo se equilibran.
                val next = groups.getOrNull(index + 1)?.first
                if (section.columns > 1 && next != null && next.start == SectionStart.CONTINUOUS &&
                    next.pageWidth == section.pageWidth && next.pageHeight == section.pageHeight
                ) placeBalanced(measured) else placeAll(measured)
            }
            endnotes?.let(::placeEndnotes)
            closePage()
            addStories()
            // Para la próxima vez, solo los párrafos que siguen en el documento.
            cache?.let { c -> if (storyTop == null) c.entries = c.next }
            return pages
        }

        private fun placeAll(measured: List<Measured>) {
            for (i in measured.indices) {
                when (val m = measured[i]) {
                    is MParagraph -> placeParagraph(m, measured, i)
                    is MTable -> placeTable(m)
                    else -> {}
                }
            }
        }

        /**
         * Columnas equilibradas: se prueba un alto de columna desde el reparto exacto y se sube
         * poco a poco hasta que todo cabe en las columnas de esta página sin pasar a otra.
         */
        private fun placeBalanced(measured: List<Measured>) {
            val n = setup.columns
            val total = measured.sumOf { m ->
                when (m) {
                    is MParagraph -> (m.linesHeight + m.props.spaceBefore + m.props.spaceAfter).toDouble()
                    is MTable -> m.rows.sumOf { it.height.toDouble() }
                    else -> 0.0
                }
            }.toFloat()
            val pageBottom = bodyBottom
            val start = State()
            // Intenta repartir con columnas de alto [h]; deja el estado como estaba si no cabe.
            fun attempt(h: Float, keep: Boolean): Boolean {
                limit = colTop + h
                overflowed = false
                placeAll(measured)
                val fits = !overflowed && pages.size == start.pages
                limit = null
                if (fits && keep) colMaxY = maxOf(colMaxY, y) else start.restore()
                return fits
            }
            var lo = total / n
            val hi = pageBottom - colTop
            if (lo > hi) return placeAll(measured)
            if (attempt(lo, keep = true)) return
            // Si ni con toda la página cabe (p. ej. hay un salto de página), no se equilibra: como Word.
            if (!attempt(hi, keep = false)) return placeAll(measured)
            // Búsqueda binaria del alto más pequeño que cabe, con 1 pt de precisión.
            var best = hi
            while (best - lo > 1f) {
                val mid = (lo + best) / 2
                if (attempt(mid, keep = false)) best = mid else lo = mid
            }
            attempt(best, keep = true)
        }

        /** Copia del estado de la paginación, para deshacer un intento de equilibrar columnas. */
        private inner class State {
            val pages = this@Run.pages.size
            private val items = ArrayList(this@Run.items)
            private val y = this@Run.y
            private val fresh = this@Run.fresh
            private val forcedTop = this@Run.forcedTop
            private val pendingAfter = this@Run.pendingAfter
            private val previous = this@Run.previous
            private val colIndex = this@Run.colIndex
            private val colTop = this@Run.colTop
            private val colMaxY = this@Run.colMaxY
            private val floats = ArrayList(this@Run.floats)
            private val front = ArrayList(this@Run.front)
            private val pageNumber = this@Run.pageNumber
            private val bodyTop = this@Run.bodyTop
            private val bodyBottom = this@Run.bodyBottom
            private val info = this@Run.info
            private val infos = this@Run.infos.size
            private val pageNotes = ArrayList(this@Run.pageNotes)
            private val notesHeight = this@Run.notesHeight

            fun restore() {
                this@Run.pageNotes = ArrayList(pageNotes)
                this@Run.notesHeight = notesHeight
                this@Run.pageNumber = pageNumber
                this@Run.bodyTop = bodyTop
                this@Run.bodyBottom = bodyBottom
                this@Run.info = info
                while (this@Run.infos.size > infos) this@Run.infos.removeAt(this@Run.infos.size - 1)
                this@Run.floats = ArrayList(floats)
                this@Run.front = ArrayList(front)
                while (this@Run.pages.size > pages) this@Run.pages.removeAt(this@Run.pages.size - 1)
                this@Run.items = ArrayList(items)
                this@Run.y = y
                this@Run.fresh = fresh
                this@Run.forcedTop = forcedTop
                this@Run.pendingAfter = pendingAfter
                this@Run.previous = previous
                this@Run.colIndex = colIndex
                this@Run.colTop = colTop
                this@Run.colMaxY = colMaxY
            }
        }

        /** Agrupa los bloques por secciones: cada w:sectPr de párrafo cierra la suya. */
        private fun sections(): List<Pair<SectionSetup, List<Block>>> {
            val out = ArrayList<Pair<SectionSetup, List<Block>>>()
            var current = ArrayList<Block>()
            for (b in model.blocks) {
                current += b
                val end = (b as? Paragraph)?.sectionEnd
                if (end != null) {
                    out += end to current
                    current = ArrayList()
                }
            }
            if (current.isNotEmpty() || out.isEmpty()) out += model.finalSection to current
            return out
        }

        private fun startSection(section: SectionSetup) {
            val sameSize = section.pageWidth == setup.pageWidth && section.pageHeight == setup.pageHeight
            if (section.start == SectionStart.CONTINUOUS && sameSize) {
                // [SUP-L5] Sección continua: sigue en la misma página, debajo de la columna más larga
                // de la sección anterior, con sus propias columnas (RF-030).
                if (setup.columns > 1 || section.columns > 1) {
                    y = maxOf(y, colMaxY)
                    if (setup.columns != section.columns) pendingAfter = 0f
                }
                setup = section.copy(marginTop = setup.marginTop, marginBottom = setup.marginBottom)
                colIndex = 0
                colTop = y
                colMaxY = y
                return
            }
            closePage()
            setup = section
            startPage(forced = true, firstOfSection = true)
            val number = pageNumber
            val wrongParity = (section.start == SectionStart.EVEN_PAGE && number % 2 == 1) ||
                (section.start == SectionStart.ODD_PAGE && number % 2 == 0)
            if (wrongParity) {
                closePage()
                startPage(forced = true, firstOfSection = true)
            }
        }

        private fun closePage() {
            val endArea = takeEndnotes()
            items.addAll(front)
            info?.let { infos += it }
            // Notas de párrafos que no reservan sitio al colocarse (en tablas): también van a esta página.
            if (notes != null) for (line in items) if (line is CaretLine) addNotes(notesIn(line.paragraph, line.start, line.end + if (line.lastOfParagraph) 1 else 0))
            pages += PageLayout(
                setup.pageWidth, setup.pageHeight, items, setup.marginLeft + setup.gutter, setup.pageWidth - setup.marginRight,
                emptyList(), info?.section ?: 0, info?.kind(model.evenAndOddHeaders) ?: "default", bodyTop, bodyBottom, notesArea(), endArea,
            )
            items = ArrayList()
            floats = ArrayList()
            front = ArrayList()
            pageNotes = ArrayList()
            notesHeight = 0f
        }

        /**
         * Las notas de la página, al pie del cuerpo (encima del margen inferior o del pie), en el
         * orden de su número, con la raya de separación de Word encima (RF-038, DOCX-011).
         */
        private fun notesArea(): StoryArea? {
            val all = notes ?: return null
            if (pageNotes.isEmpty()) return null
            // En el orden de sus llamadas en la página, que es el de su número.
            val ordered = pageNotes.filter { it in all.notes }
            val out = ArrayList<PageItem>()
            var y = bodyBottom - notesHeight
            val top = y - NOTE_SEPARATOR
            val x = setup.marginLeft + setup.gutter
            val lineY = top + NOTE_SEPARATOR / 2
            out += LineItem(x, lineY, x + minOf(NOTE_SEPARATOR_WIDTH, setup.columnWidth), lineY, 0.5f, 0xFF000000)
            for (id in ordered) {
                val (placed, end) = layoutNote(model, all.notes[id]!!, setup, y)
                out += placed
                y = end
            }
            return StoryArea(all.partName, false, top, bodyBottom, out)
        }

        private fun startPage(forced: Boolean, firstOfSection: Boolean = false) {
            preparePage(firstOfSection)
            y = bodyTop
            if (inEndnotes) { endnoteTop = bodyTop; endnoteFrom = 0 }
            colIndex = 0
            colTop = y
            colMaxY = y
            fresh = true
            forcedTop = forced
            pendingAfter = 0f
        }

        private fun newPage(forced: Boolean) {
            closePage()
            startPage(forced)
        }

        /** La columna siguiente de la página o, desde la última, una página nueva (RF-030). */
        private fun nextColumn(forced: Boolean) {
            if (colIndex < setup.columns - 1) {
                colMaxY = maxOf(colMaxY, y)
                colIndex++
                y = colTop
                fresh = true
                forcedTop = forced
                pendingAfter = 0f
            } else {
                if (limit != null) overflowed = true
                newPage(forced)
            }
        }

        // -------------------------------------------------------- Medir

        private fun measure(block: Block, width: Float): Measured = when (block) {
            is Paragraph -> cachedLines(block, width)?.let { MParagraph(block, it) }
                ?: MParagraph(block, withBorders(block, breaker.lines(block, breaker.tokens(block), width))).also { remember(block, width, it.lines) }
            is Table -> measureTable(block, width)
        }

        /** Lo que hace falta para que un párrafo se parta igual: texto, formato, número de lista. null = no se guarda. */
        private fun fingerprint(p: Paragraph): List<Any?>? {
            val out = ArrayList<Any?>(p.inlines.size * 2 + 4)
            out += p.props
            out += p.markProps
            out += p.listLabel?.let { listOf(it.text, it.props, it.suffix) }
            for (i in p.inlines) {
                when (i) {
                    is TextRun -> { out += i.text; out += i.props; out += i.pageField; out += i.single }
                    is com.procesadortexto.shared.model.TabChar -> { out += '\t'; out += i.props }
                    is com.procesadortexto.shared.model.LineBreak -> { out += '\n'; out += i.props }
                    is com.procesadortexto.shared.model.PageBreak -> { out += '\u000C'; out += i.props }
                    is com.procesadortexto.shared.model.ColumnBreak -> { out += '\u000B'; out += i.props }
                    else -> return null // imágenes, ecuaciones…: se miden siempre
                }
            }
            return out
        }

        private fun cachedLines(p: Paragraph, width: Float): List<LineBox>? {
            val c = cache?.takeIf { storyTop == null } ?: return null
            val src = p.source ?: return null
            if (src.story != null) return null
            val e = c.entries[src.element] ?: return null
            if (e.width != width) return null
            val key = fingerprint(p) ?: return null
            if (key != e.key) return null
            c.keep(src.element, e)
            c.hits++
            val idx = src.index
            return if (e.lines.all { it.paragraph == idx || it.paragraph < 0 }) e.lines
            else e.lines.map { l -> if (l.paragraph < 0) l else LineBox(l.items, l.height, l.baseline, l.end, idx, l.srcFrom, l.srcTo, l.ascent, l.descent, l.emptyX) }
        }

        private fun remember(p: Paragraph, width: Float, lines: List<LineBox>) {
            val c = cache?.takeIf { storyTop == null } ?: return
            val src = p.source ?: return
            if (src.story != null) return
            val key = fingerprint(p) ?: return
            c.keep(src.element, MeasureCache.Entry(key, width, lines))
        }

        /** Los bordes superior e inferior del párrafo añaden su grosor y su separación al alto. */
        private fun withBorders(p: Paragraph, lines: List<LineBox>): List<LineBox> {
            val top = p.props.borderTop?.let { it.space + it.border.width } ?: 0f
            val bottomExtra = p.props.borderBottom?.let { it.space + it.border.width } ?: 0f
            if ((top == 0f && bottomExtra == 0f) || lines.isEmpty()) return lines
            return lines.mapIndexed { i, l ->
                val extraTop = if (i == 0) top else 0f
                val extraBottom = if (i == lines.size - 1) bottomExtra else 0f
                if (extraTop == 0f && extraBottom == 0f) l else LineBox(
                    l.items, l.height + extraTop + extraBottom, l.baseline + extraTop, l.end,
                    l.paragraph, l.srcFrom, l.srcTo, l.ascent, l.descent, l.emptyX,
                )
            }
        }

        private fun measureTable(t: Table, areaWidth: Float): MTable {
            val p = t.props
            val grid = t.gridColumns
            val tableWidth = grid.sum()
            val rows = ArrayList<MRow>()
            for (row in t.rows) {
                var col = 0
                val cells = ArrayList<MCell>()
                for (cell in row.cells) {
                    val span = cell.gridSpan.coerceAtLeast(1)
                    val x = grid.take(col).sum()
                    var w = grid.drop(col).take(span).sum()
                    if (w <= 0f) w = if (grid.isEmpty()) areaWidth / row.cells.size else 36f
                    val inner = maxOf(1f, w - p.cellMarginLeft - p.cellMarginRight)
                    val content = if (cell.verticalMerge == VerticalMerge.CONTINUE) emptyList() else cell.blocks.map { measure(it, inner) }
                    val (flow, trailing) = flow(content)
                    cells += MCell(cell, if (grid.isEmpty()) areaWidth / row.cells.size * cells.size else x, w, flow, trailing, col)
                    col += span
                }
                rows += MRow(cells, 0f)
            }
            // Alto de cada fila: el de la celda más alta, sin contar las combinadas que siguen abajo.
            for ((r, row) in rows.withIndex()) {
                val spec = t.rows[r]
                var h = 0f
                for (c in row.cells) {
                    if (c.cell.verticalMerge == VerticalMerge.RESTART && continuesBelow(rows, r, c.gridStart)) continue
                    h = maxOf(h, c.contentHeight + p.cellMarginTop + p.cellMarginBottom)
                }
                row.height = when {
                    spec.heightExact && spec.height > 0f -> spec.height
                    else -> maxOf(h, spec.height)
                }
            }
            // Celdas combinadas verticalmente: si su contenido no cabe, crece la última fila.
            for ((r, row) in rows.withIndex()) {
                for (c in row.cells) {
                    if (c.cell.verticalMerge != VerticalMerge.RESTART) {
                        c.spanHeight = row.height
                        continue
                    }
                    var last = r
                    while (last + 1 < rows.size && rows[last + 1].cells.any { it.gridStart == c.gridStart && it.cell.verticalMerge == VerticalMerge.CONTINUE }) last++
                    var total = (r..last).sumOf { rows[it].height.toDouble() }.toFloat()
                    val needed = c.contentHeight + p.cellMarginTop + p.cellMarginBottom
                    if (needed > total && !t.rows[last].heightExact) {
                        rows[last].height += needed - total
                        total = needed
                    }
                    c.spanHeight = total
                }
            }
            val offset = when (p.alignment) {
                Alignment.CENTER -> (areaWidth - tableWidth) / 2
                Alignment.RIGHT -> areaWidth - tableWidth
                // [SUP-L6] En documentos de Word 2010 o anteriores la tabla sobresale el margen de celda
                // para que el texto quede alineado con el margen; desde Word 2013, el borde va en el margen.
                else -> p.indent - if (model.compatibilityMode < 15) p.cellMarginLeft else 0f
            }
            return MTable(t, rows, offset, tableWidth)
        }

        private fun continuesBelow(rows: List<MRow>, r: Int, gridStart: Int): Boolean =
            r + 1 < rows.size && rows[r + 1].cells.any { it.gridStart == gridStart && it.cell.verticalMerge == VerticalMerge.CONTINUE }

        /** Aplana el contenido de una celda en líneas (y filas de tablas anidadas) con su espacio previo. */
        private fun flow(blocks: List<Measured>): Pair<List<FlowItem>, Float> {
            val out = ArrayList<FlowItem>()
            var prev: Paragraph? = null
            var after = 0f
            var first = true
            for (b in blocks) {
                when (b) {
                    is MParagraph -> {
                        var gap = spacingBetween(prev, after, b.para, top = first)
                        for (line in b.lines) {
                            out += FlowItem(gap, line.height) { x, top, o -> emitLine(line, x, top, o) }
                            gap = 0f
                        }
                        after = b.props.spaceAfter
                        prev = b.para
                    }
                    is MTable -> {
                        var gap = after
                        for (r in b.rows.indices) {
                            out += FlowItem(gap, b.rows[r].height) { x, top, o -> emitRow(b, r, x + b.offsetX, top, o, b.rows[r].height, null) }
                            gap = 0f
                        }
                        after = 0f
                        prev = null
                    }
                    else -> {}
                }
                first = false
            }
            return out to after
        }

        /** Espacio entre el párrafo anterior y [current], con espaciado contextual. */
        private fun spacingBetween(prev: Paragraph?, prevAfter: Float, current: Paragraph, top: Boolean): Float {
            val sameStyle = prev != null && prev.props.styleId == current.props.styleId
            val before = if (current.props.contextualSpacing && sameStyle) 0f else current.props.spaceBefore
            if (top) return before
            val after = if (prev != null && prev.props.contextualSpacing && sameStyle) 0f else prevAfter
            // [SUP-L9] Entre dos párrafos cuenta el mayor de "después" y "antes", no la suma
            // (comprobado con LibreOffice, que imita a Word en .docx).
            return maxOf(after, before)
        }

        // -------------------------------------------------------- Colocar párrafos

        private fun gapBefore(p: Paragraph): Float {
            if (fresh) {
                // [SUP-L7] Arriba de una página, Word (2013+) omite el "espacio anterior" si la
                // página empezó por un salto natural, pero lo respeta tras un salto manual.
                return if (forcedTop) spacingBetween(null, 0f, p, top = true) else 0f
            }
            return spacingBetween(previous, pendingAfter, p, top = false)
        }

        /** Alto mínimo que debe caber junto: la cadena de "conservar con el siguiente" y el arranque del siguiente. */
        private fun keepChainHeight(measured: List<Measured>, start: Int): Float? {
            var h = 0f
            var prev: Paragraph? = null
            var prevAfter = 0f
            var i = start
            while (i < measured.size) {
                val m = measured[i]
                if (m is MTable) return h + prevAfter + (m.rows.firstOrNull()?.height ?: 0f)
                m as MParagraph
                if (prev != null) h += spacingBetween(prev, prevAfter, m.para, top = false)
                if (!m.props.keepNext || i == measured.size - 1) {
                    // Del último solo hace falta el principio: 2 líneas con control de viudas.
                    val need = if (m.props.widowControl) minOf(2, m.lines.size) else 1
                    return h + m.lines.take(need).sumOf { it.height.toDouble() }.toFloat()
                }
                h += m.linesHeight
                prevAfter = m.props.spaceAfter
                prev = m.para
                i++
            }
            return if (i == start) null else h
        }

        private fun placeParagraph(m: MParagraph, measured: List<Measured>, index: Int) {
            val props = m.props
            if (props.pageBreakBefore && !fresh) newPage(forced = true)

            var gap = gapBefore(m.para)
            if (!fresh) {
                val needed = when {
                    props.keepNext -> keepChainHeight(measured, index)
                    props.keepLines -> m.linesHeight
                    else -> null
                }
                if (needed != null && y + gap + needed > bottom + EPS && needed <= pageContentHeight) {
                    nextColumn(forced = false)
                    gap = gapBefore(m.para)
                }
            }

            // El párrafo, para las imágenes ancladas, empieza donde acaba el espacio posterior del
            // anterior: su "espacio anterior" cuenta dentro (como Word y LibreOffice).
            val floated = withFloats(m, y + gap, y + if (fresh) 0f else minOf(pendingAfter, gap))
            val lines = floated.lines
            var idx = 0
            val src = m.para.source?.index
            fun lineNotes(line: LineBox): List<String> =
                if (src == null || notes == null) emptyList() else notesIn(src, line.srcFrom, line.srcTo + if (line.end == LineEnd.PARAGRAPH_END) 1 else 0)
            while (idx < lines.size) {
                val top = if (idx == 0) y + gap else y
                var k = 0
                var h = 0f
                var forcedBreak = false
                // Cada línea con referencias a notas al pie necesita también el sitio de sus notas (RF-038).
                val chunkNotes = ArrayList<String>()
                while (idx + k < lines.size) {
                    val more = lineNotes(lines[idx + k])
                    val room = (limit ?: bodyBottom) - notesReserve(chunkNotes + more)
                    if (top + h + lines[idx + k].height > room + EPS) break
                    chunkNotes += more
                    h += lines[idx + k].height
                    k++
                    if (lines[idx + k - 1].end == LineEnd.PAGE_BREAK || lines[idx + k - 1].end == LineEnd.COLUMN_BREAK) {
                        forcedBreak = true
                        break
                    }
                }
                val remaining = lines.size - idx
                if (!forcedBreak && k < remaining) {
                    if (props.widowControl) {
                        // Viudas: al menos 2 líneas pasan a la página siguiente.
                        if (remaining - k < 2 && k > 0) k = maxOf(0, remaining - 2)
                        // Huérfanas: al menos 2 líneas se quedan al final de la página.
                        if (idx == 0 && k < 2 && remaining >= 2) k = 0
                    }
                    if (k == 0 && fresh) k = 1 // una línea más alta que la página: se coloca igualmente
                    if (k == 0 && !fresh && idx == 0) {
                        nextColumn(forced = false)
                        gap = gapBefore(m.para)
                        continue
                    }
                    if (k == 0) k = 1
                }
                if (idx == 0) y += gap
                for (n in 0 until k) addNotes(lineNotes(lines[idx + n]))
                emitParagraphLines(floated, idx, k, left, y)
                for (n in 0 until k) y += lines[idx + n].height
                fresh = false
                idx += k
                val lastPlaced = lines[idx - 1]
                if (lastPlaced.end == LineEnd.PAGE_BREAK) {
                    newPage(forced = true)
                } else if (lastPlaced.end == LineEnd.COLUMN_BREAK) {
                    // Salto de columna: en una sola columna es como un salto de página, como en Word.
                    nextColumn(forced = true)
                } else if (idx < lines.size) {
                    nextColumn(forced = false)
                }
            }
            previous = m.para
            pendingAfter = if (fresh) 0f else props.spaceAfter
        }

        /**
         * Imágenes flotantes (RF-027): coloca las ancladas en este párrafo, que empieza en [top], y,
         * si alguna de la página le queda al lado, vuelve a partir sus líneas para rodearla.
         */
        private fun withFloats(m: MParagraph, top: Float, anchorTop: Float = top): MParagraph {
            val paragraph = m.lines.firstOrNull { it.paragraph >= 0 }?.paragraph ?: -1
            var lineTop = top
            for (line in m.lines) {
                for (pl in line.items) if (pl.token.kind == TokenKind.ANCHOR) {
                    placeFloat(pl.token.floating!!, anchorTop, paragraph, pl.token.srcStart, charX = left + pl.x, lineTop = lineTop)
                }
                lineTop += line.height
            }
            if (floats.isEmpty()) return m
            val width = setup.columnWidth
            val x0 = left
            if (floats.none { it.bottom > top && it.right > x0 && it.left < x0 + width }) return m
            val avoid = Avoider { ry, h ->
                val y1 = top + ry
                val y2 = y1 + h
                val hits = floats.filter { it.top < y2 && it.bottom > y1 && it.right > x0 && it.left < x0 + width && it.span(y1, y2) != null }
                if (hits.isEmpty()) return@Avoider null
                val below = hits.minOf { it.bottom } - top
                if (hits.any { it.wrap == ImageWrap.TOP_AND_BOTTOM }) return@Avoider Band(0f, width, hits.filter { it.wrap == ImageWrap.TOP_AND_BOTTOM }.maxOf { it.bottom } - top)
                // El hueco libre más ancho entre las imágenes (el texto va a un solo lado, simplificado).
                val cuts = hits.map { f -> f.span(y1, y2)!!.let { (a, b) -> (a - x0).coerceIn(0f, width) to (b - x0).coerceIn(0f, width) } }.sortedBy { it.first }
                var bestL = 0f
                var bestR = 0f
                var cursor = 0f
                for ((a, b) in cuts) {
                    if (a - cursor > bestR - bestL) { bestL = cursor; bestR = a }
                    cursor = maxOf(cursor, b)
                }
                if (width - cursor > bestR - bestL) { bestL = cursor; bestR = width }
                if (bestR - bestL < MIN_WRAP_WIDTH) Band(0f, width, below) else Band(bestL, bestR)
            }
            return MParagraph(m.para, withBorders(m.para, breaker.lines(m.para, breaker.tokens(m.para), width, avoid)))
        }

        /** Coloca una imagen flotante en la página, como Word: respecto a la columna, el margen, la página o el párrafo. */
        private fun placeFloat(f: FloatingImage, paragraphTop: Float, paragraph: Int, offset: Int, charX: Float = left, lineTop: Float = paragraphTop) {
            val (h0, h1) = when (f.hRelative) {
                "page" -> 0f to setup.pageWidth
                "margin", "insideMargin", "outsideMargin" -> setup.marginLeft + setup.gutter to setup.pageWidth - setup.marginRight
                "leftMargin" -> 0f to setup.marginLeft
                "rightMargin" -> setup.pageWidth - setup.marginRight to setup.pageWidth
                // Carácter: desde la posición del ancla en su línea (Word no admite alinear respecto a él).
                "character" -> charX to charX
                else -> left to left + setup.columnWidth
            }
            val x = when (f.hAlign) {
                "left", "inside" -> h0
                "center" -> (h0 + h1 - f.width) / 2
                "right", "outside" -> h1 - f.width
                else -> h0 + f.hOffset
            }
            val (v0, v1) = when (f.vRelative) {
                "page" -> 0f to setup.pageHeight
                "margin" -> setup.marginTop to setup.pageHeight - setup.marginBottom
                "topMargin" -> 0f to setup.marginTop
                "bottomMargin" -> setup.pageHeight - setup.marginBottom to setup.pageHeight
                "line" -> lineTop to lineTop + f.height
                else -> paragraphTop to paragraphTop + f.height
            }
            val y = when (f.vAlign) {
                "top", "inside" -> v0
                "center" -> (v0 + v1 - f.height) / 2
                "bottom", "outside" -> v1 - f.height
                else -> v0 + f.vOffset
            }
            val picture = f.pictureRect?.let { r -> floatArrayOf(x + r[0] * f.width, y + r[1] * f.height, r[2] * f.width, r[3] * f.height) }
            val shapesOnly = f.shapes.isNotEmpty() && f.pictureRect == null
            val item = ImageItem(
                x, y, f.width, f.height, f.data, f.description, paragraph, offset, f.crop, floating = true,
                anchorRef = floatArrayOf(left, paragraphTop, lineTop, charX), border = f.border, picture = picture,
                placeholder = !shapesOnly, hasText = f.textBoxes.isNotEmpty(),
                rotation = f.shapes.singleOrNull()?.rotation?.takeIf { shapesOnly } ?: 0f,
            )
            // Formas (DOCX-013): las de debajo de la imagen del grupo, la imagen y las de encima.
            val drawing = ArrayList<PageItem>()
            for ((k, g) in f.shapes.withIndex()) {
                if (k == f.shapesBelowPicture) drawing += item
                drawing += ShapeGeometry.place(g, x, y, f.width, f.height)
            }
            if (f.shapesBelowPicture >= f.shapes.size) drawing += item
            // Cuadros de texto del grupo o de las formas (el título de la imagen, RF-043): encima de todo.
            for (b in f.textBoxes) {
                val bx = x + b.x * f.width + b.insets[0]
                val bw = (b.width * f.width - b.insets[0] - b.insets[2]).coerceAtLeast(1f)
                val top = y + b.y * f.height + b.insets[1]
                val lines = b.paragraphs.map { p -> p to breaker.lines(p, breaker.tokens(p), bw) }
                var total = 0f
                for ((k, pl) in lines.withIndex()) {
                    if (k > 0) total += pl.first.props.spaceBefore
                    total += pl.second.sumOf { it.height.toDouble() }.toFloat() + pl.first.props.spaceAfter
                }
                val room = b.height * f.height - b.insets[1] - b.insets[3]
                var by = top + when (b.verticalAnchor) {
                    "ctr" -> ((room - total) / 2).coerceAtLeast(0f)
                    "b" -> (room - total).coerceAtLeast(0f)
                    else -> 0f
                }
                val text = ArrayList<PageItem>()
                for ((k, pl) in lines.withIndex()) {
                    val (p, ls) = pl
                    if (k > 0) by += p.props.spaceBefore
                    for (l in ls) {
                        emitLine(l, bx, by, text)
                        by += l.height
                    }
                    by += p.props.spaceAfter
                }
                // Forma girada (DOCX-013): su texto gira con ella alrededor del centro.
                if (b.rotation == 0f) drawing += text
                else {
                    val turn = Turn(x + (b.x + b.width / 2) * f.width, y + (b.y + b.height / 2) * f.height, b.rotation)
                    for (t in text) drawing += if (t is CaretLine) t.turned(turn) else TurnedItem(t, turn)
                }
            }
            when (f.wrap) {
                ImageWrap.BEHIND -> items.addAll(0, drawing)
                ImageWrap.IN_FRONT -> front += drawing
                else -> {
                    front += drawing
                    val polygon = f.wrapPolygon?.takeIf { f.wrap == ImageWrap.TIGHT }?.map { (px, py) -> x + px * f.width to y + py * f.height }
                    floats += FloatBox(
                        x - f.distLeft, y - f.distTop, x + f.width + f.distRight, y + f.height + f.distBottom, f.wrap,
                        polygon?.let { it + it.first() }, f.distLeft to f.distRight,
                    )
                }
            }
        }

        private fun emitParagraphLines(m: MParagraph, from: Int, count: Int, originX: Float, top: Float) {
            val props = m.props
            props.shading?.let { color ->
                val h = (from until from + count).sumOf { m.lines[it].height.toDouble() }.toFloat()
                val width = areaWidthAt(originX)
                items += RectItem(originX + props.indentLeft, top, width - props.indentLeft - props.indentRight, h, color)
            }
            var lineTop = top
            for (n in from until from + count) {
                emitLine(m.lines[n], originX, lineTop, items)
                lineTop += m.lines[n].height
            }
            val x1 = originX + props.indentLeft
            val x2 = originX + areaWidthAt(originX) - props.indentRight
            if (from == 0) props.borderTop?.let { b -> border(b.border, x1, top + b.border.width / 2, x2, top + b.border.width / 2, items) }
            if (from + count == m.lines.size) props.borderBottom?.let { b ->
                border(b.border, x1, lineTop - b.border.width / 2, x2, lineTop - b.border.width / 2, items)
            }
        }

        private fun areaWidthAt(originX: Float): Float = left + setup.columnWidth - originX

        // -------------------------------------------------------- Tablas

        private fun placeTable(t: MTable) {
            if (!fresh) y += pendingAfter
            pendingAfter = 0f
            val p = t.table.props
            val margins = p.cellMarginTop + p.cellMarginBottom
            // Filas de encabezado (w:tblHeader): las seguidas desde la primera se repiten en cada página.
            val headerRows = t.table.rows.takeWhile { it.header }.size
            val headerHeight = (0 until headerRows).sumOf { t.rows[it].height.toDouble() }.toFloat()
            fun repeatHeader(r: Int) {
                // Como en Word, no se repiten si no caben con al menos un poco de la fila siguiente.
                if (r < headerRows || headerRows == 0 || y + headerHeight >= bottom - EPS) return
                for (h in 0 until headerRows) {
                    val copy = ArrayList<PageItem>()
                    emitRow(t, h, left + t.offsetX, y, copy, t.rows[h].height, null)
                    // La copia no lleva cursor: se edita en la primera página, como en Word.
                    copy.filterTo(items) { it !is CaretLine && it !is CellBox }
                    y += t.rows[h].height
                }
            }
            for ((r, row) in t.rows.withIndex()) {
                if (y + row.height <= bottom + EPS || t.table.rows[r].heightExact) {
                    if (!fresh && y + row.height > bottom + EPS) {
                        nextColumn(forced = false)
                        repeatHeader(r)
                    }
                    emitRow(t, r, left + t.offsetX, y, items, row.height, null)
                    y += row.height
                    fresh = false
                    continue
                }
                // La fila no cabe: como en Word, se parte entre páginas por líneas.
                val progress = IntArray(row.cells.size)
                var firstPiece = true
                while (true) {
                    val remaining = row.cells.indices.maxOf { ci -> pieceHeight(row.cells[ci], progress[ci], firstPiece) } + margins
                    val needed = if (firstPiece) maxOf(remaining, row.height) else remaining
                    if (y + needed <= bottom + EPS) {
                        emitRow(t, r, left + t.offsetX, y, items, needed, if (firstPiece) null else progress)
                        y += needed
                        fresh = false
                        break
                    }
                    val room = bottom - y - margins
                    val take = IntArray(row.cells.size) { ci -> fitting(row.cells[ci], progress[ci], room, firstPiece) }
                    if (take.all { it == 0 }) {
                        if (!fresh) {
                            nextColumn(forced = false)
                            repeatHeader(r)
                            continue
                        }
                        // Ni una línea cabe en una página vacía: se coloca una de cada celda igualmente.
                        for (ci in take.indices) if (progress[ci] < row.cells[ci].flow.size) take[ci] = 1
                    }
                    val pieceHeight = row.cells.indices.maxOf { ci -> partHeight(row.cells[ci], progress[ci], take[ci], firstPiece) } + margins
                    emitRow(t, r, left + t.offsetX, y, items, pieceHeight, progress, take)
                    for (ci in take.indices) progress[ci] += take[ci]
                    firstPiece = false
                    nextColumn(forced = false)
                    repeatHeader(r)
                    if (row.cells.indices.all { progress[it] >= row.cells[it].flow.size }) break
                }
            }
            previous = null
        }

        /** Alto del contenido de una celda desde la línea [from]. */
        private fun pieceHeight(c: MCell, from: Int, firstPiece: Boolean): Float =
            partHeight(c, from, c.flow.size - from, firstPiece) + c.trailing

        private fun partHeight(c: MCell, from: Int, count: Int, firstPiece: Boolean): Float {
            var h = 0f
            for (k in from until (from + count).coerceAtMost(c.flow.size)) {
                val item = c.flow[k]
                h += (if (k == from && !firstPiece) 0f else item.gap) + item.height
            }
            return h
        }

        /** Cuántas líneas de la celda, desde [from], caben en [room]. */
        private fun fitting(c: MCell, from: Int, room: Float, firstPiece: Boolean): Int {
            var h = 0f
            var n = 0
            for (k in from until c.flow.size) {
                val item = c.flow[k]
                h += (if (k == from && !firstPiece) 0f else item.gap) + item.height
                if (h > room + EPS) break
                n++
            }
            return n
        }

        /**
         * Dibuja una fila. [progress] y [take] indican, si la fila se parte entre páginas,
         * desde qué línea de cada celda se dibuja y cuántas (null = la fila entera).
         */
        private fun emitRow(
            t: MTable,
            r: Int,
            tableX: Float,
            top: Float,
            out: MutableList<PageItem>,
            height: Float,
            progress: IntArray?,
            take: IntArray? = null,
        ) {
            val row = t.rows[r]
            val p = t.table.props
            val lastRow = r == t.rows.size - 1
            val whole = progress == null && take == null
            val tableKey = firstParagraphIn(t.table.rows.flatMap { it.cells }.flatMap { it.blocks })
            for ((ci, c) in row.cells.withIndex()) {
                val cx = tableX + c.x
                val first = firstParagraphIn(c.cell.blocks)
                if (first >= 0) out += CellBox(cx, top, c.width, height, tableKey, r, first, lastParagraphIn(c.cell.blocks))
                val fill = c.cell.fill ?: if (c.cell.verticalMerge == VerticalMerge.CONTINUE) restartAbove(t, r, c.gridStart)?.cell?.fill else null
                fill?.let { out += RectItem(cx, top, c.width, height, it) }
                // Contenido.
                val from = progress?.get(ci) ?: 0
                val count = take?.get(ci) ?: (c.flow.size - from)
                if (count > 0) {
                    val firstPiece = from == 0
                    var dy = 0f
                    if (whole) {
                        val boxHeight = if (c.cell.verticalMerge == VerticalMerge.RESTART) c.spanHeight else height
                        val free = boxHeight - p.cellMarginTop - p.cellMarginBottom - c.contentHeight
                        dy = when (c.cell.verticalAlign) {
                            VerticalAlign.CENTER -> maxOf(0f, free / 2)
                            VerticalAlign.BOTTOM -> maxOf(0f, free)
                            VerticalAlign.TOP -> 0f
                        }
                    }
                    var yy = top + p.cellMarginTop + dy
                    for (k in from until (from + count).coerceAtMost(c.flow.size)) {
                        val item = c.flow[k]
                        yy += if (k == from && !firstPiece) 0f else item.gap
                        item.draw(cx + p.cellMarginLeft, yy, out)
                        yy += item.height
                    }
                }
                // Bordes.
                val b = c.cell.borders
                val tb = p.borders
                val continuesUp = c.cell.verticalMerge == VerticalMerge.CONTINUE
                val continuesDown = (c.cell.verticalMerge != VerticalMerge.NONE) && continuesBelow(t.rows, r, c.gridStart)
                val topBorder = if (continuesUp) null else b.top ?: if (r == 0) tb.top else tb.insideH
                val bottomBorder = if (continuesDown) null else b.bottom ?: if (lastRow) tb.bottom else tb.insideH
                val leftBorder = b.left ?: if (ci == 0) tb.left else tb.insideV
                val rightBorder = b.right ?: if (ci == row.cells.size - 1) tb.right else tb.insideV
                // Una fila partida lleva borde arriba y abajo en cada página, como en Word.
                border(topBorder ?: if (!whole && progress != null && progress.any { it > 0 }) tb.insideH ?: tb.top else null, cx, top, cx + c.width, top, out)
                border(bottomBorder ?: if (!whole && take != null) tb.insideH ?: tb.bottom else null, cx, top + height, cx + c.width, top + height, out)
                border(leftBorder, cx, top, cx, top + height, out)
                border(rightBorder, cx + c.width, top, cx + c.width, top + height, out)
            }
        }

        private fun firstParagraphIn(blocks: List<Block>): Int {
            for (b in blocks) {
                val k = when (b) {
                    is Paragraph -> b.source?.index ?: -1
                    is Table -> firstParagraphIn(b.rows.flatMap { it.cells }.flatMap { it.blocks })
                    else -> -1
                }
                if (k >= 0) return k
            }
            return -1
        }

        private fun lastParagraphIn(blocks: List<Block>): Int {
            for (b in blocks.asReversed()) {
                val k = when (b) {
                    is Paragraph -> b.source?.index ?: -1
                    is Table -> lastParagraphIn(b.rows.flatMap { it.cells }.flatMap { it.blocks })
                    else -> -1
                }
                if (k >= 0) return k
            }
            return -1
        }

        private fun restartAbove(t: MTable, r: Int, gridStart: Int): MCell? {
            for (k in r - 1 downTo 0) {
                val c = t.rows[k].cells.firstOrNull { it.gridStart == gridStart } ?: return null
                if (c.cell.verticalMerge == VerticalMerge.RESTART) return c
            }
            return null
        }

        private fun border(b: Border?, x1: Float, y1: Float, x2: Float, y2: Float, out: MutableList<PageItem>) {
            if (b == null || b.none) return
            val style = when (b.pattern) {
                BorderPattern.DOTTED -> LineStyle.DOTTED
                BorderPattern.DASHED -> LineStyle.DASHED
                BorderPattern.SOLID -> LineStyle.SOLID
            }
            if (b.double) {
                val d = b.width * 1.5f
                val horizontal = y1 == y2
                out += LineItem(x1, y1 - if (horizontal) d / 2 else 0f, x2, y2 - if (horizontal) d / 2 else 0f, b.width, b.color)
                out += LineItem(
                    x1 + if (horizontal) 0f else d,
                    y1 + if (horizontal) d / 2 else 0f,
                    x2 + if (horizontal) 0f else d,
                    y2 + if (horizontal) d / 2 else 0f,
                    b.width,
                    b.color,
                )
            } else {
                out += LineItem(x1, y1, x2, y2, b.width, b.color, style)
            }
        }
    }

    // ------------------------------------------------------------ Líneas → elementos de página

    private fun emitLine(line: LineBox, originX: Float, top: Float, out: MutableList<PageItem>) {
        val baseline = top + line.baseline
        val backgrounds = ArrayList<PageItem>()
        val texts = ArrayList<PageItem>()
        val decorations = ArrayList<PageItem>()

        var lastContent = line.items.size - 1
        while (lastContent >= 0 && line.items[lastContent].token.kind == TokenKind.SPACE) lastContent--

        for ((k, pl) in line.items.withIndex()) {
            val t = pl.token
            val s = t.style
            val x = originX + pl.x
            val visible = k <= lastContent
            if (visible && (t.kind == TokenKind.TEXT || t.kind == TokenKind.SPACE || t.kind == TokenKind.TAB)) {
                val bg = s.props.highlight ?: s.props.shading
                if (bg != null) backgrounds += RectItem(x, baseline - s.face.ascentPt(s.size) - s.raise, pl.width, s.face.lineHeightPt(s.size), bg)
            }
            when (t.kind) {
                TokenKind.TEXT -> if (t.text.isNotEmpty()) texts += TextItem(x, baseline - s.raise, t.text, s.face, s.size, s.color, pl.width, s.props.charSpacing)
                TokenKind.TAB -> if (pl.leader != TabLeader.NONE) leader(pl, s, x, baseline, texts)
                TokenKind.IMAGE -> t.image?.let { img ->
                    val iy = baseline - s.raise - img.height
                    for (g in img.shapes) texts += ShapeGeometry.place(g, x, iy, img.width, img.height)
                    texts += ImageItem(x, iy, img.width, img.height, img.data, img.description, line.paragraph, t.srcStart, img.crop, border = img.border, placeholder = img.shapes.isEmpty() || img.data != null)
                }
                TokenKind.EQUATION -> t.math?.let { box ->
                    for (item in box.items) texts += shiftItem(item, x, baseline)
                    if (line.paragraph >= 0) texts += EquationBox(x, baseline - box.ascent, box.width, box.ascent + box.descent, line.paragraph, t.srcStart, baseline, s.size, t.equation?.display == true)
                }
                else -> {}
            }
        }

        // Subrayado y tachado por tramos seguidos con el mismo formato.
        var k = 0
        while (k <= lastContent) {
            val pl = line.items[k]
            val s = pl.token.style
            val props = s.props
            val decorated = props.underline != Underline.NONE || props.strike || props.doubleStrike
            if (!decorated || pl.token.kind !in DECORATED_KINDS) {
                k++
                continue
            }
            var end = k
            while (end + 1 <= lastContent && line.items[end + 1].token.style == s && line.items[end + 1].token.kind in DECORATED_KINDS) end++
            if (props.underline == Underline.WORDS) {
                for (n in k..end) if (line.items[n].token.kind == TokenKind.TEXT) underline(line.items[n], originX, baseline, s, decorations)
            } else if (props.underline != Underline.NONE) {
                val span = Placed(pl.token, pl.x, line.items[end].let { it.x + it.width } - pl.x)
                underline(span, originX, baseline, s, decorations)
            }
            if (props.strike || props.doubleStrike) {
                val x1 = originX + pl.x
                val x2 = originX + line.items[end].let { it.x + it.width }
                val font = s.face.font
                val yStrike = baseline - s.raise - font.strikeoutPosition * s.size / font.unitsPerEm
                val thick = maxOf(0.4f, font.strikeoutSize * s.size / font.unitsPerEm)
                if (props.doubleStrike) {
                    decorations += LineItem(x1, yStrike - thick, x2, yStrike - thick, thick, s.color)
                    decorations += LineItem(x1, yStrike + thick, x2, yStrike + thick, thick, s.color)
                } else {
                    decorations += LineItem(x1, yStrike, x2, yStrike, thick, s.color)
                }
            }
            k = end + 1
        }
        out += backgrounds
        out += texts
        out += decorations
        if (line.paragraph >= 0) out += caretLine(line, originX, top)
    }

    private fun shiftItem(item: PageItem, dx: Float, dy: Float): PageItem = when (item) {
        is TextItem -> TextItem(item.x + dx, item.baseline + dy, item.text, item.face, item.sizePt, item.color, item.width, item.letterSpacing, item.scaleY)
        is LineItem -> LineItem(item.x1 + dx, item.y1 + dy, item.x2 + dx, item.y2 + dy, item.thickness, item.color, item.style)
        is RectItem -> RectItem(item.x + dx, item.y + dy, item.width, item.height, item.color)
        is ShapeItem -> item.shifted(dx, dy)
        is TurnedItem -> TurnedItem(shiftItem(item.item, dx, dy), Turn(item.turn.cx + dx, item.turn.cy + dy, item.turn.degrees))
        else -> item
    }

    /** Dónde va el cursor en cada posición de la línea (Fase 3: RF-005). */
    private fun caretLine(line: LineBox, originX: Float, top: Float): CaretLine {
        val offsets = ArrayList<Int>()
        val xs = ArrayList<Float>()
        for (pl in line.items) {
            val t = pl.token
            if (t.srcStart < 0) continue
            val x = originX + pl.x
            when (t.kind) {
                TokenKind.TEXT, TokenKind.SPACE -> {
                    val adv = t.adv ?: continue
                    // Los espacios justificados son más anchos: se reparte en proporción.
                    val scale = if (t.width > 0f) pl.width / t.width else 1f
                    for (k in adv.indices) {
                        offsets += t.srcStart + k
                        xs += x + adv[k] * scale
                    }
                }
                TokenKind.TAB, TokenKind.IMAGE, TokenKind.ANCHOR, TokenKind.EQUATION -> {
                    offsets += t.srcStart
                    xs += x
                    offsets += t.srcStart + 1
                    xs += x + pl.width
                }
                TokenKind.LINE_BREAK, TokenKind.PAGE_BREAK, TokenKind.COLUMN_BREAK -> {
                    offsets += t.srcStart
                    xs += x
                }
            }
        }
        if (offsets.isEmpty() || offsets.first() > line.srcFrom) {
            xs.add(0, if (xs.isEmpty()) originX + line.emptyX else xs.first())
            offsets.add(0, line.srcFrom)
        }
        if (line.end == LineEnd.PARAGRAPH_END && offsets.last() < line.srcTo) {
            offsets += line.srcTo
            xs += xs.last()
        }
        return CaretLine(
            paragraph = line.paragraph,
            start = line.srcFrom,
            end = line.srcTo,
            lastOfParagraph = line.end == LineEnd.PARAGRAPH_END,
            top = top,
            height = line.height,
            baseline = top + line.baseline,
            ascent = line.ascent,
            descent = line.descent,
            offsets = offsets.toIntArray(),
            xs = xs.toFloatArray(),
            endsWithObject = line.end != LineEnd.PARAGRAPH_END && line.items.lastOrNull { it.token.srcStart >= 0 }?.token?.kind.let {
                it == TokenKind.EQUATION || it == TokenKind.IMAGE
            } && offsets.lastOrNull() == line.srcTo,
        )
    }

    private fun underline(span: Placed, originX: Float, baseline: Float, s: TextStyle, out: MutableList<PageItem>) {
        val font = s.face.font
        val props = s.props
        // Word coloca el subrayado según el tamaño de la fuente del texto (sin reducir en superíndice).
        val size = props.sizePt
        val yLine = baseline - font.underlinePosition * size / font.unitsPerEm
        var thick = maxOf(0.4f, font.underlineThickness * size / font.unitsPerEm)
        val color = props.underlineColor ?: s.color
        val x1 = originX + span.x
        val x2 = x1 + span.width
        when (props.underline) {
            Underline.DOUBLE -> {
                out += LineItem(x1, yLine, x2, yLine, thick, color)
                out += LineItem(x1, yLine + thick * 2, x2, yLine + thick * 2, thick, color)
            }
            Underline.THICK -> {
                thick *= 2
                out += LineItem(x1, yLine, x2, yLine, thick, color)
            }
            Underline.DOTTED -> out += LineItem(x1, yLine, x2, yLine, thick, color, LineStyle.DOTTED)
            Underline.DASHED -> out += LineItem(x1, yLine, x2, yLine, thick, color, LineStyle.DASHED)
            Underline.WAVY -> out += LineItem(x1, yLine + thick, x2, yLine + thick, thick, color, LineStyle.WAVY)
            else -> out += LineItem(x1, yLine, x2, yLine, thick, color)
        }
    }

    /** Relleno de tabulación (puntos, guiones…), alineado a la derecha para acabar junto al texto. */
    private fun leader(pl: Placed, s: TextStyle, x: Float, baseline: Float, out: MutableList<PageItem>) {
        val ch = when (pl.leader) {
            TabLeader.DOT -> '.'
            TabLeader.HYPHEN -> '-'
            TabLeader.UNDERSCORE -> '_'
            TabLeader.MIDDLE_DOT -> '·'
            TabLeader.NONE -> return
        }
        val w = s.face.font.advancePt(ch.code, s.size)
        if (w <= 0f) return
        val count = ((pl.width - w * 0.5f) / w).toInt()
        if (count <= 0) return
        val text = ch.toString().repeat(count)
        out += TextItem(x + pl.width - count * w, baseline - s.raise, text, s.face, s.size, s.color, count * w)
    }

    private companion object {
        /** Alto de la línea de la raya que separa las notas al pie del texto (un párrafo de 11 pt sencillo, como Word). */
        const val NOTE_SEPARATOR = 13.4f

        /** Largo de la raya de separación de las notas al pie: 2 pulgadas, como Word. */
        const val NOTE_SEPARATOR_WIDTH = 144f
        val DECORATED_KINDS = setOf(TokenKind.TEXT, TokenKind.SPACE, TokenKind.TAB)
    }
}
