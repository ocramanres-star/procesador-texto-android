package com.procesadortexto.shared.config

import kotlin.math.pow

/**
 * Los once colores de un tema de la interfaz (RF-064), los mismos que en PiExplorer, la otra app de
 * Ocram. De ellos salen los de todas las partes; cada parte puede cambiar los suyos ([ThemePart]).
 */
enum class ThemeColor(val id: String, val title: String, val where: String) {
    ACCENT("destacado", "Destacado", "Botones, títulos y la pestaña activa"),
    WINDOW("fondoPestanas", "Fondo de las pestañas", "La barra superior y lo que rodea a la página"),
    PANEL("fondoBarras", "Fondo de las barras", "Herramientas, barra inferior, paneles, cuadros y menús"),
    LIST("fondoInicio", "Fondo de la pantalla de inicio", "También la pestaña del documento activo"),
    FIELD("fondoRecuadros", "Fondo de los recuadros", "Donde se escribe: Buscar, medidas, nombres…"),
    TEXT("texto", "Texto", ""),
    SECONDARY("textoSecundario", "Texto secundario", "Pestañas sin elegir, fechas y explicaciones"),
    SELECTION("seleccion", "Selección", "Lo elegido en una lista y las herramientas activadas"),
    HOVER("alPasar", "Al pasar por encima", "Con el ratón"),
    DROP("alArrastrar", "Al arrastrar encima", "El sitio en el que se va a soltar"),
    BORDER("lineas", "Líneas", ""),
}

/** Lo que se puede cambiar de color en una parte de la app. */
enum class PartColor(val id: String, val title: String) {
    BACKGROUND("fondo", "Fondo"),
    TEXT("texto", "Texto"),
    SECONDARY("textoSecundario", "Texto secundario"),
    ICON("iconos", "Iconos"),
    ACCENT("destacado", "Destacado"),
    SELECTION("seleccion", "Selección"),
    FIELD("recuadros", "Recuadros"),
    BORDER("lineas", "Líneas"),
}

/**
 * Cada parte de la app que se puede pintar aparte (RF-064), con el color que toma si no se cambia.
 * [parent] es la parte de la que hereda la fuente y sus efectos; [hasText] es falso en las que solo
 * tienen color, y [bold] dice si va en negrita de serie.
 */
