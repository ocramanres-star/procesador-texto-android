package com.procesadortexto.desktop

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.procesadortexto.shared.App
import com.procesadortexto.shared.AppInfo
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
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
        onPicked(file?.let { PickedFile(it.name) { it.readBytes() } })
    }

    override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) {
        val dialog = FileDialog(null as Frame?, "Guardar como", FileDialog.SAVE)
        dialog.file = suggestedName
        dialog.isVisible = true
        val file = dialog.file?.let { File(dialog.directory, it) }
        onPicked(file?.let { SaveTarget(it.name) { bytes -> it.writeBytes(bytes) } })
    }
}

/** Punto de entrada en escritorio (Windows, plataforma secundaria, RNF-004). */
fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = AppInfo.NAME) {
        App(files = DesktopFileAccess)
    }
}
