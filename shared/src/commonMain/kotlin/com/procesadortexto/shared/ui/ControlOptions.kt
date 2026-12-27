package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.commands.CommandCatalog
import com.procesadortexto.shared.config.Controls
import com.procesadortexto.shared.config.GestureAction
import com.procesadortexto.shared.config.UiConfig
import kotlin.math.roundToInt

@Composable
private fun ActionRow(label: String, chosen: GestureAction, onChoose: (GestureAction) -> Unit) =
    ChipRow(label, GestureAction.entries.map { it to it.label }, chosen, onChoose)

/** Tiempo en milisegundos, de 50 en 50. */
@Composable
private fun TimeSlider(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) =
    OptionSlider("$label: $value ms", value.toFloat(), range.first.toFloat()..range.last.toFloat()) { onChange((it / 50f).roundToInt() * 50) }

@Composable
private fun DragSlider(value: Int, onChange: (Int) -> Unit) =
    OptionSlider("Distancia para empezar a arrastrar: $value", value.toFloat(), Controls.DRAG_DP.first.toFloat()..Controls.DRAG_DP.last.toFloat()) { onChange(it.roundToInt()) }

/** Opciones > Controles > Táctil (RF-065): el modo táctil y los gestos del dedo en el documento. */
@Composable
internal fun TouchOptions(ui: UiConfig, preview: (UiConfig) -> Unit) {
    val t = ui.controls.touch
    fun change(new: com.procesadortexto.shared.config.TouchControls) = preview(ui.copy(controls = ui.controls.copy(touch = new)))
    OptionGroup("Modo táctil", first = true) {
        OptionCheck("Modo táctil: botones grandes y teclado en pantalla", ui.touchMode) { preview(ui.copy(touchMode = it)) }
        OptionCheck("Automático: se pone al quedarse sin ratón ni teclado, y se quita al arrancar con uno o al conectarlo", ui.autoTouchMode) { preview(ui.copy(autoTouchMode = it)) }
    }
    OptionGroup("Gestos en el documento, con el modo táctil") {
        ActionRow("Mantener pulsado", t.hold) { change(t.copy(hold = it)) }
        ActionRow("Doble toque", t.double) { change(t.copy(double = it)) }
        ActionRow("Triple toque", t.triple) { change(t.copy(triple = it)) }
        ActionRow("Tocar con dos dedos", t.twoFingers) { change(t.copy(twoFingers = it)) }
        OptionCheck("Separar o juntar dos dedos cambia el zoom", t.pinchZoom) { change(t.copy(pinchZoom = it)) }
    }
    OptionGroup("Tiempos") {
        TimeSlider("Tiempo para mantener pulsado", t.holdMs, Controls.HOLD_MS) { change(t.copy(holdMs = it)) }
        TimeSlider("Tiempo máximo entre un toque y el siguiente", t.doubleMs, Controls.DOUBLE_MS) { change(t.copy(doubleMs = it)) }
    }
    OptionGroup("Zona de prueba") { GestureTest(ui.controls) }
}

/** Opciones > Controles > Ratón (RF-065). */
@Composable
internal fun MouseOptions(ui: UiConfig, preview: (UiConfig) -> Unit) {
    val m = ui.controls.mouse
    fun change(new: com.procesadortexto.shared.config.MouseControls) = preview(ui.copy(controls = ui.controls.copy(mouse = new)))
    OptionGroup("Botones, en el documento", first = true) {
        ActionRow("Botón derecho", m.right) { change(m.copy(right = it)) }
        ActionRow("Botón central", m.middle) { change(m.copy(middle = it)) }
        Text("Un clic coloca el cursor, dos eligen la palabra y tres el párrafo, como en Word.", style = MaterialTheme.typography.bodySmall)
    }
    OptionGroup("Rueda") {
        OptionCheck("Ctrl + rueda cambia el zoom", m.wheelZoom) { change(m.copy(wheelZoom = it)) }
    }
    OptionGroup("Comportamiento") {
        TimeSlider("Tiempo máximo entre los dos clics", m.doubleMs, Controls.DOUBLE_MS) { change(m.copy(doubleMs = it)) }
        DragSlider(m.dragDp) { change(m.copy(dragDp = it)) }
    }
    OptionGroup("Zona de prueba") { GestureTest(ui.controls) }
}

