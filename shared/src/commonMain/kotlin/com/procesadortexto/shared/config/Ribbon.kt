package com.procesadortexto.shared.config

/** Un grupo de botones de la cinta ("Portapapeles", "Fuente"…). */
class RibbonGroup(val name: String, val commands: List<String>)

/** [context]: si no es null, la pestaña solo se ve en ese contexto ("tabla": cursor en una tabla), como en Word. */
class RibbonTab(val name: String, val groups: List<RibbonGroup>, val context: String? = null)

/** cinta.json: pestañas, grupos y botones; los botones solo nombran comandos (RF-015, RNF-012). */
class RibbonConfig(val quickAccess: List<String>, val tabs: List<RibbonTab>) {
    /** Añade las pestañas de contexto de [defaults] que este archivo no define (un cinta.json antiguo). */
    fun withMissingContextTabs(defaults: RibbonConfig): RibbonConfig {
        val missing = defaults.tabs.filter { d -> d.context != null && tabs.none { it.context == d.context } }
        return if (missing.isEmpty()) this else RibbonConfig(quickAccess, tabs + missing)
    }

    fun allCommands(): Set<String> = (quickAccess + tabs.flatMap { t -> t.groups.flatMap { it.commands } }).toSet()

    companion object {
        fun parse(json: Any?): RibbonConfig {
            val root = json.asObject("El archivo")
            val quick = (root["barraRapida"] ?: emptyList<Any?>()).asList("\"barraRapida\"").map { it.asText("Cada botón de la barra rápida") }
            val tabs = root["pestanas"].asList("\"pestanas\"").map { t ->
                val tab = t.asObject("Cada pestaña")
                val name = tab["nombre"].asText("El nombre de la pestaña")
                val context = tab["contexto"]?.asText("\"contexto\" de \"$name\"")
                if (context != null && context !in CONTEXTS) throw ConfigException("\"contexto\" de \"$name\" debe ser uno de: ${CONTEXTS.joinToString(", ")}")
                RibbonTab(
                    name,
                    tab["grupos"].asList("Los grupos de \"$name\"").map { g ->
                        val group = g.asObject("Cada grupo de \"$name\"")
                        val gName = group["nombre"].asText("El nombre del grupo")
                        RibbonGroup(gName, group["botones"].asList("Los botones de \"$gName\"").map { it.asText("Cada botón de \"$gName\"") })
                    },
                    context,
                )
            }
            if (tabs.none { it.context == null }) throw ConfigException("debe haber al menos una pestaña")
            return RibbonConfig(quick, tabs)
        }

        /** Contextos de las pestañas que solo aparecen a veces. */
        val CONTEXTS = listOf("tabla")
    }
}

/** interfaz.json: apariencia de la interfaz (RF-045, RF-046, RF-048). */
data class UiConfig(
    /** Fuente de los textos de la cinta e interfaz: "Sistema" o una familia incluida (Carlito, Liberation Sans…). */
    val font: String = "Sistema",
    /** Tamaño de los textos de la cinta, en puntos de pantalla (sp; crece con la letra del sistema). */
    val textSize: Float = 13f,
    /** Alto mínimo de los botones de la cinta, en dp. */
    val buttonSize: Float = 32f,
    /** Tamaño de los iconos (letras como N, K, S) de los botones. */
    val iconSize: Float = 16f,
    val dark: Boolean = false,
    /** Modo táctil (RF-048): botones más grandes y teclado en pantalla. */
    val touchMode: Boolean = false,
    /** Versiones del historial que se conservan por documento (RF-032, llegará en otra fase). */
    val historyVersions: Int = 50,
) {
    fun toJson(): String = Json.write(
        linkedMapOf(
            "fuente" to font,
            "tamanoTexto" to textSize,
            "tamanoBoton" to buttonSize,
            "tamanoIcono" to iconSize,
            "tema" to if (dark) "oscuro" else "claro",
            "modoTactil" to touchMode,
            "versionesHistorial" to historyVersions,
        ),
    )

    companion object {
        fun parse(json: Any?): UiConfig {
            val o = json.asObject("El archivo")
            val d = UiConfig()
            fun num(key: String, def: Float, range: ClosedFloatingPointRange<Float>): Float {
                val v = o[key] ?: return def
                val n = (v as? Double)?.toFloat() ?: throw ConfigException("\"$key\" debe ser un número")
                if (n !in range) throw ConfigException("\"$key\" debe estar entre ${range.start.toInt()} y ${range.endInclusive.toInt()}")
                return n
            }
            val tema = (o["tema"] ?: "claro").asText("\"tema\"")
            if (tema != "claro" && tema != "oscuro") throw ConfigException("\"tema\" debe ser \"claro\" u \"oscuro\"")
            return UiConfig(
                font = (o["fuente"] ?: d.font).asText("\"fuente\""),
                textSize = num("tamanoTexto", d.textSize, 8f..40f),
                buttonSize = num("tamanoBoton", d.buttonSize, 20f..96f),
                iconSize = num("tamanoIcono", d.iconSize, 8f..48f),
                dark = tema == "oscuro",
                touchMode = (o["modoTactil"] ?: false) as? Boolean ?: throw ConfigException("\"modoTactil\" debe ser true o false"),
                historyVersions = num("versionesHistorial", d.historyVersions.toFloat(), 1f..1000f).toInt(),
            )
        }
    }
}
