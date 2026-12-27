package com.procesadortexto.desktop

import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.procesadortexto.shared.App
import com.procesadortexto.shared.AppInfo
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.SiblingFile
import com.procesadortexto.shared.config.ConfigStorage
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/** Selectores de archivos de escritorio (Windows, plataforma secundaria, RNF-004). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private object DesktopFileAccess : FileAccess {
    override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) {
        val dialog = FileDialog(null as Frame?, "Abrir documento", FileDialog.LOAD)
        dialog.setFilenameFilter { _, name -> name.lowercase().let { it.endsWith(".docx") || it.endsWith(".docm") || it.endsWith(".dotx") || it.endsWith(".dotm") } }
        dialog.isVisible = true
        val file = dialog.file?.let { File(dialog.directory, it) }
        onPicked(file?.let(::documentFile))
    }

    private fun documentFile(f: File) = PickedFile(f.name, write = { bytes -> writeSafely(f, bytes) }, location = f.absolutePath, place = f.parent ?: "") { f.readBytes() }

    override fun reopen(location: String): PickedFile? = File(location).takeIf { it.isFile && it.canRead() }?.let(::documentFile)

    override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) {
        val dialog = FileDialog(null as Frame?, "Guardar como", FileDialog.SAVE)
        dialog.file = suggestedName
        dialog.isVisible = true
        val file = dialog.file?.let { File(dialog.directory, it) }
        onPicked(file?.let { f -> SaveTarget(f.name, f.absolutePath, f.parent ?: "") { bytes -> writeSafely(f, bytes) } })
    }

    private val IMAGE_EXTENSIONS = listOf(".png", ".jpg", ".jpeg", ".gif")

    override fun canOpenFile(location: String): Boolean = File(location).exists()

    override fun openFile(location: String, mimeType: String): Boolean =
        runCatching { java.awt.Desktop.getDesktop().open(File(location)) }.isSuccess

    override fun canOpenFolderOf(location: String): Boolean = File(location).parentFile?.isDirectory == true

    /** Explorador de Windows con el PDF seleccionado (RF-049); si no, la carpeta. */
    override fun openFolderOf(location: String): Boolean {
        val f = File(location)
        val dir = f.parentFile ?: return false
        if (System.getProperty("os.name").orEmpty().startsWith("Windows") &&
            runCatching { ProcessBuilder("explorer.exe", "/select,", f.absolutePath).start() }.isSuccess
        ) return true
        return runCatching { java.awt.Desktop.getDesktop().open(dir) }.isSuccess
    }

    override fun pickFile(mimeTypes: List<String>, onPicked: (PickedFile?) -> Unit) {
        val dialog = FileDialog(null as Frame?, "Abrir", FileDialog.LOAD)
        dialog.isVisible = true
        val file = dialog.file?.let { File(dialog.directory, it) }
        onPicked(file?.let { f -> PickedFile(f.name) { f.readBytes() } })
    }

    override fun pickImage(onPicked: (PickedFile?) -> Unit) {
        val dialog = FileDialog(null as Frame?, "Insertar imagen", FileDialog.LOAD)
        dialog.setFilenameFilter { _, name -> IMAGE_EXTENSIONS.any { name.lowercase().endsWith(it) } }
        dialog.isVisible = true
        val file = dialog.file?.let { File(dialog.directory, it) }
        onPicked(file?.let { f -> PickedFile(f.name) { f.readBytes() } })
    }

    /** HTML del portapapeles (texto copiado con formato en otra app, RF-005). */
    override fun clipboardHtml(): String? {
        val cb = runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard }.getOrNull() ?: return null
        for (flavor in listOf(java.awt.datatransfer.DataFlavor.allHtmlFlavor, java.awt.datatransfer.DataFlavor.fragmentHtmlFlavor)) {
            val html = runCatching { if (cb.isDataFlavorAvailable(flavor)) cb.getData(flavor) as? String else null }.getOrNull()
            if (!html.isNullOrBlank()) return html
        }
        return null
    }

    /** Imagen del portapapeles (p. ej. una captura): se convierte a PNG (RF-012). */
    override fun clipboardImage(): PickedFile? {
        val cb = runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard }.getOrNull() ?: return null
        val image = runCatching {
            if (cb.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor)) cb.getData(java.awt.datatransfer.DataFlavor.imageFlavor) as? java.awt.Image else null
        }.getOrNull() ?: return null
        return PickedFile("Imagen") { pngBytes(image) }
    }

    override fun acceptsDrop(event: DragAndDropEvent): Boolean =
        event.awtTransferable.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)

    override fun pickPdfTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) {
        val dialog = FileDialog(null as Frame?, "Imprimir a PDF", FileDialog.SAVE)
        dialog.file = suggestedName
        dialog.isVisible = true
        val file = dialog.file?.let { n -> File(dialog.directory, if (n.lowercase().endsWith(".pdf")) n else "$n.pdf") }
        onPicked(file?.let { f -> SaveTarget(f.name, f.absolutePath, f.parent ?: "") { bytes -> writeSafely(f, bytes) } })
    }

    override fun pickZipTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) {
        val dialog = FileDialog(null as Frame?, "Exportar configuración", FileDialog.SAVE)
        dialog.file = suggestedName
        dialog.isVisible = true
        val file = dialog.file?.let { n -> File(dialog.directory, if (n.lowercase().endsWith(".zip")) n else "$n.zip") }
        onPicked(file?.let { f -> SaveTarget(f.name, f.absolutePath, f.parent ?: "") { bytes -> writeSafely(f, bytes) } })
    }

    override fun siblingFile(location: String, name: String, onResult: (SiblingFile?) -> Unit) {
        val dir = File(location).parentFile?.takeIf { it.isDirectory && it.canWrite() }
        onResult(dir?.let { d ->
            val f = File(d, name)
            SiblingFile(f.exists(), SaveTarget(f.name, f.absolutePath, d.absolutePath) { bytes -> writeSafely(f, bytes) })
        })
    }

    /** Imprimir: el PDF se manda a la impresora con la aplicación de PDF del sistema. */
    /** Explorador de Windows (o el del sistema) en la carpeta de configuración (RF-025). */
    override fun openConfigFolder(storage: ConfigStorage): Boolean {
        val dir = File(storage.location).takeIf { it.isDirectory || it.mkdirs() } ?: return false
        val desktop = runCatching { java.awt.Desktop.getDesktop() }.getOrNull() ?: return false
        return runCatching { desktop.open(dir) }.isSuccess
    }

    override fun print(name: String, pdf: ByteArray): Boolean {
        val desktop = runCatching { java.awt.Desktop.getDesktop() }.getOrNull() ?: return false
        val tmp = File.createTempFile(name.filter { it.isLetterOrDigit() || it == ' ' }.ifBlank { "documento" } + "-", ".pdf").apply { writeBytes(pdf); deleteOnExit() }
        return runCatching {
            if (desktop.isSupported(java.awt.Desktop.Action.PRINT)) desktop.print(tmp) else desktop.open(tmp)
            true
        }.getOrDefault(false)
    }

    override fun droppedImages(event: DragAndDropEvent): List<PickedFile> {
        val t = event.awtTransferable
        val files = runCatching { t.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<*> }.getOrNull().orEmpty()
        return files.filterIsInstance<File>().filter { f -> IMAGE_EXTENSIONS.any { f.name.lowercase().endsWith(it) } }
            .map { f -> PickedFile(f.name) { f.readBytes() } }
    }
}

