package com.procesadortexto.shared.docx.zip

/** El archivo no es un ZIP válido o usa algo que este lector no admite. */
class ZipFormatException(message: String) : Exception(message)

/**
 * Una entrada del ZIP tal como estaba en el archivo original.
 *
 * Se guardan los bytes comprimidos sin tocar: al volver a guardar, una entrada que
 * la app no ha modificado se copia tal cual, sin descomprimir ni recomprimir
 * (DOCX-001). Los metadatos (fecha, atributos, campos extra) también se conservan.
 */
class ZipEntry internal constructor(
    /** Nombre dentro del ZIP, p. ej. "word/document.xml". */
    val name: String,
    internal val nameBytes: ByteArray,
    /** 0 = sin comprimir, 8 = Deflate. Otros métodos se conservan pero no se pueden leer. */
    val method: Int,
    internal val flags: Int,
    internal val versionMadeBy: Int,
    internal val versionNeeded: Int,
    internal val dosTime: Int,
    internal val dosDate: Int,
    val crc32: Int,
    internal val compressedData: ByteArray,
    val uncompressedSize: Long,
    internal val localExtra: ByteArray,
    internal val centralExtra: ByteArray,
    internal val comment: ByteArray,
    internal val internalAttributes: Int,
    internal val externalAttributes: Int,
) {
    val compressedSize: Long get() = compressedData.size.toLong()

    /** true si la entrada está cifrada (bit 0 de los indicadores). */
    val isEncrypted: Boolean get() = flags and 1 != 0

    /** Contenido descomprimido. Comprueba el CRC para detectar archivos dañados. */
    fun readContent(): ByteArray {
        if (isEncrypted) throw ZipFormatException("La entrada \"$name\" está cifrada")
        val data = when (method) {
            METHOD_STORED -> compressedData.copyOf()
            METHOD_DEFLATED -> Deflate.inflate(compressedData, uncompressedSize.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            else -> throw ZipFormatException("La entrada \"$name\" usa un método de compresión no admitido ($method)")
        }
        if (Crc32.of(data) != crc32) throw ZipFormatException("La entrada \"$name\" está dañada (CRC incorrecto)")
        return data
    }

    /**
     * Devuelve una copia con contenido nuevo, comprimido con Deflate. Conserva el
     * nombre, la fecha y los atributos de la entrada original.
     */
    fun withContent(content: ByteArray): ZipEntry {
        val compressed = Deflate.deflate(content)
        return ZipEntry(
            name = name,
            nameBytes = nameBytes,
            method = METHOD_DEFLATED,
            flags = flags and FLAG_DATA_DESCRIPTOR.inv(),
            versionMadeBy = versionMadeBy,
            versionNeeded = maxOf(versionNeeded, 20),
            dosTime = dosTime,
            dosDate = dosDate,
            crc32 = Crc32.of(content),
            compressedData = compressed,
            uncompressedSize = content.size.toLong(),
            localExtra = localExtra,
            centralExtra = centralExtra,
            comment = comment,
            internalAttributes = internalAttributes,
            externalAttributes = externalAttributes,
        )
    }

    companion object {
        const val METHOD_STORED = 0
        const val METHOD_DEFLATED = 8
        internal const val FLAG_DATA_DESCRIPTOR = 1 shl 3
        internal const val FLAG_UTF8 = 1 shl 11

        // 1980-01-01 00:00, la fecha mínima de ZIP.
        private const val DEFAULT_DOS_DATE = (0 shl 9) or (1 shl 5) or 1

        /** Crea una entrada nueva comprimida con Deflate. */
        fun create(name: String, content: ByteArray): ZipEntry {
            val nameBytes = name.encodeToByteArray()
            val ascii = nameBytes.all { it >= 0 }
            return ZipEntry(
                name = name,
                nameBytes = nameBytes,
                method = METHOD_STORED,
                flags = if (ascii) 0 else FLAG_UTF8,
                versionMadeBy = 20,
                versionNeeded = 20,
                dosTime = 0,
                dosDate = DEFAULT_DOS_DATE,
                crc32 = 0,
                compressedData = ByteArray(0),
                uncompressedSize = 0,
                localExtra = ByteArray(0),
                centralExtra = ByteArray(0),
                comment = ByteArray(0),
                internalAttributes = 0,
                externalAttributes = 0,
            ).withContent(content)
        }
    }
}

/** Contenido completo de un archivo ZIP, con las entradas en su orden original. */
class ZipArchive(val entries: List<ZipEntry>, internal val comment: ByteArray = ByteArray(0)) {
    fun entry(name: String): ZipEntry? = entries.firstOrNull { it.name == name }
}

/** CRC-32 (el de ZIP), implementado en código común. */
internal object Crc32 {
    private val table = IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
        c
    }

    fun of(data: ByteArray): Int {
        var crc = -1
        for (b in data) crc = table[(crc xor b.toInt()) and 0xFF] xor (crc ushr 8)
        return crc.inv()
    }
}

