package com.procesadortexto.shared.editing

import com.procesadortexto.shared.docx.zip.ZipReader

/**
 * Idiomas de la revisión ortográfica (RF-034): el español (RLA-ES) viene con la app; los demás
 * son diccionarios Hunspell (.aff + .dic) en la carpeta diccionarios/ de la configuración, que se
 * descargan del repositorio de diccionarios de LibreOffice o se añaden desde un archivo
 * (.oxt o .zip con los dos, como las extensiones de LibreOffice).
 */
object ProofLanguages {
    const val BUILTIN = "es_ES"
    const val DIR = "diccionarios"

    /** Diccionario descargable: código, nombre y ruta (sin extensión) en LibreOffice/dictionaries. */
    data class Downloadable(val code: String, val name: String, val path: String)

    private const val BASE = "https://raw.githubusercontent.com/LibreOffice/dictionaries/master/"

    val DOWNLOADABLE = listOf(
        Downloadable("en_US", "Inglés (Estados Unidos)", "en/en_US"),
        Downloadable("en_GB", "Inglés (Reino Unido)", "en/en_GB"),
        Downloadable("ca_ES", "Catalán", "ca/dictionaries/ca"),
        Downloadable("gl_ES", "Gallego", "gl/gl_ES"),
        Downloadable("pt_PT", "Portugués (Portugal)", "pt_PT/pt_PT"),
        Downloadable("pt_BR", "Portugués (Brasil)", "pt_BR/pt_BR"),
        Downloadable("it_IT", "Italiano", "it_IT/it_IT"),
        Downloadable("de_DE", "Alemán", "de/de_DE_frami"),
    )

    private val NAMES = mapOf(BUILTIN to "Español (España)") + DOWNLOADABLE.associate { it.code to it.name } + mapOf(
        "fr_FR" to "Francés", "es_MX" to "Español (México)", "es_AR" to "Español (Argentina)", "eu_ES" to "Euskera",
    )

    fun name(code: String): String = NAMES[code] ?: code

    /** La gramática propia (¿?, ¡!, mayúsculas…) es la del español. */
    fun hasGrammar(code: String): Boolean = code.startsWith("es")

    /** Idiomas instalados: el español y cada .aff con su .dic de [files] (nombres de la carpeta diccionarios/). */
    fun installed(files: List<String>): List<String> =
        listOf(BUILTIN) + files.filter { it.endsWith(".aff") }.map { it.removeSuffix(".aff") }
            .filter { "$it.dic" in files && it != BUILTIN }.sorted()

    fun urls(d: Downloadable): Pair<String, String> = (BASE + d.path + ".aff") to (BASE + d.path + ".dic")

    /** Texto de un .aff o .dic según la codificación de su línea SET (UTF-8 o ISO-8859-x). */
    fun decode(bytes: ByteArray, aff: ByteArray): String {
        val set = Regex("(?m)^SET\\s+(\\S+)").find(latin1(aff.copyOf(minOf(aff.size, 4000))))?.groupValues?.get(1)?.uppercase() ?: "UTF-8"
        return if (set.replace("-", "") == "UTF8") bytes.decodeToString() else latin1(bytes)
    }

    private fun latin1(b: ByteArray): String = buildString(b.size) { for (x in b) append((x.toInt() and 0xFF).toChar()) }

    /**
     * Saca el .aff y el .dic de una extensión .oxt o un .zip: el primer par con el mismo nombre
     * (o el primero de cada). Devuelve (nombre base, aff, dic) o null.
     */
    fun fromArchive(bytes: ByteArray): Triple<String, ByteArray, ByteArray>? {
        val zip = runCatching { ZipReader.read(bytes) }.getOrNull() ?: return null
        val affs = zip.entries.filter { it.name.endsWith(".aff", ignoreCase = true) }
        val dics = zip.entries.filter { it.name.endsWith(".dic", ignoreCase = true) }
        for (a in affs) {
            val base = a.name.dropLast(4)
            val d = dics.firstOrNull { it.name.dropLast(4) == base } ?: continue
            return Triple(base.substringAfterLast('/'), a.readContent(), d.readContent())
        }
        val a = affs.firstOrNull() ?: return null
        val d = dics.firstOrNull() ?: return null
        return Triple(a.name.dropLast(4).substringAfterLast('/'), a.readContent(), d.readContent())
    }
}
