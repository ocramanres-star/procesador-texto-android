package com.procesadortexto.shared.docx

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Prueba de ida y vuelta sobre archivos reales (DOCX-001).
 *
 * Usa los .docx de src/desktopTest/resources/docx (generados con
 * herramientas/generar_docx_prueba.py) y, además, todos los .docx/.docm/.dotx que
 * haya en la carpeta pruebas/corpus-docx del repositorio. Ahí se irá formando el
 * corpus de 200 documentos reales que pide DOCX-001.
 */
class DocxRoundTripTest {
    private val fixtures = File("src/desktopTest/resources/docx")
    private val corpus = File("../pruebas/corpus-docx")

    private fun documentos(): List<File> = listOf(fixtures, corpus)
        .filter { it.isDirectory }
        .flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension.lowercase() in setOf("docx", "docm", "dotx", "dotm") }.toList() }
        .sortedBy { it.path }

    @Test
    fun hayDocumentosDePrueba() {
        assertTrue(documentos().size >= 4, "No se encuentran los .docx de prueba en ${fixtures.absolutePath}")
    }

    @Test
    fun abrirYGuardarNoPierdeNada() {
        val fallos = mutableListOf<String>()
        for (archivo in documentos()) {
            val original = archivo.readBytes()
            try {
                val doc = DocxDocument.open(original)
                val guardado = doc.save()
                val informe = RoundTripCheck.compare(original, guardado)
                if (!informe.isLossless) fallos += "${archivo.name}: ${informe.differences}"
                // Guardar dos veces seguidas da el mismo archivo (el guardado es estable).
                if (!DocxDocument.open(guardado).save().contentEquals(guardado)) fallos += "${archivo.name}: el segundo guardado es distinto"
            } catch (e: Exception) {
                fallos += "${archivo.name}: ${e.message}"
            }
        }
        if (fallos.isNotEmpty()) fail("Ida y vuelta con pérdidas:\n" + fallos.joinToString("\n"))
    }

    @Test
    fun todoElXmlSeInterpretaYSeReescribeIgual() {
        // Fuerza a interpretar todas las partes XML como hará la edición, y comprueba
        // que reescribirlas desde el árbol da exactamente los mismos bytes.
        for (archivo in documentos()) {
            val doc = DocxDocument.open(archivo.readBytes())
            for (part in doc.pkg.parts.filter { it.looksLikeXml && !it.isDirectory }) {
                val xml = part.xml ?: fail("${archivo.name}: no se ha podido interpretar ${part.name}")
                assertContentEquals(part.originalContent, xml.toBytes(), "${archivo.name}: ${part.name}")
            }
            assertTrue(RoundTripCheck.compare(archivo.readBytes(), doc.save()).isLossless, archivo.name)
        }
    }

    @Test
    fun comentariosRevisionesYPartesDesconocidas() {
        val original = File(fixtures, "comentarios-y-revisiones.docx").readBytes()
        val doc = DocxDocument.open(original)
        val inv = doc.inventory
        assertEquals(1, inv.commentCount, "DOCX-009")
        assertEquals(3, inv.revisionCount, "DOCX-010")
        assertTrue(inv.warnings.any { "DOCX-009" in it } && inv.warnings.any { "DOCX-010" in it })

        val reabierto = DocxDocument.open(doc.save())
        for (nombre in listOf("/word/comments.xml", "/word/extension/datos-desconocidos.bin", "/customXml/item2.xml")) {
            val antes = doc.pkg.part(nombre) ?: fail("Falta $nombre en el original")
            val despues = reabierto.pkg.part(nombre) ?: fail("Se ha perdido $nombre")
            assertContentEquals(antes.originalContent, despues.originalContent, nombre)
        }
        val rel = reabierto.pkg.relationships("/word/document.xml").single { it.id == "rIdDesconocida" }
        assertEquals("/word/extension/datos-desconocidos.bin", rel.targetPartName)
        assertEquals(3, reabierto.inventory.revisionCount)
    }

    @Test
    fun macrosSeConservan() {
        val doc = DocxDocument.open(File(fixtures, "macros.docm").readBytes())
        assertTrue(doc.inventory.hasMacros)
        assertTrue(doc.inventory.warnings.any { "DOCX-017" in it })
    }

    @Test
    fun zipConDescriptoresYCarpetas() {
        val original = File(fixtures, "estructura-zip-rara.docx").readBytes()
        val guardado = DocxDocument.open(original).save()
        assertTrue(RoundTripCheck.compare(original, guardado).isLossless)
        // Java, que es lo que usa Word como referencia de ZIP estándar, también lo lee.
        java.util.zip.ZipInputStream(guardado.inputStream()).use { zip ->
            var n = 0
            while (zip.nextEntry != null) n++
            assertEquals(DocxDocument.open(original).pkg.parts.size, n)
        }
    }
}
