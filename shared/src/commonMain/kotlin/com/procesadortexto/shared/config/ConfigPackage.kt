package com.procesadortexto.shared.config

import com.procesadortexto.shared.docx.zip.ZipArchive
import com.procesadortexto.shared.docx.zip.ZipEntry
import com.procesadortexto.shared.docx.zip.ZipReader
import com.procesadortexto.shared.docx.zip.ZipWriter
import com.procesadortexto.shared.editing.ProofLanguages

/**
 * Configuración en un .zip para llevarla a otro dispositivo o guardar una copia (RF-066): los
 * archivos .json de la carpeta de configuración y sus subcarpetas, con los mismos nombres. Al
 * exportar y al importar se eligen por partes ([Part]).
 */
object ConfigPackage {
    /** Lo que se elige de una vez: un .json o una subcarpeta entera ("iconos/"). */
    class Part(
        val name: String,
        val what: String,
        /** Ruta dentro de la configuración y del zip → contenido. */
        val files: Map<String, ByteArray>,
        /** Por qué no se puede usar, o null si está bien. */
        val error: String? = null,
    )

    /** Más que esto no es un archivo de configuración. */
    private const val MAX_BYTES = 64L * 1024 * 1024

    private val FOLDERS = listOf(
        AppConfig.ICONOS to "Iconos propios de las herramientas",
        ProofLanguages.DIR to "Diccionarios de otros idiomas",
    )

    private val JSONS: List<Pair<String, String>>
        get() = AppConfig.FILES.map { it.first to it.second } + (AppConfig.DICCIONARIO to "Palabras añadidas al diccionario")

    /** Lo que hay para exportar en [storage]; [current] sustituye al contenido de algún .json. */
    fun available(storage: ConfigStorage, current: Map<String, String> = emptyMap()): List<Part> {
        val parts = ArrayList<Part>()
        for ((name, what) in JSONS) {
            val text = current[name] ?: runCatching { storage.read(name) }.getOrNull() ?: continue
            parts += Part(name, what, mapOf(name to text.encodeToByteArray()))
        }
        for ((dir, what) in FOLDERS) {
            val files = LinkedHashMap<String, ByteArray>()
            runCatching { for (f in storage.list(dir).sorted()) if (allowed(dir, f)) storage.readBytes("$dir/$f")?.let { files["$dir/$f"] = it } }
            if (files.isNotEmpty()) parts += Part("$dir/", what, files)
        }
        return parts
    }

    fun zip(parts: List<Part>): ByteArray =
        ZipWriter.write(ZipArchive(parts.flatMap { p -> p.files.map { (name, bytes) -> ZipEntry.create(name, bytes) } }))

    /**
     * Las partes que trae un zip exportado, con las que no se pueden usar marcadas. Lo que no es
     * configuración se pasa por alto. Lanza una excepción si [bytes] no es un zip.
     */
    fun read(bytes: ByteArray): List<Part> {
        val entries = ZipReader.read(bytes).entries.filter { !it.name.endsWith("/") }
        // Un zip hecho a mano puede llevarlo todo dentro de una carpeta ("configuracion/atajos.json").
        val names = JSONS.map { it.first }
        val root = entries.firstOrNull { it.name.substringAfterLast('/') in names }?.name?.substringBeforeLast('/', "").orEmpty()
        val prefix = if (root.isEmpty()) "" else "$root/"
        val byName = LinkedHashMap<String, ZipEntry>()
        for (e in entries) if (e.name.startsWith(prefix)) byName[e.name.removePrefix(prefix)] = e
        val parts = ArrayList<Part>()
        for ((name, what) in JSONS) {
            val entry = byName[name] ?: continue
            parts += try {
                val content = entry.content()
                Part(name, what, mapOf(name to content), check(name, content.decodeToString()))
            } catch (e: Exception) {
                Part(name, what, emptyMap(), e.message ?: "no se puede leer")
            }
        }
        for ((dir, what) in FOLDERS) {
            val inside = byName.filterKeys { it.startsWith("$dir/") && allowed(dir, it.removePrefix("$dir/")) }
            if (inside.isEmpty()) continue
            parts += try {
                Part("$dir/", what, inside.mapValues { it.value.content() })
            } catch (e: Exception) {
                Part("$dir/", what, emptyMap(), e.message ?: "no se puede leer")
            }
        }
        return parts
    }

    /**
     * Copia [parts] en [storage]: cada .json sustituye al que había; los iconos y diccionarios se
     * añaden, y las palabras del diccionario se suman a las que ya hay. Devuelve lo que no se ha podido escribir.
     */
    fun apply(parts: List<Part>, storage: ConfigStorage): List<String> {
        val failed = ArrayList<String>()
        for (p in parts) for ((name, bytes) in p.files) runCatching {
            when {
                name == AppConfig.DICCIONARIO -> {
                    // Un diccionario propio que no se puede leer no se pisa.
                    val mine = storage.read(name)?.let(::words).orEmpty()
                    storage.write(name, Json.write(linkedMapOf("palabras" to (mine + words(bytes.decodeToString())).sorted())))
                }
                '/' in name -> storage.writeBytes(name, bytes)
                else -> storage.write(name, bytes.decodeToString())
            }
        }.onFailure { failed += name }
        return failed
    }

    /** El error de un .json, o null si la app lo entiende. */
    fun check(name: String, text: String): String? = try {
        val json = Json.parse(text)
        when (name) {
            AppConfig.ATAJOS -> ShortcutConfig.parse(json)
            AppConfig.CINTA -> RibbonConfig.parse(json)
            AppConfig.INTERFAZ -> UiConfig.parse(json)
            AppConfig.TEMAS -> ThemesConfig.parse(json)
            AppConfig.TECLADO -> KeyboardConfig.parse(json)
            AppConfig.ESTILOS -> StylesConfig.parse(json)
            EquationSymbolsConfig.FILE -> EquationSymbolsConfig.parse(json)
            AppConfig.DICCIONARIO -> words(text)
        }
        null
    } catch (e: JsonError) {
        e.toString()
    } catch (e: ConfigException) {
        e.message
    }

    /** Las palabras de diccionario.json. */
    fun words(text: String): Set<String> =
        (Json.parse(text).asObject("El archivo")["palabras"] ?: emptyList<Any?>()).asList("\"palabras\"").map { it.asText("Cada palabra") }.toSet()

    /** Un archivo que puede ir en la subcarpeta [dir]: solo un nombre, sin rutas que salgan de ella. */
    private fun allowed(dir: String, file: String): Boolean {
        if (file.isEmpty() || file.startsWith(".") || file.any { it == '/' || it == '\\' || it == ':' }) return false
        return if (dir == AppConfig.ICONOS) IconFiles.isImage(file) else file.endsWith(".aff") || file.endsWith(".dic")
    }

    private fun ZipEntry.content(): ByteArray {
        if (uncompressedSize > MAX_BYTES) throw ConfigException("es demasiado grande para ser de la configuración")
        return readContent()
    }
}
