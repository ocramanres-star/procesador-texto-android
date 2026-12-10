package com.procesadortexto.shared.editing

/** Formatos de imagen que se pueden insertar (RF-012): los que Word guarda tal cual. */
enum class ImageFormat(val extension: String, val contentType: String) {
    PNG("png", "image/png"),
    JPEG("jpeg", "image/jpeg"),
    GIF("gif", "image/gif"),
}

/** Lectura de la cabecera de una imagen: formato y tamaño en píxeles, sin decodificarla. */
object ImageFormats {
    fun format(b: ByteArray): ImageFormat? = when {
        b.size >= 24 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() -> ImageFormat.PNG
        b.size >= 4 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> ImageFormat.JPEG
        b.size >= 10 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte() -> ImageFormat.GIF
        else -> null
    }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    private fun be16(b: ByteArray, i: Int) = (u8(b, i) shl 8) or u8(b, i + 1)
    private fun be32(b: ByteArray, i: Int) = (be16(b, i) shl 16) or be16(b, i + 2)
    private fun le16(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8)

    /** Ancho y alto en píxeles, o null si la cabecera no se entiende. */
    fun pixelSize(b: ByteArray): Pair<Int, Int>? = when (format(b)) {
        ImageFormat.PNG -> be32(b, 16) to be32(b, 20)
        ImageFormat.GIF -> le16(b, 6) to le16(b, 8)
        ImageFormat.JPEG -> jpegSize(b)
        null -> null
    }?.takeIf { it.first > 0 && it.second > 0 }

    private fun jpegSize(b: ByteArray): Pair<Int, Int>? {
        var i = 2
        while (i + 9 < b.size) {
            if (u8(b, i) != 0xFF) { i++; continue }
            val marker = u8(b, i + 1)
            if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { i += 2; continue }
            val len = be16(b, i + 2)
            // SOF0-SOF15 salvo DHT (C4), JPG (C8) y DAC (CC): ahí está el tamaño.
            if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                return be16(b, i + 7) to be16(b, i + 5)
            }
            i += 2 + len
        }
        return null
    }
}