enum class ThemePart(
    val id: String,
    val title: String,
    val where: String,
    val group: String,
    val parent: ThemePart? = null,
    val hasText: Boolean = true,
    val bold: Boolean = false,
    val colors: Map<PartColor, (Theme) -> Int>,
) {
    TOP_BAR(
        "barraSuperior", "Barra superior", "Barra rápida y pestañas (Archivo, Inicio…)", BARS,
        colors = mapOf(
            PartColor.BACKGROUND to general(ThemeColor.WINDOW), PartColor.TEXT to general(ThemeColor.SECONDARY), PartColor.ICON to general(ThemeColor.TEXT),
            PartColor.SELECTION to general(ThemeColor.SELECTION), PartColor.BORDER to general(ThemeColor.BORDER),
        ),
    ),
    ACTIVE_TAB(
        "pestanaActiva", "Pestaña elegida", "La de la barra superior que está abierta", BARS, parent = TOP_BAR, bold = true,
        colors = mapOf(PartColor.BACKGROUND to { t -> t.color(TOOLS, PartColor.BACKGROUND) }, PartColor.TEXT to general(ThemeColor.ACCENT)),
    ),
    DOCUMENT_NAME(
        "nombreDocumento", "Nombre del documento", "Al final de la barra superior", BARS, parent = TOP_BAR,
        // Un tono más suave que las pestañas: no se pulsa (Ocram, 2026-12-23).
        colors = mapOf(PartColor.TEXT to { t -> Themes.mix(t.color(TOP_BAR, PartColor.TEXT), t.color(TOP_BAR, PartColor.BACKGROUND), 0.2f) }),
    ),
    TOOLS(
        "herramientas", "Herramientas", "Los botones de la cinta", BARS,
        colors = mapOf(
            PartColor.BACKGROUND to general(ThemeColor.PANEL), PartColor.TEXT to general(ThemeColor.TEXT), PartColor.ICON to general(ThemeColor.TEXT),
            PartColor.ACCENT to general(ThemeColor.ACCENT), PartColor.SELECTION to general(ThemeColor.SELECTION), PartColor.BORDER to general(ThemeColor.BORDER),
        ),
    ),
    GROUP_NAMES(
        "nombresDeGrupo", "Nombres de los grupos", "Portapapeles, Fuente, Párrafo…", BARS,
        colors = mapOf(PartColor.TEXT to general(ThemeColor.SECONDARY)),
    ),
    DOCUMENT_TABS(
        "pestanasDocumentos", "Pestañas de los documentos", "Los documentos abiertos", BARS,
        colors = mapOf(PartColor.BACKGROUND to general(ThemeColor.WINDOW), PartColor.TEXT to general(ThemeColor.SECONDARY), PartColor.SELECTION to general(ThemeColor.SELECTION)),
    ),
    ACTIVE_DOCUMENT(
        "documentoActivo", "Pestaña del documento activo", "", BARS, parent = DOCUMENT_TABS,
        colors = mapOf(PartColor.BACKGROUND to general(ThemeColor.LIST), PartColor.TEXT to general(ThemeColor.ACCENT)),
    ),
    STATUS_BAR(
        "barraInferior", "Barra inferior", "Página, palabras, idioma y zoom", BARS,
        colors = mapOf(
            PartColor.BACKGROUND to general(ThemeColor.PANEL), PartColor.TEXT to general(ThemeColor.TEXT), PartColor.ICON to general(ThemeColor.TEXT),
            PartColor.ACCENT to general(ThemeColor.ACCENT), PartColor.BORDER to general(ThemeColor.BORDER),
        ),
    ),
    FIND_BAR(
        "barraBuscar", "Buscar y reemplazar", "En el panel de navegación", WINDOWS,
        colors = mapOf(
            PartColor.BACKGROUND to general(ThemeColor.PANEL), PartColor.TEXT to general(ThemeColor.TEXT), PartColor.ACCENT to general(ThemeColor.ACCENT),
            PartColor.FIELD to general(ThemeColor.FIELD), PartColor.BORDER to general(ThemeColor.BORDER),
        ),
    ),
    PANELS(
        "paneles", "Paneles laterales", "Navegación y símbolos de ecuación", WINDOWS,
        colors = mapOf(
            PartColor.BACKGROUND to general(ThemeColor.PANEL), PartColor.TEXT to general(ThemeColor.TEXT), PartColor.ACCENT to general(ThemeColor.ACCENT),
            PartColor.SELECTION to general(ThemeColor.SELECTION), PartColor.BORDER to general(ThemeColor.BORDER),
        ),
    ),
    PANEL_TITLES("titulosPaneles", "Títulos de los paneles", "", WINDOWS, parent = PANELS, colors = mapOf(PartColor.TEXT to { t -> t.color(PANELS, PartColor.TEXT) })),
    DIALOGS(
        "cuadros", "Cuadros", "Opciones, Párrafo, Estilos, Símbolo…", WINDOWS,
        colors = mapOf(
            PartColor.BACKGROUND to general(ThemeColor.PANEL), PartColor.TEXT to general(ThemeColor.TEXT), PartColor.SECONDARY to general(ThemeColor.SECONDARY),
            PartColor.ACCENT to general(ThemeColor.ACCENT), PartColor.SELECTION to general(ThemeColor.SELECTION), PartColor.FIELD to general(ThemeColor.FIELD),
            PartColor.BORDER to general(ThemeColor.BORDER),
        ),
    ),
    DIALOG_TITLES(
        "titulosCuadros", "Títulos de los cuadros", "La franja de arriba, con la que se mueven", WINDOWS, parent = DIALOGS,
        colors = mapOf(PartColor.BACKGROUND to general(ThemeColor.WINDOW), PartColor.TEXT to { t -> t.color(DIALOGS, PartColor.TEXT) }),
    ),
    DIALOG_BUTTONS("botonesCuadros", "Botones de los cuadros", "Aceptar, Cancelar…", WINDOWS, parent = DIALOGS, colors = mapOf(PartColor.TEXT to { t -> t.color(DIALOGS, PartColor.ACCENT) })),
    MENUS(
        "menus", "Menús", "Clic derecho, desplegables y menú ☰", WINDOWS,
        colors = mapOf(
            PartColor.BACKGROUND to general(ThemeColor.PANEL), PartColor.TEXT to general(ThemeColor.TEXT), PartColor.SECONDARY to general(ThemeColor.SECONDARY),
            PartColor.ICON to general(ThemeColor.TEXT), PartColor.BORDER to general(ThemeColor.BORDER),
        ),
    ),
    HINTS(
        "ayudas", "Información emergente", "El nombre que sale al pasar el ratón por un botón", WINDOWS,
        colors = mapOf(PartColor.BACKGROUND to general(ThemeColor.TEXT), PartColor.TEXT to general(ThemeColor.PANEL)),
    ),
    HOME(
        "inicio", "Pantalla de inicio", "Sin ningún documento abierto: botones y recientes", WINDOWS,
        colors = mapOf(
            PartColor.BACKGROUND to general(ThemeColor.LIST), PartColor.TEXT to general(ThemeColor.TEXT), PartColor.SECONDARY to general(ThemeColor.SECONDARY),
            PartColor.ICON to general(ThemeColor.TEXT), PartColor.ACCENT to general(ThemeColor.ACCENT),
        ),
    ),
    NOTICES(
        "avisos", "Avisos", "Guardado, PDF exportado…", WINDOWS,
        colors = mapOf(PartColor.BACKGROUND to general(ThemeColor.PANEL), PartColor.TEXT to general(ThemeColor.ACCENT)),
    ),
    ERRORS("errores", "Errores", "El color de los mensajes de error", WINDOWS, parent = NOTICES, colors = mapOf(PartColor.TEXT to { t -> (if (t.dark) 0xFFF2B8B5 else 0xFFB3261E).toInt() })),
    WARNINGS(
        "advertencias", "Advertencias", "La franja con los avisos del documento", WINDOWS, parent = NOTICES,
        colors = mapOf(PartColor.BACKGROUND to { t -> (if (t.dark) 0xFF4A3B12 else 0xFFFFF8E1).toInt() }, PartColor.TEXT to { t -> (if (t.dark) 0xFFFFE9B0 else 0xFF5D4037).toInt() }),
    ),
    DESK("alrededorPagina", "Alrededor de la página", "La página se sigue viendo como se imprime", DOCUMENT, hasText = false, colors = mapOf(PartColor.BACKGROUND to general(ThemeColor.WINDOW))),
    RULER("regla", "Regla", "La franja en la que está", DOCUMENT, hasText = false, colors = mapOf(PartColor.BACKGROUND to general(ThemeColor.WINDOW))),
    TEXT_SELECTION("textoSeleccionado", "Texto seleccionado", "Se ve transparente, sobre el documento", DOCUMENT, hasText = false, colors = mapOf(PartColor.BACKGROUND to { 0xFF3399FF.toInt() })),
    FOUND("encontrado", "Lo encontrado al buscar", "Se ve transparente, sobre el documento", DOCUMENT, hasText = false, colors = mapOf(PartColor.BACKGROUND to { 0xFFFFE600.toInt() })),
    SPELLING("ortografia", "Faltas de ortografía", "El subrayado ondulado", DOCUMENT, hasText = false, colors = mapOf(PartColor.BACKGROUND to { 0xFFE81123.toInt() })),
    GRAMMAR("gramatica", "Gramática y puntuación", "La doble línea", DOCUMENT, hasText = false, colors = mapOf(PartColor.BACKGROUND to { 0xFF2B579A.toInt() }));

    /** Nombre de [color] en esta parte: las que solo tienen uno no hablan de fondo. */
    fun nameOf(color: PartColor) = if (hasText || colors.size > 1) color.title else "Color"
}

