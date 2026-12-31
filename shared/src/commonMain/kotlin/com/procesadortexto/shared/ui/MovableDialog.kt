package com.procesadortexto.shared.ui

import com.procesadortexto.shared.config.ThemePart
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Rueda del ratón y arrastre con el botón central (rueda pulsada) para cualquier lista o
 * contenido desplazable; el dedo ya lo desplaza el propio contenido. Si el sistema ya ha
 * movido el contenido con la rueda, no se mueve dos veces.
 */
fun Modifier.mouseWheel(state: ScrollableState, vertical: Boolean = true): Modifier = pointerInput(state, vertical) {
    awaitPointerEventScope {
        while (true) {
            // Paso principal: una lista de dentro (p. ej. la de símbolos) se desplaza antes que el cuadro.
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull() ?: continue
            when {
                event.type == PointerEventType.Scroll -> {
                    if (change.isConsumed) continue
                    val d = change.scrollDelta
                    val raw = if (vertical) d.y else if (abs(d.x) > abs(d.y)) d.x else d.y
                    // Una muesca de la rueda mueve unos 60 dp.
                    if (raw != 0f && (state.canScrollForward || state.canScrollBackward)) {
                        state.dispatchRawDelta(raw * 60.dp.toPx())
                        event.changes.forEach { it.consume() }
                    }
                }
                event.type == PointerEventType.Press && event.buttons.isTertiaryPressed -> {
                    event.changes.forEach { it.consume() }
                    var last = change.position
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Main)
                        val c = e.changes.firstOrNull { it.id == change.id } ?: break
                        state.dispatchRawDelta(if (vertical) last.y - c.position.y else last.x - c.position.x)
                        last = c.position
                        e.changes.forEach { it.consume() }
                        if (!e.buttons.isTertiaryPressed || !c.pressed) break
                    }
                }
            }
        }
    }
}

/**
 * Sitio de la ventana donde se dibujan los paneles fijados con el pin: encima del documento pero
 * dentro de la ventana, para que los clics fuera del panel lleguen al documento.
 */
class PanelHost {
    internal val panels = androidx.compose.runtime.mutableStateListOf<Pair<Any, @Composable () -> Unit>>()

    /** Dibuja los paneles fijados; va al final del contenido de la ventana, ocupándola entera. */
    @Composable
    fun Panels() {
        for ((key, panel) in panels.toList()) androidx.compose.runtime.key(key) { panel() }
    }
}

/**
 * Lo que ha crecido en vertical el cuadro que contiene esto al arrastrar sus esquinas, o null si
 * tiene su tamaño de siempre: las listas de alto fijo crecen lo mismo ([growingHeight]).
 */
val LocalDialogGrowth = androidx.compose.runtime.compositionLocalOf<androidx.compose.ui.unit.Dp?> { null }

/** Desplazamiento del cuadro que contiene esto, para volver arriba al cambiar de página dentro de él. */
internal val LocalDialogScroll = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.foundation.ScrollState?> { null }

/** Alto de una lista dentro de un cuadro: [base], más lo que el usuario haya agrandado el cuadro. */
@Composable
fun growingHeight(base: Int): androidx.compose.ui.unit.Dp = base.dp + (LocalDialogGrowth.current ?: 0.dp)

/** Tamaño que el usuario ha dado a un cuadro arrastrando sus esquinas (null = el suyo), en píxeles. */
internal class DialogSize {
    var chosen by mutableStateOf<androidx.compose.ui.geometry.Size?>(null)

    /** El que tenía antes de cambiarlo, y el hueco donde cabe. */
    var natural = androidx.compose.ui.geometry.Size.Zero
    var shown = androidx.compose.ui.geometry.Size.Zero
    var room = androidx.compose.ui.geometry.Size.Zero