/** Opciones > Controles > Lápiz (RF-065). */
@Composable
internal fun PenOptions(ui: UiConfig, preview: (UiConfig) -> Unit) {
    val p = ui.controls.pen
    fun change(new: com.procesadortexto.shared.config.PenControls) = preview(ui.copy(controls = ui.controls.copy(pen = new)))
    OptionGroup("La punta, en el documento", first = true) {
        ChipRow("Se comporta como", listOf(true to "El ratón", false to "El dedo"), p.asMouse) { change(p.copy(asMouse = it)) }
        Text(if (p.asMouse) "Arrastrar selecciona el texto." else "Arrastrar desplaza las páginas.", style = MaterialTheme.typography.bodySmall)
        if (!p.asMouse) ActionRow("Mantener la punta quieta", p.hold) { change(p.copy(hold = it)) }
        ActionRow("Tocar con el botón del lápiz pulsado", p.button) { change(p.copy(button = it)) }
        OptionCheck("Al acercar el lápiz sin tocar, hace de cursor", p.hover) { change(p.copy(hover = it)) }
    }
    OptionGroup("Comportamiento") {
        if (p.asMouse) {
            TimeSlider("Tiempo máximo entre los dos toques", p.doubleMs, Controls.DOUBLE_MS) { change(p.copy(doubleMs = it)) }
            DragSlider(p.dragDp) { change(p.copy(dragDp = it)) }
        } else TimeSlider("Tiempo para mantener la punta quieta", p.holdMs, Controls.HOLD_MS) { change(p.copy(holdMs = it)) }
    }
    OptionGroup("Zona de prueba") { GestureTest(ui.controls) }
}

