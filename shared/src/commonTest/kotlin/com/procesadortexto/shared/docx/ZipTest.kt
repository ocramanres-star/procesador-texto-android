package com.procesadortexto.shared.docx

import com.procesadortexto.shared.docx.zip.Crc32
import com.procesadortexto.shared.docx.zip.ZipArchive
import com.procesadortexto.shared.docx.zip.ZipEntry
import com.procesadortexto.shared.docx.zip.ZipFormatException
import com.procesadortexto.shared.docx.zip.ZipReader
import com.procesadortexto.shared.docx.zip.ZipWriter
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Contenedor ZIP del .docx (DT-002, DOCX-001). */
class ZipTest {
    @Test
    fun crcConocido() {
        assertEquals(0xCBF43926.toInt(), Crc32.of("123456789".encodeToByteArray()))
    }

    @Test
    fun escribirYLeer() {
        val grande = ByteArray(200_000) { (it % 251).toByte() }
        val archivo = ZipArchive(
            listOf(
                ZipEntry.create("[Content_Types].xml", "<Types/>".encodeToByteArray()),
                ZipEntry.create("word/document.xml", "ñ".repeat(1000).encodeToByteArray()),
                ZipEntry.create("word/media/imagen.bin", grande),
                ZipEntry.create("vacío.txt", ByteArray(0)),
            ),
        )
        val leido = ZipReader.read(ZipWriter.write(archivo))
        assertEquals(archivo.entries.map { it.name }, leido.entries.map { it.name })
        for ((a, b) in archivo.entries.zip(leido.entries)) assertContentEquals(a.readContent(), b.readContent())
        // Reescribir lo leído sin tocarlo da exactamente el mismo archivo.
        assertContentEquals(ZipWriter.write(archivo), ZipWriter.write(leido))
    }

    @Test
    fun noEsUnZip() {
        assertFailsWith<ZipFormatException> { ZipReader.read("hola".encodeToByteArray()) }
        assertFailsWith<ZipFormatException> { ZipReader.read(ByteArray(0)) }
    }

    @Test
    fun zipTruncado() {
        val bytes = ZipWriter.write(ZipArchive(listOf(ZipEntry.create("a.xml", ByteArray(5000) { it.toByte() }))))
        // Quitar bytes del principio rompe las cabeceras locales.
        assertFailsWith<ZipFormatException> { ZipReader.read(bytes.copyOfRange(100, bytes.size)) }
    }
}
