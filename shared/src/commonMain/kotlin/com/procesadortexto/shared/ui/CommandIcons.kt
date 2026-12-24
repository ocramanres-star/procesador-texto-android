package com.procesadortexto.shared.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import com.procesadortexto.shared.commands.CommandCatalog
import com.procesadortexto.shared.config.IconFiles
import com.procesadortexto.shared.config.RibbonConfig
import org.jetbrains.compose.resources.decodeToImageBitmap

/** De dónde sale el icono de un comando (RF-061). */
sealed class IconSource {
    /** El icono de serie del comando [command] (plano o su carácter). */
    data class Builtin(val command: String) : IconSource()

    /** Un símbolo o emoji. */
    data class Glyph(val text: String) : IconSource()

    /** Un archivo de la carpeta iconos/. */
    data class File(val name: String) : IconSource()

    /** Sin icono: el botón muestra su nombre. */
    data object None : IconSource()
}

object CommandIcons {
    /** Lo que se puede poner en la sección "iconos" de cinta.json para [source]. */
    fun encode(source: IconSource): String? = when (source) {
        is IconSource.Builtin -> "#${source.command}"
        is IconSource.Glyph -> source.text
        is IconSource.File -> source.name
        IconSource.None -> null
    }

    fun hasBuiltin(command: String) = FlatIcons.has(command) || CommandCatalog.info(command)?.glyph != null

    /** Icono de serie de [command], o el de una pestaña de la cinta ([RibbonConfig.tabIconKey]). */
    fun builtin(command: String): IconSource {
        val id = RibbonConfig.tabOfIcon(command)?.let { RibbonConfig.TAB_ICONS[it] } ?: command
        return if (hasBuiltin(id)) IconSource.Builtin(id) else IconSource.None
    }

    /** Nombre de lo que lleva el icono [id]: una herramienta o una pestaña de la cinta. */
    fun label(id: String): String = CommandCatalog.info(id)?.label
        ?: (RibbonConfig.tabOfIcon(id) ?: RibbonConfig.TAB_ICONS.entries.firstOrNull { it.value == id }?.key)?.let { "Pestaña $it" } ?: id

    /**
     * Icono de [command]: el de la sección "iconos" de cinta.json, si no un archivo iconos/<comando>.*,
     * y si no el de serie.
     */
    fun resolve(command: String, icons: Map<String, String>, files: Set<String>): IconSource {
        icons[command]?.let { v ->
            return when {
                v.startsWith("#") && v.length > 1 -> builtin(v.drop(1))
                IconFiles.isImage(v) && v in files -> IconSource.File(v)
                IconFiles.isImage(v) -> builtin(command) // Archivo borrado: el de serie.
                else -> IconSource.Glyph(v)
            }
        }
        IconFiles.forCommand(command, files)?.let { return IconSource.File(it) }
        return builtin(command)
    }

    /** Si [command] tiene un icono distinto del de serie. */
    fun isCustom(command: String, icons: Map<String, String>, files: Set<String>): Boolean =
        command in icons || IconFiles.forCommand(command, files) != null

    /** Iconos de serie que se ofrecen en la galería: los de todos los comandos y los de las pestañas. */
    val gallery: List<String> by lazy { CommandCatalog.all.map { it.id }.filter(::hasBuiltin) + RibbonConfig.TAB_ICONS.values }
}

/** Imagen decodificada de un archivo de iconos/. */
private sealed class Decoded {
    class Vector(val icon: SvgIcon) : Decoded()
    class Bitmap(val bitmap: ImageBitmap) : Decoded()
    data object Bad : Decoded()
}

private fun decode(name: String, bytes: ByteArray): Decoded = runCatching {
    if (name.lowercase().endsWith(".svg")) Decoded.Vector(SvgReader.read(bytes)) else Decoded.Bitmap(bytes.decodeToImageBitmap())
}.getOrDefault(Decoded.Bad)

/**
 * Dibuja el icono [source] de [command] a [size]. Los SVG de un color y los caracteres toman
 * [color] (el del tema); los de varios colores se dejan como están (RF-061).
 */
@Composable
fun CommandIconView(
    command: String,
    source: IconSource,
    files: Map<String, ByteArray>,
    size: Dp,
    textStyle: TextStyle,
    color: Color,
    builtinGlyph: @Composable (String) -> Unit = {},
) {
    when (source) {
        is IconSource.Builtin -> if (FlatIcons.has(source.command)) FlatIcon(source.command, size * 1.15f, color = color) else builtinGlyph(source.command)
        is IconSource.Glyph -> Text(source.text, style = textStyle, color = color, maxLines = 1, softWrap = false)
        is IconSource.File -> {
            val bytes = files[source.name]
            val d = remember(source.name, bytes) { bytes?.let { decode(source.name, it) } ?: Decoded.Bad }
            when (d) {
                is Decoded.Vector -> Image(
                    rememberVectorPainter(d.icon.vector), contentDescription = null, modifier = Modifier.size(size * 1.15f),
                    colorFilter = if (d.icon.singleColor) ColorFilter.tint(color) else null,
                )
                is Decoded.Bitmap -> Image(d.bitmap, contentDescription = null, modifier = Modifier.size(size * 1.15f), contentScale = ContentScale.Fit)
                Decoded.Bad -> Text("?", style = textStyle, color = color)
            }
        }
        IconSource.None -> Text(CommandCatalog.info(command)?.label ?: command, style = textStyle, color = color, maxLines = 1, softWrap = false)
    }
}
