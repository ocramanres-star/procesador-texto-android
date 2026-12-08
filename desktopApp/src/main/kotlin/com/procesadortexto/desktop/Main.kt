package com.procesadortexto.desktop

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.procesadortexto.shared.App
import com.procesadortexto.shared.AppInfo
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.ConfigStorage
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/** Selectores de archivos de escritorio (Windows, plataforma secundaria, RNF-004). */
private object DesktopFileAccess : FileAccess {
    override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) {
        val dialog = FileDialog(null as Frame?, "Abrir documento", FileDialog.LOAD)
        dialog.setFilenameFilter { _, name -> name.lowercase().let { it.endsWith(".docx") || it.endsWith(".docm") } }
        dialog.isVisible = true
        val file = dialog.file?.let { File(dialog.directory, it) }
        onPicked(file?.let { f -> PickedFile(f.name, write = { bytes -> writeSafely(f, bytes) }) { f.readBytes() } })
    }

    override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) {
        val dialog = FileDialog(null as Frame?, "Guardar como", FileDialog.SAVE)
        dialog.file = suggestedName
        dialog.isVisible = true
        val file = dialog.file?.let { File(dialog.directory, it) }
        onPicked(file?.let { f -> SaveTarget(f.name) { bytes -> writeSafely(f, bytes) } })
    }
}

/** Escribe a un temporal y lo sustituye de golpe, para no dejar nunca un archivo a medias (RNF-008). */
private fun writeSafely(target: File, bytes: ByteArray) {
    val tmp = File(target.parentFile, ".${target.name}.tmp")
    tmp.writeBytes(bytes)
    java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
}

/** Configuración de escritorio: %APPDATA%\ProcesadorTexto\configuracion (o ~/.procesadortexto). */
private class DesktopConfigStorage : ConfigStorage {
    private val dir = System.getenv("APPDATA")?.let { File(it, "ProcesadorTexto/configuracion") }
        ?: File(System.getProperty("user.home"), ".procesadortexto/configuracion")

    override val location: String get() = dir.absolutePath
    override fun read(name: String): String? = File(dir, name).takeIf { it.isFile }?.readText()
    override fun write(name: String, text: String) {
        dir.mkdirs()
        writeSafely(File(dir, name), text.encodeToByteArray())
    }
}

/** Punto de entrada en escritorio (Windows, plataforma secundaria, RNF-004). */
fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = AppInfo.NAME) {
        App(files = DesktopFileAccess, configStorage = DesktopConfigStorage())
    }
}
