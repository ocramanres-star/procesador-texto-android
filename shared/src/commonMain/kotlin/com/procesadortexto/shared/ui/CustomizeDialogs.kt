package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.procesadortexto.shared.commands.CommandCatalog
import com.procesadortexto.shared.config.KeyChord

/** Cambiar icono (RF-061): iconos de serie, un símbolo o emoji, o una imagen del dispositivo. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun IconPickerDialog(state: AppState, command: String) {
    val label = CommandCatalog.info(command)?.label ?: command
    var glyph by remember { mutableStateOf("") }
    val close = { state.iconPickerFor = null }
    val colors = MaterialTheme.colorScheme
    val style = TextStyle(fontSize = 18.sp)
    val acceptGlyph = { if (glyph.isNotBlank()) state.setCommandIcon(command, IconSource.Glyph(glyph.trim())) }
    MovableDialog(
        title = "Icono de $label",
        onDismiss = close,
        onConfirm = acceptGlyph,
        buttons = {
            TextButton(onClick = { state.restoreCommandIcon(command) }, enabled = state.iconIsCustom(command)) { Text("Restaurar icono") }
            TextButton(onClick = close) { Text("Cancelar") }
        },
        maxWidth = 620,
    ) {
        Text("Iconos de serie", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (id in CommandIcons.gallery) {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = { PlainTooltip { Text(CommandCatalog.info(id)?.label ?: id) } },
                    state = rememberTooltipState(),
                ) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, colors.outlineVariant, RoundedCornerShape(6.dp))
                            .clickable { state.setCommandIcon(command, IconSource.Builtin(id)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        CommandIconView(id, IconSource.Builtin(id), emptyMap(), 22.dp, style, colors.onSurface) { cmd ->
                            Text(CommandCatalog.info(cmd)?.glyph ?: "", style = style, color = colors.onSurface, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
        Text("Símbolo o emoji", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(glyph, { glyph = it.take(4) }, singleLine = true, label = { Text("Escribe o pega uno") }, modifier = Modifier.size(width = 200.dp, height = 64.dp))
            TextButton(onClick = acceptGlyph, enabled = glyph.isNotBlank()) { Text("Usar") }
        }
        Text("Imagen", style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = { state.importCommandIcon(command) }) { Text("Elegir imagen SVG, PNG o JPG…") }
        Text(
            "La imagen se copia a la carpeta iconos de la configuración como $command.svg (o .png, .jpg). Un SVG de un solo color toma el color del tema.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Cambiar atajo (RF-061): se pulsa la combinación nueva; avisa si ya la usa otra herramienta. */
