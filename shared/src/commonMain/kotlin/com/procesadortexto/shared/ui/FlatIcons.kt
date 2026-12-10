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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/**
 * Iconos de la interfaz en diseño plano (flat design, RF-046; Ocram 2026-12-10): formas con
 * relleno de color liso, sin sombras, degradados, brillos ni detalles de más. Los iconos nuevos
 * de la app siguen este mismo estilo y esta paleta.
 */
object FlatIcons {
    /** Comandos de la cinta con icono plano propio (en lugar de un carácter o emoji). */
    val COMMANDS = setOf("abrir", "guardar", "buscar", "pegar", "imagen", "modoTactil")

    fun has(id: String) = id in COMMANDS

    // Paleta plana común.
    val YELLOW = Color(0xFFFFC107)
    val YELLOW_DARK = Color(0xFFE09B00)
    val BLUE = Color(0xFF2F7DE1)
    val BLUE_DARK = Color(0xFF1B4F9C)
    val BLUE_LIGHT = Color(0xFFBFDDFB)
    val GREEN = Color(0xFF43A047)
    val GREEN_LIGHT = Color(0xFF7CC67F)
    val GRAY = Color(0xFF90A4AE)
    val GRAY_DARK = Color(0xFF546E7A)
    val BROWN = Color(0xFFB07A4F)
    val ORANGE = Color(0xFFFF7043)
    val WHITE = Color(0xFFFFFFFF)
}

/** Icono plano [name] ("abrir", "guardar", "buscar", "papelera", "pegar", "imagen", "modoTactil"). */
@Composable
fun FlatIcon(name: String, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.minDimension
        when (name) {
            "abrir" -> folder(w)
            "guardar" -> floppy(w)
            "buscar" -> magnifier(w)
            "papelera" -> trash(w)
            "pegar" -> clipboard(w)
            "imagen" -> picture(w)
            "modoTactil" -> touch(w)
        }
    }
}

private fun DrawScope.rr(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float) =
    drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r))

/** Carpeta abierta: trasera con pestaña (amarillo oscuro) y tapa delante (amarillo). */
private fun DrawScope.folder(w: Float) {
    val back = Path().apply {
        moveTo(w * 0.08f, w * 0.84f)
        lineTo(w * 0.08f, w * 0.20f)
        lineTo(w * 0.38f, w * 0.20f)
        lineTo(w * 0.47f, w * 0.30f)
        lineTo(w * 0.84f, w * 0.30f)
        lineTo(w * 0.84f, w * 0.84f)
        close()
    }
    drawPath(back, FlatIcons.YELLOW_DARK)
    drawRect(FlatIcons.WHITE, Offset(w * 0.18f, w * 0.34f), Size(w * 0.58f, w * 0.30f))
    val front = Path().apply {
        moveTo(w * 0.08f, w * 0.84f)
        lineTo(w * 0.24f, w * 0.46f)
        lineTo(w * 0.96f, w * 0.46f)
        lineTo(w * 0.84f, w * 0.84f)
        close()
    }
    drawPath(front, FlatIcons.YELLOW)
}

/** Disquete azul: ventana metálica arriba y etiqueta blanca abajo. */
private fun DrawScope.floppy(w: Float) {
    val body = Path().apply {
        moveTo(w * 0.10f, w * 0.10f)
        lineTo(w * 0.74f, w * 0.10f)
        lineTo(w * 0.90f, w * 0.26f)
        lineTo(w * 0.90f, w * 0.90f)
        lineTo(w * 0.10f, w * 0.90f)
        close()
    }
    drawPath(body, FlatIcons.BLUE)
    drawRect(FlatIcons.GRAY, Offset(w * 0.28f, w * 0.10f), Size(w * 0.40f, w * 0.24f))
    drawRect(FlatIcons.BLUE_DARK, Offset(w * 0.54f, w * 0.14f), Size(w * 0.08f, w * 0.16f))
    rr(FlatIcons.WHITE, w * 0.22f, w * 0.50f, w * 0.56f, w * 0.40f, w * 0.03f)
    drawRect(FlatIcons.BLUE_LIGHT, Offset(w * 0.30f, w * 0.60f), Size(w * 0.40f, w * 0.05f))
    drawRect(FlatIcons.BLUE_LIGHT, Offset(w * 0.30f, w * 0.72f), Size(w * 0.40f, w * 0.05f))
}

