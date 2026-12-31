package com.procesadortexto.shared.fonts

import com.procesadortexto.shared.config.ConfigStorage

/**
 * Fuentes del usuario (RF-047): los .ttf y .otf que copia en la carpeta fuentes/, dentro de la de
 * configuración. La app no incluye ni distribuye fuentes con licencia.
 */
object UserFonts {
    const val DIR = "fuentes"
    private const val README = "LEEME.txt"

    class Loaded(val faces: List<FontFace>, /** Archivos que no se pueden usar, con el motivo. */ val problems: List<String>)

    /** Los archivos de fuente que hay en la carpeta, por orden alfabético. */
    fun files(storage: ConfigStorage): List<String> = runCatching { storage.list(DIR) }.getOrDefault(emptyList())
        .filter { it.substringAfterLast('.', "").lowercase() in listOf("ttf", "otf") && !it.startsWith(".") }.sortedBy { it.lowercase() }

    /**
     * Crea la carpeta si no existe, con una nota que dice para qué es. Si no se puede (carpeta de
     * solo lectura), la app sigue igual.
     */
    fun createFolder(storage: ConfigStorage) {
        runCatching {
            if (storage.list(DIR).isEmpty()) storage.writeBytes("$DIR/$README", README_TEXT.encodeToByteArray())
        }
    }

    /**
     * Las fuentes de [names]. De cada archivo solo se miran la familia y la variante; las medidas se
     * leen al usarla en un documento. Si para entonces el archivo ya no está, se usa [fallback].
     */
    fun load(storage: ConfigStorage, names: List<String>, fallback: () -> TrueTypeFont): Loaded {
        val problems = ArrayList<String>()
        val faces = names.mapNotNull { name ->
            try {
                val bytes = storage.readBytes("$DIR/$name") ?: throw FontFormatException("No se puede leer")
                val info = TrueTypeFont.readInfo(bytes)
                FontFace("usuario/$name", info.familyName, info.isBold, info.isItalic, user = true) {
                    runCatching { TrueTypeFont.parse(storage.readBytes("$DIR/$name")!!) }.getOrElse { fallback() }
                }
            } catch (e: Exception) {
                problems += "$DIR/$name: ${e.message}"
                null
            }
        }
        return Loaded(faces, problems)
    }

    private val README_TEXT = """
        Copia aquí tus fuentes (.ttf u .otf), por ejemplo las de Calibri o Arial, y vuelve a abrir PiWord.
        Aparecen en Inicio > Fuente, y los documentos que las piden se ven con ellas.
        Copia los cuatro archivos de cada fuente si los tiene: normal, negrita, cursiva y negrita cursiva.
    """.trimIndent() + "\n"
}