/** Opciones > Controles > Teclado (RF-065): la distribución (RF-024) y los atajos de todas las herramientas (RF-023). */
@Composable
internal fun KeyboardOptions(state: AppState, layout: String, onLayout: (String) -> Unit) {
    OptionGroup("Teclado físico", first = true) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (l in state.config.keyboard.layouts.values) {
                FilterChip(selected = layout == l.id, onClick = { onLayout(l.id) }, label = { Text(l.name, maxLines = 1, softWrap = false) })
            }
        }
    }
    OptionGroup("Atajos de teclado") {
        val all = remember { state.customizableCommands() }
        var query by remember { mutableStateOf("") }
        var confirmRestore by remember { mutableStateOf(false) }
        if (confirmRestore) ConfirmDialog(
            title = "Restaurar los atajos de fábrica",
            message = "Todas las herramientas volverán a tener su atajo de fábrica. Puedes deshacerlo con Cancelar.",
            confirmLabel = "Restaurar",
            onConfirm = { confirmRestore = false; state.restoreAllShortcuts() },
            onDismiss = { confirmRestore = false },
        )
        Text("Pulsa una herramienta para cambiar su atajo.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("buscarAtajo"), singleLine = true, placeholder = { Text("Buscar una herramienta o un atajo") })
        val typed = query.replace(" ", "")
        val byName = searchCommands(all, query)
        val shown = if (typed.isEmpty()) all else all.filter { c ->
            c in byName || state.config.shortcuts.bindings[c.id].orEmpty().any { it.toString().contains(typed, ignoreCase = true) }
        }
        val list = rememberLazyListState()
        LazyColumn(
            Modifier.fillMaxWidth().height(growingHeight(230)).border(1.dp, MaterialTheme.colorScheme.outlineVariant).mouseWheel(list).testTag("listaAtajos"), list,
        ) {
            if (shown.isEmpty()) item { Text("Ninguna herramienta ni atajo coincide.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall) }
            items(shown, key = { it.id }) { c ->
                val chords = state.config.shortcuts.bindings[c.id].orEmpty()
                Row(
                    Modifier.fillMaxWidth().clickable { state.shortcutDialogFor = c.id }.heightIn(min = if (state.ui.touchMode) 44.dp else 34.dp).padding(start = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(28.dp)) { MenuIcon(state, c.id, 20.dp) }
                    Text(c.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        chords.joinToString("  ").ifEmpty { "Sin atajo" }, Modifier.padding(horizontal = 8.dp),
                        style = MaterialTheme.typography.bodyMedium, color = if (chords.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    )
                    if (!state.shortcutIsDefault(c.id)) RowAction("↺", "Restaurar el atajo de ${c.label}") { state.customize(c.id, ButtonAction.RESTORE_SHORTCUT) }
                    if (chords.isNotEmpty()) RowAction("✕", "Quitar el atajo de ${c.label}") { state.customize(c.id, ButtonAction.REMOVE_SHORTCUT) }
                }
            }
        }
        TextButton(onClick = { confirmRestore = true }) { Text("Restaurar todos los atajos…", maxLines = 1) }
    }
}

@Composable
private fun RowAction(sign: String, description: String, onClick: () -> Unit) {
    Box(Modifier.clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp).semantics { contentDescription = description }) { Text(sign) }
}

/** Dice qué gesto se ha reconocido y qué hace, con lo que hay elegido (como la zona de prueba de PiExplorer). */
@Composable
private fun GestureTest(controls: Controls) {
    val now by rememberUpdatedState(controls)
    var said by remember { mutableStateOf("Prueba aquí tus gestos con el dedo, el ratón o el lápiz") }
    Box(
        Modifier.fillMaxWidth().height(96.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)).testTag("zonaPrueba")
            .pointerInput(Unit) {
                var lastUp = 0L
                var lastAt = Offset.Zero
                var taps = 0
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: continue
                        if (event.type != PointerEventType.Press) continue
                        change.consume()
                        val c = now
                        val pen = change.type == PointerType.Stylus
                        val mouse = change.type == PointerType.Mouse
                        val button = when (pointerButton(change.type, event.buttons)) {
                            PointerButtonKind.RIGHT -> "Botón derecho" to c.mouse.right
                            PointerButtonKind.MIDDLE -> "Botón central" to c.mouse.middle
                            PointerButtonKind.PEN -> "Botón del lápiz" to c.pen.button
                            PointerButtonKind.OTHER -> continue
                            PointerButtonKind.TIP -> null
                        }
                        if (button != null) {
                            said = "${button.first}: ${button.second.label.lowercase()}"
                            continue
                        }
                        val asMouse = mouse || pen && c.pen.asMouse
                        val holdMs = (if (pen) c.pen.holdMs else c.touch.holdMs).toLong()
                        val doubleMs = if (mouse) c.mouse.doubleMs else if (pen) c.pen.doubleMs else c.touch.doubleMs
                        val slop = if (asMouse) maxOf((if (pen) c.pen.dragDp else c.mouse.dragDp).dp.toPx(), 1f) else viewConfiguration.touchSlop
                        var done = false
                        var time = change.uptimeMillis
                        while (true) {
                            val left = holdMs - (time - change.uptimeMillis)
                            val e = if (done || asMouse) awaitPointerEvent() else withTimeoutOrNull(left.coerceAtLeast(1L)) { awaitPointerEvent() }
                            if (e == null) {
                                val action = if (pen) c.pen.hold else c.touch.hold
                                said = "Mantener pulsado: ${action.label.lowercase()}"
                                done = true
                                continue
                            }
                            e.changes.forEach { it.consume() }
                            if (!done && !asMouse && e.changes.count { it.pressed } >= 2) {
                                said = "Dos dedos: ${c.touch.twoFingers.label.lowercase()}"
                                done = true
                            }
                            val k = e.changes.firstOrNull { it.id == change.id } ?: break
                            time = k.uptimeMillis
                            if (!done && (k.position - change.position).getDistance() >= slop && k.position != change.position) {
                                said = "Arrastrar"
                                done = true
                            }
                            if (k.pressed) continue
                            if (!done) {
                                val gap = change.uptimeMillis - lastUp
                                val near = gap < doubleMs && (change.position - lastAt).getDistance() < 24.dp.toPx()
                                // Tres seguidos solo significan algo con el ratón, el lápiz como ratón o un triple toque elegido.
                                val most = if (asMouse || !pen && c.touch.triple != GestureAction.NONE) 3 else 2
                                taps = if (near) taps % most + 1 else 1
                                val one = if (mouse) "clic" else "toque"
                                val action = if (asMouse || pen || taps == 1) "" else ": " + (if (taps == 3) c.touch.triple else c.touch.double).label.lowercase()
                                said = if (taps == 1) "Un $one" else (if (taps == 3) "Triple" else "Doble") + " $one, en $gap ms" + action
                                lastUp = k.uptimeMillis
                                lastAt = change.position
                            }
                            break
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { Text(said, Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
}