@Composable
fun ShortcutDialog(state: AppState, command: String) {
    val label = CommandCatalog.info(command)?.label ?: command
    // Grabar (Ocram, 2026-12-13): el botón empieza a registrar; cada tecla se ve al pulsarla, con
    // los modificadores delante y "+" entre ellas, y al soltarlas todas deja de grabar.
    var recording by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf("") }
    var chord by remember { mutableStateOf<KeyChord?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var manual by remember { mutableStateOf("") }
    // Herramienta que ya usa el atajo, al pulsar Asignar (pregunta Cancelar, Eliminar o Sustituir).
    var conflict by remember { mutableStateOf<String?>(null) }
    val down = remember { mutableSetOf<Key>() }
    var main by remember { mutableStateOf<String?>(null) }
    var mods by remember { mutableStateOf(Triple(false, false, false)) } // ctrl, alt, mayús
    val focus = remember { FocusRequester() }
    val close = { state.shortcutDialogFor = null }
    val current = state.config.shortcuts.bindings[command].orEmpty().firstOrNull()
    // El recuadro tiene que tener el foco para recibir las teclas (con el dedo o el ratón, tocarlo no
    // se lo da): se pide al empezar a grabar, cuando ya está en pantalla.
    LaunchedEffect(recording) {
        if (recording) {
            kotlinx.coroutines.delay(60)
            runCatching { focus.requestFocus() }
        }
    }
    fun startRecording() {
        recording = true
        live = ""
        main = null
        down.clear()
        problem = null
        conflict = null
        runCatching { focus.requestFocus() }
    }
    fun finish() {
        recording = false
        val k = main ?: return
        val (ctrl, alt, shift) = mods
        if (!ctrl && !alt && !k.startsWith("F")) {
            problem = "Hace falta Ctrl o Alt (o una tecla F1 a F12)."
            return
        }
        chord = KeyChord(ctrl, shift, alt, k)
        manual = chord.toString()
    }
    val save = save@{
        val c = chord ?: return@save
        val owner = state.shortcutOwner(c, command)
        if (owner != null) conflict = owner else state.assignShortcut(command, c)
    }
    MovableDialog(
        title = "Atajo de $label",
        onDismiss = close,
        onConfirm = { if (!recording && conflict == null) save() },
        buttons = {
            if (conflict == null) {
                TextButton(onClick = close) { Text("Cancelar") }
                TextButton(onClick = { save() }, enabled = chord != null && !recording) { Text("Asignar") }
            }
        },
        maxWidth = 480,
    ) {
        Text("Atajo actual: ${current?.toString() ?: "ninguno"}")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val bg = if (recording) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface
            val fg = if (recording) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .border(2.dp, if (recording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                    // Las teclas se miran antes del foco del recuadro (y del de clickable, que va dentro).
                    .onPreviewKeyEvent { e ->
                        if (!recording) return@onPreviewKeyEvent false
                        val name = state.keyName(e.key)
                        val modifier = e.key in MODIFIER_KEYS
                        if (e.type == KeyEventType.KeyDown) {
                            down += e.key
                            val ctrl = e.isCtrlPressed || e.isMetaPressed || down.any { it in CTRL_KEYS }
                            val alt = (e.isAltPressed || down.any { it in ALT_KEYS })
                            val shift = e.isShiftPressed || down.any { it in SHIFT_KEYS }
                            if (!modifier && name != null) main = name
                            mods = Triple(ctrl, alt, shift)
                            live = buildList {
                                // Mismo orden que en atajos.json y en los tooltips.
                                if (ctrl) add("Ctrl")
                                if (shift) add("Mayús")
                                if (alt) add("Alt")
                                main?.let { add(it) }
                            }.joinToString("+")
                        } else if (e.type == KeyEventType.KeyUp) {
                            down -= e.key
                            // Al soltar todas (o la tecla principal sin modificadores pulsados) se deja de grabar.
                            val anyMod = e.isCtrlPressed || e.isAltPressed || e.isShiftPressed || e.isMetaPressed
                            if (down.isEmpty() || (!modifier && !anyMod)) {
                                if (main != null) finish()
                            }
                        }
                        true
                    }
                    .focusRequester(focus).focusable()
                    .clickable { if (!recording) startRecording() }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when {
                        recording && live.isEmpty() -> "Grabando… pulsa las teclas"
                        recording -> live
                        chord != null -> chord.toString()
                        else -> "Pulsa Grabar"
                    },
                    color = fg,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (chord != null || live.isNotEmpty()) FontWeight.Bold else FontWeight.Normal),
                )
            }
            TextButton(onClick = { if (recording) { recording = false } else startRecording() }) { Text(if (recording) "Parar" else "Grabar") }
        }
        // A mano: "Ctrl+Mayús+K" (también sirve en la tablet sin teclado).
        OutlinedTextField(
            value = manual,
            onValueChange = { t ->
                manual = t
                conflict = null
                val parsed = runCatching { KeyChord.parse(t) }
                parsed.onSuccess { c ->
                    if (!c.ctrl && !c.alt && !c.key.startsWith("F")) { problem = "Hace falta Ctrl o Alt (o una tecla F1 a F12)."; chord = null }
                    else { problem = null; chord = c }
                }.onFailure { problem = if (t.isBlank()) null else "Escríbelo como Ctrl+Alt+Mayús+K."; chord = null }
            },
            label = { Text("O escríbelo (p. ej. Ctrl+Alt+K)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        conflict?.let { owner ->
            val other = CommandCatalog.info(owner)?.label ?: owner
            Text("${chord} ya es el atajo de \"$other\".", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            Text(
                "Eliminar: se le quita a \"$other\", que se queda sin él." +
                    if (current != null) "\nSustituir: \"$other\" pasa a usar $current, el que tenía \"$label\"." else "",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { conflict = null }) { Text("Cancelar") }
                TextButton(onClick = { chord?.let { state.assignShortcut(command, it) } }) { Text("Eliminar") }
                if (current != null) TextButton(onClick = { chord?.let { state.assignShortcut(command, it, swap = true) } }) { Text("Sustituir") }
            }
        }
    }
}

private val CTRL_KEYS = setOf(Key.CtrlLeft, Key.CtrlRight, Key.MetaLeft, Key.MetaRight)
private val ALT_KEYS = setOf(Key.AltLeft, Key.AltRight)
private val SHIFT_KEYS = setOf(Key.ShiftLeft, Key.ShiftRight)
private val MODIFIER_KEYS = CTRL_KEYS + ALT_KEYS + SHIFT_KEYS
