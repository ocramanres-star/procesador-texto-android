package com.procesadortexto.shared.layout

import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.model.DocxModelReader
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Saltos de página comparados con una referencia (RNF-001): los .docx de
 * resources/maquetacion (generados con herramientas/generar_docx_maquetacion.py) y el
 * comienzo de cada página que da LibreOffice en referencia.txt.
 *
 * LibreOffice no es Word, pero imita su maquetación de .docx; cuando haya PDF de Word
 * se sustituye la referencia. Excepción: 03-tabla.docx usa Cambria y LibreOffice mide su
 * sustituta Caladea con otro alto de línea [SUP-F7], así que ahí solo se compara el número de páginas.
 */
class ReferenciaPaginacionTest {
    private val dir = File("src/desktopTest/resources/maquetacion")
    private val soloNumeroDePaginas = setOf("03-tabla.docx")

    @Test
    fun mismosSaltosDePaginaQueLaReferencia() {
        val referencia = dir.resolve("referencia.txt").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.split('|', limit = 3) }
            .groupBy({ it[0] }, { it[2].trim() })
        val motor = LayoutEngine(PruebaFuentes.catalogo)
        val fallos = mutableListOf<String>()
        for ((archivo, comienzos) in referencia) {
            val paginas = motor.layout(DocxModelReader.read(DocxDocument.open(dir.resolve(archivo).readBytes())))
            if (paginas.size != comienzos.size) {
                fallos += "$archivo: ${paginas.size} páginas, la referencia tiene ${comienzos.size}"
                continue
            }
            if (archivo in soloNumeroDePaginas) continue
            for ((i, pagina) in paginas.withIndex()) {
                val primera = pagina.items.filterIsInstance<TextItem>().groupBy { it.baseline }.toSortedMap().values.first()
                    .sortedBy { it.x }.joinToString(" ") { it.text }
                if (!primera.startsWith(comienzos[i])) fallos += "$archivo, página ${i + 1}: «${primera.take(20)}» en vez de «${comienzos[i]}»"
            }
        }
        assertEquals(6, referencia.size)
        if (fallos.isNotEmpty()) fail(fallos.joinToString("\n"))
    }
}