private fun pngBytes(image: java.awt.Image): ByteArray {
    val buffered = image as? java.awt.image.BufferedImage ?: java.awt.image.BufferedImage(
        image.getWidth(null).coerceAtLeast(1), image.getHeight(null).coerceAtLeast(1), java.awt.image.BufferedImage.TYPE_INT_ARGB,
    ).also { b -> b.createGraphics().apply { drawImage(image, 0, 0, null); dispose() } }
    val out = java.io.ByteArrayOutputStream()
    javax.imageio.ImageIO.write(buffered, "png", out)
    return out.toByteArray()
}

/** Escribe a un temporal y lo sustituye de golpe, para no dejar nunca un archivo a medias (RNF-008). */
private fun writeSafely(target: File, bytes: ByteArray) {
    val tmp = File(target.parentFile, ".${target.name}.tmp")
    tmp.writeBytes(bytes)
    java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
}

/** Configuración de escritorio: %APPDATA%\ProcesadorTexto\configuracion (o ~/.procesadortexto). */
private class DesktopConfigStorage : ConfigStorage {
    val dir = System.getenv("APPDATA")?.let { File(it, "ProcesadorTexto/configuracion") }
        ?: File(System.getProperty("user.home"), ".procesadortexto/configuracion")

    override val location: String get() = dir.absolutePath
    override fun read(name: String): String? = File(dir, name).takeIf { it.isFile }?.readText()
    override fun write(name: String, text: String) {
        dir.mkdirs()
        writeSafely(File(dir, name), text.encodeToByteArray())
    }
    override fun readBytes(name: String): ByteArray? = File(dir, name).takeIf { it.isFile }?.readBytes()
    override fun writeBytes(name: String, bytes: ByteArray) {
        File(dir, name).parentFile.mkdirs()
        writeSafely(File(dir, name), bytes)
    }
    override fun delete(name: String) {
        File(dir, name).delete()
    }
    override fun list(dir: String): List<String> = File(this.dir, dir).listFiles()?.filter { it.isFile }?.map { it.name }.orEmpty()
}