    /**
     * Arrastre [drag] de la esquina ([hx], [hy]: -1 izquierda o arriba, 1 derecha o abajo). Devuelve
     * lo que hay que mover el centro del cuadro para que la esquina contraria no se mueva.
     */
    fun drag(hx: Int, hy: Int, drag: Offset, min: androidx.compose.ui.geometry.Size): Offset {
        val now = chosen ?: shown.also { natural = it }
        val w = (now.width + drag.x * hx).coerceIn(min.width, maxOf(min.width, room.width))
        val h = (now.height + drag.y * hy).coerceIn(min.height, maxOf(min.height, room.height))
        chosen = androidx.compose.ui.geometry.Size(w, h)
        return Offset((w - now.width) * hx / 2f, (h - now.height) * hy / 2f)
    }
}

val LocalPanelHost = androidx.compose.runtime.staticCompositionLocalOf<PanelHost?> { null }

/**
 * Cuadro flotante que se mueve arrastrando su barra de título, para ver el documento que hay
 * detrás; su contenido se desplaza con el dedo, la rueda o el botón central. No oscurece el
 * documento (así se ve la vista previa del cuadro Párrafo). Esc lo cierra con [onDismiss].
 * Con [pinnable], la barra lleva un pin: fijado, el panel sigue abierto al pulsar fuera (y se
 * puede trabajar en el documento) hasta cerrarlo o quitar el pin y pulsar fuera (Ocram, 2026-12-18).
 * Arrastrando cualquiera de sus esquinas cambia de tamaño (Ocram, 2026-12-23).
 */
@Composable
fun MovableDialog(
    title: String,
    onDismiss: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
    maxWidth: Int = 560,
    /** Lo que hace Intro: el botón Aceptar (o el principal) del cuadro, como en Word. */
    onConfirm: (() -> Unit)? = null,
    pinnable: Boolean = true,
    /** Fuente y ampliación de la letra de todo el cuadro; null, la de siempre. */
    letters: DialogLetters? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val offset = remember { mutableStateOf(Offset.Zero) }
    val panel = remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val size = remember { DialogSize() }
    var pinned by remember { mutableStateOf(false) }
    val dismiss by androidx.compose.runtime.rememberUpdatedState(onDismiss)
    val host = LocalPanelHost.current
    val currentTitle by androidx.compose.runtime.rememberUpdatedState(title)
    val currentButtons by androidx.compose.runtime.rememberUpdatedState(buttons)
    val currentContent by androidx.compose.runtime.rememberUpdatedState(content)
    val currentLetters by androidx.compose.runtime.rememberUpdatedState(letters)
    val currentConfirm by androidx.compose.runtime.rememberUpdatedState(onConfirm)
    val pin: (@Composable () -> Unit)? = if (pinnable && host != null) {
        { PinButton(pinned) { pinned = !pinned } }
    } else null
    if (pinned && host != null) {
        // Fijado: dentro de la ventana, sin tapar el documento.
        val key = remember { Any() }
        androidx.compose.runtime.DisposableEffect(key) {
            val entry: Pair<Any, @Composable () -> Unit> = key to {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    WithLetters(currentLetters) { DialogPanel(currentTitle, offset, panel, size, maxWidth, dismiss, currentConfirm, pin, currentButtons, currentContent) }
                }
            }
            host.panels.add(entry)
            onDispose { host.panels.remove(entry) }
        }
        return
    }
    Popup(
        alignment = Alignment.Center,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, dismissOnClickOutside = false),
    ) {
        // El cuadro ocupa toda la ventana (sin oscurecerla): un clic fuera del panel lo cierra,
        // igual que Esc o Cancelar (Ocram, 2026-12-11). Los menús desplegables del cuadro son
        // ventanas aparte, así que un clic en ellos no cuenta como fuera.
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(onTap = { at -> if (!panel.value.contains(at)) dismiss() })
            },
            contentAlignment = Alignment.Center,
        ) {
            WithLetters(letters) { DialogPanel(title, offset, panel, size, maxWidth, onDismiss, onConfirm, pin, buttons, content) }
        }
    }
}

