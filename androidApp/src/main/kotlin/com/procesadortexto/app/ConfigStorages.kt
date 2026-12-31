package com.procesadortexto.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.procesadortexto.shared.config.ConfigStorage
import java.io.File

/** Configuración en una carpeta del almacenamiento de la app (por omisión). */
class FileConfigStorage(private val dir: File) : ConfigStorage {
    override val location: String get() = dir.absolutePath

    override fun read(name: String): String? = File(dir, name).takeIf { it.isFile }?.readText()

    override fun write(name: String, text: String) {
        dir.mkdirs()
        // Escritura segura: primero a un temporal y luego se sustituye (RNF-008).
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(File(dir, name))) {
            File(dir, name).writeText(text)
            tmp.delete()
        }
    }

    override fun readBytes(name: String): ByteArray? = File(dir, name).takeIf { it.isFile }?.readBytes()

    override fun writeBytes(name: String, bytes: ByteArray) {
        File(dir, name).parentFile?.mkdirs()
        File(dir, name).writeBytes(bytes)
    }

    override fun delete(name: String) {
        File(dir, name).delete()
    }

    override fun list(dir: String): List<String> = File(this.dir, dir).listFiles()?.filter { it.isFile }?.map { it.name }.orEmpty()
}

/**
 * Configuración en una carpeta elegida por el usuario con el selector de Android (p. ej.
 * Documentos/ProcesadorTexto), para poder editar los .json con cualquier gestor de archivos.
 */
class TreeConfigStorage(context: Context, private val tree: Uri) : ConfigStorage {
    // El de la app, no el de la ventana: las fuentes se leen también después de cerrarla (RF-047).
    private val resolver = context.applicationContext.contentResolver
    private val treeDoc = DocumentsContract.getTreeDocumentId(tree)

    /** La carpeta como documento, para abrirla en el gestor de archivos (RF-025). */
    val folderUri: Uri get() = DocumentsContract.buildDocumentUriUsingTree(tree, treeDoc)

    override val location: String get() = Uri.decode(tree.lastPathSegment ?: tree.toString())

    private fun find(name: String): Uri? {
        if ('/' in name) {
            val folder = childId(treeDoc, name.substringBefore('/'), folder = true) ?: return null
            val id = childId(folder, name.substringAfter('/'), folder = false) ?: return null
            return DocumentsContract.buildDocumentUriUsingTree(tree, id)
        }
        return rootIds()[name]?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it) }
    }

    // Lo que hay en la carpeta (nombre → id). Preguntarlo a Android es lento, y al arrancar se leen casi
    // diez archivos seguidos: la respuesta vale un momento, y se olvida al crear o borrar algo.
    private var listing: Map<String, String> = emptyMap()
    private var listedAt = 0L

    @Synchronized
    private fun rootIds(): Map<String, String> {
        val now = android.os.SystemClock.elapsedRealtime()
        if (listedAt != 0L && now - listedAt < LISTING_MS) return listing
        val ids = HashMap<String, String>()
        resolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeDoc),
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { c -> while (c.moveToNext()) c.getString(1)?.let { ids.putIfAbsent(it, c.getString(0)) } }
        listing = ids
        listedAt = now
        return ids
    }

    @Synchronized
    private fun forgetListing() {
        listedAt = 0L
    }

    /** Id del hijo [name] de la carpeta [parent] (carpeta o archivo), o null. */
    private fun childId(parent: String, name: String, folder: Boolean): String? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        resolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val isDir = c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                if (c.getString(1) == name && isDir == folder) return c.getString(0)
            }
        }
        return null
    }

    override fun readBytes(name: String): ByteArray? = find(name)?.let { uri -> resolver.openInputStream(uri)?.use { it.readBytes() } }

    override fun writeBytes(name: String, bytes: ByteArray) {
        val folderName = name.substringBefore('/', "")
        val fileName = name.substringAfter('/')
        val parent = if (folderName.isEmpty()) treeDoc else childId(treeDoc, folderName, folder = true) ?: DocumentsContract.createDocument(
            resolver, DocumentsContract.buildDocumentUriUsingTree(tree, treeDoc), DocumentsContract.Document.MIME_TYPE_DIR, folderName,
        )?.let { DocumentsContract.getDocumentId(it) } ?: error("No se puede crear la carpeta $folderName")
        val uri = find(name) ?: DocumentsContract.createDocument(
            resolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), "application/octet-stream", fileName,
        )?.also { forgetListing() } ?: error("No se puede crear $name")
        resolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("No se puede escribir $name")
    }

    override fun delete(name: String) {
        find(name)?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
        forgetListing()
    }

    override fun list(dir: String): List<String> {
        val folder = childId(treeDoc, dir, folder = true) ?: return emptyList()
        val out = ArrayList<String>()
        resolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder),
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
            null, null, null,
        )?.use { c -> while (c.moveToNext()) if (c.getString(1) != DocumentsContract.Document.MIME_TYPE_DIR) out += c.getString(0) }
        return out
    }

    override fun read(name: String): String? = find(name)?.let { uri ->
        resolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
    }

    override fun write(name: String, text: String) {
        val uri = find(name) ?: DocumentsContract.createDocument(
            resolver,
            DocumentsContract.buildDocumentUriUsingTree(tree, treeDoc),
            "application/json",
            name,
        )?.also { forgetListing() } ?: error("No se puede crear $name")
        resolver.openOutputStream(uri, "wt")?.use { it.write(text.encodeToByteArray()) } ?: error("No se puede escribir $name")
    }

    private companion object {
        const val LISTING_MS = 2_000L
    }
}
