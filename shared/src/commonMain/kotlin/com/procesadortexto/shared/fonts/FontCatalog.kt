package com.procesadortexto.shared.fonts

/**
 * Una variante concreta de fuente (familia + negrita + cursiva) con sus medidas.
 * [key] identifica el archivo para dibujarlo (p. ej. "carlito_bold").
 */
class FontFace private constructor(
    val key: String,
    /** Familia (tabla name del archivo), p. ej. "Carlito". */
    val familyName: String,
    val isBold: Boolean,
    val isItalic: Boolean,
    private val lazyFont: Lazy<TrueTypeFont>,
    /**
     * Medidas verticales de la fuente original de Microsoft (en fracción del tamaño) cuando
     * la libre no las imita: así el alto de línea, y con él los saltos de página, es el de Word.
     */
    private val verticalOverride: VerticalMetrics?,
    /** De la carpeta fuentes/ del usuario (RF-047). */
    val user: Boolean = false,
    /** La familia no trae esta variante: la negrita se engrosa y la cursiva se inclina al dibujar, como Word. */
    val fakeBold: Boolean = false,
    val fakeItalic: Boolean = false,
) {
    constructor(key: String, font: TrueTypeFont) : this(key, font.familyName, font.isBold, font.isItalic, lazyOf(font), null)

    /** Fuente cuyo archivo se lee con [load] la primera vez que hace falta: así la app no espera a leerlas todas. */
    constructor(key: String, familyName: String, isBold: Boolean, isItalic: Boolean, user: Boolean = false, load: () -> TrueTypeFont) :
        this(key, familyName, isBold, isItalic, lazy(load), null, user)

    val font: TrueTypeFont by lazyFont

    fun ascentPt(sizePt: Float): Float = verticalOverride?.let { it.ascent * sizePt } ?: font.ascentPt(sizePt)
    fun descentPt(sizePt: Float): Float = verticalOverride?.let { it.descent * sizePt } ?: font.descentPt(sizePt)
    fun lineHeightPt(sizePt: Float): Float = ascentPt(sizePt) + descentPt(sizePt)

    internal fun withVerticalMetrics(v: VerticalMetrics) = FontFace(key, familyName, isBold, isItalic, lazyFont, v)

    internal fun simulating(bold: Boolean, italic: Boolean) =
        FontFace(key, familyName, isBold, isItalic, lazyFont, verticalOverride, user, fakeBold = bold, fakeItalic = italic)

    override fun toString() = key

    companion object {
        /** Cuánto se inclina una cursiva simulada (12°) y grosor del contorno de una negrita simulada, en fracción del tamaño. */
        const val FAKE_SLANT = 0.2126f
        const val FAKE_BOLD = 1f / 30f
    }
}

/** Parte por encima y por debajo de la línea base, en fracción del tamaño de letra. */
class VerticalMetrics(val ascent: Float, val descent: Float)

/** Clase genérica de fuente que Word guarda en fontTable.xml (w:family). */
enum class FontGenericFamily { SANS, SERIF, MONO, UNKNOWN }

/**
 * Catálogo de fuentes disponibles y sustituciones (DT-004).
 *
 * Las fuentes de Microsoft no se pueden distribuir, así que cada nombre de fuente de
 * Word se dibuja con su equivalente libre de medidas idénticas: Calibri → Carlito,
 * Cambria → Caladea, Arial → Liberation Sans, Times New Roman → Liberation Serif y
 * Courier New → Liberation Mono. Las que el usuario copia en la carpeta fuentes/ (RF-047)
 * están aquí con su propio nombre y tienen prioridad.
 */
class FontCatalog(faces: Collection<FontFace>) {
    private val byKey = faces.associateBy { it.key }

    // familia en minúsculas → [normal, negrita, cursiva, negrita cursiva]
    private val families = HashMap<String, Array<FontFace?>>()

    init {
        for (face in faces) {
            val slot = (if (face.isBold) 1 else 0) + (if (face.isItalic) 2 else 0)
            families.getOrPut(face.familyName.lowercase()) { arrayOfNulls(4) }.let { if (face.user || it[slot] == null) it[slot] = face }
        }
    }