private const val BARS = "Barras"
private const val WINDOWS = "Paneles, cuadros y menús"
private const val DOCUMENT = "Documento"

private fun general(c: ThemeColor): (Theme) -> Int = { it.colors.getValue(c) }

/** Los cambios de una parte; lo que falta (null) queda como diga el tema. */
data class PartStyle(
    val colors: Map<PartColor, Int> = emptyMap(),
    /** Una de las fuentes de la interfaz; null = la elegida en Opciones. */
    val font: String? = null,
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val underline: Boolean? = null,
    val strike: Boolean? = null,
) {
    val isEmpty get() = this == PartStyle()
}

/** Un tema de la interfaz (RF-064). Colores como 0xFFRRGGBB. */
data class Theme(
    val name: String,
    val dark: Boolean,
    val colors: Map<ThemeColor, Int>,
    val parts: Map<ThemePart, PartStyle> = emptyMap(),
    /** En un tema propio, el de serie del que salió: "Restaurar el original" vuelve a él. */
    val base: String? = null,
) {
    fun color(part: ThemePart, color: PartColor): Int =
        parts[part]?.colors?.get(color) ?: part.colors.getValue(color)(this)

    /** El fondo sobre el que se escribe en [part]. */
    fun background(part: ThemePart): Int = when {
        PartColor.BACKGROUND in part.colors -> color(part, PartColor.BACKGROUND)
        part == ThemePart.GROUP_NAMES -> color(ThemePart.TOOLS, PartColor.BACKGROUND)
        else -> part.parent?.let(::background) ?: colors.getValue(ThemeColor.PANEL)
    }

    /** Fuente y efectos de [part] con lo que hereda de su parte principal; la negrita de serie, si nadie la cambia. */
    fun text(part: ThemePart): PartStyle {
        val own = parts[part] ?: PartStyle()
        val up = part.parent?.let(::text) ?: PartStyle()
        return PartStyle(emptyMap(), own.font ?: up.font, own.bold ?: if (part.bold) true else up.bold, own.italic ?: up.italic, own.underline ?: up.underline, own.strike ?: up.strike)
    }

    fun with(color: ThemeColor, value: Int) = copy(colors = colors + (color to value))

    fun with(part: ThemePart, style: PartStyle) = copy(parts = if (style.isEmpty) parts - part else parts + (part to style))

    /** Textos que cuesta leer sobre su fondo (contraste menor de 4,5). */
    fun hardToRead(): List<String> = ThemePart.entries.filter {
        // El nombre del documento es más suave a propósito: solo cuenta si se le ha puesto un color.
        it.hasText && (it != ThemePart.DOCUMENT_NAME || parts[it]?.colors?.isNotEmpty() == true)
    }.flatMap { part ->
        listOf(PartColor.TEXT, PartColor.SECONDARY).filter { it in part.colors && Themes.contrast(color(part, it), background(part)) < Themes.READABLE }
            .map { "${part.title}: el ${it.title.lowercase()} se lee mal sobre su fondo." }
    }
}

