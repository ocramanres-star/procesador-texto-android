package com.procesadortexto.shared.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp

/**
 * Iconos de serie (RF-061), en diseño plano (RF-046): los de Microsoft Fluent UI que revisó Ocram
 * el 2026-12-23, uno por comando, más la papelera. Son de un solo color, el del texto del tema, con
 * el distintivo en el color destacado y el color solo donde lo lleva Word.
 */
object FlatIcons {
    /** Comandos con icono de serie. */
    val COMMANDS: Set<String> get() = FLUENT_ICON_LAYERS.keys

    fun has(id: String) = id in COMMANDS

    /** Una capa del icono: su color ([role]), el trazado en 24 x 24 y, si es un contorno, su grosor. */
    internal class Layer(val role: Char, val path: Path, val stroke: Float?)

    private val cache = HashMap<String, List<Layer>>()

    internal fun layers(name: String): List<Layer> = cache.getOrPut(name) {
        FLUENT_ICON_LAYERS[name]?.split('|')?.map { l ->
            val head = l.substringBefore(':')
            val path = PathParser().parsePathString(l.substringAfter(':')).toPath()
            if (head[0].isLowerCase()) path.fillType = PathFillType.EvenOdd
            Layer(head[0].uppercaseChar(), path, head.drop(1).toFloatOrNull())
        }.orEmpty()
    }
}

/** El color de los iconos en la parte de la app en la que están (RF-064). */
@Composable
internal fun iconColor(): Color = LocalPartExtras.current?.icon ?: MaterialTheme.colorScheme.onSurface

private val RED = Color(0xFFE81123)
private val YELLOW = Color(0xFFFFD800)

/** Icono de serie [name] (el id de un comando, o "papelera") en [color], el del texto si no se dice. */
@Composable
fun FlatIcon(name: String, size: Dp, modifier: Modifier = Modifier, color: Color = iconColor()) {
    // El distintivo, del color destacado del tema (RF-064).
    val accent = MaterialTheme.colorScheme.primary
    val layers = remember(name) { FlatIcons.layers(name) }
    // Aparte: el hueco del distintivo borra solo el icono, no lo que haya detrás.
    Canvas(modifier.size(size).graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        scale(this.size.minDimension / 24f, Offset.Zero) {
            for (l in layers) {
                val c = when (l.role) {
                    'A' -> accent
                    'R' -> RED
                    'Y' -> YELLOW
                    else -> color
                }
                val mode = if (l.role == 'H') BlendMode.Clear else BlendMode.SrcOver
                if (l.stroke != null) drawPath(l.path, c, style = Stroke(l.stroke), blendMode = mode) else drawPath(l.path, c, blendMode = mode)
            }
        }
    }
}

/** Icono de [command] para un menú, el que tenga en la cinta (también uno cambiado por el usuario), o nada. */
@Composable
fun MenuIcon(state: AppState, command: String, size: Dp) {
    val source = CommandIcons.resolve(command, state.config.ribbon.icons, state.config.iconFiles.keys)
    if (source == IconSource.None) return
    CommandIconView(
        command, source, state.config.iconFiles, size / 1.15f,
        androidx.compose.ui.text.TextStyle(fontSize = (size.value * 0.8f).sp), iconColor(),
    )
}