/** Ventana de la app: su número y, si es para editar un archivo de configuración, su nombre (RF-025), o el documento que recoge (RF-051). */
private class DesktopWindow(val id: Int, val configFile: String? = null, val ticket: Int? = null)

/** Punto de entrada en escritorio (Windows, plataforma secundaria, RNF-004). */
fun main() {
    val storage = DesktopConfigStorage()
    val data = desktopDataStore()
    application {
        // Ventanas de la app (RF-051): Vista > Nueva ventana abre otra, cada una con sus pestañas.
        val windows = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateListOf(DesktopWindow(0)) }
        com.procesadortexto.shared.ui.InstanceRegistry.openWindow = { file, ticket -> windows += DesktopWindow((windows.maxOfOrNull { it.id } ?: 0) + 1, file, ticket) }
        val icon = androidx.compose.runtime.remember {
            androidx.compose.ui.graphics.painter.BitmapPainter(
                org.jetbrains.skia.Image.makeFromEncoded(DesktopFileAccess::class.java.getResource("/icono.png")!!.readBytes()).toComposeImageBitmap(),
            )
        }
        for (entry in windows) {
            val file = entry.configFile
            androidx.compose.runtime.key(entry.id) {
                Window(
                    onCloseRequest = {
                        windows.remove(entry)
                        if (windows.isEmpty()) exitApplication()
                    },
                    title = file ?: AppInfo.NAME,
                    icon = icon,
                ) {
                    val frame = window
                    App(
                        files = DesktopFileAccess,
                        configStorage = storage,
                        dataStore = data,
                        bringToFront = {
                            frame.isMinimized = false
                            frame.toFront()
                            frame.requestFocus()
                        },
                        editConfigFile = file,
                        ticket = entry.ticket,
                        closeWindow = {
                            windows.remove(entry)
                            if (windows.isEmpty()) exitApplication()
                        },
                    )
                }
            }
        }
    }
}

/** Datos privados de la app (autoguardado, recientes, historial): %APPDATA%\ProcesadorTexto\datos (o ~/.procesadortexto/datos). */
private fun desktopDataStore() = com.procesadortexto.shared.storage.FileDataStore(
    System.getenv("APPDATA")?.let { File(it, "ProcesadorTexto/datos") } ?: File(System.getProperty("user.home"), ".procesadortexto/datos"),
)
