package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.config.PartColor
import com.procesadortexto.shared.config.PartStyle
import com.procesadortexto.shared.config.Theme
import com.procesadortexto.shared.config.ThemeColor
import com.procesadortexto.shared.config.ThemePart
import com.procesadortexto.shared.config.Themes
import com.procesadortexto.shared.config.ThemesConfig
import com.procesadortexto.shared.config.UiConfig
import kotlin.math.roundToInt

/**
 * Opciones > Temas (RF-064), como en PiExplorer: claro, oscuro o como el sistema; qué tema se usa en
 * cada caso, y los propios, que se crean a partir de otro y se editan aquí mismo ([edited]).
 */
@Composable
internal fun ThemeOptions(
    state: AppState, ui: UiConfig, themes: ThemesConfig, edited: String?, onEdit: (String?) -> Unit,
    preview: (UiConfig) -> Unit, previewThemes: (ThemesConfig) -> Unit,
) {
    val dark = state.dark
    val own = edited?.let(themes::find)
    if (own != null) {
        ThemeEditor(own, themes, inUse = own.dark == dark && themes.chosen(dark) == own.name, onEdit, previewThemes)
        return
    }
    // Al volver del editor se ve desde arriba, no a la altura en la que se estaba en él.
    val scroll = LocalDialogScroll.current
    LaunchedEffect(Unit) { scroll?.scrollTo(0) }
    OptionGroup("Claro u oscuro", first = true) {
        ChipRow("El documento se ve siempre en blanco, como se imprime", listOf("claro" to "Claro", "oscuro" to "Oscuro", "sistema" to "Como el sistema"), if (ui.followSystem) "sistema" else if (ui.dark) "oscuro" else "claro") {
            preview(ui.copy(dark = it == "oscuro", followSystem = it == "sistema"))
        }
    }
    // Primero los del modo que se está viendo.
    for (mode in listOf(dark, !dark)) OptionGroup(if (mode) "Tema oscuro" else "Tema claro") {
        ThemeChoice(themes.options(mode), themes.chosen(mode)) { previewThemes(themes.choose(mode, it)) }
        if (mode != dark) Text("Se verá al pasar al modo ${if (mode) "oscuro" else "claro"}.", style = MaterialTheme.typography.bodySmall)
    }
    OptionGroup("Temas propios") {
        for (t in themes.own) Row(
            Modifier.fillMaxWidth().clickable { onEdit(t.name) }.heightIn(min = 40.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ThemeSample(t)
            Text(t.name, Modifier.weight(1f), maxLines = 1)
            Text("${if (t.dark) "Oscuro" else "Claro"}  ›", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val now = themes.active(dark)
        TextButton(onClick = {
            val name = themes.freeName("Mi tema")
            previewThemes(themes.create(now, name))
            onEdit(name)
        }) { Text("+ Crear uno a partir de «${now.name}»") }
        Text("En un tema propio se cambian los colores, la fuente y sus efectos de cada parte de la app. Los de serie no se tocan.", style = MaterialTheme.typography.bodySmall)
    }
}

/** Los temas de un modo, cada uno con una muestra de sus colores. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeChoice(options: List<Theme>, chosen: String, onChoose: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (t in options) FilterChip(
            selected = t.name == chosen, onClick = { onChoose(t.name) }, leadingIcon = { ThemeSample(t) },
            modifier = Modifier.semantics { contentDescription = "Tema ${if (t.dark) "oscuro" else "claro"}: ${t.name}" },
            label = { Text(t.name, maxLines = 1, softWrap = false) },
        )
    }
}

/** Tres franjas con los colores del tema: pestañas, barras y destacado. */
@Composable
private fun ThemeSample(t: Theme) {
    Row(Modifier.size(30.dp, 18.dp).clip(RoundedCornerShape(4.dp)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))) {
        for (c in listOf(ThemeColor.WINDOW, ThemeColor.PANEL, ThemeColor.ACCENT)) Box(Modifier.weight(1f).height(18.dp).background(t.of(c)))
    }
}

/** Los colores generales de un tema propio y, parte por parte, sus colores, su fuente y sus efectos. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeEditor(theme: Theme, themes: ThemesConfig, inUse: Boolean, onEdit: (String?) -> Unit, onChange: (ThemesConfig) -> Unit) {
    fun change(new: Theme) = onChange(themes.replace(theme.name, new))
    var naming by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<ColorChoice?>(null) }
    var open by remember { mutableStateOf<ThemePart?>(null) }

    val scroll = LocalDialogScroll.current
    LaunchedEffect(Unit) { scroll?.scrollTo(0) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onEdit(null) }) { Text("‹ Temas", maxLines = 1) }
        Text(theme.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
    }
    if (!inUse) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Ahora no se está usando: los cambios no se ven.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        if (themes.chosen(theme.dark) != theme.name) TextButton(onClick = { onChange(themes.choose(theme.dark, theme.name)) }) { Text("Usar este tema", maxLines = 1) }
    }
    OptionGroup("Colores generales", first = true) {
        Text("De estos salen los de todas las partes.", style = MaterialTheme.typography.bodySmall)
        for (c in ThemeColor.entries) ColorLine(c.title, c.where, theme.of(c)) {
            picking = ColorChoice(c.title, theme.colors.getValue(c), null) { t, v -> t.with(c, v ?: return@ColorChoice t) }
        }
    }
    for ((group, parts) in ThemePart.entries.groupBy { it.group }) OptionGroup(group) {
        for (part in parts) {
            val style = theme.parts[part] ?: PartStyle()
            PartLine(theme, part, changed = !style.isEmpty, open = open == part) { open = if (open == part) null else part }
            if (open == part) Column(Modifier.fillMaxWidth().padding(start = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (c in part.colors.keys) {
                    val own = c in style.colors
                    ColorLine(part.nameOf(c), if (own) "" else "Como el tema", theme.of(part, c)) {
                        picking = ColorChoice("${part.title}: ${part.nameOf(c).lowercase()}", theme.color(part, c), if (own) "Como el tema" else null, isPart = true) { t, v ->
                            val s = t.parts[part] ?: PartStyle()
                            t.with(part, s.copy(colors = if (v == null) s.colors - c else s.colors + (c to v)))
                        }
                    }
                }
                if (part.hasText) {
                    FontMenu("Fuente", style.font ?: "", withDefault = true, defaultLabel = "La de Opciones") { change(theme.with(part, style.copy(font = it.ifEmpty { null }))) }
                    val shown = theme.text(part)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        @Composable
                        fun effect(name: String, on: Boolean, set: (Boolean) -> PartStyle) = FilterChip(
                            selected = on, onClick = { change(theme.with(part, set(!on))) }, label = { Text(name, maxLines = 1, softWrap = false) },
                            modifier = Modifier.semantics { contentDescription = "${part.title}: ${name.lowercase()}" },
                        )
                        effect("Negrita", shown.bold == true) { style.copy(bold = it) }
                        effect("Cursiva", shown.italic == true) { style.copy(italic = it) }
                        effect("Subrayado", shown.underline == true) { style.copy(underline = it) }
                        effect("Tachado", shown.strike == true) { style.copy(strike = it) }
                    }
                }
                if (!style.isEmpty) TextButton(onClick = { change(theme.with(part, PartStyle())) }) { Text("Quitar los cambios de esta parte") }
            }
        }
    }
    val hard = remember(theme) { theme.hardToRead() }
    if (hard.isNotEmpty()) OptionGroup("Se lee mal") { for (h in hard) Text("⚠ $h", style = MaterialTheme.typography.bodySmall) }
    OptionGroup("Este tema") {
        FlowRow {
            TextButton(onClick = { naming = true }) { Text("Cambiar el nombre", maxLines = 1) }
            TextButton(onClick = {
                val name = themes.freeName(theme.name)
                onChange(themes.create(theme, name))
                onEdit(name)
            }) { Text("Duplicar", maxLines = 1) }
            TextButton(onClick = { confirm = "Restaurar" }) { Text("Restaurar el original", maxLines = 1) }
            TextButton(onClick = { confirm = "Eliminar" }) { Text("Eliminar", maxLines = 1, color = MaterialTheme.colorScheme.error) }
        }
    }

    picking?.let { p ->
        ColorDialog(
            p.title, p.before, theme, p.resetLabel,
            onPreview = { change(p.set(theme, it)) },
            onReset = { change(p.set(theme, null)); picking = null },
            onAccept = { picking = null },
            // Cancelar deja el color como estaba al abrir el cuadro.
            onCancel = { change(if (p.resetLabel == null && p.isPart) p.set(theme, null) else p.set(theme, p.before)); picking = null },
        )
    }
    if (naming) NameDialog("Nombre del tema", theme.name, { naming = false }) { typed ->
        val name = typed.trim()
        // Con uno ya usado por otro, el cuadro sigue abierto.
        if (name.equals(theme.name, ignoreCase = true) || !themes.isTaken(name)) {
            naming = false
            change(theme.copy(name = name))
            onEdit(name)
        }
    }
    confirm?.let { what ->
        val remove = what == "Eliminar"
        ConfirmDialog(
            title = if (remove) "¿Eliminar el tema «${theme.name}»?" else "¿Restaurar «${theme.name}»?",
            message = if (remove) "Donde se use se pondrá el tema ${Themes.DEFAULT}." else "Volverá a los colores, las fuentes y los efectos de «${themes.original(theme).base}», el tema del que salió.",
            confirmLabel = what,
            onConfirm = {
                confirm = null
                if (remove) {
                    onEdit(null)
                    onChange(themes.remove(theme.name))
                } else change(themes.original(theme))
            },
            onDismiss = { confirm = null },
        )
    }
}

/** El color que se está eligiendo; [set] lo pone en el tema, y con null lo deja como diga el tema. */
private class ColorChoice(val title: String, val before: Int, val resetLabel: String?, val isPart: Boolean = false, val set: (Theme, Int?) -> Theme)

@Composable
private fun ColorLine(title: String, where: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 36.dp).padding(horizontal = 4.dp, vertical = 2.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$title: ${Themes.hex(color.toArgb())}" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.size(44.dp, 26.dp).background(color, RoundedCornerShape(6.dp)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp)))
    }
}

/** Una parte de la app con una muestra de cómo queda; al pulsarla se abren sus opciones. */
@Composable
private fun PartLine(theme: Theme, part: ThemePart, changed: Boolean, open: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(if (open) "▾" else "▸", Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(part.title + if (changed) " •" else "")
            if (part.where.isNotEmpty()) Text(part.where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val shape = RoundedCornerShape(6.dp)
        Box(
            Modifier.size(56.dp, 26.dp).background(Color(theme.background(part)), shape).border(1.dp, MaterialTheme.colorScheme.outline, shape),
            contentAlignment = Alignment.Center,
        ) {
            if (part.hasText) androidx.compose.runtime.CompositionLocalProvider(LocalAppTheme provides theme) {
                Text("Aa", style = partTextStyle(part, MaterialTheme.typography.bodyMedium), color = theme.of(part, PartColor.TEXT), maxLines = 1)
            }
        }
    }
}

/**
 * Elegir un color con tres deslizadores (tono, intensidad y luz), escribiendo su código o tomando uno
 * de los del tema. Se ve al momento en la app; Cancelar lo deja como estaba.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorDialog(
    title: String, before: Int, theme: Theme, resetLabel: String?,
    onPreview: (Int) -> Unit, onReset: () -> Unit, onAccept: () -> Unit, onCancel: () -> Unit,
) {
    var hsv by remember { mutableStateOf(Hsv.of(before)) }
    var code by remember { mutableStateOf(Themes.hex(before)) }
    // Los colores del tema al abrir el cuadro: si no, el que se está cambiando se movería con los deslizadores.
    val palette = remember { ThemeColor.entries.map { theme.colors.getValue(it) }.distinct() }
    fun slide(new: Hsv) {
        hsv = new
        code = Themes.hex(new.toColor())
        onPreview(new.toColor())
    }
    fun take(color: Int) {
        hsv = Hsv.of(color)
        onPreview(color)
    }
    MovableDialog(
        title = title, onDismiss = onCancel, onConfirm = onAccept, maxWidth = 420, pinnable = false,
        buttons = {
            if (resetLabel != null) TextButton(onClick = onReset) { Text(resetLabel, maxLines = 1) }
            TextButton(onClick = onCancel) { Text("Cancelar", maxLines = 1) }
            TextButton(onClick = onAccept) { Text("Aceptar", maxLines = 1) }
        },
    ) {
        Row(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))) {
            Box(Modifier.weight(1f).height(36.dp).background(Color(before)), contentAlignment = Alignment.Center) { Text("Antes", color = readable(before)) }
            val now = Themes.parseColor(code) ?: hsv.toColor()
            Box(Modifier.weight(1f).height(36.dp).background(Color(now)), contentAlignment = Alignment.Center) { Text("Ahora", color = readable(now)) }
        }
        ColorSlider("Tono", hsv.hue, 360f, List(7) { Color.hsv((it * 60f).coerceAtMost(359.9f), 1f, 1f) }) { slide(hsv.copy(hue = it)) }
        ColorSlider("Intensidad", hsv.saturation * 100f, 100f, listOf(0f, 1f).map { Color(hsv.copy(saturation = it).toColor()) }) { slide(hsv.copy(saturation = it / 100f)) }
        ColorSlider("Luz", hsv.value * 100f, 100f, listOf(0f, 1f).map { Color(hsv.copy(value = it).toColor()) }) { slide(hsv.copy(value = it / 100f)) }
        OutlinedTextField(
            code, { code = it.take(7); Themes.parseColor(it)?.let(::take) }, Modifier.width(180.dp), label = { Text("Código") },
            isError = Themes.parseColor(code) == null, singleLine = true,
        )
        Text("Los del tema", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in palette) Box(
                Modifier.size(30.dp).background(Color(c), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    .clickable { code = Themes.hex(c); take(c) }.semantics { contentDescription = Themes.hex(c) },
            )
        }
    }
}

private fun readable(back: Int) = if (Themes.contrast(back, Color.White.toArgb()) >= Themes.READABLE) Color.White else Color.Black

@Composable
private fun ColorSlider(name: String, value: Float, max: Float, track: List<Color>, onChange: (Float) -> Unit) {
    Text("$name: ${value.roundToInt()}")
    // El degradado va debajo de un deslizador con la vía transparente.
    Box(Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(7.dp)
        Box(Modifier.fillMaxWidth().height(14.dp).background(Brush.horizontalGradient(track), shape).border(1.dp, MaterialTheme.colorScheme.outline, shape))
        val none = Color.Transparent
        Slider(
            value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = name }, valueRange = 0f..max,
            colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.onSurface, activeTrackColor = none, inactiveTrackColor = none, activeTickColor = none, inactiveTickColor = none),
        )
    }
}

/** Un color por su tono (0 a 360), su intensidad y su luz (0 a 1). */
internal data class Hsv(val hue: Float, val saturation: Float, val value: Float) {
    fun toColor(): Int = Color.hsv(hue.coerceIn(0f, 359.99f), saturation.coerceIn(0f, 1f), value.coerceIn(0f, 1f)).toArgb()

    companion object {
        fun of(color: Int): Hsv {
            val r = (color shr 16 and 0xFF) / 255f
            val g = (color shr 8 and 0xFF) / 255f
            val b = (color and 0xFF) / 255f
            val max = maxOf(r, g, b)
            val d = max - minOf(r, g, b)
            val hue = when {
                d == 0f -> 0f
                max == r -> 60f * ((g - b) / d).let { if (it < 0) it + 6f else it }
                max == g -> 60f * ((b - r) / d + 2f)
                else -> 60f * ((r - g) / d + 4f)
            }
            return Hsv(hue, if (max == 0f) 0f else d / max, max)
        }
    }
}
