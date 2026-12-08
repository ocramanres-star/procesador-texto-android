package com.procesadortexto.shared.docx.opc

import com.procesadortexto.shared.docx.xml.XmlDocument
import com.procesadortexto.shared.docx.zip.ZipArchive
import com.procesadortexto.shared.docx.zip.ZipEntry
import com.procesadortexto.shared.docx.zip.ZipReader
import com.procesadortexto.shared.docx.zip.ZipWriter

/**
 * Paquete OPC (Open Packaging Conventions): el ZIP de un .docx visto como un
 * conjunto de "partes" con su tipo de contenido y sus relaciones (DT-002).
 *
 * Todas las partes del archivo original se conservan, en el mismo orden y con sus
 * bytes intactos, salvo las que la app modifique de verdad (DOCX-001).
 */
class OpcPackage private constructor(private val archive: ZipArchive) {

    /** Todas las partes, en el orden en que estaban dentro del ZIP. */
    val parts: List<OpcPart> = archive.entries.map { OpcPart(this, it) }

    private val contentTypes: ContentTypes by lazy {
        val xml = part(CONTENT_TYPES_PART)?.xml
        if (xml != null) ContentTypes.from(xml) else ContentTypes(emptyMap(), emptyMap())
    }

    private val relationshipCache = mutableMapOf<String, List<OpcRelationship>>()

    /** Parte por su nombre OPC, p. ej. "/word/document.xml" (sin distinguir mayúsculas). */
    fun part(name: String): OpcPart? = parts.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** Tipo de contenido declarado en [Content_Types].xml para la parte. */
    fun contentTypeOf(partName: String): String? = contentTypes.lookup(partName)

    /** Relaciones del paquete (source = "/") o de una parte. */
    fun relationships(sourcePartName: String = "/"): List<OpcRelationship> =
        relationshipCache.getOrPut(sourcePartName) {
            val relsPart = part(relationshipsPartName(sourcePartName)) ?: return@getOrPut emptyList()
            val root = relsPart.xml?.root ?: return@getOrPut emptyList()
            root.childElements.filter { it.localName == "Relationship" }.mapNotNull { r ->
                val id = r.attribute("Id") ?: return@mapNotNull null
                val type = r.attribute("Type") ?: return@mapNotNull null
                val target = r.attribute("Target") ?: return@mapNotNull null
                val external = r.attribute("TargetMode").equals("External", ignoreCase = true)
                OpcRelationship(
                    id = id,
                    type = type,
                    target = target,
                    isExternal = external,
                    targetPartName = if (external) null else resolveTarget(sourcePartName, target),
                )
            }
        }

    /**
     * Escribe el paquete. Las partes sin cambios se copian tal cual (incluidos sus
     * bytes comprimidos); las que tengan XML interpretado se vuelven a escribir desde
     * su árbol, y solo se recomprimen si el resultado es distinto del original.
     */
    fun toBytes(): ByteArray = ZipWriter.write(ZipArchive(parts.map { it.entryForSave() }, archive.comment))

    companion object {
        const val CONTENT_TYPES_PART = "/[Content_Types].xml"

        fun read(bytes: ByteArray): OpcPackage = OpcPackage(ZipReader.read(bytes))

        /** "/word/document.xml" → "/word/_rels/document.xml.rels"; "/" → "/_rels/.rels". */
        fun relationshipsPartName(sourcePartName: String): String {
            if (sourcePartName == "/") return "/_rels/.rels"
            val dir = sourcePartName.substringBeforeLast('/')
            val file = sourcePartName.substringAfterLast('/')
            return "$dir/_rels/$file.rels"
        }

        /** Resuelve el destino relativo de una relación a un nombre de parte absoluto. */
        fun resolveTarget(sourcePartName: String, target: String): String {
            val cleanTarget = target.substringBefore('#')
            val baseSegments = if (cleanTarget.startsWith("/")) {
                mutableListOf()
            } else {
                sourcePartName.trim('/').split('/').dropLast(1).filter { it.isNotEmpty() }.toMutableList()
            }
            for (segment in cleanTarget.split('/')) {
                when (segment) {
                    "", "." -> Unit
                    ".." -> baseSegments.removeLastOrNull()
                    else -> baseSegments += segment
                }
            }
            return "/" + baseSegments.joinToString("/")
        }
    }
}