/** Letra propia de un cuadro: su fuente (la de la interfaz si está vacía) y cuánto se amplía. */
data class DialogLetters(val font: String, val scale: Float)

private val LocalDialogLetters = androidx.compose.runtime.staticCompositionLocalOf<DialogLetters?> { null }

/**
 * Pone [letters] a lo de dentro. Va dentro de cada ventana emergente, porque en Android
 * cada una empieza con el tamaño de letra del sistema.
 */
@Composable
private fun WithLetters(letters: DialogLetters?, content: @Composable () -> Unit) {
    if (letters == null) return content()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // La densidad puede venir ya ampliada (en el escritorio pasa a las ventanas emergentes): no se amplía dos veces.
    val from = LocalUnscaledFont.current ?: density.fontScale
    androidx.compose.runtime.CompositionLocalProvider(
        LocalDialogLetters provides letters,
        LocalUnscaledFont provides from,
        LocalInterfaceFont provides letters.font.ifEmpty { LocalInterfaceFont.current },
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, from * letters.scale),
        content = content,
    )
}

private val LocalUnscaledFont = androidx.compose.runtime.staticCompositionLocalOf<Float?> { null }

/** La letra del cuadro en un menú desplegable suyo. */
@Composable
internal fun DialogMenuLetters(content: @Composable () -> Unit) = WithLetters(LocalDialogLetters.current, content)

/** Pin de la barra de título: fijado (relleno) o suelto (contorno). */
@Composable
private fun PinButton(pinned: Boolean, onToggle: () -> Unit) {
    val color = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier.pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(onToggle) { detectTapGestures(onTap = { onToggle() }) }
            .padding(6.dp),
    ) { PinIcon(pinned, color) }
}

