package com.procesadortexto.shared

/** Un archivo elegido por el usuario para abrir. [read] se llama fuera del hilo de la interfaz. */
class PickedFile(val name: String, val read: () -> ByteArray)

/** Un destino elegido por el usuario para guardar. [write] se llama fuera del hilo de la interfaz. */
class SaveTarget(val name: String, val write: (ByteArray) -> Unit)

/**
 * Selectores de archivos de cada plataforma: en Android, el selector del sistema
 * (almacenamiento, Drive, OneDrive…; RF-002, RF-003); en escritorio, el diálogo de Windows.
 */
interface FileAccess {
    fun pickFileToOpen(onPicked: (PickedFile?) -> Unit)
    fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit)
}