/** temas.json (RF-064): el tema elegido para el modo claro y para el oscuro, y los propios. */
data class ThemesConfig(
    val light: String = Themes.DEFAULT,
    val dark: String = Themes.DEFAULT,
    val own: List<Theme> = emptyList(),
    /** Valores que no se entienden: se usa el del tema de serie y se avisa. */
    val problems: List<String> = emptyList(),
) {
    fun chosen(dark: Boolean): String = (if (dark) this.dark else light).let { n -> if (options(dark).any { it.name == n }) n else Themes.DEFAULT }

    /** Los que se pueden elegir en el modo claro o en el oscuro: los de serie y los propios. */
    fun options(dark: Boolean): List<Theme> = (Themes.BUILTIN + own).filter { it.dark == dark }

    fun active(dark: Boolean): Theme = chosen(dark).let { n -> options(dark).first { it.name == n } }

    fun choose(dark: Boolean, name: String) = if (dark) copy(dark = name) else copy(light = name)

    fun isTaken(name: String) = (Themes.BUILTIN + own).any { it.name.equals(name, ignoreCase = true) }

    fun freeName(wanted: String): String = generateSequence(1) { it + 1 }.map { if (it == 1) wanted else "$wanted $it" }.first { !isTaken(it) }

    fun find(name: String) = own.firstOrNull { it.name == name }

    /** Copia de [from] como tema propio, ya elegida para su modo. */
    fun create(from: Theme, name: String): ThemesConfig =
        copy(own = own + from.copy(name = name, base = if (from.base != null) from.base else from.name)).choose(from.dark, name)

    /** Cambia el tema propio [name] (también su nombre). */
    fun replace(name: String, new: Theme): ThemesConfig {
        val used = chosen(new.dark) == name
        val changed = copy(own = own.map { if (it.name == name) new else it })
        return if (used) changed.choose(new.dark, new.name) else changed
    }

    fun remove(name: String): ThemesConfig = copy(own = own.filter { it.name != name }, light = if (light == name) Themes.DEFAULT else light, dark = if (dark == name) Themes.DEFAULT else dark)

    /** El tema propio tal como era el de serie del que salió. */
    fun original(theme: Theme): Theme =
        (Themes.BUILTIN.firstOrNull { it.name == theme.base && it.dark == theme.dark } ?: Themes.default(theme.dark)).let { theme.copy(colors = it.colors, parts = it.parts, base = it.name) }

    fun toJson(): String = Json.write(
        linkedMapOf(
            "temaClaro" to light,
            "temaOscuro" to dark,
            "temas" to own.map { t ->
                linkedMapOf(
                    "nombre" to t.name,
                    "modo" to if (t.dark) "oscuro" else "claro",
                    "original" to (t.base ?: Themes.DEFAULT),
                    "colores" to ThemeColor.entries.associate { it.id to Themes.hex(t.colors.getValue(it)) },
                    "partes" to ThemePart.entries.filter { it in t.parts }.associate { p ->
                        val s = t.parts.getValue(p)
                        val o = LinkedHashMap<String, Any?>()
                        for (c in PartColor.entries) s.colors[c]?.let { o[c.id] = Themes.hex(it) }
                        s.font?.let { o["fuente"] = it }
                        s.bold?.let { o["negrita"] = it }
                        s.italic?.let { o["cursiva"] = it }
                        s.underline?.let { o["subrayado"] = it }
                        s.strike?.let { o["tachado"] = it }
                        p.id to o
                    },
                )
            },
        ),
    )

    companion object {
        /** Lo que falta es como en el tema de serie; lo que no se entiende se salta y va a [problems]. */
        fun parse(json: Any?): ThemesConfig {
            val o = json.asObject("El archivo")
            val problems = ArrayList<String>()
            val own = ArrayList<Theme>()
            for (item in (o["temas"] ?: emptyList<Any?>()).asList("\"temas\"")) {
                val t = item.asObject("Cada tema")
                val name = (t["nombre"] ?: "").asText("\"nombre\"").trim()
                if (name.isEmpty() || Themes.BUILTIN.any { it.name.equals(name, true) } || own.any { it.name.equals(name, true) }) {
                    problems += if (name.isEmpty()) "hay un tema sin nombre." else "el nombre \"$name\" está repetido o es el de un tema de serie."
                    continue
                }
                val dark = when (t["modo"] ?: "claro") {
                    "claro" -> false
                    "oscuro" -> true
                    else -> {
                        problems += "\"$name\": \"modo\" debe ser \"claro\" u \"oscuro\"."
                        false
                    }
                }
                fun color(where: String, v: Any?): Int? = (v as? String)?.let(Themes::parseColor).also { if (it == null) problems += "\"$name\", $where: el color debe ser como \"#1A2B3C\"." }
                val base = Themes.BUILTIN.firstOrNull { it.name == t["original"] && it.dark == dark } ?: Themes.default(dark)
                val colors = LinkedHashMap(base.colors)
                for ((key, v) in (t["colores"] ?: emptyMap<String, Any?>()).asObject("\"colores\"")) {
                    val c = ThemeColor.entries.firstOrNull { it.id == key }
                    if (c == null) problems += "\"$name\": no hay ningún color \"$key\"." else color(key, v)?.let { colors[c] = it }
                }
                val parts = LinkedHashMap<ThemePart, PartStyle>()
                for ((key, v) in (t["partes"] ?: emptyMap<String, Any?>()).asObject("\"partes\"")) {
                    val part = ThemePart.entries.firstOrNull { it.id == key }
                    if (part == null) {
                        problems += "\"$name\": no hay ninguna parte \"$key\"."
                        continue
                    }
                    val s = v.asObject("\"$key\"")
                    val own2 = LinkedHashMap<PartColor, Int>()
                    for (c in part.colors.keys) if (c.id in s) color("$key.${c.id}", s[c.id])?.let { own2[c] = it }
                    fun flag(id: String): Boolean? = s[id]?.let { it as? Boolean ?: run { problems += "\"$name\", $key: \"$id\" debe ser true o false."; null } }
                    val style = if (part.hasText) PartStyle(own2, s["fuente"] as? String, flag("negrita"), flag("cursiva"), flag("subrayado"), flag("tachado")) else PartStyle(own2)
                    if (!style.isEmpty) parts[part] = style
                }
                own += Theme(name, dark, colors, parts, base.name)
            }
            return ThemesConfig(
                (o["temaClaro"] ?: Themes.DEFAULT).asText("\"temaClaro\""), (o["temaOscuro"] ?: Themes.DEFAULT).asText("\"temaOscuro\""), own, problems,
            )
        }
    }
}