/** Dibujo del pin: relleno si está fijado y en contorno si no. */
@Composable
internal fun PinIcon(pinned: Boolean, color: androidx.compose.ui.graphics.Color) {
    androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
        val w = size.minDimension
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.08f)
        // Cabeza del pin (inclinado, como el de Office), cuerpo y aguja.
        rotate(45f) {
            val head = androidx.compose.ui.geometry.Rect(w * 0.32f, w * 0.10f, w * 0.68f, w * 0.22f)
            val body = androidx.compose.ui.geometry.Rect(w * 0.38f, w * 0.22f, w * 0.62f, w * 0.52f)
            val base = androidx.compose.ui.geometry.Rect(w * 0.24f, w * 0.52f, w * 0.76f, w * 0.60f)
            for (r in listOf(head, body, base)) {
                if (pinned) drawRect(color, r.topLeft, r.size) else drawRect(color, r.topLeft, r.size, style = stroke)
            }
            drawLine(color, Offset(w * 0.5f, w * 0.60f), Offset(w * 0.5f, w * 0.92f), w * 0.08f)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DialogPanel(
    title: String,
    offsetState: androidx.compose.runtime.MutableState<Offset>,
    panelState: androidx.compose.runtime.MutableState<androidx.compose.ui.geometry.Rect>,
    panelSize: DialogSize,
    maxWidth: Int,
    onDismiss: () -> Unit,
    onConfirm: (() -> Unit)?,
    pin: (@Composable () -> Unit)?,
    buttons: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = Themed(ThemePart.DIALOGS) {
    var offset by offsetState
    val density = androidx.compose.ui.platform.LocalDensity.current
    val chosen = panelSize.chosen
    val growth = chosen?.let { with(density) { (it.height - panelSize.natural.height).coerceAtLeast(0f).toDp() } }
    Box(
        Modifier.offset { IntOffset(offset.x.roundToInt(), offset.y.roundToInt()) }
            .onGloballyPositioned { at ->
                panelState.value = at.boundsInParent()
                at.parentLayoutCoordinates?.size?.let { panelSize.room = androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) }
            },
    ) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 6.dp,
        shadowElevation = 12.dp,
        modifier = Modifier.padding(CORNER_OUTSIDE)
            .onGloballyPositioned { panelSize.shown = androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()) }
            .then(
                if (chosen == null) Modifier.widthIn(min = 280.dp, max = maxWidth.dp)
                else with(density) { Modifier.size(chosen.width.toDp(), chosen.height.toDp()) },
            )
            .onPreviewKeyEvent {
            when {
                it.type == KeyEventType.KeyDown && it.key == Key.Escape -> { onDismiss(); true }
                it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter) && onConfirm != null -> { onConfirm(); true }
                // Que la tecla soltada no llegue al documento cuando el cuadro ya se ha cerrado.
                it.type == KeyEventType.KeyUp && (it.key == Key.Enter || it.key == Key.NumPadEnter) && onConfirm != null -> true
                else -> false
            }
        },
    ) {
        Column {
            // Barra de título: se arrastra para mover el cuadro.
            Themed(ThemePart.DIALOG_TITLES) { Row(
                Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .pointerInput(Unit) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            offset += drag
                        }
                    }
                    .padding(start = 20.dp, end = 8.dp, top = if (pin != null) 6.dp else 12.dp, bottom = if (pin != null) 6.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                pin?.invoke()
            } }
            val scroll = rememberScrollState()
            androidx.compose.runtime.CompositionLocalProvider(LocalDialogGrowth provides growth, LocalDialogScroll provides scroll) {
                Column(
                    // Lo que se encoge en una pantalla baja es esto: el título y los botones se ven siempre.
                    (if (chosen == null) Modifier.weight(1f, fill = false).heightIn(max = 460.dp) else Modifier.weight(1f).fillMaxWidth())
                        .mouseWheel(scroll).verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    content = content,
                )
            }
            // Si no caben en una línea (un teléfono, letra grande), pasan a la siguiente (Ocram, 2026-12-24).
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) { val row = this; Themed(ThemePart.DIALOG_BUTTONS) { row.buttons() } }
        }
    }
    val min = with(density) { androidx.compose.ui.geometry.Size(280.dp.toPx(), 180.dp.toPx()) }
    for (hx in listOf(-1, 1)) for (hy in listOf(-1, 1)) {
        val corner = when {
            hy < 0 -> if (hx < 0) Alignment.TopStart else Alignment.TopEnd
            else -> if (hx < 0) Alignment.BottomStart else Alignment.BottomEnd
        }
        Box(
            Modifier.align(corner)
                .testTag("esquina$hx$hy")
                .pointerHoverIcon(com.procesadortexto.shared.imagePointerIcon(hx, hy))
                .pointerInput(panelSize) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        offset += panelSize.drag(hx, hy, drag, min)
                    }
                }
                .padding(CORNER_OUTSIDE + 9.dp),
        )
    }
    // Rayitas de la esquina de abajo a la derecha: se puede arrastrar.
    val grip = MaterialTheme.colorScheme.outline
    androidx.compose.foundation.Canvas(Modifier.align(Alignment.BottomEnd).padding(CORNER_OUTSIDE + 4.dp).size(9.dp)) {
        for (k in listOf(0f, 0.5f)) drawLine(grip, Offset(size.width, size.height * k), Offset(size.width * k, size.height), 1.dp.toPx())
    }
    }
}

/** Lo que sobresalen del cuadro las zonas de sus esquinas, para acertar también con el dedo. */
private val CORNER_OUTSIDE = 10.dp

/**
 * Pregunta de confirmación (Sí / No) antes de algo que no se puede deshacer con Cancelar, como
 * restaurar los valores predeterminados (RF-059, RF-025). Intro confirma; Esc o un clic fuera, no.
 */
@Composable
fun ConfirmDialog(title: String, message: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    MovableDialog(
        title = title,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
        maxWidth = 440,
        pinnable = false,
        buttons = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { androidx.compose.material3.Text("Cancelar") }
            androidx.compose.material3.TextButton(onClick = onConfirm) { androidx.compose.material3.Text(confirmLabel) }
        },
    ) {
        androidx.compose.material3.Text(message)
    }
}
