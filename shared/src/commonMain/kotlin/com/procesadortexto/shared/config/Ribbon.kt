package com.procesadortexto.shared.config

/** Un grupo de botones de la cinta ("Portapapeles", "Fuente"…). */
class RibbonGroup(val name: String, val commands: List<String>)

/** [context]: si no es null, la pestaña solo se ve en ese contexto ("tabla": cursor en una tabla), como en Word. */
class RibbonTab(val name: String, val groups: List<RibbonGroup>, val context: String? = null)

/** cinta.json: pestañas, grupos y botones; los botones solo nombran comandos (RF-015, RNF-012). */
class RibbonConfig(
    val quickAccess: List<String>,
    val tabs: List<RibbonTab>,
    val version: Int = CURRENT_VERSION,
    /**
     * Sección "iconos" (RF-061): comando → icono elegido. "#comando" = el icono de serie de otro
     * comando; un nombre acabado en .svg, .png o .jpg = archivo de la carpeta iconos/; otro texto
     * = un símbolo o emoji.
     */
    val icons: Map<String, String> = emptyMap(),
) {
    /**
     * Añade a un cinta.json de una versión anterior los botones que han aparecido después, en su
     * grupo (si el archivo lo tiene y no los usa ya en otro sitio). Para no recibirlos, basta con
     * poner "version" al número actual en el archivo.
     */
    fun withNewButtons(): RibbonConfig {
        if (version >= CURRENT_VERSION) return this
        // Grupos que se han quitado de la cinta por omisión (sus botones pasan a otra pestaña).
        var newTabs = tabs.map { t ->
            val drop = REMOVED_GROUPS.filter { it.since > version && it.tab == t.name }.map { it.group }
            if (drop.isEmpty()) t else RibbonTab(t.name, t.groups.filter { it.name !in drop }, t.context)
        }.map { t ->
            val gone = REMOVED_BUTTONS.filter { it.since > version && it.tab == t.name }
            if (gone.isEmpty()) t else RibbonTab(
                t.name,
                t.groups.map { g -> RibbonGroup(g.name, g.commands.filter { c -> gone.none { it.group == g.name && it.command == c } }) },
                t.context,
            )
        }
        val used = (quickAccess + newTabs.flatMap { t -> t.groups.flatMap { it.commands } }).toMutableSet()
        for ((since, tabName, groupName, command, before, newGroup, last) in NEW_BUTTONS) {
            if (version >= since || command in used) continue
            newTabs = newTabs.map { t ->
                if (t.name != tabName) t else if (newGroup && t.groups.none { it.name == groupName }) {
                    // Grupo nuevo: va el primero de la pestaña, o delante del grupo [last] (si no lo hay, al final).
                    val g = RibbonGroup(groupName, listOf(command))
                    val at = if (last == null) 0 else t.groups.indexOfFirst { it.name == last }.let { if (it < 0) t.groups.size else it }
                    RibbonTab(t.name, t.groups.take(at) + g + t.groups.drop(at), t.context)
                } else RibbonTab(t.name, t.groups.map { g ->
                    if (g.name != groupName) g else {
                        val i = before?.let { g.commands.indexOf(it) } ?: -1
                        RibbonGroup(g.name, if (i >= 0) g.commands.take(i) + command + g.commands.drop(i) else g.commands + command)
                    }
                }, t.context)
            }
            used += command
        }
        return RibbonConfig(quickAccess, newTabs, CURRENT_VERSION, icons)
    }

    /** Añade las pestañas de contexto de [defaults] que este archivo no define (un cinta.json antiguo). */
    fun withMissingContextTabs(defaults: RibbonConfig): RibbonConfig {
        val missing = defaults.tabs.filter { d -> d.context != null && tabs.none { it.context == d.context } }
        return if (missing.isEmpty()) this else RibbonConfig(quickAccess, tabs + missing, version, icons)
    }

    /** Sin los comandos [ids] en ningún sitio (barra rápida, pestañas e iconos). */
    fun withoutCommands(ids: Set<String>): RibbonConfig {
        if (allCommands().none { it in ids } && icons.keys.none { it in ids }) return this
        return RibbonConfig(
            quickAccess.filter { it !in ids },
            tabs.map { t -> RibbonTab(t.name, t.groups.map { g -> RibbonGroup(g.name, g.commands.filter { it !in ids }) }, t.context) },
            version,
            icons.filterKeys { it !in ids },
        )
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
            val version = root["version"]?.let { (it as? Double)?.toInt() ?: throw ConfigException("\"version\" debe ser un número") } ?: 1
            val icons = (root["iconos"] ?: emptyMap<String, Any?>()).asObject("\"iconos\"")
                .mapValues { (k, v) -> v.asText("El icono de \"$k\"") }.filterValues { it.isNotBlank() }
            return RibbonConfig(quick, tabs, version, icons)
        }

        /** Versión de la cinta por omisión; cada vez que se añaden botones nuevos, sube. */
        const val CURRENT_VERSION = 15

        /**
         * Botón nuevo: desde qué versión existe, pestaña, grupo, comando y delante de cuál va (null = al final).
         * [newGroup]: si la pestaña no tiene el grupo, se crea (el primero); si no, el botón no se añade.
         */
        private data class NewButton(val since: Int, val tab: String, val group: String, val command: String, val before: String?, val newGroup: Boolean = false, val last: String? = null)

        private val NEW_BUTTONS = listOf(
            NewButton(2, "Tabla", "Bordes", "estiloBorde", "bordesTabla"),
            NewButton(2, "Tabla", "Bordes", "grosorBorde", "bordesTabla"),
            NewButton(2, "Tabla", "Bordes", "colorBorde", "bordesTabla"),
            NewButton(2, "Vista", "Mostrar", "regla", null),
            NewButton(3, "Inicio", "Portapapeles", "copiarEstilo", null),
            NewButton(6, "Formato de imagen", "Estilos de imagen", "bordeImagen", null, newGroup = true),
            NewButton(6, "Formato de imagen", "Tamaño", "recortarMedidas", "tamanoImagen"),
            NewButton(7, "Archivo", "Documento", "recientes", "guardar"),
            NewButton(8, "Insertar", "Símbolos", "panelSimbolos", null),
            NewButton(9, "Inicio", "Estilos", "cuadroEstilos", null),
            NewButton(10, "Referencias", "Notas al pie", "notaFinal", null),
            NewButton(10, "Referencias", "Títulos", "actualizarCampos", null),
            NewButton(10, "Archivo", "Configuración", "archivosConfiguracion", "recargarConfiguracion"),
            NewButton(11, "Vista", "Ventana", "nuevaVentana", null),
            // Opciones, el primero de Archivo y aparte de Configuración (Ocram, 2026-12-13).
            NewButton(12, "Archivo", "Opciones", "opciones", null, newGroup = true),
            NewButton(12, "Vista", "Revisión", "revisarOrtografia", null, newGroup = true, last = "Apariencia"),
            NewButton(12, "Vista", "Revisión", "revisarGramatica", null),
            NewButton(12, "Vista", "Revisión", "diccionarioPersonal", null),
            NewButton(12, "Vista", "Revisión", "idiomaRevision", null),
            // Gestores de títulos y referencias (Ocram, 2026-12-14).
            NewButton(13, "Referencias", "Títulos", "administrarTitulos", null),
            NewButton(13, "Referencias", "Títulos", "administrarReferencias", null),
            NewButton(14, "Vista", "Ventana", "vistaDoble", null),
            NewButton(14, "Formato de imagen", "Estilos de imagen", "rellenoForma", null),
            NewButton(15, "Vista", "Ventana", "pasarAVentana", "vistaDoble"),
        )

        /** Botón quitado de la cinta por omisión: desde qué versión, pestaña, grupo y comando. */
        private data class RemovedButton(val since: Int, val tab: String, val group: String, val command: String)

        // Ocram (2026-12-10): sin cuadro aparte de atajos; el panel de símbolos se abre desde Insertar > Símbolos.
        private val REMOVED_BUTTONS = listOf(
            RemovedButton(8, "Insertar", "Símbolos", "referenciaEcuaciones"),
            RemovedButton(8, "Vista", "Mostrar", "panelSimbolos"),
            // Ocram (2026-12-11): Recargar configuración pasa al panel Archivos de configuración (RF-025).
            RemovedButton(10, "Archivo", "Configuración", "recargarConfiguracion"),
            RemovedButton(12, "Archivo", "Configuración", "opciones"),
        )

        /** Grupo quitado: desde qué versión ya no está, pestaña y grupo. */
        private data class RemovedGroup(val since: Int, val tab: String, val group: String)

        // Petición de Ocram (2026-12-09): Inicio no repite el grupo Insertar; lo suyo está en la pestaña Insertar.
        private val REMOVED_GROUPS = listOf(RemovedGroup(4, "Inicio", "Insertar"))

        /** Contextos de las pestañas que solo aparecen a veces. */
        val CONTEXTS = listOf("tabla", "imagen", "encabezado")
    }
}