/** Una parte del paquete (un archivo dentro del ZIP). */
class OpcPart internal constructor(private val pkg: OpcPackage, private val entry: ZipEntry) {
    /** Nombre OPC con barra inicial, p. ej. "/word/document.xml". */
    val name: String = "/" + entry.name

    /** Es una entrada de carpeta del ZIP (no es una parte de verdad, pero se conserva). */
    val isDirectory: Boolean get() = entry.name.endsWith("/")

    val contentType: String? get() = if (isDirectory) null else pkg.contentTypeOf(name)

    val size: Long get() = entry.uncompressedSize

    /** Se puede descomprimir (no está cifrada ni usa un método de compresión raro). */
    val isReadable: Boolean
        get() = !entry.isEncrypted && (entry.method == ZipEntry.METHOD_STORED || entry.method == ZipEntry.METHOD_DEFLATED)

    private var cachedContent: ByteArray? = null
    private var xmlLoaded = false
    private var cachedXml: XmlDocument? = null
    private var replacedContent: ByteArray? = null

    /** Bytes descomprimidos de la parte tal como estaban en el archivo original. */
    val originalContent: ByteArray
        get() = cachedContent ?: entry.readContent().also { cachedContent = it }

    /** Parece XML por su tipo de contenido o por su extensión. */
    val looksLikeXml: Boolean
        get() {
            val type = contentType?.lowercase()
            return type != null && (type.endsWith("+xml") || type.endsWith("/xml")) ||
                name.endsWith(".xml", ignoreCase = true) || name.endsWith(".rels", ignoreCase = true)
        }

    /**
     * Árbol XML de la parte, o null si no es XML o no se puede leer sin pérdidas.
     * Las modificaciones que se hagan en el árbol se guardan con [OpcPackage.toBytes].
     */
    val xml: XmlDocument?
        get() {
            if (!xmlLoaded) {
                xmlLoaded = true
                cachedXml = if (isReadable && looksLikeXml && replacedContent == null) {
                    try {
                        XmlDocument.parseLossless(originalContent)
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
            }
            return cachedXml
        }

    /** Sustituye todo el contenido de la parte (descarta el árbol XML si lo había). */
    fun replaceContent(content: ByteArray) {
        replacedContent = content
        cachedXml = null
        xmlLoaded = true
    }

    internal fun entryForSave(): ZipEntry {
        replacedContent?.let { return entry.withContent(it) }
        val tree = cachedXml ?: return entry
        val serialized = tree.toBytes()
        return if (serialized.contentEquals(originalContent)) entry else entry.withContent(serialized)
    }
}

/** Relación OPC: une una parte (o el paquete) con otra parte o con una URL externa. */
data class OpcRelationship(
    val id: String,
    val type: String,
    val target: String,
    val isExternal: Boolean,
    /** Nombre de la parte de destino, o null si el destino es externo. */
    val targetPartName: String?,
)

/** Contenido de [Content_Types].xml. */
internal class ContentTypes(
    private val defaults: Map<String, String>,
    private val overrides: Map<String, String>,
) {
    fun lookup(partName: String): String? {
        overrides[partName.lowercase()]?.let { return it }
        val extension = partName.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        return defaults[extension]
    }

    companion object {
        fun from(xml: XmlDocument): ContentTypes {
            val defaults = mutableMapOf<String, String>()
            val overrides = mutableMapOf<String, String>()
            for (e in xml.root.childElements) {
                val type = e.attribute("ContentType") ?: continue
                when (e.localName) {
                    "Default" -> e.attribute("Extension")?.let { defaults[it.lowercase()] = type }
                    "Override" -> e.attribute("PartName")?.let { overrides[it.lowercase()] = type }
                }
            }
            return ContentTypes(defaults, overrides)
        }
    }
}
