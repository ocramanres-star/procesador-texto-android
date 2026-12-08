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
)

sealed interface PageItem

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

/** Imagen en línea (DOCX-006). Si [data] es null o no se puede decodificar, se dibuja un marco. */
class ImageItem(val x: Float, val y: Float, val width: Float, val height: Float, val data: ByteArray?, val description: String) : PageItem