/** Lee un ZIP completo en memoria a partir de su directorio central. */
object ZipReader {
    private const val SIG_LOCAL = 0x04034b50
    private const val SIG_CENTRAL = 0x02014b50
    private const val SIG_EOCD = 0x06054b50
    private const val SIG_EOCD64 = 0x06064b50
    private const val SIG_EOCD64_LOCATOR = 0x07064b50

    fun read(bytes: ByteArray): ZipArchive {
        val eocd = findEndOfCentralDirectory(bytes)
            ?: throw ZipFormatException("No es un archivo ZIP (falta el directorio central)")
        var entryCount = bytes.u16(eocd + 10).toLong()
        var cdSize = bytes.u32(eocd + 12)
        var cdOffset = bytes.u32(eocd + 16)
        val commentLength = bytes.u16(eocd + 20)
        val comment = bytes.copyOfRangeChecked(eocd + 22, eocd + 22 + commentLength)

        // ZIP64: el directorio central está descrito en otro registro.
        if (entryCount == 0xFFFFL || cdSize == 0xFFFFFFFFL || cdOffset == 0xFFFFFFFFL) {
            val locator = eocd - 20
            if (locator >= 0 && bytes.s32(locator) == SIG_EOCD64_LOCATOR) {
                val eocd64 = bytes.u64(locator + 8).toIntChecked()
                if (bytes.s32(eocd64) != SIG_EOCD64) throw ZipFormatException("Registro ZIP64 dañado")
                entryCount = bytes.u64(eocd64 + 32)
                cdSize = bytes.u64(eocd64 + 40)
                cdOffset = bytes.u64(eocd64 + 48)
            }
        }

        // Algunos programas anteponen datos al ZIP: se corrige el desplazamiento.
        val shift = (eocd.toLong() - cdSize - cdOffset).let { if (it > 0 && bytes.s32((cdOffset + it).toIntChecked()) == SIG_CENTRAL) it else 0L }

        val entries = ArrayList<ZipEntry>()
        var p = (cdOffset + shift).toIntChecked()
        for (i in 0 until entryCount) {
            if (bytes.s32(p) != SIG_CENTRAL) throw ZipFormatException("Directorio central dañado")
            val versionMadeBy = bytes.u16(p + 4)
            val versionNeeded = bytes.u16(p + 6)
            val flags = bytes.u16(p + 8)
            val method = bytes.u16(p + 10)
            val dosTime = bytes.u16(p + 12)
            val dosDate = bytes.u16(p + 14)
            val crc = bytes.s32(p + 16)
            var compressedSize = bytes.u32(p + 20)
            var uncompressedSize = bytes.u32(p + 24)
            val nameLength = bytes.u16(p + 28)
            val extraLength = bytes.u16(p + 30)
            val commentLen = bytes.u16(p + 32)
            val internalAttributes = bytes.u16(p + 36)
            val externalAttributes = bytes.s32(p + 38)
            var localOffset = bytes.u32(p + 42)
            val nameBytes = bytes.copyOfRangeChecked(p + 46, p + 46 + nameLength)
            val centralExtra = bytes.copyOfRangeChecked(p + 46 + nameLength, p + 46 + nameLength + extraLength)
            val entryComment = bytes.copyOfRangeChecked(p + 46 + nameLength + extraLength, p + 46 + nameLength + extraLength + commentLen)
            p += 46 + nameLength + extraLength + commentLen

            // Campo extra ZIP64 (id 0x0001): tamaños y desplazamiento reales.
            findExtraField(centralExtra, 0x0001)?.let { (start, length) ->
                var q = start
                val end = start + length
                if (uncompressedSize == 0xFFFFFFFFL && q + 8 <= end) { uncompressedSize = centralExtra.u64(q); q += 8 }
                if (compressedSize == 0xFFFFFFFFL && q + 8 <= end) { compressedSize = centralExtra.u64(q); q += 8 }
                if (localOffset == 0xFFFFFFFFL && q + 8 <= end) { localOffset = centralExtra.u64(q) }
            }

            val local = (localOffset + shift).toIntChecked()
            if (bytes.s32(local) != SIG_LOCAL) throw ZipFormatException("Cabecera local dañada")
            val localNameLength = bytes.u16(local + 26)
            val localExtraLength = bytes.u16(local + 28)
            val localExtra = bytes.copyOfRangeChecked(local + 30 + localNameLength, local + 30 + localNameLength + localExtraLength)
            val dataStart = local + 30 + localNameLength + localExtraLength
            val data = bytes.copyOfRangeChecked(dataStart, dataStart + compressedSize.toIntChecked())

            entries += ZipEntry(
                name = decodeName(nameBytes, flags),
                nameBytes = nameBytes,
                method = method,
                flags = flags,
                versionMadeBy = versionMadeBy,
                versionNeeded = versionNeeded,
                dosTime = dosTime,
                dosDate = dosDate,
                crc32 = crc,
                compressedData = data,
                uncompressedSize = uncompressedSize,
                localExtra = localExtra,
                centralExtra = centralExtra,
                comment = entryComment,
                internalAttributes = internalAttributes,
                externalAttributes = externalAttributes,
            )
        }
        return ZipArchive(entries, comment)
    }

