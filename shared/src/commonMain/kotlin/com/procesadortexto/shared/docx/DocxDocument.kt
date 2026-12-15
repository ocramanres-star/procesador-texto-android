package com.procesadortexto.shared.docx

import com.procesadortexto.shared.docx.opc.OpcPackage
import com.procesadortexto.shared.docx.opc.OpcPart
import com.procesadortexto.shared.docx.xml.XmlDocument
import com.procesadortexto.shared.docx.zip.ZipFormatException

/** No se ha podido abrir el archivo. [message] está en español y se puede mostrar al usuario. */
class DocxException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Documento de Word abierto (motor .docx propio, DT-002).
 *
 * Fase 1: abrir y volver a guardar sin perder nada (DOCX-001). La app todavía no
 * edita el contenido, pero ya interpreta el documento principal como árbol XML sin
 * pérdidas, que es sobre lo que trabajará la edición en fases posteriores. Todo lo
 * demás (comentarios, revisiones, macros, partes desconocidas) se conserva intacto.
 */
class DocxDocument private constructor(
    val pkg: OpcPackage,
    /** Parte principal, normalmente "/word/document.xml". */
    val mainPart: OpcPart,
) {
    /**
     * Árbol XML del documento principal, o null si no se ha podido interpretar sin
     * pérdidas; en ese caso el documento se sigue guardando intacto.
     */
    val mainDocument: XmlDocument? get() = mainPart.xml

    /** Qué contiene el archivo y qué avisos hay que mostrar al usuario. */
    val inventory: DocxInventory by lazy { DocxInventory.of(this) }

    /** Devuelve los bytes del .docx listo para guardar (RF-003). */
    fun save(): ByteArray = pkg.toBytes()

    /** Es una plantilla (.dotx o .dotm), RF-041. */
    val isTemplate: Boolean get() = mainPart.contentType in TEMPLATE_TYPES.values

    /**
     * Convierte el paquete en plantilla o en documento cambiando solo el tipo de la parte
     * principal, como hace Word al guardar como .dotx o al crear un documento desde una plantilla
     * (RF-041). Las macros (.docm/.dotm) se conservan. Devuelve true si ha cambiado algo.
     */
    fun setTemplate(template: Boolean): Boolean {
        val current = mainPart.contentType ?: return false
        val target = if (template) TEMPLATE_TYPES[current] ?: return false
        else TEMPLATE_TYPES.entries.firstOrNull { it.value == current }?.key ?: return false
        pkg.setContentType(mainPart.name, target)
        return true
    }

    companion object {
        /** Tipo de documento → tipo de plantilla equivalente. */
        private val TEMPLATE_TYPES = mapOf(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml" to
                "application/vnd.openxmlformats-officedocument.wordprocessingml.template.main+xml",
            "application/vnd.ms-word.document.macroEnabled.main+xml" to "application/vnd.ms-word.template.macroEnabledTemplate.main+xml",
        )

        /** Tipos de la parte principal: .docx, .docm, .dotx y .dotm. */
        val MAIN_CONTENT_TYPES = setOf(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml",
            "application/vnd.ms-word.document.macroEnabled.main+xml",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.template.main+xml",
            "application/vnd.ms-word.template.macroEnabledTemplate.main+xml",
        )

        private val OFFICE_DOCUMENT_RELATIONSHIPS = setOf(
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument",
            "http://purl.oclc.org/ooxml/officeDocument/relationships/officeDocument",
        )

        // Cabecera de un archivo OLE (CFB): .doc antiguo o .docx cifrado con contraseña.
        private val CFB_SIGNATURE = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(),
        )

        /** Abre un .docx (RF-002). Lanza [DocxException] con un mensaje en español si no puede. */
        fun open(bytes: ByteArray): DocxDocument {
            if (bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(CFB_SIGNATURE)) {
                throw DocxException(
                    "El archivo está protegido con contraseña o es un .doc antiguo. " +
                        "Todavía no se puede abrir (DOCX-017).",
                )
            }
            val pkg = try {
                OpcPackage.read(bytes)
            } catch (e: ZipFormatException) {
                throw DocxException("El archivo no es un .docx válido: ${e.message}", e)
            }
            val mainName = pkg.relationships("/")
                .firstOrNull { it.type in OFFICE_DOCUMENT_RELATIONSHIPS && !it.isExternal }
                ?.targetPartName
                ?: throw DocxException("El archivo no es un documento de Word: falta la relación con el documento principal.")
            val main = pkg.part(mainName)
                ?: throw DocxException("El archivo está dañado: falta el documento principal ($mainName).")
            if (main.contentType !in MAIN_CONTENT_TYPES) {
                throw DocxException("El archivo no es un documento de Word (tipo ${main.contentType ?: "desconocido"}).")
            }
            if (!main.isReadable) throw DocxException("El documento principal está cifrado o usa una compresión no admitida.")
            try {
                main.originalContent
            } catch (e: ZipFormatException) {
                throw DocxException("El archivo está dañado: ${e.message}", e)
            }
            return DocxDocument(pkg, main)
        }
    }
}
