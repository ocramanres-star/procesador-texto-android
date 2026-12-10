package com.procesadortexto.shared.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/**
 * Iconos de la interfaz en estilo plano (flat design, petición de Ocram 2026-12-10): trazos de un
 * solo color, sin sombras, degradados ni detalles de más. Se dibujan con el color del texto, así
 * que valen igual en modo claro y oscuro. Los iconos nuevos de la app siguen este estilo.
 */
object FlatIcons {
    /** Comandos de la cinta que tienen icono plano propio (en lugar de un carácter o emoji). */
    val COMMANDS = setOf("abrir", "guardar", "buscar")

    fun has(id: String) = id in COMMANDS
}

/** Icono plano [name] ("abrir", "guardar", "buscar", "papelera"), de [size] y color [color]. */
@Composable
fun FlatIcon(name: String, size: Dp, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.minDimension
        val stroke = Stroke(width = maxOf(1.5f, w / 11f), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (name) {
            "abrir" -> folder(w, color, stroke)
            "guardar" -> floppy(w, color, stroke)
            "buscar" -> magnifier(w, color, stroke)
            "papelera" -> trash(w, color, stroke)
        }
    }
}

/** Carpeta abierta: la trasera con su pestaña y la tapa inclinada delante. */
private fun DrawScope.folder(w: Float, color: Color, stroke: Stroke) {
    val back = Path().apply {
        moveTo(w * 0.10f, w * 0.80f)
        lineTo(w * 0.10f, w * 0.22f)
        lineTo(w * 0.38f, w * 0.22f)
        lineTo(w * 0.47f, w * 0.32f)
        lineTo(w * 0.82f, w * 0.32f)
        lineTo(w * 0.82f, w * 0.44f)
    }
    drawPath(back, color, style = stroke)
    val front = Path().apply {
        moveTo(w * 0.10f, w * 0.80f)
        lineTo(w * 0.26f, w * 0.46f)
        lineTo(w * 0.94f, w * 0.46f)
        lineTo(w * 0.78f, w * 0.80f)
        close()
    }
    drawPath(front, color, style = stroke)
}

/** Disquete: contorno con la esquina cortada, la ventana de arriba y la etiqueta de abajo. */
private fun DrawScope.floppy(w: Float, color: Color, stroke: Stroke) {
    val body = Path().apply {
        moveTo(w * 0.14f, w * 0.14f)
        lineTo(w * 0.72f, w * 0.14f)
        lineTo(w * 0.86f, w * 0.28f)
        lineTo(w * 0.86f, w * 0.86f)
        lineTo(w * 0.14f, w * 0.86f)
        close()
    }
    drawPath(body, color, style = stroke)
    drawRect(color, Offset(w * 0.30f, w * 0.14f), Size(w * 0.34f, w * 0.20f), style = stroke)
    drawRect(color, Offset(w * 0.28f, w * 0.54f), Size(w * 0.44f, w * 0.32f), style = stroke)
}

/** Lupa: círculo y mango. */
private fun DrawScope.magnifier(w: Float, color: Color, stroke: Stroke) {
    drawCircle(color, radius = w * 0.26f, center = Offset(w * 0.42f, w * 0.42f), style = stroke)
    drawLine(color, Offset(w * 0.61f, w * 0.61f), Offset(w * 0.88f, w * 0.88f), stroke.width * 1.3f, StrokeCap.Round)
}

/** Papelera: tapa con asa y cubo con dos rayas. */
private fun DrawScope.trash(w: Float, color: Color, stroke: Stroke) {
    drawLine(color, Offset(w * 0.14f, w * 0.24f), Offset(w * 0.86f, w * 0.24f), stroke.width, StrokeCap.Round)
    drawLine(color, Offset(w * 0.38f, w * 0.12f), Offset(w * 0.62f, w * 0.12f), stroke.width, StrokeCap.Round)
    drawLine(color, Offset(w * 0.38f, w * 0.12f), Offset(w * 0.38f, w * 0.24f), stroke.width, StrokeCap.Round)
    drawLine(color, Offset(w * 0.62f, w * 0.12f), Offset(w * 0.62f, w * 0.24f), stroke.width, StrokeCap.Round)
    drawRoundRect(color, Offset(w * 0.22f, w * 0.30f), Size(w * 0.56f, w * 0.58f), CornerRadius(w * 0.06f), style = stroke)
    drawLine(color, Offset(w * 0.40f, w * 0.42f), Offset(w * 0.40f, w * 0.76f), stroke.width, StrokeCap.Round)
    drawLine(color, Offset(w * 0.60f, w * 0.42f), Offset(w * 0.60f, w * 0.76f), stroke.width, StrokeCap.Round)
}
