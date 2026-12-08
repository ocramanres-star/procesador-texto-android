package com.procesadortexto.shared.docx.zip

import java.io.ByteArrayOutputStream
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

internal actual object Deflate {
    actual fun inflate(data: ByteArray, expectedSize: Int): ByteArray {
        val inflater = Inflater(true)
        try {
            // Con nowrap=true, Inflater necesita un byte de relleno al final de la entrada.
            inflater.setInput(data.copyOf(data.size + 1))
            val out = ByteArrayOutputStream(expectedSize.coerceIn(64, 64 * 1024 * 1024))
            val buffer = ByteArray(64 * 1024)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    throw ZipFormatException("Datos comprimidos incompletos")
                }
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        } catch (e: DataFormatException) {
            throw ZipFormatException("Datos comprimidos dañados: ${e.message}")
        } finally {
            inflater.end()
        }
    }

    actual fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        try {
            deflater.setInput(data)
            deflater.finish()
            val out = ByteArrayOutputStream(data.size / 2 + 64)
            val buffer = ByteArray(64 * 1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buffer)
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }
}