/** Lado de la ventana en el que se coloca una barra (RF-061); a los lados se pone en vertical. */
enum class BarSide(val id: String) {
    TOP("arriba"), BOTTOM("abajo"), LEFT("izquierda"), RIGHT("derecha");

    val vertical: Boolean get() = this == LEFT || this == RIGHT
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
    /** Copias del historial que se conservan por documento (RF-032, Opciones > Archivos). */
    val historyVersions: Int = 10,
    /** Regla sobre el documento (RF-054, Vista > Mostrar > Regla). */
    val ruler: Boolean = false,
    /** Panel de navegación con los títulos a la izquierda (RF-017, Vista > Mostrar). */
    val navigationPane: Boolean = false,
    /** Panel de símbolos de ecuación a la derecha (RF-021, Vista > Mostrar). */
    val equationPane: Boolean = false,
    /** Símbolos usados recientemente en Insertar símbolo (RF-042), el más reciente primero. */
    val recentSymbols: List<String> = emptyList(),
    /** Segundos que se ven los avisos (guardado, etc.) antes de irse solos; 0 = no se van. */
    val noticeSeconds: Float = 5f,
    /** Pantalla completa (RF-060): barras del sistema ocultas; así arranca la app por omisión. */
    val fullScreen: Boolean = true,
    /** Tamaño de toda la cinta, en % (Opciones > Apariencia). */
    val ribbonScale: Float = 100f,
    /** Barra inferior (página, palabras, zoom): tamaño de toda la barra en % y de su texto (sp). */
    val statusScale: Float = 100f,
    val statusTextSize: Float = 14f,
    /** Barras de desplazamiento vertical y horizontal junto al documento (Opciones > Apariencia). */
    val verticalScrollbar: Boolean = true,
    val horizontalScrollbar: Boolean = true,
    /** Barras que se ven siempre (RF-063, menú ☰); las ocultas salen al llevar el ratón a su borde. */
    val topBar: Boolean = true,
    val toolBar: Boolean = true,
    val bottomBar: Boolean = true,
    /** Cómo se ven los botones de la cinta (RF-061): "icono" (o el nombre si no tiene), "iconoTexto" o "texto". */
    val buttonMode: String = "icono",
    /** Filas de herramientas que puede ocupar como mucho la cinta (en vertical, columnas); no cuenta si hay [ribbonPerLine]. */
    val ribbonRows: Int = 1,
    /** Herramientas por línea dentro de cada grupo de la cinta, como mucho; 0 = manda [ribbonRows]. */
    val ribbonPerLine: Int = 0,
    /** Dónde va cada barra: la superior (barra rápida y pestañas), la de herramientas, las pestañas de documentos y la inferior. */
    val topBarSide: BarSide = BarSide.TOP,
    val toolBarSide: BarSide = BarSide.TOP,
    val documentTabsSide: BarSide = BarSide.TOP,
    val bottomBarSide: BarSide = BarSide.BOTTOM,
    /** Revisor (RF-034): subrayar la ortografía y la gramática mientras se escribe, como en Word. */
    val spellCheck: Boolean = true,
    val grammarCheck: Boolean = true,
    /** Idioma de la revisión: "es_ES" (incluido) o el de un diccionario de la carpeta diccionarios/. */
    val proofLanguage: String = "es_ES",
) {
    fun toJson(): String = Json.write(
        linkedMapOf(
            "fuente" to font,
            "tamanoTexto" to textSize,
            "tamanoBoton" to buttonSize,
            "tamanoIcono" to iconSize,
            "tema" to if (dark) "oscuro" else "claro",
            "modoTactil" to touchMode,
            "copiasHistorial" to historyVersions,
            "regla" to ruler,
            "panelNavegacion" to navigationPane,
            "panelSimbolos" to equationPane,
            "simbolosRecientes" to recentSymbols,
            "segundosAviso" to noticeSeconds,
            "pantallaCompleta" to fullScreen,
            "tamanoCinta" to ribbonScale,
            "tamanoBarraInferior" to statusScale,
            "tamanoTextoBarraInferior" to statusTextSize,
            "barraDesplazamientoVertical" to verticalScrollbar,
            "barraDesplazamientoHorizontal" to horizontalScrollbar,
            "barraSuperior" to topBar,
            "barraHerramientas" to toolBar,
            "barraInferior" to bottomBar,
            "modoBotones" to buttonMode,
            "filasCinta" to ribbonRows,
            "herramientasPorLinea" to ribbonPerLine,
            "posicionBarraSuperior" to topBarSide.id,
            "posicionBarraHerramientas" to toolBarSide.id,
            "posicionPestanasDocumentos" to documentTabsSide.id,
            "posicionBarraInferior" to bottomBarSide.id,
            "revisarOrtografia" to spellCheck,
            "revisarGramatica" to grammarCheck,
            "idiomaRevision" to proofLanguage,
        ),
    )

    /** Herramientas por línea en un grupo de [count]: el máximo elegido, o las que hacen falta para no pasar de [ribbonRows] filas. */
    fun toolsPerLine(count: Int, vertical: Boolean): Int = when {
        ribbonPerLine > 0 -> ribbonPerLine
        vertical -> ribbonRows
        else -> (count + ribbonRows - 1) / ribbonRows
    }.coerceAtLeast(1)

    /** Las opciones del cuadro Opciones como al instalar; lo demás (regla, recientes…) se conserva. */
    fun withDefaultOptions(): UiConfig {
        val d = UiConfig()
        return copy(font = d.font, textSize = d.textSize, buttonSize = d.buttonSize, iconSize = d.iconSize, dark = d.dark, touchMode = d.touchMode, noticeSeconds = d.noticeSeconds, fullScreen = d.fullScreen, ribbonScale = d.ribbonScale,
            historyVersions = d.historyVersions, statusScale = d.statusScale, statusTextSize = d.statusTextSize,
            verticalScrollbar = d.verticalScrollbar, horizontalScrollbar = d.horizontalScrollbar, buttonMode = d.buttonMode,
            ribbonRows = d.ribbonRows, ribbonPerLine = d.ribbonPerLine, topBarSide = d.topBarSide, toolBarSide = d.toolBarSide,
            documentTabsSide = d.documentTabsSide, bottomBarSide = d.bottomBarSide,
            spellCheck = d.spellCheck, grammarCheck = d.grammarCheck)
    }

    companion object {
        /** Word recuerda los 20 últimos símbolos. */
        const val MAX_RECENT_SYMBOLS = 20

        /** Topes de las filas de la cinta y de las herramientas por línea. */
        const val MAX_RIBBON_ROWS = 6
        const val MAX_PER_LINE = 20

        /** Modos de los botones de la cinta (RF-061). */
        val BUTTON_MODES = listOf("icono", "iconoTexto", "texto")

        fun parse(json: Any?): UiConfig {
            val o = json.asObject("El archivo")
            val d = UiConfig()
            fun num(key: String, def: Float, range: ClosedFloatingPointRange<Float>): Float {
                val v = o[key] ?: return def
                val n = (v as? Double)?.toFloat() ?: throw ConfigException("\"$key\" debe ser un número")
                if (n !in range) throw ConfigException("\"$key\" debe estar entre ${range.start.toInt()} y ${range.endInclusive.toInt()}")
                return n
            }
            fun side(key: String, def: BarSide): BarSide {
                val v = o[key] ?: return def
                return BarSide.entries.firstOrNull { it.id == v } ?: throw ConfigException("\"$key\" debe ser uno de: ${BarSide.entries.joinToString(", ") { it.id }}")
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
                // "versionesHistorial" (antes, 50 por omisión) ya no se lee: ahora son 10 (Ocram, 2026-12-10).
                historyVersions = num("copiasHistorial", d.historyVersions.toFloat(), 1f..1000f).toInt(),
                ruler = (o["regla"] ?: false) as? Boolean ?: throw ConfigException("\"regla\" debe ser true o false"),
                navigationPane = (o["panelNavegacion"] ?: false) as? Boolean
                    ?: throw ConfigException("\"panelNavegacion\" debe ser true o false"),
                equationPane = (o["panelSimbolos"] ?: false) as? Boolean
                    ?: throw ConfigException("\"panelSimbolos\" debe ser true o false"),
                recentSymbols = (o["simbolosRecientes"] ?: emptyList<Any?>()).asList("\"simbolosRecientes\"")
                    .map { it.asText("Cada símbolo de \"simbolosRecientes\"") }.take(MAX_RECENT_SYMBOLS),
                noticeSeconds = num("segundosAviso", d.noticeSeconds, 0f..120f),
                fullScreen = (o["pantallaCompleta"] ?: d.fullScreen) as? Boolean ?: throw ConfigException("\"pantallaCompleta\" debe ser true o false"),
                ribbonScale = num("tamanoCinta", d.ribbonScale, 50f..200f),
                statusScale = num("tamanoBarraInferior", d.statusScale, 50f..200f),
                statusTextSize = num("tamanoTextoBarraInferior", d.statusTextSize, 8f..28f),
                verticalScrollbar = (o["barraDesplazamientoVertical"] ?: d.verticalScrollbar) as? Boolean
                    ?: throw ConfigException("\"barraDesplazamientoVertical\" debe ser true o false"),
                horizontalScrollbar = (o["barraDesplazamientoHorizontal"] ?: d.horizontalScrollbar) as? Boolean
                    ?: throw ConfigException("\"barraDesplazamientoHorizontal\" debe ser true o false"),
                topBar = (o["barraSuperior"] ?: d.topBar) as? Boolean ?: throw ConfigException("\"barraSuperior\" debe ser true o false"),
                toolBar = (o["barraHerramientas"] ?: d.toolBar) as? Boolean ?: throw ConfigException("\"barraHerramientas\" debe ser true o false"),
                bottomBar = (o["barraInferior"] ?: d.bottomBar) as? Boolean ?: throw ConfigException("\"barraInferior\" debe ser true o false"),
                ribbonRows = num("filasCinta", d.ribbonRows.toFloat(), 1f..MAX_RIBBON_ROWS.toFloat()).toInt(),
                ribbonPerLine = num("herramientasPorLinea", d.ribbonPerLine.toFloat(), 0f..MAX_PER_LINE.toFloat()).toInt(),
                topBarSide = side("posicionBarraSuperior", d.topBarSide),
                toolBarSide = side("posicionBarraHerramientas", d.toolBarSide),
                documentTabsSide = side("posicionPestanasDocumentos", d.documentTabsSide),
                bottomBarSide = side("posicionBarraInferior", d.bottomBarSide),
                spellCheck = (o["revisarOrtografia"] ?: d.spellCheck) as? Boolean ?: throw ConfigException("\"revisarOrtografia\" debe ser true o false"),
                grammarCheck = (o["revisarGramatica"] ?: d.grammarCheck) as? Boolean ?: throw ConfigException("\"revisarGramatica\" debe ser true o false"),
                proofLanguage = (o["idiomaRevision"] ?: d.proofLanguage).asText("\"idiomaRevision\"").trim().ifEmpty { d.proofLanguage },
                buttonMode = (o["modoBotones"] ?: d.buttonMode).asText("\"modoBotones\"").also {
                    if (it !in BUTTON_MODES) throw ConfigException("\"modoBotones\" debe ser uno de: ${BUTTON_MODES.joinToString(", ")}")
                },
            )
        }
    }
}
