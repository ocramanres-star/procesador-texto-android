package com.procesadortexto.shared.model

import com.procesadortexto.shared.fonts.FontGenericFamily

/**
 * Modelo de solo lectura del contenido de un .docx, ya con los estilos resueltos,
 * listo para maquetar (Fase 2: DOCX-002, DOCX-003, DOCX-007).
 *
 * Todas las medidas están en puntos (1 pt = 1/72 pulgada = 20 twips). El árbol XML
 * original sigue en [com.procesadortexto.shared.docx.DocxDocument] y es lo que se
 * guarda; este modelo solo sirve para dibujar.
 */
class DocumentModel(
    val blocks: List<Block>,
    /** Configuración de la última sección (w:body/w:sectPr). */
    val finalSection: SectionSetup,
    /** Avisos para el usuario sobre lo que todavía no se dibuja. */
    val notices: List<String> = emptyList(),
    /** Distancia entre tabulaciones por omisión (w:defaultTabStop de settings.xml). */
    val defaultTabStop: Float = 36f,
    /** Clase genérica (serif, sans, mono) de cada fuente según fontTable.xml, en minúsculas. */
    val fontGenerics: Map<String, FontGenericFamily> = emptyMap(),
    /** Versión de Word con la que se maqueta (w:compatSetting compatibilityMode): 15 = Word 2013 o posterior. */
    val compatibilityMode: Int = 15,
    /** Encabezados y pies distintos en páginas pares e impares (w:evenAndOddHeaders de settings.xml, RF-033). */
    val evenAndOddHeaders: Boolean = false,
    /** Notas al pie (RF-038), o null si el documento no tiene. */
    val footnotes: NotesStory? = null,
    /** Notas al final (RF-038), o null si el documento no tiene. */
    val endnotes: NotesStory? = null,
)

/** Notas al pie (footnotes.xml) o al final (endnotes.xml), RF-038: el contenido de cada una por su w:id, en el orden de la parte. */
class NotesStory(val partName: String, val notes: Map<String, List<Block>>) {
    /** Todos los bloques, en el orden de la parte (para editarlas como un solo texto). */
    val blocks: List<Block> by lazy { notes.values.flatten() }
}

/** Encabezado o pie de página (w:hdr / w:ftr, RF-033): su parte del paquete y su contenido. */
class HeaderFooter(val partName: String, val blocks: List<Block>)

/** Encabezados (o pies) de una sección por tipo de página: general, primera y par. */
data class HeaderFooterSet(
    val default: HeaderFooter? = null,
    val first: HeaderFooter? = null,
    val even: HeaderFooter? = null,
)

/** Formato de página de una sección (w:sectPr, DOCX-007). */
data class SectionSetup(
    val pageWidth: Float = 612f, // Carta: 8,5 × 11 pulgadas (valor por omisión de Word sin pgSz)
    val pageHeight: Float = 792f,
    val marginTop: Float = 72f,
    val marginBottom: Float = 72f,
    val marginLeft: Float = 72f,
    val marginRight: Float = 72f,
    val headerDistance: Float = 36f,
    val footerDistance: Float = 36f,
    val gutter: Float = 0f,
    /** Cómo empieza la sección: en página nueva, a continuación, en página par o impar. */
    val start: SectionStart = SectionStart.NEXT_PAGE,
    val columns: Int = 1,
    /** Separación entre columnas (w:cols w:space), en puntos. */
    val columnSpace: Float = 36f,
    /** Encabezados y pies de la sección, ya con los heredados de la anterior (RF-033). */
    val headers: HeaderFooterSet = HeaderFooterSet(),
    val footers: HeaderFooterSet = HeaderFooterSet(),
    /** Primera página diferente (w:titlePg). */
    val titlePage: Boolean = false,
    /** Número de la primera página de la sección (w:pgNumType w:start), o null si sigue la numeración. */
    val pageNumberStart: Int? = null,
    /** Formato del número de página (w:pgNumType w:fmt): decimal, lowerRoman, upperLetter… */
    val pageNumberFormat: String = "decimal",
) {
    val contentWidth: Float get() = pageWidth - marginLeft - marginRight - gutter

    /** Ancho de cada columna (todas iguales, como "Dos" y "Tres" de Word). */
    val columnWidth: Float get() = if (columns <= 1) contentWidth else (contentWidth - (columns - 1) * columnSpace) / columns
}

enum class SectionStart { NEXT_PAGE, CONTINUOUS, EVEN_PAGE, ODD_PAGE, NEXT_COLUMN }

sealed interface Block