    /** Familias que ha añadido el usuario, por orden alfabético, para el menú Fuente (RF-047). */
    val userFamilies: List<String> = faces.filter { it.user }.map { it.familyName }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }

    val allFaces: Collection<FontFace> get() = byKey.values

    fun face(key: String): FontFace? = byKey[key]

    /** Fuente de las ecuaciones (con tabla MATH), o null si no está incluida. */
    val mathFace: FontFace? by lazy {
        // Cambria Math, si el usuario la ha añadido y trae las medidas de las ecuaciones (RF-047); si no, STIX Two Math.
        families["cambria math"]?.firstNotNullOfOrNull { it }?.takeIf { it.font.math != null } ?: families[MATH_FAMILY]?.firstNotNullOfOrNull { it }
    }

    /** Familia libre que se usará para un nombre de fuente de Word. */
    fun resolveFamilyName(wordName: String, generic: FontGenericFamily = FontGenericFamily.UNKNOWN): String {
        val name = wordName.trim().lowercase()
        if (name in families) return name
        SUBSTITUTES[name]?.let { if (it in families) return it }
        // Variantes con sufijo ("Calibri Light", "Arial Narrow", "Cambria Math"…).
        for ((prefix, substitute) in SUBSTITUTES) {
            if (name.startsWith("$prefix ") && substitute in families) return substitute
        }
        val byGeneric = when (generic) {
            FontGenericFamily.SERIF -> "liberation serif"
            FontGenericFamily.MONO -> "liberation mono"
            FontGenericFamily.SANS -> "liberation sans"
            FontGenericFamily.UNKNOWN -> DEFAULT_FAMILY
        }
        return if (byGeneric in families) byGeneric else families.keys.firstOrNull() ?: DEFAULT_FAMILY
    }

    private val overridden = HashMap<Pair<String, String>, FontFace>()

    /** Variante concreta para un nombre de fuente de Word con negrita y cursiva. */
    fun resolve(wordName: String, bold: Boolean, italic: Boolean, generic: FontGenericFamily = FontGenericFamily.UNKNOWN): FontFace {
        val familyName = resolveFamilyName(wordName, generic)
        val slots = families[familyName] ?: families.values.first()
        val wanted = (if (bold) 1 else 0) + (if (italic) 2 else 0)
        val face = slots[wanted] ?: missingVariant(familyName, slots, wanted)
        val requested = wordName.trim().lowercase()
        val metrics = VERTICAL_METRICS[requested] ?: return face
        if (face.user) return face // la fuente original está instalada (RF-047)
        return overridden.getOrPut(requested to face.key) { face.withVerticalMetrics(metrics) }
    }

    private val simulated = HashMap<Pair<String, Int>, FontFace>()

    /**
     * La familia [name] no trae la variante [wanted] (el usuario solo ha copiado la normal, p. ej.):
     * la de su equivalente libre si mide lo mismo y, si no, la que haya, simulando lo que falte.
     */
    private fun missingVariant(name: String, slots: Array<FontFace?>, wanted: Int): FontFace {
        val nearest = slots[wanted and 1] ?: slots[wanted and 2] ?: slots.firstNotNullOf { it }
        if (!nearest.user) return nearest
        if (name in SAME_METRICS) families[SUBSTITUTES[name]]?.get(wanted)?.let { return it }
        return simulated.getOrPut(nearest.key to wanted) {
            nearest.simulating(bold = wanted and 1 != 0 && !nearest.isBold, italic = wanted and 2 != 0 && !nearest.isItalic)
        }
    }

    /**
     * Fuente de reserva para un carácter que la fuente pedida no tiene (p. ej. un
     * símbolo poco común). Devuelve null si ninguna fuente incluida lo tiene.
     */
    fun fallbackFor(codePoint: Int, bold: Boolean, italic: Boolean): FontFace? {
        for (family in FALLBACK_ORDER) {
            val face = families[family]?.let { s ->
                val wanted = (if (bold) 1 else 0) + (if (italic) 2 else 0)
                s[wanted] ?: s[0]
            } ?: continue
            if (face.font.hasGlyph(codePoint)) return face
        }
        return null
    }

    companion object {
        const val DEFAULT_FAMILY = "carlito"

        /** Familia de las ecuaciones: STIX Two Math sustituye a Cambria Math (RF-019). */
        const val MATH_FAMILY = "stix two math"

        /**
         * Sustituciones de fuentes de Microsoft por fuentes libres con las mismas medidas.
         * [SUP-F1] Las que no tienen equivalente métrico libre (Segoe UI, Verdana, Aptos…)
         * se dibujan con Liberation Sans o Carlito: sus saltos de línea pueden no coincidir
         * con Word hasta que el usuario copie la fuente original en fuentes/ (RF-047).
         */
        val SUBSTITUTES: Map<String, String> = mapOf(
            "calibri" to "carlito",
            "calibri light" to "carlito",
            "cambria" to "caladea",
            "cambria math" to MATH_FAMILY,
            "arial" to "liberation sans",
            "helvetica" to "liberation sans",
            "arimo" to "liberation sans",
            "times new roman" to "liberation serif",
            "times" to "liberation serif",
            "tinos" to "liberation serif",
            "courier new" to "liberation mono",
            "courier" to "liberation mono",
            "cousine" to "liberation mono",
            "consolas" to "liberation mono",
            "segoe ui" to "liberation sans",
            "verdana" to "liberation sans",
            "tahoma" to "liberation sans",
            "aptos" to "liberation sans",
            "georgia" to "liberation serif",
            "garamond" to "liberation serif",
            "book antiqua" to "liberation serif",
            "palatino linotype" to "liberation serif",
        )

        /** Las que tienen una equivalente libre con las mismas medidas exactas (DT-004). */
        private val SAME_METRICS = setOf("calibri", "calibri light", "cambria", "arial", "times new roman", "courier new")

        /**
         * [SUP-F7] Medidas verticales de fuentes de Microsoft cuya equivalente libre no las
         * copia. Caladea tiene un alto de línea de 1,30 em, pero Cambria tiene 1,172 em
         * (ascendente 1946 y descendente 455 sobre 2048), que es lo que usa Word.
         */
        val VERTICAL_METRICS: Map<String, VerticalMetrics> = mapOf(
            "cambria" to VerticalMetrics(1946f / 2048f, 455f / 2048f),
            "cambria math" to VerticalMetrics(1946f / 2048f, 455f / 2048f),
        )

        private val FALLBACK_ORDER = listOf("liberation sans", "liberation serif", "carlito", "caladea", "liberation mono", MATH_FAMILY)
    }
}