/** Los temas de serie, iguales que los de PiExplorer (Ocram, 2026-12-26), y las cuentas con colores. */
object Themes {
    /** El de siempre, en claro y en oscuro; en la otra app se llama PiExplorer. */
    const val DEFAULT = "PiWord"

    /** Por debajo de este contraste un texto cuesta leerlo. */
    const val READABLE = 4.5

    val LIGHT = Theme(
        DEFAULT, dark = false,
        palette(
            accent = 0xFF0F5EA8, window = 0xFFDCE5F0, panel = 0xFFF5F7FA, list = 0xFFFFFFFF, field = 0xFFFFFFFF, text = 0xFF1B1F24,
            secondary = 0xFF505A65, selection = 0xFFCCE2F9, hover = 0xFFEBF1F8, drop = 0xFFA5CDF5, border = 0xFFD5DBE3,
        ),
    )
    val DARK = Theme(
        DEFAULT, dark = true,
        palette(
            accent = 0xFF8CC3F7, window = 0xFF14181D, panel = 0xFF23282F, list = 0xFF191C20, field = 0xFF2E343C, text = 0xFFF1F3F5,
            secondary = 0xFFB4BDC7, selection = 0xFF264A6E, hover = 0xFF2A3038, drop = 0xFF2F5F8F, border = 0xFF3A424C,
        ),
    )

