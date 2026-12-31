package com.procesadortexto.shared.fonts

/**
 * Fuentes libres incluidas en la app (DT-004), en composeResources/font.
 * La clave es el nombre del archivo sin extensión.
 */
object BundledFonts {
    val keys: List<String> = listOf("carlito", "caladea", "liberation_sans", "liberation_serif", "liberation_mono").flatMap { family ->
        listOf("regular", "bold", "italic", "bold_italic").map { "${family}_$it" }
    } + MATH_KEY

    /** Las de los documentos nuevos (Calibri), que se leen por adelantado. */
    val common: List<String> = listOf("carlito_regular", "carlito_bold")

    /** STIX Two Math: la fuente de las ecuaciones, en lugar de Cambria Math (RF-019, DT-004). */
    const val MATH_KEY = "stix_two_math_regular"

    /** Ruta del archivo dentro de los recursos comunes. */
    fun path(key: String): String = "font/$key.ttf"

    /**
     * Construye el catálogo con los bytes de cada archivo, que se piden a [load] la primera vez que un
     * documento usa esa fuente. La familia y la variante salen de la clave (lo comprueba FuentesTest).
     */
    fun catalog(load: (String) -> ByteArray): FontCatalog = FontCatalog(keys.map { key ->
        FontFace(key, familyName(key), isBold = "_bold" in key, isItalic = "_italic" in key) { TrueTypeFont.parse(load(key)) }
    })

    private fun familyName(key: String): String =
        key.removeSuffix("_italic").removeSuffix("_bold").removeSuffix("_regular").split('_').joinToString(" ") { if (it == "stix") "STIX" else it.replaceFirstChar(Char::uppercase) }
}
