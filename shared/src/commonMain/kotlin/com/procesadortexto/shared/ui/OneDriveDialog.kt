package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.cloud.DriveItem

/**
 * OneDrive (Microsoft Graph): entrar con un código, recorrer las carpetas y abrir un .docx o
 * guardar el documento activo en la carpeta elegida (Archivo > Abrir desde OneDrive y Guardar en
 * OneDrive). Ocram (2026-12-11): el proveedor de OneDrive de Android no deja escribir .docx.
 */
@Composable
fun OneDriveDialog(state: AppState, mode: OneDriveMode) {
    val client = state.oneDrive ?: return
    @Suppress("UNUSED_VARIABLE") val v = state.oneDriveVersion
    val close = { state.oneDriveMode = null; state.cancelOneDriveLogin() }
    // Carpetas abiertas, desde la raíz: (id, nombre).
    var path by remember { mutableStateOf(listOf<Pair<String?, String>>(null to "OneDrive")) }
    var items by remember { mutableStateOf<List<DriveItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf(state.doc?.name ?: "Documento.docx") }
    val signedIn = client.signedIn
    LaunchedEffect(path, signedIn, state.oneDriveVersion) {
        items = null
        error = null
        if (signedIn) {
            runCatching { state.oneDriveList(path.last().first) }
                .onSuccess { items = it }
                .onFailure { error = it.message }
        }
    }
    val folder = path.last().first
    val save = { state.saveToOneDrive(folder, name.trim()) }
    MovableDialog(
        title = if (mode == OneDriveMode.OPEN) "Abrir desde OneDrive" else "Guardar en OneDrive",
        onDismiss = close,
        onConfirm = if (mode == OneDriveMode.SAVE && signedIn) save else null,
        maxWidth = 640,
        buttons = {
            if (signedIn) TextButton(onClick = state::signOutOneDrive) { Text("Salir de la cuenta") }
            TextButton(onClick = close) { Text("Cancelar") }
            if (mode == OneDriveMode.SAVE && signedIn) TextButton(enabled = name.isNotBlank(), onClick = save) { Text("Guardar aquí") }
        },
    ) {
        val login = state.oneDriveLogin
        when {
            login != null -> {
                Text("Abre ${login.url} (se ha abierto en el navegador) y escribe este código:")
                SelectionContainer { Text(login.userCode, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary) }
                Text("Esperando a que entres con tu cuenta de Microsoft…", color = MaterialTheme.colorScheme.outline)
                TextButton(onClick = { state.uriOpener?.invoke(login.url) }) { Text("Volver a abrir la página") }
            }
            !signedIn -> {
                Text("Para abrir y guardar en OneDrive hay que entrar con tu cuenta de Microsoft. La app no ve tu contraseña: se entra en la página de Microsoft con un código.")
                TextButton(onClick = state::signInOneDrive) { Text("Entrar en OneDrive") }
            }
            else -> {
                client.account?.let { Text("Cuenta: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline) }
                // Ruta: cada parte lleva a su carpeta.
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    for ((k, p) in path.withIndex()) {
                        if (k > 0) Text("›")
                        TextButton(onClick = { path = path.take(k + 1) }) { Text(p.second, maxLines = 1) }
                    }
                }
                Box(Modifier.fillMaxWidth().heightIn(max = 320.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        val list = items
                        when {
                            error != null -> Text(error!!, Modifier.padding(10.dp), color = MaterialTheme.colorScheme.error)
                            list == null -> Text("Cargando…", Modifier.padding(10.dp), color = MaterialTheme.colorScheme.outline)
                            list.isEmpty() -> Text("Carpeta vacía.", Modifier.padding(10.dp), color = MaterialTheme.colorScheme.outline)
                            else -> for (it in list) {
                                val word = it.name.lowercase().let { n -> n.endsWith(".docx") || n.endsWith(".docm") || n.endsWith(".dotx") || n.endsWith(".dotm") }
                                val usable = it.folder || (mode == OneDriveMode.OPEN && word) || mode == OneDriveMode.SAVE
                                Text(
                                    (if (it.folder) "📁 " else "📄 ") + it.name,
                                    maxLines = 1,
                                    color = if (usable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.fillMaxWidth()
                                        .background(if (!it.folder && mode == OneDriveMode.SAVE && it.name == name) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                        .clickable(enabled = usable) {
                                            when {
                                                it.folder -> path = path + (it.id to it.name)
                                                mode == OneDriveMode.OPEN -> state.openFromOneDrive(it.id, it.name)
                                                else -> name = it.name
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
                if (mode == OneDriveMode.SAVE) {
                    OutlinedTextField(name, { name = it }, label = { Text("Nombre del archivo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (items?.any { !it.folder && it.name.equals(name.trim(), ignoreCase = true) } == true) {
                        Text("Ya hay un archivo con ese nombre: se sustituirá.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/**
 * Guardar en OneDrive (Ocram, 2026-12-14): OneDrive no deja que otras apps sobrescriban sus
 * archivos, así que Guardar envía una copia a la app de OneDrive. Recuerda la carpeta de cada
 * documento y la copia al portapapeles para buscarla allí.
 */
@Composable
fun OneDriveSendDialog(state: AppState, send: AppState.OneDriveSend) {
    var folder by remember { mutableStateOf(state.oneDriveFolder(send.doc.location)) }
    val go = { state.sendToOneDrive(send, folder) }
    MovableDialog(
        title = if (send.pdf) "Enviar el PDF a OneDrive" else "Guardar en OneDrive",
        onDismiss = { state.oneDriveSend = null },
        onConfirm = { go() },
        buttons = {
            TextButton(onClick = { state.oneDriveSend = null }) { Text("Cancelar") }
            TextButton(onClick = { go() }) { Text("Enviar a OneDrive") }
        },
    ) {
        Text(
            "OneDrive no deja que otras apps guarden encima de sus archivos. Se abrirá la app de OneDrive con una copia " +
                "de \"${if (send.pdf) com.procesadortexto.shared.export.PdfExport.pdfName(send.doc.name) else send.doc.name}\": " +
                "elige la carpeta y, si pregunta, sustituye el archivo.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = folder,
            onValueChange = { folder = it.replace("\n", "") },
            label = { Text("Carpeta en OneDrive (se recuerda para este documento)") },
            placeholder = { Text("Por ejemplo: Documentos/Clases") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