    fun default(dark: Boolean) = if (dark) DARK else LIGHT

    val BUILTIN: List<Theme> = listOf(
        LIGHT,
        tinted("Arena", LIGHT, 0xFFE8C27A, 0.16f, 0xFF8A4B08),
        tinted("Menta", LIGHT, 0xFF6CCB9B, 0.14f, 0xFF0B6B45),
        tinted("Lavanda", LIGHT, 0xFFA58BE8, 0.14f, 0xFF5B3FA8),
        tinted("Rosa", LIGHT, 0xFFF08FB4, 0.14f, 0xFFA32758),
        DARK,
        tinted("Negro", DARK, 0xFF000000, 0.55f, 0xFF8CC3F7).let { it.with(ThemeColor.LIST, BLACK).with(ThemeColor.WINDOW, BLACK) },
        tinted("Grafito", DARK, 0xFF6E6E6E, 0.18f, 0xFFFFC94D),
        tinted("Bosque", DARK, 0xFF2F8F5B, 0.16f, 0xFF8FE0B0),
        tinted("Vino", DARK, 0xFFA03050, 0.18f, 0xFFFFA9BF),
    )

    private const val BLACK = 0xFF000000.toInt()

    private fun palette(
        accent: Long, window: Long, panel: Long, list: Long, field: Long, text: Long, secondary: Long, selection: Long, hover: Long, drop: Long, border: Long,
    ): Map<ThemeColor, Int> = mapOf(
        ThemeColor.ACCENT to accent, ThemeColor.WINDOW to window, ThemeColor.PANEL to panel, ThemeColor.LIST to list, ThemeColor.FIELD to field,
        ThemeColor.TEXT to text, ThemeColor.SECONDARY to secondary, ThemeColor.SELECTION to selection, ThemeColor.HOVER to hover, ThemeColor.DROP to drop,
        ThemeColor.BORDER to border,
    ).mapValues { it.value.toInt() }

