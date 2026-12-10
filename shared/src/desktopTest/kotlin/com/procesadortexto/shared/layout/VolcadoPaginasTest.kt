package com.procesadortexto.shared.layout

import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.model.DocxModelReader
import java.io.File
import kotlin.test.Test

/**
 * Herramienta de desarrollo: si existe la variable VOLCAR_DOCX con una carpeta, escribe
 * para cada .docx el principio de cada página maquetada (archivo .paginas.txt al lado).
 * Sirve para comparar los saltos de página con una referencia (Word o LibreOffice).
 */
class VolcadoPaginasTest {
    @Test
    fun volcar() {
        val dir = System.getenv("VOLCAR_DOCX")?.let(::File) ?: return
        val engine = LayoutEngine(PruebaFuentes.catalogo)
        for (f in dir.listFiles().orEmpty().filter { it.extension == "docx" }.sortedBy { it.name }) {
            val model = DocxModelReader.read(DocxDocument.open(f.readBytes()))
            val pages = engine.layout(model)
            val sb = StringBuilder()
            for ((i, p) in pages.withIndex()) {
                val texts = p.items.filterIsInstance<TextItem>()
                val firstLine = texts.groupBy { it.baseline }.toSortedMap().values.firstOrNull()?.sortedBy { it.x }?.joinToString(" ") { it.text } ?: ""
                sb.append("Página ${i + 1}: ").append(firstLine.take(70)).append('\n')
            }
            File(dir, f.nameWithoutExtension + ".paginas.txt").writeText(sb.toString())
            // Detalle: línea base y comienzo de cada línea.
            val det = StringBuilder()
            for ((i, p) in pages.withIndex()) {
                for ((y, line) in p.items.filterIsInstance<TextItem>().groupBy { it.baseline }.toSortedMap()) {
                    det.append("${i + 1} ${"%.2f".format(y)} ${"%.2f".format(line.minOf { it.x })} ").append(line.sortedBy { it.x }.joinToString(" ") { it.text }.take(50)).append('\n')
                }
            }
            File(dir, f.nameWithoutExtension + ".lineas.txt").writeText(det.toString())
            // Imágenes: página, x, y, ancho y alto en puntos (para comparar posiciones, RF-027).
            val img = StringBuilder()
            for ((i, p) in pages.withIndex()) for (it in p.items.filterIsInstance<ImageItem>()) {
                img.append("${i + 1} ${"%.1f".format(it.x)} ${"%.1f".format(it.y)} ${"%.1f".format(it.width)} ${"%.1f".format(it.height)}\n")
            }
            File(dir, f.nameWithoutExtension + ".imagenes.txt").writeText(img.toString())
        }
    }
}