class Paragraph(
    val props: ParagraphProps,
    val inlines: List<Inline>,
    /** Formato de la marca de párrafo (¶): da el alto de un párrafo vacío. */
    val markProps: RunProps,
    /** Número o viñeta de lista ya calculado (DOCX-004), o null. */
    val listLabel: ListLabel? = null,
    /** Si el párrafo cierra una sección, su configuración (w:pPr/w:sectPr). */
    val sectionEnd: SectionSetup? = null,
    /** De qué w:p sale y qué texto tiene, para editarlo (Fase 3). */
    val source: ParagraphSource? = null,
) : Block

class Table(
    val rows: List<TableRow>,
    /** Anchos de las columnas de la rejilla (w:tblGrid), en puntos. */
    val gridColumns: List<Float>,
    val props: TableProps,
) : Block

class TableProps(
    val indent: Float = 0f,
    val alignment: Alignment = Alignment.LEFT,
    val borders: BorderSet = BorderSet(),
    val cellMarginLeft: Float = 5.4f,
    val cellMarginRight: Float = 5.4f,
    val cellMarginTop: Float = 0f,
    val cellMarginBottom: Float = 0f,
)

class TableRow(
    val cells: List<TableCell>,
    val height: Float = 0f,
    val heightExact: Boolean = false,
    /** Fila de encabezado que se repite al principio de cada página (w:tblHeader, RF-011). */
    val header: Boolean = false,
)

class TableCell(
    val blocks: List<Block>,
    val gridSpan: Int = 1,
    /** Fusión vertical: RESTART empieza una celda combinada, CONTINUE es la parte de abajo. */
    val verticalMerge: VerticalMerge = VerticalMerge.NONE,
    val borders: BorderSet = BorderSet(),
    val fill: Long? = null,
    val verticalAlign: VerticalAlign = VerticalAlign.TOP,
)

enum class VerticalMerge { NONE, RESTART, CONTINUE }
enum class VerticalAlign { TOP, CENTER, BOTTOM }

class Border(
    val width: Float,
    val color: Long,
    val double: Boolean = false,
    val pattern: BorderPattern = BorderPattern.SOLID,
    /** Borde quitado expresamente (w:val="nil"/"none"): no se dibuja ni se hereda el de la tabla. */
    val none: Boolean = false,
) {
    companion object {
        val NONE = Border(0f, 0L, none = true)
    }
}

enum class BorderPattern { SOLID, DOTTED, DASHED }

data class BorderSet(
    val top: Border? = null,
    val bottom: Border? = null,
    val left: Border? = null,
    val right: Border? = null,
    val insideH: Border? = null,
    val insideV: Border? = null,
)

class ListLabel(val text: String, val props: RunProps, val suffix: ListSuffix)

enum class ListSuffix { TAB, SPACE, NOTHING }

sealed interface Inline

class TextRun(
    val text: String,
    val props: RunProps,
    /** Campo de número de página de un encabezado o pie: el texto cambia en cada página (RF-033). */
    val pageField: PageField? = null,
    /** Ocupa una sola posición del texto aunque tenga varias cifras (número de nota al pie, RF-038). */
    val single: Boolean = false,
) : Inline

/** Campos cuyo resultado depende de la página en la que se dibujan (RF-033). */
enum class PageField { PAGE, NUMPAGES, SECTIONPAGES }
class TabChar(val props: RunProps) : Inline
class LineBreak(val props: RunProps) : Inline
class PageBreak(val props: RunProps) : Inline
class ColumnBreak(val props: RunProps) : Inline

/** Ecuación (m:oMath, DOCX-014): se dibuja con el motor de ecuaciones y se edita entera (RF-019). */
class EquationInline(val equation: com.procesadortexto.shared.math.MathEquation, val props: RunProps) : Inline

/** Imagen en línea con el texto (wp:inline, DOCX-006). [data] son los bytes PNG/JPEG/GIF, si se pueden leer. */
class InlineImage(
    val width: Float,
    val height: Float,
    val data: ByteArray?,
    val props: RunProps,
    val description: String = "",
    /** Recorte (a:srcRect), o null si no está recortada (RF-027). */
    val crop: ImageCrop? = null,
    /** Contorno de la imagen (a:ln de pic:spPr), o null si no tiene. */
    val border: ImageBorder? = null,
    /** Formas de dibujo (wps:wsp) del dibujo en línea, en fracciones de su marco (DOCX-013). */
    val shapes: List<ShapeGeom> = emptyList(),
) : Inline

