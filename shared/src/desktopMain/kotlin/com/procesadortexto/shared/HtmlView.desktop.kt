package com.procesadortexto.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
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
import com.procesadortexto.shared.export.HtmlPage
import com.procesadortexto.shared.ui.HtmlTarget
import java.io.File
import java.nio.file.Files

/**
 * Modo visualización (RF-063) en Windows: no hay un visor web incluido sin añadir una dependencia
 * grande, así que la página se escribe en una carpeta temporal y se abre en el navegador.
 */
@Composable
actual fun HtmlView(page: HtmlPage, target: HtmlTarget?, zoom: Float, onExternalLink: (String) -> Unit, modifier: Modifier) {
    val index = remember(page) { writePage(page) }
    var failed by remember(page) { mutableStateOf(false) }
    fun open() {
        val uri = java.net.URI(index.toURI().toString() + (target?.let { "#${it.anchor}" } ?: ""))
        failed = runCatching { java.awt.Desktop.getDesktop().browse(uri) }.isFailure
    }
    LaunchedEffect(page, target) { open() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (failed) "No se ha podido abrir el navegador." else "El documento se ve en el navegador.", color = Color.DarkGray)
        Button(onClick = ::open) { Text("Abrir en el navegador") }
    }
}

private fun writePage(page: HtmlPage): File {
    val dir = Files.createTempDirectory("visualizacion").toFile()
    for ((path, bytes) in page.files) File(dir, path).apply { parentFile.mkdirs(); writeBytes(bytes); deleteOnExit() }
    return File(dir, "index.html").apply { writeText(page.html); deleteOnExit() }
}
