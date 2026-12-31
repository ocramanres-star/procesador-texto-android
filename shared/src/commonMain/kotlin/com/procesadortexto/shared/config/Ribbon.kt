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

    /**
     * Con los iconos de las pestañas de la cinta, cuya clave lleva el nombre de la pestaña, al
     * cambiar [old] por [new] (RF-061): la pestaña conserva el que tenía, también el de serie.
     */
    fun withRenamedTabIcon(old: String, new: String): RibbonConfig {
        val icon = icons[tabIconKey(old)] ?: if (old in TAB_ICONS) "#" + tabIconKey(old) else null
        val rest = icons - tabIconKey(old) - tabIconKey(new)
        val isDefault = icon == null || icon == "#" + tabIconKey(new)
        return RibbonConfig(quickAccess, tabs, version, if (isDefault) rest else rest + (tabIconKey(new) to icon!!))
    }

    fun allCommands(): Set<String> = (quickAccess + tabs.flatMap { t -> t.groups.flatMap { it.commands } }).toSet()

    companion object {
        private const val TAB_ICON_PREFIX = "pestana-"

        /** Nombre, en la sección "iconos" y en la carpeta iconos/, del icono de la pestaña [tab]. */
        fun tabIconKey(tab: String): String = TAB_ICON_PREFIX + tab.map { if (it in "\\/:*?\"<>|") '_' else it }.joinToString("")

        /** Pestaña de la que es el icono [key], o null si es el de una herramienta. */
        fun tabOfIcon(key: String): String? = if (key.startsWith(TAB_ICON_PREFIX)) key.removePrefix(TAB_ICON_PREFIX) else null

        /** Icono de serie de cada pestaña de fábrica. */
        val TAB_ICONS: Map<String, String> = mapOf(
            "Archivo" to "pestanaArchivo", "Inicio" to "pestanaInicio", "Insertar" to "pestanaInsertar", "Disposición" to "pestanaDisposicion",
            "Referencias" to "pestanaReferencias", "Vista" to "pestanaVista", "Tabla" to "pestanaTabla", "Formato de imagen" to "pestanaImagen",
            "Encabezado y pie de página" to "pestanaEncabezado",
        )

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

    /** El lado siguiente en el sentido de las agujas del reloj. */
    val clockwise: BarSide
        get() = when (this) {
            TOP -> RIGHT
            RIGHT -> BOTTOM
            BOTTOM -> LEFT
            LEFT -> TOP
        }
}

/** Una esquina del documento, para el botón ☰ suelto (RF-063). */
enum class Corner(val id: String, val label: String, val right: Boolean, val bottom: Boolean) {
    TOP_LEFT("arribaIzquierda", "Arriba a la izquierda", false, false),
    TOP_RIGHT("arribaDerecha", "Arriba a la derecha", true, false),
    BOTTOM_LEFT("abajoIzquierda", "Abajo a la izquierda", false, true),
    BOTTOM_RIGHT("abajoDerecha", "Abajo a la derecha", true, true);

    companion object {
        fun of(right: Boolean, bottom: Boolean) = entries.first { it.right == right && it.bottom == bottom }

        /** La del principio o el final ([atEnd]) de una barra puesta en [side]. */
        fun ofBar(side: BarSide, atEnd: Boolean) =
            if (side.vertical) of(right = side == BarSide.RIGHT, bottom = atEnd) else of(right = atEnd, bottom = side == BarSide.BOTTOM)
    }
}

