package com.procesadortexto.shared.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.procesadortexto.shared.config.PartColor
import com.procesadortexto.shared.config.PartStyle
import com.procesadortexto.shared.config.Theme
import com.procesadortexto.shared.config.ThemeColor
import com.procesadortexto.shared.config.ThemePart
import com.procesadortexto.shared.config.Themes
import com.procesadortexto.shared.rememberUiFont
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.launch

/** Tema de la interfaz (RF-064) y fuente de Opciones con los que se dibuja la ventana. */
internal val LocalAppTheme = staticCompositionLocalOf { Themes.LIGHT }
internal val LocalInterfaceFont = staticCompositionLocalOf { "Sistema" }

/** Colores de la parte en la que se está que no tienen sitio en Material. */
internal class PartExtras(val icon: Color, val field: Color)

internal val LocalPartExtras = staticCompositionLocalOf<PartExtras?> { null }

internal fun Theme.of(color: ThemeColor) = Color(colors.getValue(color))
internal fun Theme.of(part: ThemePart, color: PartColor) = Color(color(part, color))

/** Pone el tema [theme] y la fuente [font] de Opciones a todo lo que hay dentro. */
@Composable
internal fun AppTheme(theme: Theme, font: String, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAppTheme provides theme, LocalInterfaceFont provides font) { Styled(null, content) }
}

/** Lo de dentro es la parte [part] de la app: toma sus colores, su fuente y sus efectos. */
@Composable
internal fun Themed(part: ThemePart, content: @Composable () -> Unit) = Styled(part, content)

@Composable
private fun Styled(part: ThemePart?, content: @Composable () -> Unit) {
    val theme = LocalAppTheme.current
    val scheme = remember(theme, part) { schemeOf(theme, part) }
    val text = part?.let(theme::text) ?: PartStyle()
    val family = rememberUiFont(text.font ?: LocalInterfaceFont.current)
    val typography = remember(text, family) { typographyOf(text, family) }
    val hover = remember(theme) { HoverIndication(theme.of(ThemeColor.HOVER)) }
    val extras = remember(theme, part) {
        fun own(c: PartColor, general: ThemeColor) = if (part != null && c in part.colors) theme.of(part, c) else theme.of(general)
        PartExtras(icon = if (part != null && PartColor.ICON in part.colors) theme.of(part, PartColor.ICON) else scheme.onSurface, field = own(PartColor.FIELD, ThemeColor.FIELD))
    }
    MaterialTheme(colorScheme = scheme, typography = typography) {
        CompositionLocalProvider(LocalIndication provides hover, LocalPartExtras provides extras, LocalContentColor provides scheme.onSurface, content = content)
    }
}

