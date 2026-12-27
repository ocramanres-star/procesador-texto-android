package com.procesadortexto.shared

import androidx.compose.ui.draganddrop.DragAndDropEvent
import com.procesadortexto.shared.config.ConfigStorage

/**
 * Un archivo elegido por el usuario para abrir. [read] se llama fuera del hilo de la interfaz.
 * [write], si existe, guarda encima del mismo archivo (Guardar, RF-003).
 */
class PickedFile(
    val name: String,
    val write: ((ByteArray) -> Unit)? = null,
    /** Dónde está, para volver a abrirlo desde Recientes (RF-040) y para su historial (RF-032): URI o ruta; null si no se puede. */
    val location: String? = null,
    /** Dónde está, para mostrarlo (carpeta, Descargas…). */
    val place: String = "",
    val read: () -> ByteArray,
)

/** Un destino elegido por el usuario para guardar. [write] se llama fuera del hilo de la interfaz. */
class SaveTarget(val name: String, var location: String? = null, val place: String = "", val write: (ByteArray) -> Unit)

/** Un archivo junto al documento (Exportar a PDF, RF-049): [exists] = ya hay uno con ese nombre. */
/** El sitio del documento no deja escribirlo (solo lectura): al guardar se abre Guardar como. */
class ReadOnlyLocationException(message: String) : Exception(message)

class SiblingFile(val exists: Boolean, val target: SaveTarget)

/**
 * Selectores de archivos de cada plataforma: en Android, el selector del sistema
 * (almacenamiento del dispositivo; RF-002, RF-003); en escritorio, el diálogo de Windows.
 */
interface FileAccess {
    fun pickFileToOpen(onPicked: (PickedFile?) -> Unit)
    fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit)

    /** Dónde guardar una plantilla (.dotx, RF-041); por omisión, como Guardar como. */
    fun pickTemplateTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = pickSaveTarget(suggestedName, onPicked)

    /** La plataforma deja elegir la carpeta de configuración (Android: cualquier carpeta visible en el gestor de archivos). */
    val canPickConfigFolder: Boolean get() = false

    /** Elige otra carpeta para los archivos de configuración y la recuerda. */
    fun pickConfigFolder(onPicked: (ConfigStorage?) -> Unit) = onPicked(null)

    /** Vuelve a abrir un documento reciente por su [PickedFile.location] (RF-040); null si ya no se puede (sin permiso, borrado…). */
    fun reopen(location: String): PickedFile? = null

    /** Elige una imagen para Insertar > Imagen (RF-012): en Android, el selector del sistema. */
    fun pickImage(onPicked: (PickedFile?) -> Unit) = onPicked(null)

    /** Cualquier archivo de los tipos [mimeTypes] (p. ej. un diccionario .oxt, RF-034). */
    fun pickFile(mimeTypes: List<String>, onPicked: (PickedFile?) -> Unit) = onPicked(null)

    /** Imagen del portapapeles del sistema (copiada en otra app), o null si no hay ninguna (RF-012). */
    fun clipboardImage(): PickedFile? = null

    /** HTML del portapapeles del sistema (copiado con formato en otra app, RF-005), o null si no hay. */
    fun clipboardHtml(): String? = null

    /** El arrastre trae imágenes o archivos que se pueden soltar en el documento (RF-012). */
    fun acceptsDrop(event: DragAndDropEvent): Boolean = false

    /** Imágenes soltadas en el documento desde otra app (RF-012). */
    fun droppedImages(event: DragAndDropEvent): List<PickedFile> = emptyList()

    /** Imprimir a PDF (RF-049): el usuario elige carpeta y nombre del PDF. */
    fun pickPdfTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)

    /** Exportar configuración (RF-066): el usuario elige carpeta y nombre del .zip. */
    fun pickZipTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)

    /**
     * Exportar a PDF (RF-049): el archivo [name] en la misma carpeta que el documento de
     * [location]. Android puede pedir antes permiso para esa carpeta (y lo recuerda). null si
     * la ubicación no admite crear archivos (algunos proveedores en la nube).
     */
    fun siblingFile(location: String, name: String, onResult: (SiblingFile?) -> Unit) = onResult(null)

    /** Imprimir (RF-026): manda el PDF al sistema de impresión. false si la plataforma no puede. */
    fun print(name: String, pdf: ByteArray): Boolean = false

    /** Se puede abrir el archivo de [location] (URI o ruta) con la app predeterminada del sistema. */
    fun canOpenFile(location: String): Boolean = false

    /** Abre el archivo de [location] con la app predeterminada para [mimeType]; false si no se puede. */
    fun openFile(location: String, mimeType: String): Boolean = false

    /** Se puede abrir en el explorador de archivos la carpeta que contiene [location] (RF-049). */
    fun canOpenFolderOf(location: String): Boolean = false

    /** Abre en el explorador de archivos la carpeta que contiene el archivo de [location]; false si no se puede. */
    fun openFolderOf(location: String): Boolean = false

    /**
     * Abre la carpeta de la configuración [storage] en el explorador del sistema (RF-025).
     * false si la plataforma no puede (p. ej. la carpeta privada de la app en Android).
     */
    fun openConfigFolder(storage: com.procesadortexto.shared.config.ConfigStorage): Boolean = false
}
