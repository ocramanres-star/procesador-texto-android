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
import com.procesadortexto.shared.SiblingFile
import android.provider.DocumentsContract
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

    // Selector del sistema (RF-002).
    private val openLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        onOpenPicked?.invoke(uri?.let(::pickedFile))
        onOpenPicked = null
    }

    // "Guardar como" en cualquier carpeta o proveedor (RF-003).
    private val saveLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument(DOCX_MIME)) { uri ->
        onSavePicked?.invoke(uri?.let(::saveTarget))
        onSavePicked = null
    }

    // Guardar como plantilla (.dotx, RF-041).
    private val templateSaveLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument(DOTX_MIME)) { uri ->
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

    // Imprimir a PDF: carpeta y nombre que elige el usuario (RF-049).
    private var onPdfPicked: ((SaveTarget?) -> Unit)? = null
    private val pdfLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument(PDF_MIME)) { uri ->
        onPdfPicked?.invoke(uri?.let(::saveTarget))
        onPdfPicked = null
    }

    // Exportar configuración (RF-066).
    private var onZipPicked: ((SaveTarget?) -> Unit)? = null
    private val zipLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        onZipPicked?.invoke(uri?.let(::saveTarget))
        onZipPicked = null
    }

    // Exportar a PDF: permiso para escribir en la carpeta del documento, que se recuerda (RF-049).
    private class SiblingRequest(val authority: String, val parentId: String, val name: String, val onResult: (SiblingFile?) -> Unit)
    private var siblingRequest: SiblingRequest? = null
    private val treeLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val req = siblingRequest ?: return@registerForActivityResult
        siblingRequest = null
        if (uri == null) return@registerForActivityResult
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        val treeId = DocumentsContract.getTreeDocumentId(uri)
        // Si el usuario eligió otra carpeta, el PDF va a esa.
        val parent = if (uri.authority == req.authority && covers(treeId, req.parentId)) req.parentId else treeId
        req.onResult(runCatching { siblingIn(uri, parent, req.name) }.getOrNull())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crashFile = File(filesDir, CRASH_FILE)
        installCrashRecorder(crashFile)
        // Error del cierre anterior: se enseña una vez para que el usuario lo pueda copiar.
        val lastCrash = crashFile.takeIf { it.exists() }?.let { f -> runCatching { f.readText() }.getOrNull().also { f.delete() } }
        // "Abrir con" desde otra app: en una ventana propia, o en la que ya lo tiene abierto.
        if (savedInstanceState == null && redirectViewIntent(intent, fresh = true)) {
            finish()
            return
        }
        if (savedInstanceState == null) handleViewIntent(intent)
        val storage = configStorage()
        // La configuración se lee mientras Android y Compose preparan la ventana.
        val config = java.util.concurrent.FutureTask {
            com.procesadortexto.shared.config.AppConfig.load(storage, com.procesadortexto.shared.commands.CommandCatalog.ids)
        }
        Thread(config, "configuracion").start()
        val data = com.procesadortexto.shared.storage.FileDataStore(File(filesDir, "datos"))
        // Vista > Nueva ventana (RF-051): otra tarea de la app, al lado si la pantalla está dividida.
        com.procesadortexto.shared.ui.InstanceRegistry.openWindow = { file, ticket -> openNewWindow(file, ticket) }
        val configFile = intent?.getStringExtra(EXTRA_CONFIG_FILE)
        val ticket = intent?.getIntExtra(EXTRA_TICKET, -1)?.takeIf { it >= 0 }
        setContent {
            App(
                files = this, incomingFile = incomingFile, configStorage = storage, lastCrash = lastCrash.takeIf { configFile == null }, dataStore = data,
                bringToFront = ::bringToFront, editConfigFile = configFile, closeWindow = ::finishAndRemoveTask,
                ticket = ticket, loadedConfig = config::get,
            )
        }
    }

    /**
     * Ventana nueva de la app (RF-051), con sus propias pestañas, para editar un archivo de
     * configuración o para un documento que se saca de esta ([ticket]).
     */
    private fun openNewWindow(configFile: String?, ticket: Int?) {
        val intent = Intent(this, MainActivity::class.java).addFlags(WindowFlags.NEW_WINDOW)
        configFile?.let { intent.putExtra(EXTRA_CONFIG_FILE, it) }
        ticket?.let { intent.putExtra(EXTRA_TICKET, it) }
        startActivity(intent)
    }

    /** Trae esta ventana al frente: otra ventana ha pedido un documento que está abierto aquí (RF-051). */
    private fun bringToFront() {
        val am = getSystemService(android.app.ActivityManager::class.java) ?: return
        @Suppress("DEPRECATION")
        am.appTasks.firstOrNull { runCatching { it.taskInfo?.id == taskId }.getOrDefault(false) }?.moveToFront()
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

    /** Las ventanas nuevas las abre la que se está usando: la última creada puede haberse cerrado ya (RF-051). */
    override fun onResume() {
        super.onResume()
        com.procesadortexto.shared.ui.InstanceRegistry.openWindow = { file, ticket -> openNewWindow(file, ticket) }
    }

    // Cerrar desde Recientes o con la ✕ de la ventana no pasa por la app: lo modificado se copia al
    // salir a segundo plano, y al volver a abrirla se ofrece recuperarlo (RF-004).
    override fun onStop() {
        super.onStop()
        com.procesadortexto.shared.ui.InstanceRegistry.autosaveAll()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!redirectViewIntent(intent, fresh = false)) handleViewIntent(intent)
    }

    /**
     * Documento recibido de otra app (Ocram, 2026-12-13): si ya está abierto en una ventana, se trae
     * esa al frente; si no, se abre en una ventana nueva de la app (su propia tarea, a pantalla
     * completa: nunca divide la pantalla), salvo que esta sea la primera ventana de la app. true = no es para
     * esta ventana ([fresh]: recién creada, y entonces se cierra).
     */
    private fun redirectViewIntent(intent: Intent?, fresh: Boolean): Boolean {
        if (intent?.action != Intent.ACTION_VIEW && intent?.action != Intent.ACTION_EDIT) return false
        if (intent.getBooleanExtra(EXTRA_OWN_WINDOW, false)) return false
        val uri = intent.data ?: return false
        keepPermission(uri)
        if (com.procesadortexto.shared.ui.InstanceRegistry.bringToFront(uri.toString())) return true
        // Primera ventana de la app, en su propia tarea: se abre aquí.
        if (fresh && isTaskRoot && com.procesadortexto.shared.ui.InstanceRegistry.count == 0) return false
        val write = checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val next = Intent(this, MainActivity::class.java)
            .setAction(intent.action)
            .setDataAndType(uri, intent.type)
            .putExtra(EXTRA_OWN_WINDOW, true)
            .addFlags(WindowFlags.document(write))
        return runCatching { startActivity(next) }.isSuccess
    }

    /** "Abrir con" desde un gestor de archivos (RF-002). */
    private fun handleViewIntent(intent: Intent?) {
        // EDIT: la app que tiene el archivo da permiso para guardar encima.
        if (intent?.action == Intent.ACTION_VIEW || intent?.action == Intent.ACTION_EDIT) intent.data?.let { incomingFile = pickedFile(it) }
    }

    override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) {
        onOpenPicked = onPicked
        openLauncher.launch(arrayOf(DOCX_MIME, DOCM_MIME, DOTX_MIME, DOTM_MIME, "application/octet-stream"))
    }

    // Otros archivos (diccionarios .oxt o .zip, RF-034).
    private var onAnyPicked: ((PickedFile?) -> Unit)? = null
    private val anyLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        onAnyPicked?.invoke(uri?.let(::readOnlyFile))
        onAnyPicked = null
    }

    override fun canOpenFile(location: String): Boolean = location.startsWith("content:") || location.startsWith("file:")

    /** Abre un archivo (el PDF recién guardado) con la app predeterminada (RF-049). */
    override fun openFile(location: String, mimeType: String): Boolean {
        val uri = if (location.startsWith("/")) return false else Uri.parse(location)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return runCatching { startActivity(intent) }.isSuccess
    }

    /** Carpeta del PDF guardado (RF-049): solo el almacenamiento del dispositivo dice cuál es la carpeta de un archivo. */
    override fun canOpenFolderOf(location: String): Boolean = folderUriOf(location) != null

    override fun openFolderOf(location: String): Boolean = folderUriOf(location)?.let { openFolder(it) } == true

    /** Abre el explorador de archivos en la carpeta [folder] (o, si no se puede, el explorador a secas). */
    private fun openFolder(folder: Uri): Boolean = FolderIntents.forFolder(folder).any { runCatching { startActivity(it) }.isSuccess }

    /** URI de la carpeta que contiene [location] en el gestor de archivos del sistema, o null. */
    private fun folderUriOf(location: String): Uri? {
        val uri = Uri.parse(location)
        if (uri.scheme != "content" || uri.authority != EXTERNAL_STORAGE) return null
        val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        val parentId = if ('/' in docId) docId.substringBeforeLast('/') else docId.substringBefore(':') + ":"
        return DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE, parentId)
    }

    override fun pickFile(mimeTypes: List<String>, onPicked: (PickedFile?) -> Unit) {
        onAnyPicked = onPicked
        anyLauncher.launch((mimeTypes + "*/*").toTypedArray())
    }

    override fun pickImage(onPicked: (PickedFile?) -> Unit) {
        onImagePicked = onPicked
        imageLauncher.launch(arrayOf("image/png", "image/jpeg", "image/gif"))
    }

    /** Texto con formato copiado en otra app (Chrome, Gmail, Word…): su HTML (RF-005). */
    override fun clipboardHtml(): String? {
        val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return null
        val clip = runCatching { cm.primaryClip }.getOrNull() ?: return null
        if (clip.description?.hasMimeType(android.content.ClipDescription.MIMETYPE_TEXT_HTML) != true) return null
        return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).htmlText }.joinToString("").ifBlank { null }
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

    override fun pickTemplateTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) {
        onSavePicked = onPicked
        templateSaveLauncher.launch(suggestedName)
    }

    // Guardar (Ctrl+S) escribe encima del mismo archivo si el proveedor lo permite (RF-003).
    // El permiso se conserva para poder abrirlo luego desde Recientes (RF-040).
    private fun pickedFile(uri: Uri): PickedFile {
        keepPermission(uri)
        return PickedFile(
            displayName(uri),
            write = { bytes -> writeUri(uri, bytes) },
            location = uri.toString(),
            place = placeOf(uri),
        ) {
            contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("No se puede leer el archivo")
        }
    }

    override fun pickPdfTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) {
        onPdfPicked = onPicked
        pdfLauncher.launch(suggestedName)
    }

    override fun pickZipTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) {
        onZipPicked = onPicked
        zipLauncher.launch(suggestedName)
    }

    override fun siblingFile(location: String, name: String, onResult: (SiblingFile?) -> Unit) {
        val uri = Uri.parse(location)
        if (uri.scheme == "file") {
            val dir = uri.path?.let { File(it).parentFile }?.takeIf { it.canWrite() } ?: return onResult(null)
            val f = File(dir, name)
            return onResult(SiblingFile(f.exists(), SaveTarget(f.name, f.absolutePath, dir.absolutePath) { f.writeBytes(it) }))
        }
        val authority = uri.authority ?: return onResult(null)
        if (!runCatching { DocumentsContract.isDocumentUri(this, uri) }.getOrDefault(false)) return onResult(null)
        val docId = DocumentsContract.getDocumentId(uri)
        // Solo el almacenamiento del dispositivo dice cuál es la carpeta de un archivo; otros proveedores no.
        if (authority != EXTERNAL_STORAGE) return onResult(null)
        val parentId = if ('/' in docId) docId.substringBeforeLast('/') else docId.substringBefore(':') + ":"
        val tree = contentResolver.persistedUriPermissions.firstOrNull { p ->
            p.isWritePermission && runCatching { DocumentsContract.isTreeUri(p.uri) }.getOrDefault(false) &&
                p.uri.authority == authority && covers(DocumentsContract.getTreeDocumentId(p.uri), parentId)
        }?.uri
        if (tree != null) return onResult(runCatching { siblingIn(tree, parentId, name) }.getOrNull())
        siblingRequest = SiblingRequest(authority, parentId, name, onResult)
        treeLauncher.launch(DocumentsContract.buildDocumentUri(authority, parentId))
    }

    /** La carpeta con permiso [treeId] contiene la carpeta [docId] (o es ella). */
    private fun covers(treeId: String, docId: String): Boolean =
        docId == treeId || docId.startsWith(if (treeId.endsWith(":") || treeId.endsWith("/")) treeId else "$treeId/")

    /** El archivo [name] dentro de la carpeta [parentId] del árbol [tree]: existente o por crear. */
    private fun siblingIn(tree: Uri, parentId: String, name: String): SiblingFile {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val existing = contentResolver.query(
            children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
        )?.use { c ->
            var found: String? = null
            while (c.moveToNext()) if (c.getString(1) == name) { found = c.getString(0); break }
            found
        }
        val place = placeOf(tree)
        lateinit var target: SaveTarget
        target = SaveTarget(name, existing?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it).toString() }, place) { bytes ->
            val dest = existing?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it) }
                ?: DocumentsContract.createDocument(contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, parentId), PDF_MIME, name)
                ?: error("No se puede crear el PDF en esa carpeta")
            contentResolver.openOutputStream(dest, "wt")?.use { it.write(bytes) } ?: error("No se puede escribir el PDF")
            target.location = dest.toString() // para abrirlo desde el aviso
        }
        return SiblingFile(existing != null, target)
    }

    /** Imprimir (RF-026): el PDF de la app, al servicio de impresión de Android. */
    override fun print(name: String, pdf: ByteArray): Boolean {
        val pm = getSystemService(android.print.PrintManager::class.java) ?: return false
        pm.print(name, object : android.print.PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: android.print.PrintAttributes?,
                newAttributes: android.print.PrintAttributes?,
                cancellationSignal: android.os.CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?,
            ) {
                callback.onLayoutFinished(
                    android.print.PrintDocumentInfo.Builder("$name.pdf").setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(),
                    true,
                )
            }

            override fun onWrite(
                pages: Array<out android.print.PageRange>?,
                destination: android.os.ParcelFileDescriptor,
                cancellationSignal: android.os.CancellationSignal?,
                callback: WriteResultCallback,
            ) {
                runCatching { java.io.FileOutputStream(destination.fileDescriptor).use { it.write(pdf) } }
                    .onSuccess { callback.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES)) }
                    .onFailure { callback.onWriteFailed(it.message) }
            }
        }, null)
        return true
    }

    /**
     * Gestor de archivos en la carpeta de configuración (RF-025). Solo para una carpeta elegida
     * por el usuario: la carpeta privada de la app no se puede abrir desde otras apps.
     */
    override fun openConfigFolder(storage: ConfigStorage): Boolean {
        val tree = storage as? TreeConfigStorage ?: return false
        return openFolder(tree.folderUri)
    }

    private fun keepPermission(uri: Uri) {
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            .recoverCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** Documento reciente (RF-040): solo si se conserva el permiso para leerlo. */
    override fun reopen(location: String): PickedFile? {
        val uri = Uri.parse(location)
        if (contentResolver.persistedUriPermissions.none { it.uri == uri && it.isReadPermission }) return null
        val readable = runCatching { contentResolver.openInputStream(uri)?.close() != null }.getOrDefault(false)
        return if (readable) pickedFile(uri) else null
    }

    /** Dónde está el archivo, para mostrarlo en Recientes. */
    private fun placeOf(uri: Uri): String = when (uri.authority) {
        "com.android.externalstorage.documents" -> "Almacenamiento interno"
        "com.android.providers.downloads.documents" -> "Descargas"
        "com.google.android.apps.docs.storage", "com.google.android.apps.docs.storage.legacy" -> "Google Drive"
        "com.android.providers.media.documents" -> "Archivos"
        else -> uri.authority ?: ""
    }

    private fun saveTarget(uri: Uri) = SaveTarget(displayName(uri), uri.toString().also { keepPermission(uri) }, placeOf(uri)) { bytes ->
        writeUri(uri, bytes)
    }

    /**
     * Escribe el archivo entero (RF-003). "wt" sustituye el contenido; algunos proveedores no
     * admiten ese modo y sí "rwt", "w" o "rw": entonces se recorta a mano el archivo antes de
     * escribir, para no dejar restos del contenido anterior al final. Si no se puede, se explica
     * en lugar del error crudo ("EBADF").
     */
    private fun writeUri(uri: Uri, bytes: ByteArray, asked: Boolean = false) {
        var first: Throwable? = null
        for (mode in listOf("wt", "rwt", "w", "rw")) {
            val r = runCatching {
                val pfd = contentResolver.openFileDescriptor(uri, mode) ?: error("No se puede escribir el archivo")
                pfd.use {
                    java.io.FileOutputStream(it.fileDescriptor).use { out ->
                        // Sin "t": se vacía el archivo si se puede (en una tubería no se puede y no hace falta).
                        if ('t' !in mode) runCatching { out.channel.truncate(0); out.channel.position(0) }
                        out.write(bytes)
                        out.flush()
                        runCatching { out.fd.sync() }
                    }
                }
            }
            if (r.isSuccess) return
            if (first == null) first = r.exceptionOrNull()
        }
        // Archivo de la galería de medios (content://media/…, p. ej. abierto desde el explorador de archivos).
        var mediaNote = ""
        if (!asked && uri.authority == android.provider.MediaStore.AUTHORITY && first is SecurityException) {
            val tried = ArrayList<String>()
            // 1) Permiso del sistema para modificarlo (cuadro "¿Permitir que … modifique este archivo?"),
            //    con su Uri y con la de Descargas/Archivos del mismo id.
            for (u in mediaAlternatives(uri)) {
                if (askMediaWrite(u, first, tried)) {
                    if (runCatching { writeUri(u, bytes, asked = true) }.onFailure { tried += "escribir ${shortUri(u)}: ${it::class.simpleName}" }.isSuccess) return
                }
            }
            // 2) Permiso, una sola vez, para la carpeta del archivo (como al exportar a PDF): se escribe por su nombre.
            val r = runCatching { writeThroughFolder(uri, bytes) }
            if (r.getOrNull() == true) return
            val err = r.exceptionOrNull()
            tried += if (err != null) "carpeta: ${err::class.simpleName} ${err.message}" else "carpeta: no elegida"
            mediaNote = "; intentos: " + tried.joinToString("; ")
        }
        val where = placeOf(uri)
        // Datos para saber por qué falla (proveedor, lo que anuncia y el permiso que nos dio).
        val granted = contentResolver.persistedUriPermissions.firstOrNull { it.uri == uri }?.isWritePermission
            ?: (checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        val details = "detalles: ${uri.authority}; escritura anunciada: ${if (supportsWrite(uri)) "sí" else "no"}; " +
            "permiso de escritura: ${if (granted) "sí" else "no"}; error: ${first?.let { it::class.simpleName + " " + it.message } ?: "?"}$mediaNote"
        val who = where.takeIf { it.isNotEmpty() && '.' !in it } ?: "Este proveedor"
        if (!granted || !supportsWrite(uri) || mediaNote.isNotEmpty()) {
            throw com.procesadortexto.shared.ReadOnlyLocationException("$who no deja que otras apps modifiquen este archivo (solo lectura) [$details]")
        }
        throw IllegalStateException("No se puede escribir el archivo [$details]", first)
    }

    // Permiso del usuario para modificar un archivo de medios (MediaStore.createWriteRequest).
    private var mediaGrant: java.util.concurrent.CompletableFuture<Boolean>? = null
    private val mediaWriteLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        mediaGrant?.complete(r.resultCode == RESULT_OK)
        mediaGrant = null
    }

    /**
     * Pide al usuario permiso para modificar [uri] (cuadro del sistema "¿Permitir que … modifique
     * este archivo?") y espera su respuesta; se llama fuera del hilo de la interfaz, como write.
     */
    private fun askMediaWrite(uri: Uri, error: Throwable, tried: MutableList<String>): Boolean {
        val sender = when {
            android.os.Build.VERSION.SDK_INT >= 30 ->
                runCatching { android.provider.MediaStore.createWriteRequest(contentResolver, listOf(uri)).intentSender }
                    .onFailure { tried += "permiso ${shortUri(uri)}: ${it::class.simpleName} ${it.message}" }.getOrNull()
            android.os.Build.VERSION.SDK_INT >= 29 && error is android.app.RecoverableSecurityException -> error.userAction.actionIntent.intentSender
            else -> null.also { tried += "permiso ${shortUri(uri)}: no disponible en Android ${android.os.Build.VERSION.SDK_INT}" }
        } ?: return false
        val grant = java.util.concurrent.CompletableFuture<Boolean>()
        runOnUiThread {
            mediaGrant = grant
            runCatching { mediaWriteLauncher.launch(androidx.activity.result.IntentSenderRequest.Builder(sender).build()) }
                .onFailure { tried += "cuadro ${shortUri(uri)}: ${it::class.simpleName}"; grant.complete(false) }
        }
        val ok = runCatching { grant.get(10, java.util.concurrent.TimeUnit.MINUTES) }.getOrDefault(false)
        if (!ok) tried += "permiso ${shortUri(uri)}: denegado"
        return ok
    }

    private fun shortUri(uri: Uri) = uri.toString().removePrefix("content://media/")

    /** [uri] y la misma entrada vista desde Descargas y desde Archivos (MediaStore), sin repetir. */
    private fun mediaAlternatives(uri: Uri): List<Uri> {
        val id = runCatching { android.content.ContentUris.parseId(uri) }.getOrDefault(-1L)
        val out = linkedSetOf(uri)
        if (id >= 0 && android.os.Build.VERSION.SDK_INT >= 29) {
            out += android.content.ContentUris.withAppendedId(android.provider.MediaStore.Downloads.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL), id)
            out += android.provider.MediaStore.Files.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL, id)
        }
        return out.toList()
    }

    /**
     * Escribe el archivo de medios [uri] a través de su carpeta en el almacenamiento del dispositivo:
     * si no hay permiso guardado para ella, lo pide una vez (selector de carpeta del sistema, abierto
     * en esa carpeta) y lo recuerda. Devuelve false si el usuario no la elige.
     */
    private fun writeThroughFolder(uri: Uri, bytes: ByteArray): Boolean {
        val (volume, relative, name) = mediaPlace(uri) ?: error("no se sabe en qué carpeta está")
        val parentId = "$volume:" + relative.trim('/')
        val docId = if (relative.trim('/').isEmpty()) "$volume:$name" else "$parentId/$name"
        fun treeFor(): Uri? = contentResolver.persistedUriPermissions.firstOrNull { p ->
            p.isWritePermission && runCatching { DocumentsContract.isTreeUri(p.uri) }.getOrDefault(false) &&
                p.uri.authority == EXTERNAL_STORAGE && covers(DocumentsContract.getTreeDocumentId(p.uri), parentId)
        }?.uri
        val tree = treeFor() ?: run {
            val picked = java.util.concurrent.CompletableFuture<Uri?>()
            runOnUiThread {
                folderGrant = picked
                runCatching { mediaFolderLauncher.launch(DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE, parentId)) }
                    .onFailure { picked.complete(null) }
            }
            runCatching { picked.get(10, java.util.concurrent.TimeUnit.MINUTES) }.getOrNull() ?: return false
            treeFor() ?: error("la carpeta elegida no es la del archivo ($relative)")
        }
        val dest = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
        contentResolver.openOutputStream(dest, "wt")?.use { it.write(bytes) } ?: error("no se puede escribir")
        return true
    }

    /** Volumen (como lo nombra el almacenamiento del dispositivo), carpeta relativa y nombre de un archivo de MediaStore. */
    private fun mediaPlace(uri: Uri): Triple<String, String, String>? {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val cols = arrayOf(android.provider.MediaStore.MediaColumns.VOLUME_NAME, android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.provider.MediaStore.MediaColumns.DISPLAY_NAME)
            runCatching {
                contentResolver.query(uri, cols, null, null, null)?.use { c ->
                    if (c.moveToFirst() && c.getString(1) != null && c.getString(2) != null) {
                        val vol = c.getString(0).orEmpty()
                        val volume = if (vol.isEmpty() || vol == android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY || vol == android.provider.MediaStore.VOLUME_EXTERNAL) "primary" else vol.uppercase()
                        return Triple(volume, c.getString(1), c.getString(2))
                    }
                }
            }
        }
        // Android 8-9 (o si falta RELATIVE_PATH): ruta completa del archivo.
        @Suppress("DEPRECATION")
        val path = runCatching {
            contentResolver.query(uri, arrayOf(android.provider.MediaStore.MediaColumns.DATA), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: return null
        val root = android.os.Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') + "/"
        if (!path.startsWith(root)) return null
        val rel = path.removePrefix(root)
        return Triple("primary", rel.substringBeforeLast('/', ""), rel.substringAfterLast('/'))
    }

    // Carpeta de un archivo de medios que no se deja modificar (revisión 23 de la 0.29.0).
    private var folderGrant: java.util.concurrent.CompletableFuture<Uri?>? = null
    private val mediaFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { runCatching { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
        folderGrant?.complete(uri)
        folderGrant = null
    }

    /** El proveedor anuncia que el documento se puede escribir (FLAG_SUPPORTS_WRITE). */
    private fun supportsWrite(uri: Uri): Boolean = runCatching {
        contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { c ->
            c.moveToFirst() && (c.getInt(0) and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0
        } ?: true
    }.getOrDefault(true)

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "documento.docx"

    private companion object {
        const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        const val DOCM_MIME = "application/vnd.ms-word.document.macroEnabled.12"
        const val DOTX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.template"
        const val DOTM_MIME = "application/vnd.ms-word.template.macroEnabled.12"
        const val PDF_MIME = "application/pdf"
        const val EXTRA_CONFIG_FILE = "archivoConfiguracion"

        /** Documento que otra ventana de la app pasa a esta (RF-051). */
        const val EXTRA_TICKET = "documentoTraspasado"
        const val EXTRA_OWN_WINDOW = "ventanaPropia"
        const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
        const val PREFS = "procesador"
        const val CRASH_FILE = "ultimo-error.txt"
        const val PREF_CONFIG_TREE = "carpetaConfiguracion"
    }
}
