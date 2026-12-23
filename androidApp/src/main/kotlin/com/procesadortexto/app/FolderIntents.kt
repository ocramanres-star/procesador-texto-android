package com.procesadortexto.app

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Formas de abrir el explorador de archivos en una carpeta (RF-049, RF-025), de mejor a peor.
 *
 * Todas van dirigidas a un explorador concreto: con una intención abierta, Android enseñaba
 * "Abrir con" y ofrecía apps que no son exploradores (revisión de la 0.36.1). Tampoco se pide
 * permiso sobre la carpeta (FLAG_GRANT_…): la app no lo tiene para darlo, y entonces Android
 * rechaza la intención entera.
 */
internal object FolderIntents {
    /** El explorador del sistema ("Archivos"), con el nombre de Google y el de Android. */
    val SYSTEM_BROWSERS = listOf("com.google.android.documentsui", "com.android.documentsui")

    fun forFolder(folder: Uri): List<Intent> {
        val out = ArrayList<Intent>()
        for (app in SYSTEM_BROWSERS) out += Intent(Intent.ACTION_VIEW)
            .setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR)
            .setPackage(app)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Mis archivos, de Samsung, en esa carpeta.
        val docId = runCatching { DocumentsContract.getDocumentId(folder) }.getOrNull()
            ?: runCatching { DocumentsContract.getTreeDocumentId(folder) }.getOrNull()
        pathOf(docId)?.let { path ->
            out += Intent("samsung.myfiles.intent.action.LAUNCH_MY_FILES")
                .setPackage("com.sec.android.app.myfiles")
                .putExtra("samsung.myfiles.intent.extra.START_PATH", path)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // Al menos, el explorador del dispositivo.
        out += Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_FILES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return out
    }

    /** Ruta de un documento del almacenamiento del dispositivo: "primary:Documentos" → /storage/emulated/0/Documentos. */
    fun pathOf(docId: String?): String? {
        if (docId == null || ':' !in docId) return null
        val volume = docId.substringBefore(':')
        val inside = docId.substringAfter(':').trimEnd('/')
        val root = if (volume == "primary") "/storage/emulated/0" else "/storage/$volume"
        return if (inside.isEmpty()) root else "$root/$inside"
    }
}
