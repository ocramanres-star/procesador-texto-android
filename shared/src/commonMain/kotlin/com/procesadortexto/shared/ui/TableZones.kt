package com.procesadortexto.shared.ui

import com.procesadortexto.shared.layout.CellBox

/** Lado del icono de selección de la tabla, en puntos. */
internal const val HANDLE_PT = 8f

/** Zonas de una tabla para seleccionarla con el ratón o el dedo, como en Word (RF-011). */
sealed class TableZone {
    /** Un párrafo de la celda (o de la tabla) a la que apunta. */
    abstract val paragraph: Int

    /** Icono de la esquina superior izquierda: toda la tabla. */
    class Handle(override val paragraph: Int) : TableZone()

    /** A la izquierda de una fila: la fila. */
    class Row(override val paragraph: Int) : TableZone()

    /** Encima del borde superior de una columna: la columna. */
    class Column(override val paragraph: Int) : TableZone()
}

/** Zona de tabla en el punto ([x], [y] en puntos de la página) según los huecos de celda de la página. */
internal fun tableZoneAt(boxes: List<CellBox>, x: Float, y: Float): TableZone? {
    if (boxes.isEmpty()) return null
    // Las tablas anidadas van dentro de una celda: se mira primero la más estrecha.
    val tables = boxes.groupBy { it.table }.values.sortedBy { bs -> bs.maxOf { it.x + it.width } - bs.minOf { it.x } }
    for (bs in tables) {
        val left = bs.minOf { it.x }
        val top = bs.minOf { it.y }
        val bottom = bs.maxOf { it.y + it.height }
        val right = bs.maxOf { it.x + it.width }
        val first = bs.filter { it.y == top }.minByOrNull { it.x }!!
        if (bs.any { it.row == 0 } && x in (left - HANDLE_PT - 3f)..(left - 1f) && y in (top - HANDLE_PT - 3f)..(top - 1f)) {
            return TableZone.Handle(first.firstParagraph)
        }
        if (x in (left - 10f)..(left + 1.5f) && y >= top && y < bottom) {
            bs.filter { y >= it.y && y < it.y + it.height }.minByOrNull { it.x }?.let { return TableZone.Row(it.firstParagraph) }
        }
        if (y in (top - 8f)..(top + 1.5f) && x >= left && x < right) {
            bs.firstOrNull { it.y == top && x >= it.x && x < it.x + it.width }?.let { return TableZone.Column(it.firstParagraph) }
        }
    }
    return null
}

/** Tabla bajo el punto (su primer párrafo), incluido el sitio de su icono, para mostrarlo. */
internal fun tableAtPoint(boxes: List<CellBox>, x: Float, y: Float): Int? =
    boxes.filter { x >= it.x - HANDLE_PT - 3f && x < it.x + it.width && y >= it.y - HANDLE_PT - 3f && y < it.y + it.height }
        .minByOrNull { it.width }?.table

