package com.procesadortexto.shared.ui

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
    var chord by remember { mutableStateOf<KeyChord?>(null) }
    val focus = remember { FocusRequester() }
    val close = { state.shortcutDialogFor = null }
    val owner = chord?.let { state.shortcutOwner(it, command) }
    val accept = { chord?.let { state.assignShortcut(command, it) } ?: Unit }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    MovableDialog(
        title = "Atajo de $label",
        onDismiss = close,
        onConfirm = accept,
        buttons = {
            TextButton(onClick = close) { Text("Cancelar") }
            TextButton(onClick = accept, enabled = chord != null) { Text("Asignar") }
        },
        maxWidth = 460,
    ) {
        Text("Atajo actual: ${state.config.shortcuts.label(command) ?: "ninguno"}")
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                .focusRequester(focus).focusable()
                .clickable { runCatching { focus.requestFocus() } }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown || e.key == Key.Escape || e.key == Key.Enter || e.key == Key.NumPadEnter) false
                    else {
                        state.chordOf(e)?.let { chord = it }
                        true
                    }
                }
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                chord?.toString() ?: "Pulsa la combinación de teclas",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (chord != null) FontWeight.Bold else FontWeight.Normal),
            )
        }
        Text("Con Ctrl o Alt (y Mayús si quieres), o una tecla F1 a F12.", style = MaterialTheme.typography.bodySmall)
        if (owner != null) {
            Text(
                "Ya lo usa \"${CommandCatalog.info(owner)?.label ?: owner}\": al asignarlo se le quitará.",
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
