package com.procesadortexto.shared.storage

/**
 * Almacenamiento privado de la app (no visible para el usuario): autoguardado (RF-004),
 * documentos recientes (RF-040) e historial de versiones (RF-032). Las rutas usan "/".
 * Las escrituras son seguras: nunca queda un archivo a medias (RNF-008).
 */
interface AppDataStore {
    fun read(path: String): ByteArray?
    fun write(path: String, bytes: ByteArray)
    fun delete(path: String)
    /** Nombres de los archivos de la carpeta [dir] (sin subcarpetas). */
    fun list(dir: String): List<String>
}

/** En memoria: para las pruebas y donde no hay disco. */
class MemoryDataStore : AppDataStore {
    val files = LinkedHashMap<String, ByteArray>()
    override fun read(path: String): ByteArray? = files[path]
    override fun write(path: String, bytes: ByteArray) { files[path] = bytes.copyOf() }
    override fun delete(path: String) { files.remove(path) }
    override fun list(dir: String): List<String> =
        files.keys.filter { it.startsWith("$dir/") && '/' !in it.removePrefix("$dir/") }.map { it.removePrefix("$dir/") }
}
