package com.procesadortexto.shared.layout

import com.procesadortexto.shared.fonts.FontFace

/**
 * Resultado de la maquetación: páginas con elementos ya colocados, en puntos desde la
 * esquina superior izquierda de la página (DT-003).
 *
 * Es una lista de primitivas sencillas (texto, rectángulo, línea, imagen) para que la
 * pantalla y el futuro PDF (RF-026) dibujen exactamente lo mismo (RF-014).
 */
class PageLayout(
    val width: Float,
    val height: Float,
    val items: List<PageItem>,
    /** Márgenes izquierdo y derecho del texto, para las etiquetas de "Mostrar todo" (RF-031). */
    val contentLeft: Float = 0f,
    val contentRight: Float = width,
    /** Encabezado y pie de esta página (RF-033). */
    val stories: List<StoryArea> = emptyList(),
    /** Número de su sección (en orden, la última es la del cuerpo) y tipo de encabezado que le toca: default, first o even. */
    val section: Int = 0,
    val storyKind: String = "default",
    /** Zona del cuerpo: entre el encabezado y el pie. */
    val bodyTop: Float = 0f,
    val bodyBottom: Float = height,
    /** Notas al pie de la página (RF-038), con la raya de separación, o null. */
    val notes: StoryArea? = null,
    /** Notas al final que caen en esta página (RF-038), con la raya de separación, o null. */
    val endnotes: StoryArea? = null,
) {
    /** Líneas de texto de la página, para colocar el cursor y la selección (Fase 3). */
    val lines: List<CaretLine> by lazy { items.filterIsInstance<CaretLine>() }

    /** Lo que se dibuja o imprime: encabezado y pie (detrás), el cuerpo y las notas al pie. */
    val drawItems: List<PageItem> by lazy { stories.flatMap { it.drawItems } + items + (notes?.drawItems ?: emptyList()) + (endnotes?.drawItems ?: emptyList()) }

    /** La misma página con otros encabezados y pies. */
    fun withStories(areas: List<StoryArea>) = PageLayout(width, height, items, contentLeft, contentRight, areas, section, storyKind, bodyTop, bodyBottom, notes, endnotes)
}

/**
 * Encabezado o pie colocado en una página (RF-033). [items] trae también las líneas del cursor
 * de sus párrafos (que se cuentan dentro de su parte, no en el cuerpo) para editarlo en su sitio.
 */
class StoryArea(
    val partName: String,
    val header: Boolean,
    val top: Float,
    val bottom: Float,
    val items: List<PageItem>,
) {
    val drawItems: List<PageItem> by lazy { items.filter { it is TextItem || it is LineItem || it is RectItem || it is ImageItem || it is ShapeItem || it is TurnedItem } }
    val lines: List<CaretLine> by lazy { items.filterIsInstance<CaretLine>() }
}

sealed interface PageItem

/** Giro de [degrees] grados, en sentido horario, alrededor de ([cx], [cy]) (en puntos de la página). */
class Turn(val cx: Float, val cy: Float, val degrees: Float) {
    private val cos = kotlin.math.cos(degrees * kotlin.math.PI / 180).toFloat()
    private val sin = kotlin.math.sin(degrees * kotlin.math.PI / 180).toFloat()

    /** Dónde queda en la página el punto ([x], [y]) sin girar. */
    fun apply(x: Float, y: Float): Pair<Float, Float> =
        cx + (x - cx) * cos - (y - cy) * sin to cy + (x - cx) * sin + (y - cy) * cos

    /** El punto sin girar que se ve en ([x], [y]). */
    fun undo(x: Float, y: Float): Pair<Float, Float> =
        cx + (x - cx) * cos + (y - cy) * sin to cy - (x - cx) * sin + (y - cy) * cos
}

/** Texto de una forma girada (DOCX-013): [item], colocado sin girar, se dibuja con [turn] en pantalla y en el PDF. */
class TurnedItem(val item: PageItem, val turn: Turn) : PageItem

/**
 * Hueco de una celda de tabla en la página (no se dibuja): para seleccionar la tabla, filas,
 * columnas y celdas con el ratón o el dedo (RF-011). [table] es el primer párrafo de la tabla
 * y sirve para reconocerla; [firstParagraph] y [lastParagraph], los de la celda.
 */
class CellBox(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val table: Int,
    val row: Int,
    val firstParagraph: Int,
    val lastParagraph: Int,
) : PageItem

/** Un trozo de texto con un único formato, colocado en su línea base. */
class TextItem(
    val x: Float,
    val baseline: Float,
    val text: String,
    val face: FontFace,
    val sizePt: Float,
    val color: Long,
    /** Ancho calculado con las medidas de la fuente; el texto debe ocupar esto al dibujarse. */
    val width: Float,
    /** Espaciado adicional entre caracteres, en puntos. */
    val letterSpacing: Float = 0f,
    /** Estiramiento vertical desde la línea base (paréntesis y raíces grandes de las ecuaciones, RF-019). */
    val scaleY: Float = 1f,
) : PageItem

/**
 * Hueco de una ecuación en la página (no se dibuja: sus partes son TextItem y LineItem):
 * para seleccionarla y abrir el editor de ecuaciones con un doble clic (RF-019).
 */
class EquationBox(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val paragraph: Int,
    val offset: Int,
    /** Línea base, tamaño y forma con que se dibujó (para colocar el cursor dentro al editarla, RF-019). */
    val baseline: Float = y + height,
    val sizePt: Float = 11f,
    val display: Boolean = false,
) : PageItem

