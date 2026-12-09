package com.procesadortexto.shared.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.procesadortexto.shared.App
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test

/**
 * Herramienta de desarrollo: CAPTURAR_APP=<archivo.docx> dibuja la app completa con ese
 * documento abierto, al tamaño de un móvil en horizontal (2400 × 1080 px, densidad 2,75),
 * y guarda la imagen junto al archivo.
 */
class CapturaAppTest {
    @Test
    fun capturar() {
        val doc = System.getenv("CAPTURAR_APP")?.let(::File) ?: return
        val w = System.getenv("CAPTURAR_ANCHO")?.toInt() ?: 2296
        val h = System.getenv("CAPTURAR_ALTO")?.toInt() ?: 1080
        val files = object : FileAccess {
            override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
            override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
        }
        ImageComposeScene(w, h, Density(2.75f, System.getenv("CAPTURAR_ESCALA")?.toFloat() ?: 1f)) {
            // CAPTURAR_INTERFAZ: contenido de interfaz.json (p. ej. con paneles abiertos).
            val storage = com.procesadortexto.shared.config.MemoryConfigStorage().also { st -> System.getenv("CAPTURAR_INTERFAZ")?.let { st.files["interfaz.json"] = it } }
            App(files, PickedFile(doc.name) { doc.readBytes() }, storage)
        }.use { scene ->
            var t = 0L
            repeat(60) {
                scene.render(t)
                Thread.sleep(100)
                t += 100_000_000
            }
            val img = scene.render(t)
            File(doc.parentFile, doc.nameWithoutExtension + ".app.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }
}
