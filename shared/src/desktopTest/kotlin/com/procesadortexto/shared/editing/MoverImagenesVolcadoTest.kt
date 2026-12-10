package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.layout.ImageItem
import com.procesadortexto.shared.layout.PruebaFuentes
import java.io.File
import kotlin.test.Test

/**
 * Herramienta de desarrollo (RF-027): si existe la variable MOVER_DOCX con una carpeta de entrada y
 * MOVER_SALIDA con otra, abre cada .docx, mueve su primera imagen flotante varias veces (y la
 * vuelve a poner en línea y flotante) y guarda cada resultado con un .esperado.txt con dónde la
 * dibuja la app ("página x y ancho alto"), para comparar con LibreOffice o Word.
 */
class MoverImagenesVolcadoTest {
    @Test
    fun volcar() {
        val input = System.getenv("MOVER_DOCX")?.let(::File) ?: return
        val output = System.getenv("MOVER_SALIDA")?.let(::File) ?: return
        output.mkdirs()
        val moves = listOf("d1" to (30f to 40f), "d2" to (-25f to 160f), "d3" to (60f to -120f), "d4" to (0f to 520f))
        for (f in input.listFiles().orEmpty().filter { it.extension == "docx" }.sortedBy { it.name }) {
            for ((tag, mv) in moves) {
                val e = DocxEditor(DocxDocument.open(f.readBytes()), PruebaFuentes.catalogo)
                val (page, item) = e.pages.withIndex().firstNotNullOfOrNull { (k, p) ->
                    p.items.filterIsInstance<ImageItem>().firstOrNull { it.floating }?.let { k to it }
                } ?: continue
                e.select(e.imageSelection(item.paragraph, item.offset) ?: continue)
                var targetPage = page
                var y = item.y + mv.second
                // Al pasar del final de la página sigue en la siguiente, como al arrastrar.
                while (y > e.pages[targetPage].height && targetPage < e.pages.lastIndex) { y -= e.pages[targetPage].height; targetPage++ }
                y = y.coerceIn(0f, e.pages[targetPage].height - item.height)
                val x = (item.x + mv.first).coerceIn(0f, e.pages[targetPage].width - item.width)
                if (!e.moveFloatingImageTo(targetPage, x, y)) continue
                val name = f.nameWithoutExtension + "_" + tag
                File(output, "$name.docx").writeBytes(e.document.save())
                // Lo que dibuja la app al volver a abrir lo guardado.
                val again = DocxEditor(DocxDocument.open(File(output, "$name.docx").readBytes()), PruebaFuentes.catalogo)
                val sb = StringBuilder()
                for ((k, p) in again.pages.withIndex()) for (it in p.items.filterIsInstance<ImageItem>()) {
                    sb.append("${k + 1} ${"%.1f".format(it.x)} ${"%.1f".format(it.y)} ${"%.1f".format(it.width)} ${"%.1f".format(it.height)}\n")
                }
                File(output, "$name.imagenes.txt").writeText(sb.toString())
                File(output, "$name.pedido.txt").writeText("${targetPage + 1} ${"%.1f".format(x)} ${"%.1f".format(y)} ${"%.1f".format(item.width)} ${"%.1f".format(item.height)}\n")
            }
        }
    }
}