/** Lo que hay en la barra inferior, en su orden de serie; el botón ☰ va aparte, al principio o al final (RF-063). */
enum class StatusItem(val id: String, val label: String) {
    PAGE("pagina", "Página actual"),
    WORDS("palabras", "Número de palabras"),
    LANGUAGE("idioma", "Idioma de la revisión"),
    ISSUES("revision", "Faltas por revisar"),
    SPACE("espacio", "Hueco entre el principio y el final"),
    FULL_PAGE("paginaCompleta", "Página completa"),
    PAGE_WIDTH("anchoPagina", "Ancho de página"),
    ZOOM_OUT("alejar", "Alejar (−)"),
    ZOOM_SLIDER("deslizadorZoom", "Deslizador del zoom"),
    ZOOM_IN("acercar", "Acercar (+)"),
    ZOOM_VALUE("porcentajeZoom", "Porcentaje del zoom"),
}

/** Dónde va el texto de un botón que muestra icono y texto (RF-061), respecto al icono. */
enum class TextSide(val id: String) {
    BELOW("debajo"), RIGHT("derecha"), LEFT("izquierda");
}

/** interfaz.json: apariencia de la interfaz (RF-045, RF-046, RF-048). */
data class UiConfig(
    /** Fuente de los textos de la cinta e interfaz: "Sistema" o una familia incluida (Carlito, Liberation Sans…). */
    val font: String = "Sistema",
    /** Barra de herramientas: tamaño de los textos, en puntos de pantalla (sp; crece con la letra del sistema). */
    val textSize: Float = 13f,
    /** Alto mínimo de los botones de la cinta, en dp. */
    val buttonSize: Float = 32f,
    /** Tamaño de los iconos (letras como N, K, S) de los botones. */
    val iconSize: Float = 16f,
    val dark: Boolean = false,
    /** Claro u oscuro según esté el sistema (RF-064); entonces [dark] no cuenta. */
    val followSystem: Boolean = false,
    /** Modo táctil (RF-048): botones más grandes y teclado en pantalla. */
    val touchMode: Boolean = false,
    /** El modo táctil se pone y se quita solo, según haya o no ratón o teclado (RF-048). */
    val autoTouchMode: Boolean = true,
    /** Copias del historial que se conservan por documento (RF-032, Opciones > Archivos). */
    val historyVersions: Int = 10,
    /** Regla sobre el documento (RF-054, Vista > Mostrar > Regla). */
    val ruler: Boolean = false,
    /**
     * Panel de navegación con los títulos (RF-017): si se ve, su pin (como el de las barras), su lado, lo que
     * mide desde ese lado hacia el documento, en dp, y el tamaño (sp) y la fuente de su texto (vacía = la de la interfaz).
     */
    val navigationPane: Boolean = false,
    val navigationPinned: Boolean = true,
    val navigationSide: BarSide = BarSide.LEFT,
    val navigationSize: Float = 280f,
    val navigationTextSize: Float = 14f,
    val navigationFont: String = "",
    /** Letra del cuadro Opciones (RF-059): tamaño (sp) del texto normal, con el que crecen los demás, y fuente (vacía = la de la interfaz). */
    val optionsTextSize: Float = OPTIONS_TEXT_SIZE,
    val optionsFont: String = "",
    /** Panel de símbolos de ecuación a la derecha (RF-021, Vista > Mostrar). */
    val equationPane: Boolean = false,
    /** Símbolos usados recientemente en Insertar símbolo (RF-042), el más reciente primero. */
    val recentSymbols: List<String> = emptyList(),
    /** Segundos que se ven los avisos (guardado, etc.) antes de irse solos; 0 = no se van. */
    val noticeSeconds: Float = 5f,
    /** Pantalla completa (RF-060): barras del sistema ocultas; así arranca la app por omisión. */
    val fullScreen: Boolean = true,
    /** Tamaño de toda la barra de herramientas, en % (Opciones > Herramientas). */
    val ribbonScale: Float = 100f,
    /** Barra inferior (página, palabras, zoom): tamaño de toda la barra en % y de su texto (sp). */
    val statusScale: Float = 100f,
    val statusTextSize: Float = 14f,
    /** Lo que hay en la barra inferior, en orden; lo de antes de [StatusItem.SPACE] va al principio y lo demás, al final. */
    val statusOrder: List<StatusItem> = StatusItem.entries,
    /** El botón ☰ va al final de la barra inferior en lugar de al principio (RF-063). */
    val menuAtEnd: Boolean = false,
    /** Esquina del botón ☰ con la barra inferior oculta; null: la del lado de la barra en el que está. */
    val menuCorner: Corner? = null,
    /** Barras de desplazamiento vertical y horizontal junto al documento (Opciones > Apariencia). */
    val verticalScrollbar: Boolean = true,
    val horizontalScrollbar: Boolean = true,
    /** Barras que se ven (RF-063, menú ☰). */
    val topBar: Boolean = true,
    val toolBar: Boolean = true,
    val bottomBar: Boolean = true,
    /** Pin de cada barra: fija o, sin él, sale al llevar el ratón a su lado de la ventana o al pulsarlo. */
    val topBarPinned: Boolean = true,
    val toolBarPinned: Boolean = true,
    val bottomBarPinned: Boolean = true,
    /** Cómo se ven las herramientas (RF-061): "icono" (o el nombre si no tiene), "iconoTexto" o "texto". */
    val buttonMode: String = "icono",
    val textSide: TextSide = TextSide.BELOW,
    /** Fuente de los nombres de las herramientas; vacía = la de la interfaz ([font]). */
    val toolFont: String = "",
    /** Nombre de cada grupo de herramientas (RF-061): si se ve, su tamaño y su fuente (vacía = la de la interfaz). */
    val groupNames: Boolean = false,
    val groupNameSize: Float = 10f,
    val groupFont: String = "",
    /**
     * Barra superior (barra rápida, pestañas y nombre), aparte de la de herramientas (Ocram,
     * 2026-12-24). [tabMode] y [quickMode], como [buttonMode], para las pestañas y la barra rápida.
     */
    val topScale: Float = 100f,
    val topTextSize: Float = 13f,
    val topButtonSize: Float = 32f,
    val topIconSize: Float = 16f,
    val topFont: String = "",
    val tabMode: String = "texto",
    val quickMode: String = "icono",
    val topTextSide: TextSide = TextSide.BELOW,
    /** Filas de la barra de herramientas arriba o abajo, y columnas a un lado; no cuentan si hay [ribbonPerLine]. */
    val ribbonRows: Int = 1,
    val ribbonColumns: Int = 1,
    /** Herramientas por línea dentro de cada grupo de la cinta, como mucho; 0 = mandan [ribbonRows] y [ribbonColumns]. */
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
    /** Gestos del dedo, del ratón y del lápiz (RF-065, Opciones > Controles). */
    val controls: Controls = Controls(),
) {
    fun toJson(): String = Json.write(
        linkedMapOf(
            "fuente" to font,
            "tamanoTexto" to textSize,
            "tamanoBoton" to buttonSize,
            "tamanoIcono" to iconSize,
            "tema" to if (followSystem) "sistema" else if (dark) "oscuro" else "claro",
            "modoTactil" to touchMode,
            "modoTactilAutomatico" to autoTouchMode,
            "copiasHistorial" to historyVersions,
            "regla" to ruler,
            "panelNavegacion" to navigationPane,
            "panelNavegacionFijo" to navigationPinned,
            "posicionPanelNavegacion" to navigationSide.id,
            "grosorPanelNavegacion" to navigationSize,
            "tamanoTextoPanelNavegacion" to navigationTextSize,
            "fuentePanelNavegacion" to navigationFont,
            "tamanoTextoOpciones" to optionsTextSize,
            "fuenteOpciones" to optionsFont,
            "panelSimbolos" to equationPane,
            "simbolosRecientes" to recentSymbols,
            "segundosAviso" to noticeSeconds,
            "pantallaCompleta" to fullScreen,
            "tamanoCinta" to ribbonScale,
            "tamanoBarraInferior" to statusScale,
            "tamanoTextoBarraInferior" to statusTextSize,
            "ordenBarraInferior" to statusOrder.map { it.id },
            "menuAlFinal" to menuAtEnd,
            "esquinaMenu" to (menuCorner?.id ?: MENU_IN_BAR),
            "barraDesplazamientoVertical" to verticalScrollbar,
            "barraDesplazamientoHorizontal" to horizontalScrollbar,
            "barraSuperior" to topBar,
            "barraHerramientas" to toolBar,
            "barraInferior" to bottomBar,
            "barraSuperiorFija" to topBarPinned,
            "barraHerramientasFija" to toolBarPinned,
            "barraInferiorFija" to bottomBarPinned,
            "modoBotones" to buttonMode,
            "textoDeLosBotones" to textSide.id,
            "fuenteHerramientas" to toolFont,
            "nombresDeGrupo" to groupNames,
            "tamanoNombresDeGrupo" to groupNameSize,
            "fuenteNombresDeGrupo" to groupFont,
            "tamanoBarraSuperior" to topScale,
            "tamanoTextoBarraSuperior" to topTextSize,
            "tamanoBotonBarraSuperior" to topButtonSize,
            "tamanoIconoBarraSuperior" to topIconSize,
            "fuenteBarraSuperior" to topFont,
            "modoPestanas" to tabMode,
            "modoBarraRapida" to quickMode,
            "textoDeLosBotonesBarraSuperior" to topTextSide.id,
            "filasCinta" to ribbonRows,
            "columnasCinta" to ribbonColumns,
            "herramientasPorLinea" to ribbonPerLine,
            "posicionBarraSuperior" to topBarSide.id,
            "posicionBarraHerramientas" to toolBarSide.id,
            "posicionPestanasDocumentos" to documentTabsSide.id,
            "posicionBarraInferior" to bottomBarSide.id,
            "revisarOrtografia" to spellCheck,
            "revisarGramatica" to grammarCheck,
            "idiomaRevision" to proofLanguage,
            "controles" to controls.toMap(),
        ),
    )

    /**
     * Herramientas de cada línea en un grupo de [count], de arriba abajo, repartidas por igual (13 en
     * 3 filas: 5, 4 y 4). Las líneas son las filas elegidas o, en vertical o con un máximo por línea,
     * las que hagan falta.
     */
    fun toolLines(count: Int, vertical: Boolean): List<Int> {
        if (count <= 0) return emptyList()
        val perLine = if (ribbonPerLine > 0) ribbonPerLine else if (vertical) ribbonColumns else 0
        val lines = if (perLine > 0) (count + perLine - 1) / perLine else ribbonRows.coerceAtMost(count)
        return List(lines) { count / lines + if (it < count % lines) 1 else 0 }
    }

    /** Las opciones del cuadro Opciones como al instalar; lo demás (regla, recientes…) se conserva. */
    fun withDefaultOptions(): UiConfig {
        val d = UiConfig()
        return copy(font = d.font, textSize = d.textSize, buttonSize = d.buttonSize, iconSize = d.iconSize, dark = d.dark, followSystem = d.followSystem, touchMode = d.touchMode, autoTouchMode = d.autoTouchMode, noticeSeconds = d.noticeSeconds, fullScreen = d.fullScreen, ribbonScale = d.ribbonScale,
            historyVersions = d.historyVersions, statusScale = d.statusScale, statusTextSize = d.statusTextSize, statusOrder = d.statusOrder, menuAtEnd = d.menuAtEnd, menuCorner = d.menuCorner,
            verticalScrollbar = d.verticalScrollbar, horizontalScrollbar = d.horizontalScrollbar, buttonMode = d.buttonMode,
            textSide = d.textSide, toolFont = d.toolFont, groupNames = d.groupNames, groupNameSize = d.groupNameSize, groupFont = d.groupFont,
            topScale = d.topScale, topTextSize = d.topTextSize, topButtonSize = d.topButtonSize, topIconSize = d.topIconSize, topFont = d.topFont,
            tabMode = d.tabMode, quickMode = d.quickMode, topTextSide = d.topTextSide,
            ribbonRows = d.ribbonRows, ribbonColumns = d.ribbonColumns, ribbonPerLine = d.ribbonPerLine, topBarSide = d.topBarSide, toolBarSide = d.toolBarSide,
            documentTabsSide = d.documentTabsSide, bottomBarSide = d.bottomBarSide,
            topBar = d.topBar, toolBar = d.toolBar, bottomBar = d.bottomBar,
            topBarPinned = d.topBarPinned, toolBarPinned = d.toolBarPinned, bottomBarPinned = d.bottomBarPinned,
            navigationPane = d.navigationPane, navigationPinned = d.navigationPinned, navigationSide = d.navigationSide,
            navigationSize = d.navigationSize, navigationTextSize = d.navigationTextSize, navigationFont = d.navigationFont,
            optionsTextSize = d.optionsTextSize, optionsFont = d.optionsFont,
            spellCheck = d.spellCheck, grammarCheck = d.grammarCheck, controls = d.controls)
    }

    companion object {
        /** Texto normal de los cuadros, sin ampliar ni reducir. */
        const val OPTIONS_TEXT_SIZE = 16f

        /** Word recuerda los 20 últimos símbolos. */
        const val MAX_RECENT_SYMBOLS = 20

        /** Topes de las filas de la cinta y de las herramientas por línea. */
        const val MAX_RIBBON_ROWS = 6
        const val MAX_PER_LINE = 20

        /** Entre cuánto y cuánto puede medir el panel de navegación, en dp. */
        val NAVIGATION_SIZES = 160f..600f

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
            fun textSide(key: String, def: TextSide): TextSide {
                val v = o[key] ?: return def
                return TextSide.entries.firstOrNull { it.id == v } ?: throw ConfigException("\"$key\" debe ser uno de: ${TextSide.entries.joinToString(", ") { it.id }}")
            }
            fun mode(key: String, def: String): String = (o[key] ?: def).asText("\"$key\"").also {
                if (it !in BUTTON_MODES) throw ConfigException("\"$key\" debe ser uno de: ${BUTTON_MODES.joinToString(", ")}")
            }
            // Hasta la 0.39.0 las dos barras compartían estos valores: un archivo de entonces se ve igual que antes.
            val scale = num("tamanoCinta", d.ribbonScale, 50f..200f)
            val textSize = num("tamanoTexto", d.textSize, 8f..40f)
            val buttonSize = num("tamanoBoton", d.buttonSize, 20f..96f)
            val iconSize = num("tamanoIcono", d.iconSize, 8f..48f)
            val buttonMode = mode("modoBotones", d.buttonMode)
            // Hasta la 0.41.0 no había pin: una barra oculta salía con el ratón, como ahora una sin fijar.
            fun bar(key: String, def: Boolean): Pair<Boolean, Boolean> {
                val shown = (o[key] ?: def) as? Boolean ?: throw ConfigException("\"$key\" debe ser true o false")
                val pinned = o["${key}Fija"] ?: return true to shown
                return shown to (pinned as? Boolean ?: throw ConfigException("\"${key}Fija\" debe ser true o false"))
            }
            val (topBar, topBarPinned) = bar("barraSuperior", d.topBar)
            val (toolBar, toolBarPinned) = bar("barraHerramientas", d.toolBar)
            val (bottomBar, bottomBarPinned) = bar("barraInferior", d.bottomBar)
            val tema = (o["tema"] ?: "claro").asText("\"tema\"")
            if (tema !in listOf("claro", "oscuro", "sistema")) throw ConfigException("\"tema\" debe ser \"claro\", \"oscuro\" o \"sistema\"")
            return UiConfig(
                font = (o["fuente"] ?: d.font).asText("\"fuente\""),
                textSize = textSize,
                buttonSize = buttonSize,
                iconSize = iconSize,
                dark = tema == "oscuro",
                followSystem = tema == "sistema",
                touchMode = (o["modoTactil"] ?: false) as? Boolean ?: throw ConfigException("\"modoTactil\" debe ser true o false"),
                autoTouchMode = (o["modoTactilAutomatico"] ?: d.autoTouchMode) as? Boolean ?: throw ConfigException("\"modoTactilAutomatico\" debe ser true o false"),
                // "versionesHistorial" (antes, 50 por omisión) ya no se lee: ahora son 10 (Ocram, 2026-12-10).
                historyVersions = num("copiasHistorial", d.historyVersions.toFloat(), 1f..1000f).toInt(),
                ruler = (o["regla"] ?: false) as? Boolean ?: throw ConfigException("\"regla\" debe ser true o false"),
                navigationPane = (o["panelNavegacion"] ?: false) as? Boolean
                    ?: throw ConfigException("\"panelNavegacion\" debe ser true o false"),
                navigationPinned = (o["panelNavegacionFijo"] ?: d.navigationPinned) as? Boolean
                    ?: throw ConfigException("\"panelNavegacionFijo\" debe ser true o false"),
                navigationSide = side("posicionPanelNavegacion", d.navigationSide),
                navigationSize = num("grosorPanelNavegacion", d.navigationSize, NAVIGATION_SIZES),
                navigationTextSize = num("tamanoTextoPanelNavegacion", d.navigationTextSize, 8f..28f),
                navigationFont = (o["fuentePanelNavegacion"] ?: d.navigationFont).asText("\"fuentePanelNavegacion\""),
                optionsTextSize = num("tamanoTextoOpciones", d.optionsTextSize, 8f..28f),
                optionsFont = (o["fuenteOpciones"] ?: d.optionsFont).asText("\"fuenteOpciones\""),
                equationPane = (o["panelSimbolos"] ?: false) as? Boolean
                    ?: throw ConfigException("\"panelSimbolos\" debe ser true o false"),
                recentSymbols = (o["simbolosRecientes"] ?: emptyList<Any?>()).asList("\"simbolosRecientes\"")
                    .map { it.asText("Cada símbolo de \"simbolosRecientes\"") }.take(MAX_RECENT_SYMBOLS),
                noticeSeconds = num("segundosAviso", d.noticeSeconds, 0f..120f),
                fullScreen = (o["pantallaCompleta"] ?: d.fullScreen) as? Boolean ?: throw ConfigException("\"pantallaCompleta\" debe ser true o false"),
                ribbonScale = scale,
                statusScale = num("tamanoBarraInferior", d.statusScale, 50f..200f),
                statusTextSize = num("tamanoTextoBarraInferior", d.statusTextSize, 8f..28f),
                menuAtEnd = (o["menuAlFinal"] ?: d.menuAtEnd) as? Boolean ?: throw ConfigException("\"menuAlFinal\" debe ser true o false"),
                menuCorner = (o["esquinaMenu"] ?: MENU_IN_BAR).let { v ->
                    if (v == MENU_IN_BAR) null else Corner.entries.firstOrNull { it.id == v }
                        ?: throw ConfigException("\"esquinaMenu\" debe ser uno de: $MENU_IN_BAR, ${Corner.entries.joinToString(", ") { it.id }}")
                },
                // Lo que falte en la lista va al final: nada desaparece de la barra.
                statusOrder = ((o["ordenBarraInferior"] ?: emptyList<Any?>()).asList("\"ordenBarraInferior\"").map { v ->
                    StatusItem.entries.firstOrNull { it.id == v }
                        ?: throw ConfigException("Cada elemento de \"ordenBarraInferior\" debe ser uno de: ${StatusItem.entries.joinToString(", ") { it.id }}")
                } + StatusItem.entries).distinct(),
                verticalScrollbar = (o["barraDesplazamientoVertical"] ?: d.verticalScrollbar) as? Boolean
                    ?: throw ConfigException("\"barraDesplazamientoVertical\" debe ser true o false"),
                horizontalScrollbar = (o["barraDesplazamientoHorizontal"] ?: d.horizontalScrollbar) as? Boolean
                    ?: throw ConfigException("\"barraDesplazamientoHorizontal\" debe ser true o false"),
                topBar = topBar, toolBar = toolBar, bottomBar = bottomBar,
                topBarPinned = topBarPinned, toolBarPinned = toolBarPinned, bottomBarPinned = bottomBarPinned,
                controls = Controls.parse(o["controles"]),
                ribbonRows = num("filasCinta", d.ribbonRows.toFloat(), 1f..MAX_RIBBON_ROWS.toFloat()).toInt(),
                // En la 0.39.0 las filas eran también las columnas.
                ribbonColumns = num("columnasCinta", num("filasCinta", d.ribbonColumns.toFloat(), 1f..MAX_RIBBON_ROWS.toFloat()), 1f..MAX_RIBBON_ROWS.toFloat()).toInt(),
                ribbonPerLine = num("herramientasPorLinea", d.ribbonPerLine.toFloat(), 0f..MAX_PER_LINE.toFloat()).toInt(),
                topBarSide = side("posicionBarraSuperior", d.topBarSide),
                toolBarSide = side("posicionBarraHerramientas", d.toolBarSide),
                documentTabsSide = side("posicionPestanasDocumentos", d.documentTabsSide),
                bottomBarSide = side("posicionBarraInferior", d.bottomBarSide),
                spellCheck = (o["revisarOrtografia"] ?: d.spellCheck) as? Boolean ?: throw ConfigException("\"revisarOrtografia\" debe ser true o false"),
                grammarCheck = (o["revisarGramatica"] ?: d.grammarCheck) as? Boolean ?: throw ConfigException("\"revisarGramatica\" debe ser true o false"),
                proofLanguage = (o["idiomaRevision"] ?: d.proofLanguage).asText("\"idiomaRevision\"").trim().ifEmpty { d.proofLanguage },
                buttonMode = buttonMode,
                textSide = textSide("textoDeLosBotones", d.textSide),
                toolFont = (o["fuenteHerramientas"] ?: d.toolFont).asText("\"fuenteHerramientas\""),
                groupNames = (o["nombresDeGrupo"] ?: (buttonMode != "icono")) as? Boolean ?: throw ConfigException("\"nombresDeGrupo\" debe ser true o false"),
                groupNameSize = num("tamanoNombresDeGrupo", (textSize * 0.8f).toInt().toFloat().coerceAtLeast(6f), 6f..40f),
                groupFont = (o["fuenteNombresDeGrupo"] ?: d.groupFont).asText("\"fuenteNombresDeGrupo\""),
                topScale = num("tamanoBarraSuperior", scale, 50f..200f),
                topTextSize = num("tamanoTextoBarraSuperior", textSize, 8f..40f),
                topButtonSize = num("tamanoBotonBarraSuperior", buttonSize, 20f..96f),
                topIconSize = num("tamanoIconoBarraSuperior", iconSize, 8f..48f),
                topFont = (o["fuenteBarraSuperior"] ?: d.topFont).asText("\"fuenteBarraSuperior\""),
                tabMode = mode("modoPestanas", d.tabMode),
                quickMode = mode("modoBarraRapida", buttonMode),
                topTextSide = textSide("textoDeLosBotonesBarraSuperior", d.topTextSide),
            )
        }
    }
}

/** Valor de "esquinaMenu": sin la barra inferior, el botón ☰ se queda en la esquina en la que estaba. */
private const val MENU_IN_BAR = "barra"
