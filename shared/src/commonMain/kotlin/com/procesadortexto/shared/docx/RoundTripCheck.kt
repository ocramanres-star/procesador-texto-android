package com.procesadortexto.shared.docx

import com.procesadortexto.shared.docx.zip.ZipEntry
import com.procesadortexto.shared.docx.zip.ZipFormatException
import com.procesadortexto.shared.docx.zip.ZipReader

/**
 * Prueba de ida y vuelta (DOCX-001): compara el archivo original con el guardado y
 * enumera cualquier diferencia en las partes del paquete.
 *
 * Exige que estén las mismas entradas, en el mismo orden y con el mismo contenido
 * descomprimido byte a byte. Es más estricta que "ningún elemento XML perdido": no
 * se admite ni un espacio de diferencia en las partes que la app no ha editado.
 */
object RoundTripCheck {
    data class Report(val differences: List<String>) {
        val isLossless: Boolean get() = differences.isEmpty()
    }

    fun compare(original: ByteArray, saved: ByteArray): Report {
        val before = try {
            ZipReader.read(original).entries
        } catch (e: ZipFormatException) {
            return Report(listOf("El original no se puede leer: ${e.message}"))
        }
        val after = try {
            ZipReader.read(saved).entries
        } catch (e: ZipFormatException) {
            return Report(listOf("El archivo guardado no se puede leer: ${e.message}"))
        }

        val differences = mutableListOf<String>()
        val afterByName = after.associateBy { it.name }
        val beforeNames = before.map { it.name }.toSet()

        for (entry in before) {
            val other = afterByName[entry.name]
            if (other == null) {
                differences += "Falta la parte ${entry.name}"
                continue
            }
            val same = try {
                contentOf(entry).contentEquals(contentOf(other))
            } catch (e: ZipFormatException) {
                differences += "No se puede leer ${entry.name}: ${e.message}"
                continue
            }
            if (!same) differences += "La parte ${entry.name} ha cambiado"
        }
        for (entry in after) {
            if (entry.name !in beforeNames) differences += "Parte nueva inesperada: ${entry.name}"
        }
        if (differences.isEmpty() && before.map { it.name } != after.map { it.name }) {
            differences += "Las partes están en otro orden"
        }
        return Report(differences)
    }

    /** Contenido descomprimido; si el método no se admite, los bytes comprimidos. */
    private fun contentOf(entry: ZipEntry): ByteArray =
        if (entry.method == ZipEntry.METHOD_STORED || entry.method == ZipEntry.METHOD_DEFLATED) entry.readContent()
        else entry.compressedData
}