    /** [base] con los fondos hacia [tint] y otro color destacado, del que salen la selección y el destino. Las mismas cuentas que PiExplorer. */
    private fun tinted(name: String, base: Theme, tint: Long, part: Float, accent: Long): Theme {
        fun c(k: ThemeColor) = base.colors.getValue(k)
        fun toTint(k: ThemeColor, much: Float) = mix(c(k), tint.toInt(), much)
        return Theme(
            name, base.dark,
            base.colors + mapOf(
                ThemeColor.WINDOW to toTint(ThemeColor.WINDOW, part), ThemeColor.PANEL to toTint(ThemeColor.PANEL, part * 0.6f),
                ThemeColor.LIST to toTint(ThemeColor.LIST, part * 0.2f), ThemeColor.FIELD to toTint(ThemeColor.FIELD, part * 0.3f),
                ThemeColor.BORDER to toTint(ThemeColor.BORDER, part), ThemeColor.HOVER to toTint(ThemeColor.HOVER, part), ThemeColor.ACCENT to accent.toInt(),
                ThemeColor.SELECTION to mix(c(ThemeColor.LIST), accent.toInt(), if (base.dark) 0.24f else 0.2f),
                ThemeColor.DROP to mix(c(ThemeColor.LIST), accent.toInt(), if (base.dark) 0.45f else 0.38f),
            ),
        )
    }

    /** "#1A2B3C" */
    fun hex(color: Int): String = "#" + (color and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')

    /** "#1A2B3C", con o sin la almohadilla. */
    fun parseColor(text: String): Int? =
        text.trim().removePrefix("#").takeIf { t -> t.length == 6 && t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } }?.toInt(16)?.or(BLACK)

    /** De 1 a 21. */
    fun contrast(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    private fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val v = (color shr shift and 0xFF) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    fun mix(color: Int, other: Int, part: Float): Int {
        fun channel(shift: Int) = ((color shr shift and 0xFF) * (1 - part) + (other shr shift and 0xFF) * part).toInt() shl shift
        return BLACK or channel(16) or channel(8) or channel(0)
    }
}
