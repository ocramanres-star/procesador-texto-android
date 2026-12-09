package com.procesadortexto.shared.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType

/** Datos del cuadro Insertar hipervínculo (RF-037): lo que hay en el cursor al abrirlo. */
class HyperlinkPrompt(val text: String, val address: String, val editing: Boolean)

/**
 * Cuadro Insertar/Modificar hipervínculo (Ctrl+K), como el de Word reducido a lo esencial:
 * texto que se mostrará y dirección (web, correo o "#marcador"). Se puede mover (RF-056).
 */
@Composable
fun HyperlinkDialog(
    prompt: HyperlinkPrompt,
    onAccept: (text: String, address: String) -> Unit,
    onRemove: () -> Unit,
    onClose: () -> Unit,
) {
    var text by remember(prompt) { mutableStateOf(prompt.text) }
    var address by remember(prompt) { mutableStateOf(prompt.address) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(prompt) { runCatching { focus.requestFocus() } }
    val accept = {
        if (address.isNotBlank()) {
            onClose()
            onAccept(text, address)
        }
    }
    MovableDialog(
        onConfirm = accept,
        title = if (prompt.editing) "Modificar hipervínculo" else "Insertar hipervínculo",
        onDismiss = onClose,
        buttons = {
            if (prompt.editing) TextButton(onClick = { onClose(); onRemove() }) { Text("Quitar vínculo") }
            TextButton(onClick = onClose) { Text("Cancelar") }
            TextButton(enabled = address.isNotBlank(), onClick = accept) { Text("Aceptar") }
        },
        maxWidth = 480,
    ) {
        OutlinedTextField(
            text, { text = it.replace("\n", "") },
            label = { Text("Texto que se mostrará") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            address, { address = it.replace("\n", "") },
            label = { Text("Dirección (web, correo o #marcador)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
    }
}
