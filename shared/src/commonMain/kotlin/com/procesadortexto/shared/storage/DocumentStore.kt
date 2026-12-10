package com.procesadortexto.shared.storage

import com.procesadortexto.shared.config.Json

/** Un documento abierto hace poco (RF-040): nombre, dónde está y cuándo se abrió o guardó. */
data class RecentDocument(val name: String, val location: String, val place: String, val time: Long)

/** Una versión guardada de un documento (RF-032). */
data class SavedVersion(val file: String, val time: Long, val size: Int, val note: String = "")

/** Lo que guardó el autoguardado (RF-004): el documento sin guardar, su nombre y de dónde venía. */
class AutosaveData(val name: String, val location: String?, val time: Long, val bytes: ByteArray)

/**
 * Autoguardado, recientes e historial sobre el almacenamiento privado de la app.
 * - recientes.json: los 20 últimos documentos, el más reciente primero.
 * - autoguardado/documento.docx + autoguardado/datos.json: la copia de recuperación.
 * - historial/<clave>/<hora>.docx + indice.json: las versiones de cada documento (por su ubicación).
 */
class DocumentStore(private val store: AppDataStore) {

    // ------------------------------------------------------------ Recientes (RF-040)

    fun recents(): List<RecentDocument> {
        val text = store.read(RECENTS)?.decodeToString() ?: return emptyList()
        return runCatching {
            (Json.parse(text) as List<*>).mapNotNull { e ->
                val m = e as? Map<*, *> ?: return@mapNotNull null
                RecentDocument(
                    m["nombre"] as? String ?: return@mapNotNull null,
                    m["ubicacion"] as? String ?: return@mapNotNull null,
                    m["lugar"] as? String ?: "",
                    (m["fecha"] as? Double)?.toLong() ?: 0L,
                )
            }
        }.getOrDefault(emptyList())
    }

    fun addRecent(doc: RecentDocument) {
        val list = listOf(doc) + recents().filter { it.location != doc.location }
        writeRecents(list.take(MAX_RECENTS))
    }

    fun removeRecent(location: String) = writeRecents(recents().filter { it.location != location })

    fun clearRecents() = writeRecents(emptyList())

    private fun writeRecents(list: List<RecentDocument>) {
        store.write(RECENTS, Json.write(list.map { linkedMapOf("nombre" to it.name, "ubicacion" to it.location, "lugar" to it.place, "fecha" to it.time.toDouble()) }).encodeToByteArray())
    }

    // ------------------------------------------------------------ Autoguardado (RF-004)

    fun writeAutosave(name: String, location: String?, time: Long, bytes: ByteArray) {
        store.write(AUTOSAVE_DOC, bytes)
        store.write(AUTOSAVE_META, Json.write(linkedMapOf("nombre" to name, "ubicacion" to location, "fecha" to time.toDouble())).encodeToByteArray())
    }

    fun readAutosave(): AutosaveData? {
        val bytes = store.read(AUTOSAVE_DOC) ?: return null
        val meta = store.read(AUTOSAVE_META)?.decodeToString()?.let { runCatching { Json.parse(it) as? Map<*, *> }.getOrNull() } ?: return null
        return AutosaveData(meta["nombre"] as? String ?: "Documento recuperado.docx", meta["ubicacion"] as? String, (meta["fecha"] as? Double)?.toLong() ?: 0L, bytes)
    }

    fun clearAutosave() {
        store.delete(AUTOSAVE_META)
        store.delete(AUTOSAVE_DOC)
    }

    // ------------------------------------------------------------ Historial de versiones (RF-032)

    /** Carpeta del historial de un documento: una clave estable a partir de su ubicación. */
    private fun folder(location: String): String = "historial/" + key(location)

    fun versions(location: String): List<SavedVersion> {
        val text = store.read(folder(location) + "/" + INDEX)?.decodeToString() ?: return emptyList()
        return runCatching {
            (Json.parse(text) as List<*>).mapNotNull { e ->
                val m = e as? Map<*, *> ?: return@mapNotNull null
                SavedVersion(m["archivo"] as? String ?: return@mapNotNull null, (m["fecha"] as? Double)?.toLong() ?: 0L, (m["tamano"] as? Double)?.toInt() ?: 0, m["nota"] as? String ?: "")
            }
        }.getOrDefault(emptyList())
    }

    /** Guarda [bytes] como versión nueva (la primera de la lista) y deja solo las [keep] más recientes. */
    fun addVersion(location: String, bytes: ByteArray, time: Long, keep: Int, note: String = ""): SavedVersion {
        val dir = folder(location)
        var name = "$time.docx"
        var k = 1
        val existing = versions(location)
        while (existing.any { it.file == name }) name = "$time-${k++}.docx"
        store.write("$dir/$name", bytes)
        val v = SavedVersion(name, time, bytes.size, note)
        val all = listOf(v) + existing
        val kept = all.take(keep.coerceAtLeast(1))
        for (old in all.drop(kept.size)) store.delete("$dir/${old.file}")
        store.write("$dir/$INDEX", Json.write(kept.map { linkedMapOf("archivo" to it.file, "fecha" to it.time.toDouble(), "tamano" to it.size.toDouble(), "nota" to it.note) }).encodeToByteArray())
        return v
    }

    fun versionBytes(location: String, version: SavedVersion): ByteArray? = store.read(folder(location) + "/" + version.file)

    companion object {
        const val RECENTS = "recientes.json"
        const val AUTOSAVE_DOC = "autoguardado/documento.docx"
        const val AUTOSAVE_META = "autoguardado/datos.json"
        const val INDEX = "indice.json"
        const val MAX_RECENTS = 20

        /** Clave de carpeta: hash FNV-1a de 64 bits de la ubicación, en hexadecimal. */
        fun key(location: String): String {
            var h = -0x340d631b7bdddcdbL
            for (b in location.encodeToByteArray()) {
                h = h xor (b.toLong() and 0xFF)
                h *= 0x100000001b3L
            }
            return h.toULong().toString(16).padStart(16, '0')
        }
    }
}