/** Rectángulo relleno: resaltado, sombreado de texto, de párrafo o de celda. */
class RectItem(val x: Float, val y: Float, val width: Float, val height: Float, val color: Long) : PageItem

enum class LineStyle { SOLID, DOTTED, DASHED, WAVY }

/** Línea: subrayado, tachado o borde de tabla. */
class LineItem(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val thickness: Float,
    val color: Long,
    val style: LineStyle = LineStyle.SOLID,
) : PageItem

/**
 * Imagen en línea (DOCX-006). Si [data] es null o no se puede decodificar, se dibuja un marco.
 * [paragraph] y [offset] dicen dónde está en el texto, para seleccionarla con un clic (RF-012).
 */
class ImageItem(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val data: ByteArray?,
    val description: String,
    val paragraph: Int = -1,
    val offset: Int = -1,
    /** Recorte (RF-027): parte de la imagen original que no se ve. */
    val crop: com.procesadortexto.shared.model.ImageCrop? = null,
    /** Imagen flotante (wp:anchor): se puede mover arrastrándola. */
    val floating: Boolean = false,
    /**
     * Referencias con las que se colocó la imagen flotante (para moverla sin que cambie de sitio al
     * guardar): izquierda de su columna, principio del párrafo, de la línea y x del carácter ancla.
     */
    val anchorRef: FloatArray? = null,
    /** Contorno de la imagen (a:ln), dibujado centrado en su borde como en Word. */
    val border: com.procesadortexto.shared.model.ImageBorder? = null,
    /** Grupo (imagen con título, RF-043): dónde se dibuja la imagen (x, y, ancho, alto); el resto es el grupo. */
    val picture: FloatArray? = null,
    /**
     * Sin imagen que dibujar, un marco gris la sustituye; false en los dibujos que son solo formas
     * (DOCX-013), que se dibujan aparte como [ShapeItem].
     */
    val placeholder: Boolean = true,
    /** Lleva cuadros de texto: un clic sobre su texto pone el cursor en vez de seleccionar el dibujo. */
    val hasText: Boolean = false,
    /** Giro de la forma alrededor de su centro (DOCX-013), en grados: su marco y sus tiradores giran con ella. */
    val rotation: Float = 0f,
) : PageItem {
    /** Lo que se dibuja: la imagen en su sitio dentro del grupo, o la propia imagen. */
    val drawn: ImageItem get() = picture?.let { r -> ImageItem(r[0], r[1], r[2], r[3], data, description, paragraph, offset, crop, floating, anchorRef, border) } ?: this

    /** Giro del marco, o null si no está girado. */
    val turn: Turn? get() = if (rotation == 0f) null else Turn(x + width / 2, y + height / 2, rotation)

    /** Hay algo que dibujar de la propia imagen (bits o el marco gris). */
    val drawsPicture: Boolean get() = data != null || placeholder
}

/**
 * Geometría de una línea para el cursor y la selección (RF-005); no se dibuja ni se imprime.
 * [offsets] son posiciones del texto del párrafo en orden creciente y [xs] la x de cada una.
 */
class CaretLine(
    val paragraph: Int,
    val start: Int,
    val end: Int,
    /** Última línea del párrafo: incluye la posición final (antes de la marca ¶). */
    val lastOfParagraph: Boolean,
    val top: Float,
    val height: Float,
    val baseline: Float,
    val ascent: Float,
    val descent: Float,
    val offsets: IntArray,
    val xs: FloatArray,
    /**
     * La línea sigue en la siguiente y acaba en una ecuación o imagen sin espacio detrás: la posición
     * de después se queda en esta línea, a la derecha del objeto (como Word, RF-019).
     */
    val endsWithObject: Boolean = false,
    /** Línea del texto de una forma girada: sus medidas son sin girar y se ve con este giro (DOCX-013). */
    val turn: Turn? = null,
) : PageItem {
    /** La misma línea vista con el giro [t]. */
    fun turned(t: Turn) = CaretLine(paragraph, start, end, lastOfParagraph, top, height, baseline, ascent, descent, offsets, xs, endsWithObject, t)

    /** El punto ([x], [y]) de la página en las medidas de la línea (sin girar). */
    fun local(x: Float, y: Float): Pair<Float, Float> = turn?.undo(x, y) ?: (x to y)

    /** La línea contiene la posición [offset]: [start, end), o también end si es la última del párrafo o acaba en un objeto. */
    fun contains(offset: Int): Boolean = offset >= start && (offset < end || ((lastOfParagraph || endsWithObject) && offset == end) || (start == end && offset == start))

    /** x del cursor en [offset] (la más cercana si no está en la tabla). */
    fun xOf(offset: Int): Float {
        var best = 0
        for (i in offsets.indices) {
            if (offsets[i] <= offset) best = i else break
        }
        return xs[best]
    }

    /** Posición más cercana a la x dada. */
    fun offsetAt(x: Float): Int {
        var best = 0
        var bestDist = Float.MAX_VALUE
        for (i in offsets.indices) {
            val d = kotlin.math.abs(xs[i] - x)
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        var o = offsets[best]
        // En una línea partida, el final pertenece a la línea siguiente.
        if (!lastOfParagraph && o >= end && end > start) o = end - 1
        return o
    }

    val left: Float get() = xs.minOrNull() ?: 0f
    val right: Float get() = xs.maxOrNull() ?: 0f
}
