package com.procesadortexto.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.DocxException
import com.procesadortexto.shared.docx.RoundTripCheck
import com.procesadortexto.shared.layout.LayoutEngine
import com.procesadortexto.shared.layout.PageLayout
import com.procesadortexto.shared.model.DocxModelReader
import com.procesadortexto.shared.ui.DocumentFonts
import com.procesadortexto.shared.ui.DocumentView
import com.procesadortexto.shared.ui.MAX_ZOOM
import com.procesadortexto.shared.ui.MIN_ZOOM
import com.procesadortexto.shared.ui.fitPageZoom
import com.procesadortexto.shared.ui.fitWidthZoom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Documento abierto: bytes originales (para comprobar la ida y vuelta), árbol .docx y páginas maquetadas. */
private class OpenedFile(
    val name: String,
    val original: ByteArray,
    val document: DocxDocument,
    val pages: List<PageLayout>,
    val warnings: List<String>,
)

/**
 * Pantalla de la Fase 2: abrir un .docx y verlo paginado como en Word (RF-014), con
 * zoom (RF-036) y contador de páginas (RF-035). Se mantiene "Guardar como" de la
 * Fase 1 para seguir comprobando que la ida y vuelta no pierde nada (DOCX-001).
 * La edición llega en la Fase 3.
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
    var zoom by remember { mutableFloatStateOf(1f) }
    var viewportWidth by remember { mutableFloatStateOf(0f) }
    var viewportHeight by remember { mutableFloatStateOf(0f) }
    var fitWidthPending by remember { mutableStateOf(false) }
    var warningsOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    fun show(text: String?, error: Boolean) {
        message = text
        messageIsError = error
    }

    fun open(picked: PickedFile) {
        busy = true
        show("Abriendo ${picked.name}…", error = false)
        scope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    val bytes = picked.read()
                    val doc = DocxDocument.open(bytes)
                    val model = DocxModelReader.read(doc)
                    val pages = LayoutEngine(DocumentFonts.catalog()).layout(model)
                    OpenedFile(picked.name, bytes, doc, pages, doc.inventory.warnings + model.notices)
                }
                opened = result
                listState.scrollToItem(0)
                fitWidthPending = true
                show(null, error = false)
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

    // Al abrir un documento, se ajusta al ancho de la página (RF-036).
    LaunchedEffect(fitWidthPending, viewportWidth) {
        if (fitWidthPending && viewportWidth > 100f) {
            zoom = minOf(1.5f, fitWidthZoom(opened?.pages?.firstOrNull(), viewportWidth))
            fitWidthPending = false
        }
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Barra superior provisional (la cinta de pestañas llega en la Fase 3, RF-015).
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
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
                    Text(
                        current?.name ?: AppInfo.NAME,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("v${AppInfo.VERSION}", style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
                }
                message?.let {
                    Text(
                        it,
                        color = if (messageIsError) MaterialTheme.colorScheme.error else Color(0xFF1B5E20),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                opened?.warnings?.takeIf { it.isNotEmpty() }?.let { warnings ->
                    // Avisos plegables: en un móvil en horizontal no deben quitar sitio a las páginas.
                    Column(Modifier.fillMaxWidth().background(Color(0xFFFFF8E1)).padding(horizontal = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (warningsOpen) "⚠ Avisos del documento" else "⚠ ${warnings.size} aviso(s): ${warnings.first()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF5D4037),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { warningsOpen = !warningsOpen }) { Text(if (warningsOpen) "Ocultar" else "Ver", maxLines = 1, softWrap = false) }
                        }
                        if (warningsOpen) {
                            for (w in warnings) Text("• $w", style = MaterialTheme.typography.bodySmall, color = Color(0xFF5D4037))
                        }
                    }
                }

                BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LaunchedEffect(maxWidth, maxHeight) {
                        viewportWidth = maxWidth.value
                        viewportHeight = maxHeight.value
                    }
                    val doc = opened
                    if (doc == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                if (busy) "Abriendo…" else "Abre un documento .docx para verlo con sus páginas, como en Word.",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    } else {
                        DocumentView(
                            pages = doc.pages,
                            zoom = zoom,
                            onZoomChange = { zoom = it },
                            listState = listState,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                // Barra inferior: página actual / total y zoom (RF-035, RF-036).
                val doc = opened
                val currentPage by remember { derivedStateOf { listState.firstVisibleItemIndex + 1 } }
                // Una sola línea: si no cabe, los controles de zoom se desplazan en horizontal.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (doc == null) "" else "Página ${currentPage.coerceAtMost(doc.pages.size)} de ${doc.pages.size}",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                    TextButton(enabled = doc != null, onClick = { zoom = fitPageZoom(doc?.pages?.firstOrNull(), viewportWidth, viewportHeight) }) {
                        Text("Página completa", maxLines = 1, softWrap = false)
                    }
                    TextButton(enabled = doc != null, onClick = { zoom = fitWidthZoom(doc?.pages?.firstOrNull(), viewportWidth) }) {
                        Text("Ancho de página", maxLines = 1, softWrap = false)
                    }
                    TextButton(onClick = { zoom = 1f }) { Text("100 %", maxLines = 1, softWrap = false) }
                    TextButton(onClick = { zoom = (zoom / 1.1f).coerceIn(MIN_ZOOM, MAX_ZOOM) }) { Text("−") }
                    Slider(
                        value = zoom,
                        onValueChange = { zoom = it },
                        valueRange = MIN_ZOOM..MAX_ZOOM,
                        modifier = Modifier.width(180.dp),
                    )
                    TextButton(onClick = { zoom = (zoom * 1.1f).coerceIn(MIN_ZOOM, MAX_ZOOM) }) { Text("+") }
                    Text("${(zoom * 100).roundToInt()} %", style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

/** "informe.docx" → "informe (copia).docx" */
internal fun suggestedCopyName(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0) name.substring(0, dot) + " (copia)" + name.substring(dot) else "$name (copia).docx"
}