/** Los colores de Material para [part], o los generales. */
private fun schemeOf(theme: Theme, part: ThemePart?): ColorScheme {
    fun general(c: ThemeColor) = theme.colors.getValue(c)
    fun own(c: PartColor): Int? = part?.takeIf { c in it.colors }?.let { theme.color(it, c) } ?: part?.parent?.takeIf { c in it.colors && c != PartColor.TEXT }?.let { theme.color(it, c) }
    val back = part?.let(theme::background) ?: general(ThemeColor.PANEL)
    val text = own(PartColor.TEXT) ?: general(ThemeColor.TEXT)
    val textChanged = part != null && theme.parts[part]?.colors?.containsKey(PartColor.TEXT) == true
    val secondary = own(PartColor.SECONDARY) ?: if (textChanged) Themes.mix(text, back, 0.2f) else general(ThemeColor.SECONDARY)
    // El texto de un botón es su color destacado.
    val accent = if (part == ThemePart.DIALOG_BUTTONS) text else own(PartColor.ACCENT) ?: general(ThemeColor.ACCENT)
    val onAccent = if (Themes.contrast(accent, WHITE) >= Themes.contrast(accent, BLACK)) WHITE else BLACK
    val selection = own(PartColor.SELECTION) ?: general(ThemeColor.SELECTION)
    val line = own(PartColor.BORDER) ?: general(ThemeColor.BORDER)
    val lineChanged = part != null && theme.parts[part]?.colors?.containsKey(PartColor.BORDER) == true
    val outline = if (lineChanged) line else Themes.mix(line, secondary, 0.5f)
    val error = theme.color(ThemePart.ERRORS, PartColor.TEXT)
    fun c(argb: Int) = Color(argb)
    return (if (theme.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c(accent), onPrimary = c(onAccent), primaryContainer = c(selection), onPrimaryContainer = c(text),
        secondary = c(accent), onSecondary = c(onAccent), secondaryContainer = c(selection), onSecondaryContainer = c(text),
        tertiary = c(accent), onTertiary = c(onAccent), tertiaryContainer = c(selection), onTertiaryContainer = c(text),
        background = c(back), onBackground = c(text), surface = c(back), onSurface = c(text),
        surfaceVariant = c(Themes.mix(back, line, 0.5f)), onSurfaceVariant = c(secondary), surfaceTint = c(back),
        surfaceBright = c(back), surfaceDim = c(back), surfaceContainerLowest = c(back), surfaceContainerLow = c(back), surfaceContainer = c(back),
        surfaceContainerHigh = c(back), surfaceContainerHighest = c(Themes.mix(back, line, 0.8f)),
        inverseSurface = c(theme.color(ThemePart.HINTS, PartColor.BACKGROUND)), inverseOnSurface = c(theme.color(ThemePart.HINTS, PartColor.TEXT)),
        outline = c(outline), outlineVariant = c(line), error = c(error),
    )
}

private const val WHITE = 0xFFFFFFFF.toInt()
private const val BLACK = 0xFF000000.toInt()

/** [base] con la fuente y los efectos de [text]; lo que no se haya cambiado queda como estaba. */
private fun TextStyle.styled(text: PartStyle, family: FontFamily?): TextStyle = copy(
    fontFamily = family ?: fontFamily,
    fontWeight = when (text.bold) { true -> FontWeight.Bold; false -> FontWeight.Normal; null -> fontWeight },
    fontStyle = when (text.italic) { true -> FontStyle.Italic; false -> FontStyle.Normal; null -> fontStyle },
    textDecoration = when {
        text.underline == true && text.strike == true -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
        text.underline == true -> TextDecoration.Underline
        text.strike == true -> TextDecoration.LineThrough
        else -> textDecoration
    },
)

private fun typographyOf(text: PartStyle, family: FontFamily): Typography {
    val t = Typography()
    if (text.copy(font = null).isEmpty && family == FontFamily.Default) return t
    fun s(x: TextStyle) = x.styled(text, family)
    return t.copy(
        displayLarge = s(t.displayLarge), displayMedium = s(t.displayMedium), displaySmall = s(t.displaySmall),
        headlineLarge = s(t.headlineLarge), headlineMedium = s(t.headlineMedium), headlineSmall = s(t.headlineSmall),
        titleLarge = s(t.titleLarge), titleMedium = s(t.titleMedium), titleSmall = s(t.titleSmall),
        bodyLarge = s(t.bodyLarge), bodyMedium = s(t.bodyMedium), bodySmall = s(t.bodySmall),
        labelLarge = s(t.labelLarge), labelMedium = s(t.labelMedium), labelSmall = s(t.labelSmall),
    )
}

/** Estilo de los textos de [part] a partir de [base], que lleva el tamaño y la fuente de Opciones. */
@Composable
internal fun partTextStyle(part: ThemePart, base: TextStyle): TextStyle {
    val text = LocalAppTheme.current.text(part)
    return base.styled(text, text.font?.let { rememberUiFont(it) })
}

/** Al pasar el ratón, el fondo toma el color "Al pasar por encima" del tema; al pulsar, la onda de siempre. */
private class HoverIndication(private val color: Color) : IndicationNodeFactory {
    private val press = ripple()

    override fun create(interactionSource: InteractionSource): DelegatableNode = HoverNode(interactionSource, color, press)
    override fun equals(other: Any?) = other is HoverIndication && other.color == color
    override fun hashCode() = color.hashCode()
}

private class HoverNode(private val source: InteractionSource, private val color: Color, press: IndicationNodeFactory) : DelegatingNode(), DrawModifierNode {
    private var over = 0

    init {
        // La onda no ve el ratón: si no, taparía el color con el suyo.
        delegate(press.create(object : InteractionSource {
            override val interactions: Flow<Interaction> = source.interactions.filterNot { it is HoverInteraction }
        }))
    }

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect {
                if (it is HoverInteraction.Enter) over++ else if (it is HoverInteraction.Exit) over-- else return@collect
                invalidateDraw()
            }
        }
    }

    override fun onReset() {
        over = 0
    }

    override fun ContentDrawScope.draw() {
        if (over > 0) drawRect(color)
        drawContent()
    }
}