    private fun findEndOfCentralDirectory(bytes: ByteArray): Int? {
        val lowest = maxOf(0, bytes.size - 22 - 0xFFFF)
        var i = bytes.size - 22
        while (i >= lowest) {
            if (bytes.s32(i) == SIG_EOCD && i + 22 + bytes.u16(i + 20) <= bytes.size) return i
            i--
        }
        return null
    }

    private fun decodeName(nameBytes: ByteArray, flags: Int): String {
        // Los nombres de un .docx son ASCII; si no, se intenta UTF-8 y, si falla, CP437 aproximado (latin-1).
        return if (flags and ZipEntry.FLAG_UTF8 != 0 || nameBytes.all { it >= 0 }) {
            nameBytes.decodeToString()
        } else {
            try {
                nameBytes.decodeToString(throwOnInvalidSequence = true)
            } catch (_: CharacterCodingException) {
                String(CharArray(nameBytes.size) { (nameBytes[it].toInt() and 0xFF).toChar() })
            }
        }
    }
}

/** Escribe un ZIP en memoria. No usa descriptores de datos: los tamaños van en la cabecera. */
object ZipWriter {
    fun write(archive: ZipArchive): ByteArray {
        val out = ByteSink()
        val offsets = LongArray(archive.entries.size)
        archive.entries.forEachIndexed { index, e ->
            offsets[index] = out.size.toLong()
            requireZip32(out.size.toLong() + e.compressedSize + 30 + e.nameBytes.size + e.localExtra.size, e.name)
            val localExtra = removeExtraField(e.localExtra, 0x0001)
            out.u32(0x04034b50)
            out.u16(e.versionNeeded)
            out.u16(e.flags and ZipEntry.FLAG_DATA_DESCRIPTOR.inv())
            out.u16(e.method)
            out.u16(e.dosTime)
            out.u16(e.dosDate)
            out.s32(e.crc32)
            out.u32(e.compressedSize)
            out.u32(e.uncompressedSize)
            out.u16(e.nameBytes.size)
            out.u16(localExtra.size)
            out.bytes(e.nameBytes)
            out.bytes(localExtra)
            out.bytes(e.compressedData)
        }
        val cdStart = out.size.toLong()
        archive.entries.forEachIndexed { index, e ->
            val centralExtra = removeExtraField(e.centralExtra, 0x0001)
            out.u32(0x02014b50)
            out.u16(e.versionMadeBy)
            out.u16(e.versionNeeded)
            out.u16(e.flags and ZipEntry.FLAG_DATA_DESCRIPTOR.inv())
            out.u16(e.method)
            out.u16(e.dosTime)
            out.u16(e.dosDate)
            out.s32(e.crc32)
            out.u32(e.compressedSize)
            out.u32(e.uncompressedSize)
            out.u16(e.nameBytes.size)
            out.u16(centralExtra.size)
            out.u16(e.comment.size)
            out.u16(0) // disco
            out.u16(e.internalAttributes)
            out.s32(e.externalAttributes)
            out.u32(offsets[index])
            out.bytes(e.nameBytes)
            out.bytes(centralExtra)
            out.bytes(e.comment)
        }
        val cdSize = out.size.toLong() - cdStart
        if (archive.entries.size > 0xFFFE) throw ZipFormatException("Demasiadas entradas en el archivo")
        requireZip32(out.size.toLong(), "directorio central")
        out.u32(0x06054b50)
        out.u16(0)
        out.u16(0)
        out.u16(archive.entries.size)
        out.u16(archive.entries.size)
        out.u32(cdSize)
        out.u32(cdStart)
        out.u16(archive.comment.size)
        out.bytes(archive.comment)
        return out.toByteArray()
    }