/**
 * Contorno (borde) de una imagen, como "Contorno de imagen" de Word (a:ln): grosor en puntos,
 * color ARGB, trazo (a:prstDash: solid, sysDot, dash, dashDot, lgDash…) y línea compuesta (a:ln cmpd: sng, dbl…).
 */
data class ImageBorder(val width: Float, val color: Long, val dash: String = "solid", val compound: String = "sng")

/** Recorte de una imagen: fracción (0..1) que se quita de cada lado de la imagen original. */
data class ImageCrop(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val isEmpty: Boolean get() = left == 0f && top == 0f && right == 0f && bottom == 0f
}

/** Ajuste del texto alrededor de una imagen (RF-027), como el botón "Ajustar texto" de Word. */
enum class ImageWrap { INLINE, SQUARE, TIGHT, TOP_AND_BOTTOM, BEHIND, IN_FRONT }

/**
 * Imagen flotante (wp:anchor, DOCX-006): no ocupa sitio en la línea; se coloca respecto a
 * [hRelative]/[vRelative] ("column", "margin", "page", "paragraph"…) con un desplazamiento o una
 * alineación, y el texto la rodea según [wrap]. Las distancias al texto en puntos.
 */
class FloatingImage(
    val width: Float,
    val height: Float,
    val data: ByteArray?,
    val props: RunProps,
    val description: String,
    val crop: ImageCrop?,
    val wrap: ImageWrap,
    val hRelative: String,
    val hAlign: String?,
    val hOffset: Float,
    val vRelative: String,
    val vAlign: String?,
    val vOffset: Float,
    val distTop: Float,
    val distBottom: Float,
    val distLeft: Float,
    val distRight: Float,
    /** Contorno para "Estrecho" (wp:wrapPolygon), en fracciones (0..1) del tamaño de la imagen. */
    val wrapPolygon: List<Pair<Float, Float>>? = null,
    val border: ImageBorder? = null,
    /**
     * Grupo de Word (wpg:wgp) con la imagen y cuadros de texto, p. ej. una imagen con su título
     * (RF-043): dónde va la imagen dentro del grupo, en fracciones (x, y, ancho, alto) de su tamaño.
     */
    val pictureRect: FloatArray? = null,
    /** Cuadros de texto del grupo (wps:txbx), que se mueven con la imagen. */
    val textBoxes: List<FloatTextBox> = emptyList(),
    /** Formas de dibujo (wps:wsp) del dibujo o del grupo, en orden de dibujo (DOCX-013). */
    val shapes: List<ShapeGeom> = emptyList(),
    /** Cuántas de [shapes] van debajo de la imagen del grupo (las demás se dibujan encima). */
    val shapesBelowPicture: Int = shapes.size,
) : Inline

/**
 * Cuadro de texto de un grupo flotante: posición y tamaño en fracciones del grupo, márgenes
 * interiores en puntos (izquierda, arriba, derecha, abajo) y sus párrafos (solo para dibujar).
 */
class FloatTextBox(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val insets: FloatArray,
    val paragraphs: List<Paragraph>,
    /** Alineación vertical del texto en el cuadro (a:bodyPr anchor): "t", "ctr" o "b". */
    val verticalAnchor: String = "t",
    /** Giro del texto en grados, en sentido horario: gira con su forma, alrededor del centro del cuadro (DOCX-013). */
    val rotation: Float = 0f,
)

/**
 * Forma de dibujo de Word (DrawingML wps:wsp, DOCX-013). Es el modelo que se dibuja y el que se
 * podrá editar o crear: geometría predefinida ([preset], p. ej. "rect", "ellipse", "rightArrow",
 * con sus ajustes [adjust] de a:avLst en las unidades de Word) o libre ([custom]); posición y
 * tamaño en fracciones (0..1) del marco del dibujo; giro en grados y volteos; relleno ARGB (null =
 * sin relleno) y contorno (null = sin contorno). El XML original se conserva tal cual (DOCX-001).
 */
class ShapeGeom(
    val preset: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val rotation: Float = 0f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val fill: Long? = null,
    val line: ShapeLine? = null,
    val adjust: Map<String, Float> = emptyMap(),
    val custom: List<ShapePath>? = null,
)

/**
 * Contorno de una forma (a:ln): grosor en puntos, color ARGB, trazo (a:prstDash) y puntas de
 * flecha al principio ([head], a:headEnd) y al final ([tail], a:tailEnd): "triangle", "stealth",
 * "arrow", "oval", "diamond" o null; tamaño "sm", "med" o "lg".
 */
