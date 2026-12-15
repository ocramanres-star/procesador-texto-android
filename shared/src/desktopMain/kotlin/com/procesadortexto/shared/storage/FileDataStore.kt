package com.procesadortexto.shared.storage

import java.io.File

/** Almacenamiento privado de la app en una carpeta del disco; escribe a un temporal y lo sustituye (RNF-008). */
class FileDataStore(private val root: File) : AppDataStore {
    private fun file(path: String) = File(root, path)

    override fun read(path: String): ByteArray? = file(path).takeIf { it.isFile }?.readBytes()

    override fun write(path: String, bytes: ByteArray) {
        val f = file(path)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, ".${f.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) {
            f.delete()
            if (!tmp.renameTo(f)) { f.writeBytes(bytes); tmp.delete() }
        }
    }

    override fun delete(path: String) { file(path).delete() }

    override fun list(dir: String): List<String> = file(dir).listFiles()?.filter { it.isFile && !it.name.startsWith(".") }?.map { it.name }.orEmpty()

    override fun listDirs(dir: String): List<String> = file(dir).listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty()

    override fun size(path: String): Long = file(path).takeIf { it.isFile }?.length() ?: 0L
}
