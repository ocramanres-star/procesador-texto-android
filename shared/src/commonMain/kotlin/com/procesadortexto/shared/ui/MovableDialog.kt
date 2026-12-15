package com.procesadortexto.shared.ui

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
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
 * Cuadro flotante que se mueve arrastrando su barra de título, para ver el documento que hay
 * detrás; su contenido se desplaza con el dedo, la rueda o el botón central. No oscurece el
 * documento (así se ve la vista previa del cuadro Párrafo). Esc lo cierra con [onDismiss].
 */
@Composable
fun MovableDialog(
    title: String,
    onDismiss: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
    maxWidth: Int = 560,
    /** Lo que hace Intro: el botón Aceptar (o el principal) del cuadro, como en Word. */
    onConfirm: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var offset by remember { mutableStateOf(Offset.Zero) }
    var panel by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val dismiss by androidx.compose.runtime.rememberUpdatedState(onDismiss)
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
                detectTapGestures(onTap = { at -> if (!panel.contains(at)) dismiss() })
            },
            contentAlignment = Alignment.Center,
        ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
            modifier = Modifier.offset { IntOffset(offset.x.roundToInt(), offset.y.roundToInt()) }
                .onGloballyPositioned { panel = it.boundsInParent() }
                .widthIn(min = 280.dp, max = maxWidth.dp).onPreviewKeyEvent {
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
                Box(
                    Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .pointerInput(Unit) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                offset += drag
                            }
                        }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) { Text(title, style = MaterialTheme.typography.titleMedium) }
                val scroll = rememberScrollState()
                Column(
                    Modifier.heightIn(max = 460.dp).mouseWheel(scroll).verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    content = content,
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                    content = buttons,
                )
            }
        }
        }
    }
}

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
        buttons = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { androidx.compose.material3.Text("Cancelar") }
            androidx.compose.material3.TextButton(onClick = onConfirm) { androidx.compose.material3.Text(confirmLabel) }
        },
    ) {
        androidx.compose.material3.Text(message)
    }
}