// ------------------------------------------------------------ Piezas de Material con el tema de su parte.
// Se llaman igual que las de Material: basta con no importar aquellas.

/** Menú desplegable con el aspecto de los menús (RF-064), esté en la parte que esté. */
@Composable
internal fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    properties: PopupProperties = PopupProperties(focusable = true),
    content: @Composable ColumnScope.() -> Unit,
) = Themed(ThemePart.MENUS) {
    androidx.compose.material3.DropdownMenu(expanded, onDismissRequest, modifier, offset, properties = properties, content = content)
}

@Composable
internal fun DropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    androidx.compose.material3.DropdownMenuItem(
        text = text, onClick = onClick, leadingIcon = leadingIcon, trailingIcon = trailingIcon, enabled = enabled, interactionSource = source,
        modifier = Modifier.background(if (over && enabled) LocalAppTheme.current.of(ThemeColor.HOVER) else Color.Transparent),
    )
}

/** Información emergente. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun androidx.compose.material3.TooltipScope.HintBubble(content: @Composable () -> Unit) = PlainTooltip(
    containerColor = LocalAppTheme.current.of(ThemePart.HINTS, PartColor.BACKGROUND),
    contentColor = LocalAppTheme.current.of(ThemePart.HINTS, PartColor.TEXT),
) {
    val style = LocalTextStyle.current
    Themed(ThemePart.HINTS) { androidx.compose.material3.ProvideTextStyle(partTextStyle(ThemePart.HINTS, style), content) }
}

/** Pregunta con uno o dos botones. */
@Composable
internal fun AlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
) = Themed(ThemePart.DIALOGS) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Themed(ThemePart.DIALOG_TITLES) { androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.headlineSmall, title) } },
        text = text,
        confirmButton = { Themed(ThemePart.DIALOG_BUTTONS, confirmButton) },
        dismissButton = dismissButton?.let { { Themed(ThemePart.DIALOG_BUTTONS, it) } },
        titleContentColor = LocalAppTheme.current.of(ThemePart.DIALOG_TITLES, PartColor.TEXT),
    )
}

@Composable
private fun fieldColors() = (LocalPartExtras.current?.field ?: Color.Transparent).let {
    OutlinedTextFieldDefaults.colors(focusedContainerColor = it, unfocusedContainerColor = it, disabledContainerColor = it, errorContainerColor = it)
}

/** Recuadro para escribir, con el fondo de los recuadros. */
@Composable
internal fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    singleLine: Boolean = false,
) = androidx.compose.material3.OutlinedTextField(
    value, onValueChange, modifier, enabled = enabled, textStyle = textStyle, label = label, placeholder = placeholder, supportingText = supportingText, trailingIcon = trailingIcon,
    isError = isError, keyboardOptions = keyboardOptions, singleLine = singleLine, colors = fieldColors(),
)

@Composable
internal fun OutlinedTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    singleLine: Boolean = false,
) = androidx.compose.material3.OutlinedTextField(value, onValueChange, modifier, label = label, singleLine = singleLine, colors = fieldColors())
