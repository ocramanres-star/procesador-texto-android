package com.procesadortexto.shared

import com.procesadortexto.shared.config.ConfigStorage

/**
 * Un archivo elegido por el usuario para abrir. [read] se llama fuera del hilo de la interfaz.
 * [write], si existe, guarda encima del mismo archivo (Guardar, RF-003).
 */
class PickedFile(val name: String, val write: ((ByteArray) -> Unit)? = null, val read: () -> ByteArray)

/** Un destino elegido por el usuario para guardar. [write] se llama fuera del hilo de la interfaz. */
class SaveTarget(val name: String, val write: (ByteArray) -> Unit)

/**
 * Selectores de archivos de cada plataforma: en Android, el selector del sistema
 * (almacenamiento, Drive, OneDrive…; RF-002, RF-003); en escritorio, el diálogo de Windows.
 */
interface FileAccess {
    fun pickFileToOpen(onPicked: (PickedFile?) -> Unit)
    fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit)

    /** La plataforma deja elegir la carpeta de configuración (Android: cualquier carpeta visible en el gestor de archivos). */
    val canPickConfigFolder: Boolean get() = false

    /** Elige otra carpeta para los archivos de configuración y la recuerda. */
    fun pickConfigFolder(onPicked: (ConfigStorage?) -> Unit) = onPicked(null)
}