/** Lupa: cristal azul claro con aro azul y mango gris oscuro. */
private fun DrawScope.magnifier(w: Float) {
    drawLine(FlatIcons.GRAY_DARK, Offset(w * 0.60f, w * 0.60f), Offset(w * 0.88f, w * 0.88f), w * 0.14f, StrokeCap.Round)
    drawCircle(FlatIcons.BLUE, radius = w * 0.32f, center = Offset(w * 0.40f, w * 0.40f))
    drawCircle(FlatIcons.BLUE_LIGHT, radius = w * 0.22f, center = Offset(w * 0.40f, w * 0.40f))
}

/** Papelera gris: tapa más oscura y rayas blancas en el cubo. */
private fun DrawScope.trash(w: Float) {
    rr(FlatIcons.GRAY_DARK, w * 0.36f, w * 0.06f, w * 0.28f, w * 0.14f, w * 0.04f)
    rr(FlatIcons.GRAY_DARK, w * 0.12f, w * 0.16f, w * 0.76f, w * 0.12f, w * 0.04f)
    val bin = Path().apply {
        moveTo(w * 0.18f, w * 0.32f)
        lineTo(w * 0.82f, w * 0.32f)
        lineTo(w * 0.76f, w * 0.94f)
        lineTo(w * 0.24f, w * 0.94f)
        close()
    }
    drawPath(bin, FlatIcons.GRAY)
    for (x in listOf(0.36f, 0.50f, 0.64f)) {
        drawLine(FlatIcons.WHITE, Offset(w * x, w * 0.44f), Offset(w * x, w * 0.82f), w * 0.06f, StrokeCap.Round)
    }
}

/** Portapapeles: tabla marrón, hoja blanca con líneas y pinza gris. */
private fun DrawScope.clipboard(w: Float) {
    rr(FlatIcons.BROWN, w * 0.14f, w * 0.12f, w * 0.72f, w * 0.84f, w * 0.06f)
    drawRect(FlatIcons.WHITE, Offset(w * 0.24f, w * 0.24f), Size(w * 0.52f, w * 0.64f))
    for (y in listOf(0.40f, 0.54f, 0.68f)) drawRect(FlatIcons.GRAY, Offset(w * 0.32f, w * y), Size(w * 0.36f, w * 0.05f))
    rr(FlatIcons.GRAY_DARK, w * 0.34f, w * 0.04f, w * 0.32f, w * 0.16f, w * 0.04f)
}

/** Imagen: cielo azul claro, sol amarillo y montañas verdes. */
private fun DrawScope.picture(w: Float) {
    rr(FlatIcons.BLUE_LIGHT, w * 0.06f, w * 0.14f, w * 0.88f, w * 0.72f, w * 0.06f)
    drawCircle(FlatIcons.YELLOW, radius = w * 0.09f, center = Offset(w * 0.70f, w * 0.34f))
    val back = Path().apply {
        moveTo(w * 0.36f, w * 0.86f)
        lineTo(w * 0.62f, w * 0.48f)
        lineTo(w * 0.94f, w * 0.86f)
        close()
    }
    drawPath(back, FlatIcons.GREEN_LIGHT)
    val front = Path().apply {
        moveTo(w * 0.06f, w * 0.86f)
        lineTo(w * 0.32f, w * 0.44f)
        lineTo(w * 0.60f, w * 0.86f)
        close()
    }
    drawPath(front, FlatIcons.GREEN)
}

/** Modo táctil: tableta gris oscuro con pantalla clara y un toque naranja en el centro. */
private fun DrawScope.touch(w: Float) {
    rr(FlatIcons.GRAY_DARK, w * 0.14f, w * 0.06f, w * 0.72f, w * 0.88f, w * 0.10f)
    rr(FlatIcons.BLUE_LIGHT, w * 0.22f, w * 0.14f, w * 0.56f, w * 0.68f, w * 0.03f)
    drawCircle(FlatIcons.ORANGE, radius = w * 0.17f, center = Offset(w * 0.50f, w * 0.48f), style = Stroke(w * 0.06f))
    drawCircle(FlatIcons.ORANGE, radius = w * 0.08f, center = Offset(w * 0.50f, w * 0.48f))
}
