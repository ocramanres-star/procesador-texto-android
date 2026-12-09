package com.procesadortexto.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.procesadortexto.shared.App
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.ConfigStorage
import java.io.File

/** Punto de entrada en Android (plataforma prioritaria, RNF-004). */
class MainActivity : ComponentActivity(), FileAccess {

    private var incomingFile by mutableStateOf<PickedFile?>(null)
    private var onOpenPicked: ((PickedFile?) -> Unit)? = null
    private var onSavePicked: ((SaveTarget?) -> Unit)? = null
    private var onFolderPicked: ((ConfigStorage?) -> Unit)? = null
    private var onImagePicked: ((PickedFile?) -> Unit)? = null

    // Insertar > Imagen: cualquier imagen del dispositivo o de un proveedor (RF-012).
    private val imageLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        onImagePicked?.invoke(uri?.let(::readOnlyFile))
        onImagePicked = null
    }

    // Selector del sistema: almacenamiento, Drive, OneDrive y cualquier proveedor (RF-002).
    private val openLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        onOpenPicked?.invoke(uri?.let(::pickedFile))
        onOpenPicked = null
    }

    // "Guardar como" en cualquier carpeta o proveedor (RF-003).
    private val saveLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument(DOCX_MIME)) { uri ->
        onSavePicked?.invoke(uri?.let(::saveTarget))
        onSavePicked = null
    }

    // Carpeta de configuración elegida por el usuario (Archivo > Opciones), visible en el gestor de archivos.
    private val folderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val storage = uri?.let {
            contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(PREF_CONFIG_TREE, it.toString()).apply()
            TreeConfigStorage(this, it)
        }
        onFolderPicked?.invoke(storage)
        onFolderPicked = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crashFile = File(filesDir, CRASH_FILE)
        installCrashRecorder(crashFile)
        // Error del cierre anterior: se enseña una vez para que el usuario lo pueda copiar.
        val lastCrash = crashFile.takeIf { it.exists() }?.let { f -> runCatching { f.readText() }.getOrNull().also { f.delete() } }
        if (savedInstanceState == null) handleViewIntent(intent)
        val storage = configStorage()
        setContent { App(files = this, incomingFile = incomingFile, configStorage = storage, lastCrash = lastCrash) }
    }

    /** Guarda el error que cierra la app (versión, hora y pila) antes de que Android la cierre. */
    private fun installCrashRecorder(file: File) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                file.writeText(
                    "Versión ${com.procesadortexto.shared.AppInfo.VERSION} · ${java.util.Date()} · Android ${android.os.Build.VERSION.RELEASE} (${android.os.Build.MODEL})\n\n" +
                        error.stackTraceToString().take(12000),
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Carpeta elegida si sigue teniendo permiso; si no, la carpeta de la app. */
    private fun configStorage(): ConfigStorage {
        val saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString(PREF_CONFIG_TREE, null)?.let(Uri::parse)
        if (saved != null && contentResolver.persistedUriPermissions.any { it.uri == saved && it.isWritePermission }) {
            return TreeConfigStorage(this, saved)
        }
        return FileConfigStorage(File(getExternalFilesDir(null) ?: filesDir, "configuracion"))
    }

    override val canPickConfigFolder: Boolean get() = true

    override fun pickConfigFolder(onPicked: (ConfigStorage?) -> Unit) {
        onFolderPicked = onPicked
        folderLauncher.launch(null)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleViewIntent(intent)
    }

    /** "Abrir con" desde un gestor de archivos, Drive u OneDrive (RF-002). */
    private fun handleViewIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) intent.data?.let { incomingFile = pickedFile(it) }
    }

    override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) {
        onOpenPicked = onPicked
        openLauncher.launch(arrayOf(DOCX_MIME, DOCM_MIME, "application/octet-stream"))
    }

    override fun pickImage(onPicked: (PickedFile?) -> Unit) {
        onImagePicked = onPicked
        imageLauncher.launch(arrayOf("image/png", "image/jpeg", "image/gif"))
    }

    /** Imagen copiada en otra app: el portapapeles lleva su dirección content:// (RF-012). */
    override fun clipboardImage(): PickedFile? {
        val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return null
        val clip = runCatching { cm.primaryClip }.getOrNull() ?: return null
        for (i in 0 until clip.itemCount) {
            val uri = clip.getItemAt(i).uri ?: continue
            val type = runCatching { contentResolver.getType(uri) }.getOrNull() ?: clip.description.let { d -> (0 until d.mimeTypeCount).map(d::getMimeType).firstOrNull { it.startsWith("image/") } }
            if (type?.startsWith("image/") == true) return readOnlyFile(uri)
        }
        return null
    }

    override fun acceptsDrop(event: DragAndDropEvent): Boolean {
        val d = event.toAndroidDragEvent().clipDescription ?: return false
        return (0 until d.mimeTypeCount).any { d.getMimeType(it).startsWith("image/") }
    }

    /** Imágenes soltadas desde otra app (pantalla dividida): se pide permiso para leerlas (RF-012). */
    override fun droppedImages(event: DragAndDropEvent): List<PickedFile> {
        val drag = event.toAndroidDragEvent()
        val clip = drag.clipData ?: return emptyList()
        runCatching { requestDragAndDropPermissions(drag) }
        return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }.map(::readOnlyFile)
    }

    private fun readOnlyFile(uri: Uri) = PickedFile(displayName(uri)) {
        contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("No se puede leer el archivo")
    }

    override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) {
        onSavePicked = onPicked
        saveLauncher.launch(suggestedName)
    }

    // Guardar (Ctrl+S) escribe encima del mismo archivo si el proveedor lo permite (RF-003).
    private fun pickedFile(uri: Uri) = PickedFile(
        displayName(uri),
        write = { bytes ->
            contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("No se puede escribir el archivo")
        },
    ) {
        contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("No se puede leer el archivo")
    }

    private fun saveTarget(uri: Uri) = SaveTarget(displayName(uri)) { bytes ->
        // "wt": sustituye el contenido completo si el archivo ya existía.
        contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("No se puede escribir el archivo")
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "documento.docx"

    private companion object {
        const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        const val DOCM_MIME = "application/vnd.ms-word.document.macroEnabled.12"
        const val PREFS = "procesador"
        const val CRASH_FILE = "ultimo-error.txt"
        const val PREF_CONFIG_TREE = "carpetaConfiguracion"
    }
}
