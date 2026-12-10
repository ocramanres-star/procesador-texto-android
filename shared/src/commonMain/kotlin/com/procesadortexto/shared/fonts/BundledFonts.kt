package com.procesadortexto.shared.fonts

/**
 * Fuentes libres incluidas en la app (DT-004), en composeResources/font.
 * La clave es el nombre del archivo sin extensión.
 */
object BundledFonts {
    val keys: List<String> = listOf("carlito", "caladea", "liberation_sans", "liberation_serif", "liberation_mono").flatMap { family ->
        listOf("regular", "bold", "italic", "bold_italic").map { "${family}_$it" }
    } + MATH_KEY

    /** STIX Two Math: la fuente de las ecuaciones, en lugar de Cambria Math (RF-019, DT-004). */
    const val MATH_KEY = "stix_two_math_regular"

    /** Ruta del archivo dentro de los recursos comunes. */
    fun path(key: String): String = "font/$key.ttf"

    /** Construye el catálogo a partir de los bytes de cada archivo. */
    fun catalog(load: (String) -> ByteArray): FontCatalog = FontCatalog(keys.map { FontFace(it, TrueTypeFont.parse(load(it))) })
}