data class ShapeLine(
    val width: Float,
    val color: Long,
    val dash: String = "solid",
    val head: String? = null,
    val headWidth: String = "med",
    val headLength: String = "med",
    val tail: String? = null,
    val tailWidth: String = "med",
    val tailLength: String = "med",
)

/**
 * Trazado de una forma libre (a:custGeom/a:path): [w] y [h] son el sistema de coordenadas del
 * trazado; [commands] en ese sistema; [filled] y [stroked] según los atributos fill y stroke.
 */
class ShapePath(val w: Float, val h: Float, val commands: List<PathCommand>, val filled: Boolean = true, val stroked: Boolean = true)

/** Orden de un trazado: mover, línea, curva (cúbica), arco (a:arcTo, ángulos en grados) o cerrar. */
sealed interface PathCommand {
    data class MoveTo(val x: Float, val y: Float) : PathCommand
    data class LineTo(val x: Float, val y: Float) : PathCommand
    data class CubicTo(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val x: Float, val y: Float) : PathCommand
    data class ArcTo(val wr: Float, val hr: Float, val start: Float, val sweep: Float) : PathCommand
    data object Close : PathCommand
}

enum class Alignment { LEFT, CENTER, RIGHT, JUSTIFY, DISTRIBUTE }

enum class LineRule { AUTO, EXACT, AT_LEAST }

enum class TabKind { LEFT, CENTER, RIGHT, DECIMAL, BAR }
enum class TabLeader { NONE, DOT, HYPHEN, UNDERSCORE, MIDDLE_DOT }

class TabStop(val position: Float, val kind: TabKind, val leader: TabLeader = TabLeader.NONE)

data class ParagraphProps(
    val styleId: String? = null,
    val alignment: Alignment = Alignment.LEFT,
    val indentLeft: Float = 0f,
    val indentRight: Float = 0f,
    /** Sangría de primera línea; negativa = sangría francesa. */
    val indentFirstLine: Float = 0f,
    val spaceBefore: Float = 0f,
    val spaceAfter: Float = 0f,
    val lineRule: LineRule = LineRule.AUTO,
    /** Con AUTO es un múltiplo (1,0 = sencillo); con EXACT y AT_LEAST, puntos. */
    val lineValue: Float = 1f,
    val contextualSpacing: Boolean = false,
    val keepNext: Boolean = false,
    val keepLines: Boolean = false,
    val pageBreakBefore: Boolean = false,
    val widowControl: Boolean = true,
    val tabs: List<TabStop> = emptyList(),
    val shading: Long? = null,
    /** Bordes superior e inferior del párrafo (w:pBdr). */
    val borderTop: ParagraphBorder? = null,
    val borderBottom: ParagraphBorder? = null,
    /** Lista a la que pertenece (w:numPr directo o del estilo), o null; numId "0" = quitada (DOCX-004). */
    val listNumId: String? = null,
    /** Nivel de la lista (w:ilvl), de 0 a 8. */
    val listLevel: Int = 0,
    /** La lista es de viñetas (w:numFmt="bullet"). */
    val listBullet: Boolean = false,
    /** Nivel de esquema (w:outlineLvl): 0 = Título 1 … 8; 9 o null = texto independiente (RF-017). */
    val outlineLevel: Int? = null,
)

/** Borde de párrafo y su separación del texto ([space], en puntos). */
class ParagraphBorder(val border: Border, val space: Float)

enum class Underline { NONE, SINGLE, DOUBLE, THICK, DOTTED, DASHED, WAVY, WORDS }
enum class VerticalPosition { BASELINE, SUPERSCRIPT, SUBSCRIPT }

data class RunProps(
    /** Nombre de la fuente tal como lo pide el documento (p. ej. "Calibri"). */
    val fontName: String = "Calibri",
    val sizePt: Float = 11f,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Underline = Underline.NONE,
    val underlineColor: Long? = null,
    val strike: Boolean = false,
    val doubleStrike: Boolean = false,
    /** Color ARGB del texto; null = automático (negro sobre fondo claro). */
    val color: Long? = null,
    val highlight: Long? = null,
    val shading: Long? = null,
    val verticalPosition: VerticalPosition = VerticalPosition.BASELINE,
    val caps: Boolean = false,
    val smallCaps: Boolean = false,
    val hidden: Boolean = false,
    /** Espaciado entre caracteres (w:spacing), en puntos. */
    val charSpacing: Float = 0f,
    /** Texto elevado o bajado (w:position), en puntos; positivo = hacia arriba. */
    val raise: Float = 0f,
)
