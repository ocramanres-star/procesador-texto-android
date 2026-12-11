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
}

/**
 * Configuración en una carpeta elegida por el usuario con el selector de Android (p. ej.
 * Documentos/ProcesadorTexto), para poder editar los .json con cualquier gestor de archivos.
 */
class TreeConfigStorage(private val context: Context, private val tree: Uri) : ConfigStorage {
    private val resolver get() = context.contentResolver
    private val treeDoc = DocumentsContract.getTreeDocumentId(tree)

    /** La carpeta como documento, para abrirla en el gestor de archivos (RF-025). */
    val folderUri: Uri get() = DocumentsContract.buildDocumentUriUsingTree(tree, treeDoc)

    override val location: String get() = Uri.decode(tree.lastPathSegment ?: tree.toString())

    private fun find(name: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeDoc)
        resolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
            }
        }
        return null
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
        ) ?: error("No se puede crear $name")
        resolver.openOutputStream(uri, "wt")?.use { it.write(text.encodeToByteArray()) } ?: error("No se puede escribir $name")
    }
}
