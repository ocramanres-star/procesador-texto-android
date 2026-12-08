package com.procesadortexto.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.DocxException
import com.procesadortexto.shared.docx.DocxInventory
import com.procesadortexto.shared.docx.RoundTripCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Estado de la pantalla de prueba de la Fase 1. */
private class OpenedFile(val name: String, val original: ByteArray, val document: DocxDocument, val inventory: DocxInventory)

/**
 * Pantalla provisional de la Fase 1: abrir un .docx y guardarlo con otro nombre
 * para comprobar en la tablet que la ida y vuelta no pierde nada (DOCX-001).
 * Todavía no muestra el contenido del documento: eso llega con la maquetación (Fase 2).
 *
 * [incomingFile] es un archivo recibido desde "Abrir con" de Android (RF-002).
 */
@Composable
fun App(files: FileAccess, incomingFile: PickedFile? = null) {
    val scope = rememberCoroutineScope()
    var opened by remember { mutableStateOf<OpenedFile?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }

    fun show(text: String, error: Boolean) {
        message = text
        messageIsError = error
    }

    fun open(picked: PickedFile) {
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    val bytes = picked.read()
                    val doc = DocxDocument.open(bytes)
                    OpenedFile(picked.name, bytes, doc, doc.inventory)
                }
                opened = result
                show("Abierto: ${picked.name}", error = false)
            } catch (e: DocxException) {
                show(e.message ?: "No se ha podido abrir el archivo.", error = true)
            } catch (e: Exception) {
                show("No se ha podido abrir el archivo: ${e.message}", error = true)
            } finally {
                busy = false
            }
        }
    }

    fun saveAs(file: OpenedFile, target: SaveTarget) {
        busy = true
        scope.launch {
            try {
                val report = withContext(Dispatchers.Default) {
                    val bytes = file.document.save()
                    // Antes de escribir, se comprueba que no se pierde nada (DOCX-001).
                    val check = RoundTripCheck.compare(file.original, bytes)
                    if (check.isLossless) target.write(bytes)
                    check
                }
                if (report.isLossless) {
                    show("Guardado como ${target.name}. Ida y vuelta comprobada: no se ha perdido nada.", error = false)
                } else {
                    show("No se ha guardado porque se perdería información:\n" + report.differences.joinToString("\n"), error = true)
                }
            } catch (e: Exception) {
                show("No se ha podido guardar: ${e.message}", error = true)
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(incomingFile) {
        incomingFile?.let { open(it) }
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(AppInfo.NAME, style = MaterialTheme.typography.headlineLarge)
                Text(
                    "Versión ${AppInfo.VERSION} · ${platformName()} · Fase 1: abrir y guardar .docx sin pérdidas",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(enabled = !busy, onClick = { files.pickFileToOpen { it?.let(::open) } }) {
                        Text("Abrir .docx…")
                    }
                    val current = opened
                    OutlinedButton(
                        enabled = !busy && current != null,
                        onClick = {
                            if (current != null) {
                                files.pickSaveTarget(suggestedCopyName(current.name)) { target -> target?.let { saveAs(current, it) } }
                            }
                        },
                    ) {
                        Text("Guardar como…")
                    }
                }
                if (busy) Text("Trabajando…", style = MaterialTheme.typography.bodyMedium)
                message?.let {
                    Text(
                        it,
                        color = if (messageIsError) MaterialTheme.colorScheme.error else Color(0xFF1B5E20),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                opened?.let { Summary(it) }
            }
        }
    }
}

@Composable
private fun Summary(file: OpenedFile) {
    val inv = file.inventory
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(file.name, style = MaterialTheme.typography.titleLarge)
        Text("Párrafos en el documento principal: ${inv.paragraphCount}")
        Text("Partes del paquete: ${inv.partCount} (${inv.totalUncompressedSize / 1024} KB sin comprimir)")
        Text("Comentarios: ${inv.commentCount} · Revisiones: ${inv.revisionCount}")
        for (warning in inv.warnings) Text("⚠ $warning", color = MaterialTheme.colorScheme.tertiary)
        Text("Partes:", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        for (part in file.document.pkg.parts) {
            if (part.isDirectory) continue
            Text("${part.name} · ${part.size} bytes · ${part.contentType ?: "tipo desconocido"}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** "informe.docx" → "informe (copia).docx" */
internal fun suggestedCopyName(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0) name.substring(0, dot) + " (copia)" + name.substring(dot) else "$name (copia).docx"
}
