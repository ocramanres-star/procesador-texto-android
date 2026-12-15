package com.procesadortexto.shared.storage

import com.procesadortexto.shared.config.Json

/** Un documento abierto hace poco (RF-040): nombre, dónde está y cuándo se abrió o guardó. */
data class RecentDocument(val name: String, val location: String, val place: String, val time: Long)

/** Una versión guardada de un documento (RF-032). */
data class SavedVersion(val file: String, val time: Long, val size: Int, val note: String = "")

/** Lo que guardó el autoguardado (RF-004): el documento sin guardar, su nombre y de dónde venía. */
class AutosaveData(val name: String, val location: String?, val time: Long, val bytes: ByteArray, val slot: String = DocumentStore.LEGACY_SLOT)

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

    // Una copia por documento abierto (RF-044): carpeta autoguardado/, archivos <clave>.docx y <clave>.json.
    // La clave "documento" es la de las versiones con un solo documento.

    fun writeAutosave(name: String, location: String?, time: Long, bytes: ByteArray, slot: String = LEGACY_SLOT) {
        store.write(docPath(slot), bytes)
        store.write(metaPath(slot), Json.write(linkedMapOf("nombre" to name, "ubicacion" to location, "fecha" to time.toDouble())).encodeToByteArray())
    }

    /** La copia de recuperación más reciente, o null. */
    fun readAutosave(): AutosaveData? = readAutosaves().firstOrNull()

    /** Todas las copias de recuperación, de la más reciente a la más antigua. */
    fun readAutosaves(): List<AutosaveData> {
        val slots = runCatching { store.list(AUTOSAVE_DIR) }.getOrDefault(emptyList())
            .filter { it.endsWith(".docx") }.map { it.removeSuffix(".docx") }.distinct()
        return slots.mapNotNull { slot ->
            val bytes = store.read(docPath(slot)) ?: return@mapNotNull null
            val meta = store.read(metaPath(slot))?.decodeToString()?.let { runCatching { Json.parse(it) as? Map<*, *> }.getOrNull() } ?: return@mapNotNull null
            AutosaveData(meta["nombre"] as? String ?: "Documento recuperado.docx", meta["ubicacion"] as? String, (meta["fecha"] as? Double)?.toLong() ?: 0L, bytes, slot)
        }.sortedByDescending { it.time }
    }

    /** Borra la copia de [slot] (o todas, con null). */
    fun clearAutosave(slot: String? = LEGACY_SLOT) {
        val slots = if (slot != null) listOf(slot) else runCatching { store.list(AUTOSAVE_DIR) }.getOrDefault(emptyList()).map { it.substringBeforeLast('.') }.distinct()
        for (k in slots) {
            store.delete(metaPath(k))
            store.delete(docPath(k))
        }
    }

    private fun docPath(slot: String) = if (slot == LEGACY_SLOT) AUTOSAVE_DOC else "$AUTOSAVE_DIR/$slot.docx"
    private fun metaPath(slot: String) = if (slot == LEGACY_SLOT) AUTOSAVE_META else "$AUTOSAVE_DIR/$slot.json"

    // ------------------------------------------------------------ Historial de versiones (RF-032)

    /** Carpeta del historial de un documento: una clave estable a partir de su ubicación. */
    private fun folder(location: String): String = "$HISTORY/" + key(location)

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
        touchHistory(location, time)
        return v
    }

    /** Quita del historial de [location] las versiones que cumplan [drop]. */
    fun removeVersions(location: String, drop: (SavedVersion) -> Boolean) {
        val k = key(location)
        val all = readIndex(k)
        val gone = all.filter(drop)
        if (gone.isEmpty()) return
        for (v in gone) store.delete("$HISTORY/$k/${v.file}")
        writeIndex(k, all - gone.toSet())
    }

    fun versionBytes(location: String, version: SavedVersion): ByteArray? = store.read(folder(location) + "/" + version.file)

    // ---------------------------------------- Limpieza del historial (RF-032, Ocram 2026-12-14)

    private fun readIndex(key: String): List<SavedVersion> {
        val text = store.read("$HISTORY/$key/$INDEX")?.decodeToString() ?: return emptyList()
        return runCatching {
            (Json.parse(text) as List<*>).mapNotNull { e ->
                val m = e as? Map<*, *> ?: return@mapNotNull null
                SavedVersion(m["archivo"] as? String ?: return@mapNotNull null, (m["fecha"] as? Double)?.toLong() ?: 0L, (m["tamano"] as? Double)?.toInt() ?: 0, m["nota"] as? String ?: "")
            }
        }.getOrDefault(emptyList())
    }

    private fun writeIndex(key: String, list: List<SavedVersion>) {
        if (list.isEmpty()) { store.delete("$HISTORY/$key/$INDEX"); store.delete("$HISTORY/$key"); return }
        store.write("$HISTORY/$key/$INDEX", Json.write(list.map { linkedMapOf("archivo" to it.file, "fecha" to it.time.toDouble(), "tamano" to it.size.toDouble(), "nota" to it.note) }).encodeToByteArray())
    }

    private fun lastOpened(): MutableMap<String, Long> {
        val text = store.read(OPENED)?.decodeToString() ?: return LinkedHashMap()
        return runCatching { (Json.parse(text) as Map<*, *>).entries.associate { (k, v) -> k.toString() to ((v as? Double)?.toLong() ?: 0L) }.toMutableMap() }
            .getOrDefault(LinkedHashMap())
    }

    /** Apunta que el documento de [location] se ha abierto en [time] (su historial no caduca). */
    fun touchHistory(location: String, time: Long) {
        val map = lastOpened()
        map[key(location)] = time
        store.write(OPENED, Json.write(map.mapValues { it.value.toDouble() }).encodeToByteArray())
    }

    /** Bytes que ocupa todo el historial. */
    fun historySize(): Long = store.listDirs(HISTORY).sumOf { k -> store.list("$HISTORY/$k").sumOf { store.size("$HISTORY/$k/$it") } }

    /** Borra todo el historial ("Vaciar historial" de Opciones > Archivos). */
    fun clearHistory() {
        for (k in store.listDirs(HISTORY)) {
            for (f in store.list("$HISTORY/$k")) store.delete("$HISTORY/$k/$f")
            store.delete("$HISTORY/$k")
        }
        store.delete(OPENED)
    }

    /**
     * Borra el historial de los documentos que no se han abierto en [maxAgeDays] días y, si
     * aun así pasa de [maxBytes], las versiones más antiguas de todos hasta quedar por debajo.
     * Devuelve los bytes liberados.
     */
    fun cleanHistory(now: Long, maxBytes: Long = MAX_HISTORY_BYTES, maxAgeDays: Int = HISTORY_DAYS): Long {
        val opened = lastOpened()
        var freed = 0L
        val keys = store.listDirs(HISTORY)
        val alive = HashMap<String, MutableList<SavedVersion>>()
        for (k in keys) {
            val list = readIndex(k)
            val last = maxOf(opened[k] ?: 0L, list.maxOfOrNull { it.time } ?: 0L)
            if (now - last > maxAgeDays * DAY_MS) {
                for (f in store.list("$HISTORY/$k")) { freed += store.size("$HISTORY/$k/$f"); store.delete("$HISTORY/$k/$f") }
                store.delete("$HISTORY/$k")
                opened.remove(k)
            } else alive[k] = list.toMutableList()
        }
        var total = alive.entries.sumOf { (k, l) -> l.sumOf { store.size("$HISTORY/$k/${it.file}") } }
        if (total > maxBytes) {
            val oldest = alive.flatMap { (k, l) -> l.map { k to it } }.sortedBy { it.second.time }
            val changed = HashSet<String>()
            for ((k, v) in oldest) {
                if (total <= maxBytes) break
                val size = store.size("$HISTORY/$k/${v.file}")
                store.delete("$HISTORY/$k/${v.file}")
                alive[k]!!.remove(v)
                total -= size
                freed += size
                changed += k
            }
            for (k in changed) writeIndex(k, alive[k]!!)
        }
        store.write(OPENED, Json.write(opened.mapValues { it.value.toDouble() }).encodeToByteArray())
        return freed
    }

    companion object {
        const val RECENTS = "recientes.json"
        const val AUTOSAVE_DIR = "autoguardado"
        const val LEGACY_SLOT = "documento"
        const val AUTOSAVE_DOC = "autoguardado/documento.docx"
        const val AUTOSAVE_META = "autoguardado/datos.json"
        const val INDEX = "indice.json"
        const val MAX_RECENTS = 20
        const val HISTORY = "historial"
        const val OPENED = "historial-abiertos.json"
        const val MAX_HISTORY_BYTES = 500L * 1024 * 1024
        const val HISTORY_DAYS = 90
        const val DAY_MS = 24L * 60 * 60 * 1000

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
