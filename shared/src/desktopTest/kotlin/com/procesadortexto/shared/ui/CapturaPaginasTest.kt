package com.procesadortexto.shared.ui

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.LayoutEngine
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.model.DocxModelReader
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test

/**
 * Herramienta de desarrollo: si existe la variable CAPTURAR_DOCX con una carpeta, dibuja
 * la primera página de cada .docx con la misma vista que la app y la guarda como PNG.
 */
class CapturaPaginasTest {
    @Test
    fun capturar() {
        val dir = System.getenv("CAPTURAR_DOCX")?.let(::File) ?: return
        val engine = LayoutEngine(PruebaFuentes.catalogo)
        for (f in dir.listFiles().orEmpty().filter { it.extension == "docx" }.sortedBy { it.name }) {
            val pages = engine.layout(DocxModelReader.read(DocxDocument.open(f.readBytes())))
            val page = pages.first()
            val zoom = 1.5f
            val w = (page.width * zoom * PT_TO_DP).toInt() + 48
            val h = (page.height * zoom * PT_TO_DP).toInt() + 48
            ImageComposeScene(w, h, Density(1f)) {
                DocumentView(listOf(page), zoom, {}, rememberLazyListState())
            }.use { scene ->
                scene.render(0)
                val img = scene.render(1_000_000_000)
                File(dir, f.nameWithoutExtension + ".nuestra.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        }
    }
}