    private fun requireZip32(value: Long, what: String) {
        if (value >= 0xFFFFFFFFL) throw ZipFormatException("Archivo demasiado grande para guardarlo ($what)")
    }
}

// ---- Utilidades binarias (little-endian) ----

private fun ByteArray.u8(i: Int): Int {
    if (i < 0 || i >= size) throw ZipFormatException("Archivo ZIP truncado")
    return this[i].toInt() and 0xFF
}

private fun ByteArray.u16(i: Int): Int = u8(i) or (u8(i + 1) shl 8)
private fun ByteArray.s32(i: Int): Int = u16(i) or (u16(i + 2) shl 16)
private fun ByteArray.u32(i: Int): Long = s32(i).toLong() and 0xFFFFFFFFL
private fun ByteArray.u64(i: Int): Long = u32(i) or (u32(i + 4) shl 32)

private fun ByteArray.copyOfRangeChecked(from: Int, to: Int): ByteArray {
    if (from < 0 || to < from || to > size) throw ZipFormatException("Archivo ZIP truncado")
    return copyOfRange(from, to)
}

private fun Long.toIntChecked(): Int {
    if (this < 0 || this > Int.MAX_VALUE) throw ZipFormatException("Archivo ZIP demasiado grande o dañado")
    return toInt()
}

/** Busca un campo extra por su id; devuelve (inicio de los datos, longitud). */
private fun findExtraField(extra: ByteArray, id: Int): Pair<Int, Int>? {
    var p = 0
    while (p + 4 <= extra.size) {
        val fieldId = extra.u16(p)
        val length = extra.u16(p + 2)
        if (fieldId == id) return (p + 4) to minOf(length, extra.size - p - 4)
        p += 4 + length
    }
    return null
}

/** Quita un campo extra (se usa para el de ZIP64, que deja de ser válido al reescribir). */
private fun removeExtraField(extra: ByteArray, id: Int): ByteArray {
    if (findExtraField(extra, id) == null) return extra
    val out = ByteSink()
    var p = 0
    while (p + 4 <= extra.size) {
        val fieldId = extra.u16(p)
        val length = minOf(extra.u16(p + 2), extra.size - p - 4)
        if (fieldId != id) out.bytes(extra.copyOfRange(p, p + 4 + length))
        p += 4 + length
    }
    if (p < extra.size) out.bytes(extra.copyOfRange(p, extra.size))
    return out.toByteArray()
}

internal class ByteSink {
    private var buffer = ByteArray(64 * 1024)
    var size = 0
        private set

    private fun ensure(extra: Int) {
        if (size + extra <= buffer.size) return
        var newSize = buffer.size
        while (newSize < size + extra) newSize *= 2
        buffer = buffer.copyOf(newSize)
    }

    fun bytes(data: ByteArray) {
        ensure(data.size)
        data.copyInto(buffer, size)
        size += data.size
    }

    fun u16(v: Int) {
        ensure(2)
        buffer[size++] = v.toByte()
        buffer[size++] = (v ushr 8).toByte()
    }

    fun s32(v: Int) {
        u16(v and 0xFFFF)
        u16(v ushr 16)
    }

    fun u32(v: Long) = s32(v.toInt())

    fun toByteArray(): ByteArray = buffer.copyOf(size)
}
