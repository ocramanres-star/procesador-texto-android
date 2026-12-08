package com.procesadortexto.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.procesadortexto.shared.App
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget

/** Punto de entrada en Android (plataforma prioritaria, RNF-004). */
class MainActivity : ComponentActivity(), FileAccess {

    private var incomingFile by mutableStateOf<PickedFile?>(null)
    private var onOpenPicked: ((PickedFile?) -> Unit)? = null
    private var onSavePicked: ((SaveTarget?) -> Unit)? = null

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleViewIntent(intent)
        setContent { App(files = this, incomingFile = incomingFile) }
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

    override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) {
        onSavePicked = onPicked
        saveLauncher.launch(suggestedName)
    }

    private fun pickedFile(uri: Uri) = PickedFile(displayName(uri)) {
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
    }
}
