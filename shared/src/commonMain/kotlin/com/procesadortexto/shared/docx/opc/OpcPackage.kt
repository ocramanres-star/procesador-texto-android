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

    private val partList: MutableList<OpcPart> = archive.entries.mapTo(ArrayList()) { OpcPart(this, it) }

    /** Todas las partes, en el orden en que estaban dentro del ZIP (las nuevas, al final). */
    val parts: List<OpcPart> get() = partList

    private var contentTypesCache: ContentTypes? = null

    private val contentTypes: ContentTypes
        get() = contentTypesCache ?: run {
            val xml = part(CONTENT_TYPES_PART)?.xml
            (if (xml != null) ContentTypes.from(xml) else ContentTypes(emptyMap(), emptyMap())).also { contentTypesCache = it }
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

    /** Cambia el tipo declarado de una parte en [Content_Types].xml (p. ej. documento ↔ plantilla, RF-041). */
    fun setContentType(name: String, contentType: String) {
        val types = part(CONTENT_TYPES_PART)?.xml?.root ?: error("Falta [Content_Types].xml")
        val existing = types.childElements.firstOrNull { it.localName == "Override" && it.attribute("PartName").equals(name, ignoreCase = true) }
        if (existing != null) {
            existing.setAttribute("ContentType", contentType)
        } else {
            val override = com.procesadortexto.shared.docx.xml.XmlElement(if (types.prefix.isEmpty()) "Override" else "${types.prefix}:Override")
            override.setAttribute("PartName", name)
            override.setAttribute("ContentType", contentType)
            types.addChild(override)
        }
        contentTypesCache = null
    }

    /**
     * Añade una parte nueva (p. ej. /word/numbering.xml, la primera vez que se crea una lista):
     * la entrada del ZIP va al final, se declara su tipo en [Content_Types].xml y se relaciona
     * con [sourcePartName] como lo hace Word. Devuelve la parte creada.
     */
    fun addPart(name: String, contentType: String, content: ByteArray, sourcePartName: String, relationshipType: String): OpcPart {
        require(part(name) == null) { "La parte $name ya existe" }
        val types = part(CONTENT_TYPES_PART)?.xml?.root ?: error("Falta [Content_Types].xml")
        val override = com.procesadortexto.shared.docx.xml.XmlElement(if (types.prefix.isEmpty()) "Override" else "${types.prefix}:Override")
        override.setAttribute("PartName", name)
        override.setAttribute("ContentType", contentType)
        types.addChild(override)
        contentTypesCache = null

        val relsName = relationshipsPartName(sourcePartName)
        if (part(relsName) == null) {
            partList += OpcPart(
                this,
                ZipEntry.create(
                    relsName.removePrefix("/"),
                    ("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n" +
                        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"></Relationships>").encodeToByteArray(),
                ),
            )
        }
        val rels = part(relsName)?.xml?.root ?: error("No se puede leer $relsName")
        val used = rels.childElements.mapNotNull { it.attribute("Id") }.toSet()
        var k = 1
        while ("rId$k" in used) k++
        val rel = com.procesadortexto.shared.docx.xml.XmlElement(if (rels.prefix.isEmpty()) "Relationship" else "${rels.prefix}:Relationship")
        rel.setAttribute("Id", "rId$k")
        rel.setAttribute("Type", relationshipType)
        rel.setAttribute("Target", relativeTarget(sourcePartName, name))
        rels.addChild(rel)
        relationshipCache.clear()

        val created = OpcPart(this, ZipEntry.create(name.removePrefix("/"), content))
        partList += created
        return created
    }

    /**
     * Relación externa de [sourcePartName] (p. ej. un hipervínculo, RF-037), con TargetMode="External"
     * como la escribe Word. Si ya hay una del mismo tipo y destino, se reutiliza. Devuelve su Id.
     */
    fun addExternalRelationship(sourcePartName: String, relationshipType: String, target: String): String {
        relationships(sourcePartName).firstOrNull { it.isExternal && it.type == relationshipType && it.target == target }?.let { return it.id }
        val relsName = relationshipsPartName(sourcePartName)
        if (part(relsName) == null) {
            partList += OpcPart(
                this,
                ZipEntry.create(
                    relsName.removePrefix("/"),
                    ("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n" +
                        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"></Relationships>").encodeToByteArray(),
                ),
            )
        }
        val rels = part(relsName)?.xml?.root ?: error("No se puede leer $relsName")
        val used = rels.childElements.mapNotNull { it.attribute("Id") }.toSet()
        var k = 1
        while ("rId$k" in used) k++
        val rel = com.procesadortexto.shared.docx.xml.XmlElement(if (rels.prefix.isEmpty()) "Relationship" else "${rels.prefix}:Relationship")
        rel.setAttribute("Id", "rId$k")
        rel.setAttribute("Type", relationshipType)
        rel.setAttribute("Target", target)
        rel.setAttribute("TargetMode", "External")
        rels.addChild(rel)
        relationshipCache.clear()
        return "rId$k"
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

        /** "/word/document.xml" + "/word/numbering.xml" → "numbering.xml". */
        fun relativeTarget(sourcePartName: String, targetPartName: String): String {
            val dir = sourcePartName.substringBeforeLast('/') + "/"
            return if (targetPartName.startsWith(dir)) targetPartName.removePrefix(dir) else targetPartName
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
