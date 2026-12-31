package com.procesadortexto.shared.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import com.procesadortexto.shared.layout.CellBox
import com.procesadortexto.shared.layout.EquationBox
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.layout.ImageItem
import com.procesadortexto.shared.layout.CaretLine
import kotlin.math.abs
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.commands.CommandCatalog
import com.procesadortexto.shared.commands.CommandHandler
import com.procesadortexto.shared.commands.MenuOption
import com.procesadortexto.shared.config.ButtonPlace
import com.procesadortexto.shared.config.RibbonConfig
import com.procesadortexto.shared.config.RibbonEdit
import com.procesadortexto.shared.config.AppConfig
import com.procesadortexto.shared.config.ConfigPackage
import com.procesadortexto.shared.config.ConfigStorage
import com.procesadortexto.shared.config.DeadKeyComposer
import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.KeyChord
import com.procesadortexto.shared.config.JsonText
import com.procesadortexto.shared.config.ShortcutConfig
import com.procesadortexto.shared.config.Theme
import com.procesadortexto.shared.config.ThemesConfig
import com.procesadortexto.shared.config.UiConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.DocxException
import com.procesadortexto.shared.docx.RoundTripCheck
import com.procesadortexto.shared.editing.CaretMap
import com.procesadortexto.shared.editing.DocPos
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.editing.ParagraphAlign
import com.procesadortexto.shared.editing.Selection
import com.procesadortexto.shared.editing.Toggle
import com.procesadortexto.shared.editing.WORD_FONT_SIZES
import com.procesadortexto.shared.model.Ooxml
import com.procesadortexto.shared.model.Alignment
import com.procesadortexto.shared.model.DocxModelReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Portapapeles de texto del sistema (RF-005). */
interface TextClipboard {
    fun getText(): String?
    fun setText(text: String)
}

/** Un documento abierto: su editor, de dónde viene y cómo se guarda encima (RF-003). */
class OpenDocument(
    var name: String,
    /** Bytes del último guardado (o del original), para comprobar que no se pierde nada (DOCX-001). */
    var savedBytes: ByteArray?,
    val editor: DocxEditor,
    /** Guarda encima del archivo de origen; null = documento nuevo o de solo lectura. */
    var writer: ((ByteArray) -> Unit)?,
    val warnings: List<String>,
    /** Dónde está el archivo (recientes e historial, RF-040, RF-032); null = documento nuevo. */
    var location: String? = null,
    var place: String = "",
) {
    /** Identificador único en el proceso: copia de recuperación propia de cada documento (RF-004, RF-044). */
    val id: Int = nextId()

    /** Por dónde va la vista de este documento: cada pestaña conserva la suya (RF-044, vista doble). */
    var listState = LazyListState()
        internal set
    val horizontalScroll = androidx.compose.foundation.ScrollState(0)

    /** Vista de la vista doble en la que está su pestaña: 0, izquierda; 1, derecha (RF-044). */
    var side by mutableStateOf(0)
        internal set

    /** Sale hacia otra ventana (RF-051): su vista se vuelve a crear allí en el mismo sitio. */
    internal fun detachView() {
        listState = LazyListState(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
    }

    /** Revisión con la última copia de recuperación (para no repetirla). */
    internal var autosavedRevision = -1

    /** Clave de su copia de recuperación: única aunque la app se vuelva a abrir (RF-004). */
    val slot: String get() = "${InstanceRegistry.startStamp}-$id"

    /** Documento nuevo sin tocar: al abrir otro, lo sustituye en su pestaña, como Word. */
    val pristine: Boolean get() = writer == null && location == null && savedBytes == null && !editor.modified && !editor.everEdited

    private companion object {
        private var counter = 0
        fun nextId(): Int = ++counter
    }
}

/**
 * Estado y lógica de la pantalla principal (Fase 3): documento abierto, comandos de la
 * cinta y de los atajos (RF-015, RF-023, RNF-012), teclado (RF-024, RF-025), ratón y
 * configuración (DT-006). Sin Compose de interfaz, para poder probarlo.
 */
class AppState(
    val files: FileAccess,
    private var storage: ConfigStorage,
    private val scope: CoroutineScope,
    private val dataStore: com.procesadortexto.shared.storage.AppDataStore = com.procesadortexto.shared.storage.MemoryDataStore(),
    /** Configuración ya leída de [storage] (Android la lee mientras se crea la ventana); null = de fábrica hasta [loadConfig]. */
    initialConfig: AppConfig? = null,
) : ButtonCustomizer {
    /** Autoguardado, recientes e historial de versiones (RF-004, RF-040, RF-032). */
    val documents = com.procesadortexto.shared.storage.DocumentStore(dataStore)

    var config by mutableStateOf(initialConfig ?: AppConfig.DEFAULT)
        private set
    val ui: UiConfig get() = uiPreview ?: config.ui

    /** Opciones que se están probando en el cuadro Opciones (se ven al momento; Cancelar las quita). */
    var uiPreview by mutableStateOf<UiConfig?>(null)

    /** Si el sistema está en modo oscuro: lo dice la ventana al dibujarse. */
    var systemDark by mutableStateOf(false)

    /** Modo oscuro de la interfaz (RF-045), elegido o el del sistema. */
    val dark: Boolean get() = if (ui.followSystem) systemDark else ui.dark

    /** Temas (RF-064): los de temas.json o los que se están probando en Opciones. */
    val themes: ThemesConfig get() = themesPreview ?: config.themes
    var themesPreview by mutableStateOf<ThemesConfig?>(null)
    val theme: Theme get() = themes.active(dark)

    /** Aumenta con cada aviso, para que el tiempo de un aviso repetido vuelva a empezar. */
    var messageId by mutableStateOf(0)
        private set

    /** Documentos abiertos en esta ventana, en pestañas (RF-044); [doc] es el activo. */
    val docs = androidx.compose.runtime.mutableStateListOf<OpenDocument>()

    private var activeDoc by mutableStateOf<OpenDocument?>(null)

    /** Documento activo; poner uno que no está en las pestañas lo añade. */
    var doc: OpenDocument?
        get() = activeDoc
        internal set(value) {
            if (value != null && docs.none { it === value }) docs += value
            activeDoc = value
        }

    /** Cambia con cada edición o movimiento del cursor (redibuja). */
    var version by mutableIntStateOf(0)
        private set

    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var messageIsError by mutableStateOf(false)
    var zoom by mutableFloatStateOf(1f)
    var viewportWidth = 0f
    var viewportHeight = 0f
    var fitWidthPending by mutableStateOf(false)
    var optionsOpen by mutableStateOf(false)

    /** Pestaña con la que se abre el cuadro Opciones. */
    var optionsTab by mutableStateOf(OptionsTab.TOP)
    /** Cuadro "Insertar tabla" (RF-011) abierto. */
    var insertTableOpen by mutableStateOf(false)

    /** Mostrar todo (RF-031): marcas de formato en pantalla; no se imprimen. */
    var showMarks by mutableStateOf(false)
    var configErrorsOpen by mutableStateOf(false)

    /** Menú contextual abierto en esta posición de la vista (dp), o null. */
    var contextMenuAt by mutableStateOf<Pair<Float, Float>?>(null)

    /** Pregunta "¿Guardar los cambios?" pendiente: qué hacer después. */
    var confirmDiscard by mutableStateOf<(() -> Unit)?>(null)

    /** Cuadro "¿Salir de la app?" abierto (Atrás o Esc sin nada que cancelar). */
    var confirmExit by mutableStateOf(false)

    /**
     * Atrás del sistema o Esc que nadie ha usado: primero cancela lo que esté a medias (Copiar
     * formato, Copiar estilo, menú contextual, Buscar), como Esc en Word; si no hay nada, pide
     * confirmación antes de salir de la app, avisando si hay cambios sin guardar.
     */
    fun onBack() {
        when {
            brushArmed || styleBrushArmed -> {
                brushArmed = false
                styleBrushArmed = false
                show(null)
            }
            contextMenuAt != null -> contextMenuAt = null
            viewing -> toggleViewMode()
            cropMode -> endCrop()
            equationEdit != null -> cancelEquation()
            findOpen -> closeFind()
            // Esc o Atrás dentro del encabezado o pie vuelve al texto, no sale de la app (RF-033).
            editor?.story != null -> {
                editor?.exitStory()
                changed()
            }
            else -> confirmExit = true
        }
    }

    /** Menú ☰ abierto: sigue abierto aunque su botón cambie de sitio al ocultar o girar la barra inferior. */
    var menuOpen by mutableStateOf(false)

    /** Deja el botón ☰ suelto en [corner], también para las próximas veces que se oculte la barra inferior (RF-063). */
    fun moveMenuButton(corner: com.procesadortexto.shared.config.Corner) {
        if (ui.menuCorner != corner) saveUi(ui.copy(menuCorner = corner))
    }

    /** Pide el foco para el documento (después de pulsar un botón de la cinta). */
    var focusRequests by mutableIntStateOf(0)

    private val emptyListState = LazyListState()
    val listState: LazyListState get() = doc?.listState ?: emptyListState
    var clipboard: TextClipboard? = null

    private val composer = DeadKeyComposer()
    private var desiredX: Float? = null

    val editor: DocxEditor? get() = doc?.editor

    val caretMap: CaretMap? get() = editor?.let { e -> cachedMap?.takeIf { cachedRevision == e.revision && cachedEditor === e } ?: CaretMap(e.caretPages).also {
        cachedMap = it
        cachedRevision = e.revision
        cachedEditor = e
    } }
    private var cachedMap: CaretMap? = null
    private var cachedRevision = -1
    private var cachedEditor: DocxEditor? = null

    fun show(text: String?, error: Boolean = false) {
        message = text
        messageIsError = error
        messageLink = null
        messageFolder = null
        messageLinks = emptyList()
        messageId++
    }

    /** Texto del aviso que es un vínculo y lo que hace al pulsarlo (p. ej. abrir el PDF), o null. */
    var messageLink by mutableStateOf<Pair<String, () -> Unit>?>(null)
        private set

    /** Icono de carpeta junto al vínculo del aviso y lo que hace (abrir la carpeta del PDF, RF-049), o null. */
    var messageFolder by mutableStateOf<(() -> Unit)?>(null)
        private set

    /** Aviso [text] seguido de [link], que se puede pulsar para hacer [action]; [folder]: icono de carpeta al lado. */
    fun showLink(text: String, link: String, folder: (() -> Unit)? = null, action: () -> Unit) {
        show(text)
        messageLink = link to action
        messageFolder = folder
    }

    /** Vínculos de un aviso con una lista (p. ej. los errores de Actualizar campos), uno por línea. */
    var messageLinks by mutableStateOf<List<Pair<String, () -> Unit>>>(emptyList())
        private set

    /** Aviso de advertencia [text] con una lista de vínculos debajo. */
    fun showLinks(text: String, links: List<Pair<String, () -> Unit>>) {
        show(text, error = true)
        messageLinks = links
    }

    private fun changed() {
        version++
        // Sin imagen seleccionada no hay nada que recortar.
        if (cropMode && editor?.selectedImage() == null) {
            cropMode = false
            show(null)
        }
        editor?.notice?.let {
            show(it)
            editor?.notice = null
        }
    }

    // ------------------------------------------------------------ Configuración

    fun loadConfig() {
        config = AppConfig.load(storage, CommandCatalog.ids)
        if (config.errors.isNotEmpty()) configErrorsOpen = false
        editor?.stylesConfig = config.styles
    }

    /** Panel Archivos de configuración (RF-025). */
    var configFilesDialog by mutableStateOf(false)

    /** Si el archivo [name] existe en la carpeta de configuración. */
    fun configFileExists(name: String): Boolean = runCatching { storage.read(name) != null }.getOrDefault(false)

    /** Restaurar valores por defecto (RF-025): todos los .json de fábrica y se vuelven a cargar. */
    fun restoreConfigDefaults() {
        val failed = AppConfig.restoreDefaults(storage)
        loadConfig()
        InstanceRegistry.configChanged(this)
        if (failed.isEmpty()) show("Se han restaurado los valores por defecto de todos los archivos de configuración.")
        else show("No se han podido escribir: ${failed.joinToString()}.", true)
    }

    // Exportar e importar (RF-066)

    /** Partes para exportar (cuadro Exportar configuración abierto) o null. */
    var configExport by mutableStateOf<List<ConfigPackage.Part>?>(null)

    /** Partes del zip elegido (cuadro Importar configuración abierto) o null. */
    var configImport by mutableStateOf<List<ConfigPackage.Part>?>(null)

    /** Cambia al importar: el cuadro Opciones, si está abierto, empieza de nuevo con lo importado. */
    var optionsSession by mutableIntStateOf(0)
        private set

    /** Lo que se exporta es lo que se ve: también los cambios de Opciones aún sin aceptar. */
    fun chooseConfigExport() {
        configExport = ConfigPackage.available(
            storage,
            buildMap {
                uiPreview?.let { put(AppConfig.INTERFAZ, it.toJson()) }
                themesPreview?.let { put(AppConfig.TEMAS, it.toJson()) }
            },
        )
    }

    fun exportConfig(parts: List<ConfigPackage.Part>) {
        files.pickZipTarget("PiWord-configuracion.zip") { target ->
            if (target == null) return@pickZipTarget
            configExport = null
            scope.launch {
                runCatching { withContext(Dispatchers.Default) { target.write(ConfigPackage.zip(parts)) } }
                    .onSuccess { show("Configuración exportada en ${target.name}.") }
                    .onFailure { show("No se ha podido exportar la configuración: ${it.message}", true) }
            }
        }
    }

    fun chooseConfigImport() {
        files.pickFile(listOf("application/zip", "application/x-zip-compressed")) { f ->
            if (f == null) return@pickFile
            scope.launch {
                runCatching { withContext(Dispatchers.Default) { ConfigPackage.read(f.read()) } }
                    .onSuccess { if (it.isEmpty()) show("${f.name} no trae ningún archivo de configuración.", true) else configImport = it }
                    .onFailure { show("No se puede leer ${f.name}: ${it.message}", true) }
            }
        }
    }

    /** Aplica [parts] en todas las ventanas. */
    fun importConfig(parts: List<ConfigPackage.Part>) {
        configImport = null
        previewUi(null)
        previewThemes(null)
        val failed = ConfigPackage.apply(parts, storage)
        loadConfig()
        InstanceRegistry.configChanged(this)
        loadSpellingDictionary()
        proofVersion++
        optionsSession++
        if (failed.isEmpty()) show("Configuración importada: ${parts.joinToString { it.name }}.")
        else show("No se han podido escribir: ${failed.joinToString()}.", true)
    }

    /** Edita el archivo de configuración [name] en una ventana nueva (RF-025, RF-051). */
    fun editConfigFile(name: String) {
        val open = InstanceRegistry.openWindow ?: return show("Esta plataforma no puede abrir otra ventana.", true)
        open(name, null)
    }

    /** Texto actual del archivo de configuración [name] (o el de fábrica si no existe). */
    fun configFileText(name: String): String =
        runCatching { storage.read(name) }.getOrNull() ?: AppConfig.FILES.firstOrNull { it.first == name }?.third ?: ""

    /**
     * Guarda el archivo de configuración [name] editado a mano (RF-025): solo si es un JSON válido;
     * luego todas las ventanas lo vuelven a leer. Devuelve el error, o null si ha ido bien.
     */
    fun saveConfigFile(name: String, text: String): String? {
        try {
            Json.parse(text)
        } catch (e: Exception) {
            return "No se ha guardado: ${e.message}"
        }
        runCatching { storage.write(name, text) }.onFailure { return "No se ha podido escribir $name: ${it.message}" }
        loadConfig()
        InstanceRegistry.configChanged(this)
        val problems = config.errors.filter { it.startsWith(name) }
        return if (problems.isEmpty()) null else "Guardado, pero con errores (se usan los valores por omisión): " + problems.joinToString(" ")
    }

    /** Abre la carpeta de configuración con el explorador del sistema (RF-025). */
    fun openConfigFolder() {
        if (!files.openConfigFolder(storage)) {
            show(
                if (files.canPickConfigFolder) "La carpeta interna de la app no se puede abrir con el explorador. Elige una carpeta visible en Opciones > Archivos > Cambiar carpeta."
                else "No se ha podido abrir la carpeta $configLocation.",
                true,
            )
        }
    }

    // ------------------------------------------------------------ Fuentes del usuario (RF-047)

    /** Familias de la carpeta fuentes/ que no están ya en el menú Fuente. */
    private var ownFonts by mutableStateOf<List<String>>(emptyList())

    /** Las fuentes que se ofrecen: las de Word con equivalente libre y, detrás, las del usuario. */
    private val fontNames: List<String> get() = Menus.FONT_MENU + ownFonts

    /** Al abrir la ventana, en segundo plano: qué fuentes hay en la carpeta fuentes/. */
    suspend fun loadFonts() {
        val from = storage
        val problems = DocumentFonts.refresh(from)
        ownFonts = DocumentFonts.catalog(from).userFamilies.filter { own -> Menus.FONT_MENU.none { it.equals(own, ignoreCase = true) } }
        if (problems.isNotEmpty()) show("No se pueden usar estas fuentes: ${problems.joinToString("; ")}", true)
    }

    // ------------------------------------------------------------ Revisor ortográfico y gramatical (RF-034)

    /** Palabras y fallos omitidos en esta sesión ("Omitir"), en todas las pestañas. */
    private val ignoredProof = androidx.compose.runtime.mutableStateListOf<String>()

    val proofreader = com.procesadortexto.shared.editing.Proofreader(accepted = { config.userWords + ignoredProof }, personal = { config.userWords })

    /** Diccionario de ortografía; null = sin ortografía (solo gramática). */
    var spellingDictionary: com.procesadortexto.shared.editing.WordChecker?
        get() = proofreader.words
        set(v) {
            proofreader.words = v
            proofCache.clear()
            proofVersion++
        }

    /** Idioma del diccionario cargado (o cargándose). */
    private var loadedProofLanguage: String? = null

    /** Carga el diccionario del idioma de revisión en segundo plano (la primera ventana tarda un momento). */
    fun loadSpellingDictionary() {
        val code = ui.proofLanguage
        if (loadedProofLanguage == code) return
        loadedProofLanguage = code
        proofreader.grammarRules = com.procesadortexto.shared.editing.ProofLanguages.hasGrammar(code)
        val from = storage
        scope.launch {
            runCatching { SpellingDictionary.load(code, from) }
                .onSuccess { if (loadedProofLanguage == code) spellingDictionary = it }
                .onFailure {
                    if (loadedProofLanguage == code) spellingDictionary = null
                    show("No se ha podido cargar el diccionario de ${com.procesadortexto.shared.editing.ProofLanguages.name(code)}: ${it.message}", true)
                }
        }
    }

    /** Vista > Revisión > Idioma: cuadro abierto. */
    var proofLanguageDialog by mutableStateOf(false)

    /** Vista > Revisión > Diccionario personal: cuadro abierto. */
    var personalDictionaryDialog by mutableStateOf(false)

    /** Idiomas instalados (el español y los de la carpeta diccionarios/). */
    fun proofLanguages(): List<String> =
        com.procesadortexto.shared.editing.ProofLanguages.installed(runCatching { storage.list(com.procesadortexto.shared.editing.ProofLanguages.DIR) }.getOrDefault(emptyList()))

    fun setProofLanguage(code: String) {
        if (code == ui.proofLanguage) return
        saveUi(ui.copy(proofLanguage = code))
        loadSpellingDictionary()
    }

    /** Descarga un diccionario del repositorio de LibreOffice a diccionarios/ y lo pone como idioma. */
    fun downloadProofLanguage(d: com.procesadortexto.shared.editing.ProofLanguages.Downloadable) {
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.Default) {
                runCatching {
                    val (affUrl, dicUrl) = com.procesadortexto.shared.editing.ProofLanguages.urls(d)
                    val aff = com.procesadortexto.shared.net.httpCall("GET", affUrl)
                    val dic = com.procesadortexto.shared.net.httpCall("GET", dicUrl)
                    if (!aff.ok || !dic.ok) error("el servidor ha respondido ${if (aff.ok) dic.code else aff.code}")
                    storeProofLanguage(d.code, aff.body, dic.body)
                }
            }
            busy = false
            r.fold(
                onSuccess = { setProofLanguage(d.code); show("${d.name}: diccionario descargado.") },
                onFailure = { show("No se ha podido descargar el diccionario de ${d.name}: ${it.message}. Comprueba la conexión.", true) },
            )
        }
    }

    /** Añade un idioma desde una extensión de LibreOffice (.oxt) o un .zip con su .aff y su .dic. */
    fun importProofLanguage() {
        files.pickFile(listOf("application/vnd.openofficeorg.extension", "application/zip", "application/octet-stream")) { picked ->
            picked ?: return@pickFile
            scope.launch {
                val r = withContext(Dispatchers.Default) {
                    runCatching {
                        val (base, aff, dic) = com.procesadortexto.shared.editing.ProofLanguages.fromArchive(picked.read())
                            ?: error("no tiene un .aff y un .dic")
                        val code = Regex("[a-z]{2,3}(_[A-Z]{2})?").find(base)?.value ?: base
                        storeProofLanguage(code, aff, dic)
                        code
                    }
                }
                r.fold(
                    onSuccess = { setProofLanguage(it); show("Idioma añadido: ${com.procesadortexto.shared.editing.ProofLanguages.name(it)}.") },
                    onFailure = { show("No se ha podido añadir ${picked.name}: ${it.message}", true) },
                )
            }
        }
    }

    private fun storeProofLanguage(code: String, aff: ByteArray, dic: ByteArray) {
        val dir = com.procesadortexto.shared.editing.ProofLanguages.DIR
        storage.writeBytes("$dir/$code.aff", aff)
        storage.writeBytes("$dir/$code.dic", dic)
    }

    /** Palabras del diccionario personal (diccionario.json). */
    fun personalWords(): List<String> = config.userWords.sorted()

    /** Quita [word] del diccionario personal. */
    fun removeFromDictionary(word: String) = writeUserWords(config.userWords - word)

    private val proofCache = HashMap<String, List<com.procesadortexto.shared.editing.ProofIssue>>()
    private var proofCacheKey: Any? = null
    var proofVersion by mutableIntStateOf(0)

    /** Fallos de todos los párrafos del documento activo: (párrafo, fallo). */
    fun proofIssues(skipTyping: Boolean = true): List<Pair<Int, com.procesadortexto.shared.editing.ProofIssue>> {
        val e = editor ?: return emptyList()
        @Suppress("UNUSED_VARIABLE") val v = version + proofVersion
        if (e.story != null || (!ui.spellCheck && !ui.grammarCheck)) return emptyList()
        // El idioma se ha cambiado en otra ventana: se carga el suyo.
        if (loadedProofLanguage != null && loadedProofLanguage != ui.proofLanguage) loadSpellingDictionary()
        val key = Triple(config.userWords, ignoredProof.toList(), proofreader.words)
        if (key != proofCacheKey) {
            proofCache.clear()
            proofCacheKey = key
        }
        // La barra de estado y los subrayados lo piden en la misma pasada: se calcula una vez.
        val memo = listOf(e, e.revision, proofVersion, key, e.selection, skipTyping, contextMenuAt != null, ui.spellCheck, ui.grammarCheck)
        if (memo == proofMemoKey) return proofMemo
        proofMemoKey = memo
        // Solo se guardan los textos que siguen en el documento: con miles de párrafos, vaciarla
        // entera obligaba a revisarlo todo otra vez en cada tecla (RNF-001).
        val kept = HashMap<String, List<com.procesadortexto.shared.editing.ProofIssue>>()
        val caret = e.selection.focus
        val out = ArrayList<Pair<Int, com.procesadortexto.shared.editing.ProofIssue>>()
        for (i in e.paragraphs.indices) {
            val text = runCatching { e.source(i).text }.getOrNull() ?: continue
            val issues = kept[text] ?: (proofCache[text] ?: proofreader.check(text)).also { kept[text] = it }
            for (x in issues) {
                if (x.spelling && !ui.spellCheck) continue
                if (!x.spelling && !ui.grammarCheck) continue
                if (!x.spelling && proofKey(x) in ignoredProof) continue
                // La palabra que se está escribiendo no se marca hasta terminarla (como Word).
                if (skipTyping && contextMenuAt == null && x.spelling && i == caret.paragraph && caret.offset == x.end && e.selection.isCollapsed) continue
                out += i to x
            }
        }
        proofCache.clear()
        proofCache.putAll(kept)
        proofMemo = out
        return out
    }

    private var proofMemoKey: Any? = null
    private var proofMemo: List<Pair<Int, com.procesadortexto.shared.editing.ProofIssue>> = emptyList()

    fun proofMarks(): List<Pair<Selection, Boolean>> =
        proofIssues().map { (p, x) -> Selection(DocPos(p, x.start), DocPos(p, x.end)) to x.spelling }

    /** Fallo bajo el cursor (o la posición del clic derecho), si hay. */
    fun proofIssueAtCursor(): Pair<Int, com.procesadortexto.shared.editing.ProofIssue>? {
        val e = editor ?: return null
        val f = e.selection.focus
        return proofIssues(skipTyping = false).firstOrNull { (p, x) -> p == f.paragraph && f.offset >= x.start && f.offset <= x.end }
    }

    /** Selecciona el siguiente fallo tras el cursor (dando la vuelta al documento). */
    fun nextProofIssue() {
        val e = editor ?: return
        val all = proofIssues(skipTyping = false)
        if (all.isEmpty()) return
        val f = e.selection.end
        val next = all.firstOrNull { (p, x) -> DocPos(p, x.start) > f } ?: all.first()
        e.select(Selection(DocPos(next.first, next.second.start), DocPos(next.first, next.second.end)))
        changed()
    }

    private fun proofKey(x: com.procesadortexto.shared.editing.ProofIssue) = "${x.message}|${x.word}"

    fun applyProofFix(paragraph: Int, fix: com.procesadortexto.shared.editing.ProofFix) {
        contextMenuAt = null
        val e = editor ?: return
        if (e.replaceText(paragraph, fix.start, fix.end, fix.text)) changed()
    }

    /** Omitir: no se vuelve a marcar en esta sesión (en ningún documento). */
    fun ignoreProof(x: com.procesadortexto.shared.editing.ProofIssue) {
        contextMenuAt = null
        ignoredProof += if (x.spelling) x.word else proofKey(x)
        proofVersion++
    }

    /** Agregar al diccionario (diccionario.json en la carpeta de configuración), en todas las ventanas. */
    fun addToDictionary(word: String) {
        contextMenuAt = null
        writeUserWords(config.userWords + word.trim())
    }

    private fun writeUserWords(set: Set<String>) {
        val words = set.filter { it.isNotBlank() }.sorted()
        runCatching { storage.write(AppConfig.DICCIONARIO, Json.write(linkedMapOf("palabras" to words))) }
            .onFailure { return show("No se ha podido guardar ${AppConfig.DICCIONARIO}: ${it.message}", true) }
        loadConfig()
        InstanceRegistry.configChanged(this)
        proofVersion++
    }

    // ------------------------------------------------------------ Iconos y atajos de cada herramienta (RF-061)

    /** Herramienta cuyo icono se está eligiendo (cuadro Cambiar icono) o null. */
    var iconPickerFor by mutableStateOf<String?>(null)

    /** Herramienta cuyo atajo se está cambiando (cuadro Cambiar atajo) o null. */
    var shortcutDialogFor by mutableStateOf<String?>(null)

    private val defaultShortcuts by lazy { ShortcutConfig.parse(Json.parse(com.procesadortexto.shared.config.Defaults.ATAJOS)) }

    override fun iconIsCustom(command: String): Boolean = CommandIcons.isCustom(command, config.ribbon.icons, config.iconFiles.keys)

    override fun shortcutIsDefault(command: String): Boolean =
        config.shortcuts.bindings[command].orEmpty() == defaultShortcuts.bindings[command].orEmpty()

    override fun customize(command: String, action: ButtonAction) {
        when (action) {
            ButtonAction.CHANGE_ICON -> iconPickerFor = command
            ButtonAction.RESTORE_ICON -> restoreCommandIcon(command)
            ButtonAction.CHANGE_SHORTCUT -> shortcutDialogFor = command
            ButtonAction.REMOVE_SHORTCUT -> setShortcuts(command, emptyList())
            ButtonAction.RESTORE_SHORTCUT -> restoreShortcut(command)
        }
    }

    /** Cambia un archivo de configuración con [change] sobre su texto y lo aplica en todas las ventanas. */
    private fun editConfigText(name: String, change: (String) -> String): Boolean {
        val text = runCatching { storage.read(name) }.getOrNull() ?: AppConfig.FILES.first { it.first == name }.third
        return try {
            storage.write(name, change(text))
            loadConfig()
            InstanceRegistry.configChanged(this)
            true
        } catch (e: Exception) {
            show("No se ha podido cambiar $name: ${e.message}", true)
            false
        }
    }

    // ------------------------------------------------------------ Personalizar la cinta (RF-061)

    /** Cambia la cinta con [change], lo escribe en cinta.json y lo aplica en todas las ventanas. */
    fun editRibbon(change: (RibbonConfig) -> RibbonConfig) {
        val old = config.ribbon
        val new = change(old)
        if (new !== old) editConfigText(AppConfig.CINTA) { RibbonEdit.write(it, new) }
    }

    /** Vuelve a poner de fábrica la barra rápida ([quick]) o las pestañas con sus grupos; lo demás y los iconos elegidos se conservan. */
    fun restoreRibbon(quick: Boolean) {
        val now = config.ribbon
        val factory = RibbonEdit.factory().let { RibbonConfig(if (quick) it.quickAccess else now.quickAccess, if (quick) now.tabs else it.tabs, it.version, now.icons) }
        editConfigText(AppConfig.CINTA) { text ->
            // Un archivo estropeado a mano no se puede cambiar por partes: se escribe el de fábrica entero.
            val whole = runCatching { RibbonConfig.parse(Json.parse(text)) }.isFailure
            RibbonEdit.write(if (whole) com.procesadortexto.shared.config.Defaults.CINTA else text, factory)
        }
    }

    override fun inQuickAccess(command: String): Boolean = command in config.ribbon.quickAccess

    override fun canMoveButton(place: ButtonPlace, forward: Boolean): Boolean = RibbonEdit.canShift(config.ribbon, place, forward)

    override fun moveButton(place: ButtonPlace, forward: Boolean) = editRibbon { RibbonEdit.shift(it, place, forward) }

    override fun removeButton(place: ButtonPlace) = editRibbon { RibbonEdit.remove(it, place) }

    override fun toggleQuickAccess(command: String) = editRibbon { RibbonEdit.toggleQuick(it, command) }

    /** Opciones se ha abierto para personalizar una barra: esa parte de su página queda a la vista. */
    var optionsAtCustomize = false

    override fun openRibbonOptions(quick: Boolean) {
        optionsTab = if (quick) OptionsTab.TOP else OptionsTab.TOOLS
        optionsAtCustomize = true
        optionsOpen = true
    }

    /** Pone el icono [source] a [command] en la sección "iconos" de cinta.json (RF-061). */
    fun setCommandIcon(command: String, source: IconSource) {
        iconPickerFor = null
        val value = CommandIcons.encode(source)
        // Un archivo iconos/<comando>.* propio se quita, para que mande lo elegido.
        if (source !is IconSource.File) deleteCommandIconFiles(command)
        editConfigText(AppConfig.CINTA) { JsonText.setMember(it, listOf("iconos", command), value) }
    }

    /** Copia una imagen del dispositivo a iconos/<comando>.<ext> y la pone como icono (RF-061). */
    fun importCommandIcon(command: String) {
        files.pickImage { f ->
            if (f == null) return@pickImage
            val ext = f.name.substringAfterLast('.', "").lowercase().let { if (it == "jpeg") "jpg" else it }
            if (ext !in com.procesadortexto.shared.config.IconFiles.EXTENSIONS) {
                show("El icono debe ser una imagen SVG, PNG o JPG.", true)
                return@pickImage
            }
            val bytes = runCatching { f.read() }.getOrElse { show("No se ha podido leer ${f.name}: ${it.message}", true); return@pickImage }
            if (ext == "svg" && runCatching { SvgReader.read(bytes) }.isFailure) {
                show("No se puede leer ${f.name} como SVG.", true)
                return@pickImage
            }
            deleteCommandIconFiles(command)
            val name = "$command.$ext"
            runCatching { storage.writeBytes("${AppConfig.ICONOS}/$name", bytes) }.onFailure {
                show("No se ha podido copiar el icono a la carpeta de configuración: ${it.message}", true)
                return@pickImage
            }
            setCommandIcon(command, IconSource.File(name))
        }
    }

    private fun deleteCommandIconFiles(command: String) {
        for (f in config.iconFiles.keys) {
            if (f.substringBeforeLast('.').equals(command, ignoreCase = true)) runCatching { storage.delete("${AppConfig.ICONOS}/$f") }
        }
    }

    fun restoreCommandIcon(command: String) {
        iconPickerFor = null
        deleteCommandIconFiles(command)
        editConfigText(AppConfig.CINTA) { JsonText.setMember(it, listOf("iconos", command), null) }
    }

    /** Combinación de teclas de [event] tal como se escribe en atajos.json, o null si no sirve de atajo. */
    fun chordOf(event: KeyEvent): KeyChord? {
        val key = chordKey(event.key) ?: return null
        val altGr = event.isAltGr()
        val alt = event.isAltPressed && !altGr
        val ctrl = event.isCtrlPressed || event.isMetaPressed
        // Como en onShortcut: hace falta Ctrl o Alt, salvo las teclas F.
        if (!ctrl && !alt && !key.startsWith("F")) return null
        return KeyChord(ctrl, event.isShiftPressed, alt, key)
    }

    /** Herramienta que ya usa [chord], si no es [command]. */
    fun shortcutOwner(chord: KeyChord, command: String): String? = config.shortcuts.commandFor(chord)?.takeIf { it != command }

    /** Nombre de la tecla [key] en los atajos ("K", "F5", "Intro"…), o null si no sirve. */
    fun keyName(key: Key): String? = chordKey(key)

    /**
     * Asigna [chord] a [command] (sustituye su atajo) y se lo quita a la herramienta que lo tuviera
     * (Eliminar); con [swap] (Sustituir), esa herramienta pasa a usar el atajo que tenía [command].
     */
    fun assignShortcut(command: String, chord: KeyChord, swap: Boolean = false) {
        shortcutDialogFor = null
        val other = shortcutOwner(chord, command)
        val mine = config.shortcuts.bindings[command].orEmpty().filter { it != chord }
        editConfigText(AppConfig.ATAJOS) { t ->
            var text = t
            if (other != null) {
                val rest = config.shortcuts.bindings[other].orEmpty().filter { it != chord }
                val given = if (swap) (mine.take(1) + rest).distinct() else rest
                text = JsonText.setMember(text, listOf("atajos", other), given.map { it.toString() })
            }
            JsonText.setMember(text, listOf("atajos", command), listOf(chord.toString()))
        }
        val name = CommandCatalog.info(command)?.label ?: command
        val otherName = other?.let { CommandCatalog.info(it)?.label ?: it }
        show(
            "$chord: $name" + when {
                other == null -> ""
                swap && mine.isNotEmpty() -> "; ${mine.first()}: $otherName"
                else -> "; se le ha quitado a $otherName"
            } + ".",
        )
    }

    private fun setShortcuts(command: String, chords: List<KeyChord>) {
        editConfigText(AppConfig.ATAJOS) { JsonText.setMember(it, listOf("atajos", command), chords.map { c -> c.toString() }) }
    }

    /** Vuelve a poner el atajo de fábrica de [command], quitándoselo a quien lo use ahora. */
    fun restoreShortcut(command: String) {
        val chords = defaultShortcuts.bindings[command].orEmpty()
        editConfigText(AppConfig.ATAJOS) { t ->
            var text = t
            for (c in chords) {
                val other = shortcutOwner(c, command) ?: continue
                text = JsonText.setMember(text, listOf("atajos", other), config.shortcuts.bindings[other].orEmpty().filter { it != c }.map { it.toString() })
            }
            JsonText.setMember(text, listOf("atajos", command), chords.map { it.toString() })
        }
    }

    /** Vuelve a poner todos los atajos de fábrica (RF-065). */
    fun restoreAllShortcuts() {
        saveConfigFile(AppConfig.ATAJOS, com.procesadortexto.shared.config.Defaults.ATAJOS)?.let { show(it, true) }
    }

    /** Las herramientas que se pueden poner en la cinta y a las que se puede dar un atajo, por orden alfabético. */
    fun customizableCommands(): List<com.procesadortexto.shared.commands.CommandInfo> =
        CommandCatalog.all.filter { it.id !in CommandCatalog.RETIRED && it.id in handlers }.distinctBy { it.id }.sortedBy { plain(it.label) }

    fun reloadConfig() {
        loadConfig()
        InstanceRegistry.configChanged(this)
        show(if (config.errors.isEmpty()) "Configuración recargada desde ${config.location}." else "Configuración recargada con ${config.errors.size} error(es).", config.errors.isNotEmpty())
    }

    /** Guarda interfaz.json con los valores de Opciones (RF-046) y vuelve a cargar. */
    fun saveUi(newUi: UiConfig) {
        runCatching { storage.write(AppConfig.INTERFAZ, newUi.toJson()) }.onFailure {
            show("No se ha podido guardar interfaz.json: ${it.message}", true)
        }
        loadConfig()
        InstanceRegistry.configChanged(this)
    }

    /**
     * Hay ([present]) o no ratón o teclado; null, no se sabe. Al arrancar y cada vez que se conecta el
     * primero o se quita el último, el modo táctil se quita o se pone solo (RF-048, Ocram 2026-12-27);
     * entre medias manda lo que se elija a mano. Una segunda ventana no cambia el modo de la primera.
     */
    fun inputDevices(present: Boolean?) {
        if (present == null) return
        val changed = lastInputDevices != present
        if (!changed && InstanceRegistry.others(this).isNotEmpty()) return
        lastInputDevices = present
        // Un interfaz.json con un error escrito a mano no se pisa sin que nadie lo pida.
        if (!config.ui.autoTouchMode || config.ui.touchMode == !present || config.errors.any { it.startsWith(AppConfig.INTERFAZ) }) return
        saveUi(config.ui.copy(touchMode = !present))
    }

    /** Vista previa de Opciones, también en las demás ventanas (RF-051). */
    fun previewUi(new: UiConfig?) {
        uiPreview = new
        InstanceRegistry.preview(this, new)
    }

    /** Vista previa de los temas en todas las ventanas (RF-064); null vuelve a los guardados. */
    fun previewThemes(new: ThemesConfig?) {
        themesPreview = new
        InstanceRegistry.previewThemes(this, new)
    }

    /** Escribe temas.json (RF-064) y lo aplica en todas las ventanas. */
    fun saveThemes(new: ThemesConfig) {
        // Un archivo con un error al escribirlo a mano no se ha podido leer: guardarlo borraría los temas que tiene.
        val broken = runCatching { storage.read(AppConfig.TEMAS)?.let { ThemesConfig.parse(Json.parse(it)) } }.exceptionOrNull()
        if (broken != null) return show("No se han guardado los temas: temas.json tiene un error (${broken.message}). Corrígelo en Archivos de configuración.", true)
        runCatching { storage.write(AppConfig.TEMAS, new.toJson()) }.onFailure { show("No se ha podido guardar temas.json: ${it.message}", true) }
        loadConfig()
        InstanceRegistry.configChanged(this)
    }

    /** Otra ventana ha elegido otra carpeta de configuración (RF-051). */
    internal fun adoptStorage(s: ConfigStorage) {
        storage = s
        loadConfig()
    }

    /** Cambia la distribución activa en teclado.json (RF-024) conservando el resto del archivo. */
    fun setKeyboardLayout(id: String) {
        val text = storage.read(AppConfig.TECLADO) ?: return
        try {
            @Suppress("UNCHECKED_CAST")
            val json = Json.parse(text) as MutableMap<String, Any?>
            json["distribucionActiva"] = id
            storage.write(AppConfig.TECLADO, Json.write(json))
            InstanceRegistry.configChanged(this)
        } catch (e: Exception) {
            show("No se ha podido cambiar teclado.json: ${e.message}", true)
        }
        loadConfig()
    }

    fun changeConfigFolder() {
        files.pickConfigFolder { picked ->
            if (picked != null) {
                storage = picked
                loadConfig()
                InstanceRegistry.storageChanged(this, picked)
                show("Configuración en ${picked.location}.")
                scope.launch { loadFonts() }
            }
        }
    }

    val configLocation: String get() = storage.location

    // ------------------------------------------------------------ Archivos

    private fun guardUnsaved(then: () -> Unit) {
        if (doc?.editor?.modified == true) confirmDiscard = then else then()
    }

    /**
     * Abre un documento. Una plantilla (.dotx), o cualquier archivo con [asTemplate] (Nuevo desde
     * plantilla), se abre como documento nuevo sin título con su contenido y sus estilos, como en
     * Word (RF-041): Guardar pide dónde y no toca la plantilla.
     */
    fun open(picked: PickedFile, @Suppress("UNUSED_PARAMETER") ask: Boolean = true, asTemplate: Boolean = false) {
        // Ya abierto (en esta ventana u otra): se trae al frente, sin una segunda copia (RF-044, RF-051).
        // Una plantilla no: abrirla crea siempre un documento nuevo (RF-041).
        val template = asTemplate || picked.name.lowercase().let { it.endsWith(".dotx") || it.endsWith(".dotm") }
        if (!template && picked.location != null && activateOpen(picked.location)) return
        busy = true
        show("Abriendo ${picked.name}…")
        scope.launch {
            try {
                val fonts = DocumentFonts.catalog(storage)
                val result = withContext(Dispatchers.Default) {
                    val bytes = picked.read()
                    val document = DocxDocument.open(bytes)
                    val editor = DocxEditor(document, fonts).also { it.stylesConfig = config.styles }
                    if (asTemplate || document.isTemplate) {
                        editor.setTemplate(false)
                        OpenDocument(untitledName(), null, editor, null, document.inventory.warnings + editor.model.notices)
                    } else {
                        OpenDocument(picked.name, bytes, editor, picked.write, document.inventory.warnings + editor.model.notices, picked.location, picked.place)
                    }
                }
                setDocument(result)
                if (result.writer != null) picked.location?.let { documents.addRecent(com.procesadortexto.shared.storage.RecentDocument(picked.name, it, picked.place, com.procesadortexto.shared.nowMillis())) }
                // Su historial sigue vivo mientras se abra (se borra a los 90 días sin abrirlo, RF-032).
                picked.location?.let { loc -> runCatching { documents.touchHistory(loc, com.procesadortexto.shared.nowMillis()) } }
                recentsVersion++
                show(if (result.editor.readOnly) "Este documento no se puede editar todavía: solo se muestra." else null, result.editor.readOnly)
            } catch (e: DocxException) {
                show(e.message ?: "No se ha podido abrir el archivo.", true)
            } catch (e: Exception) {
                show("No se ha podido abrir el archivo: ${e.message}", true)
            } finally {
                busy = false
            }
        }
    }

    /**
     * Pone [d] en una pestaña y lo activa (RF-044): en una nueva, salvo que el activo sea un
     * documento nuevo sin tocar (o [replace]), que se sustituye, como Word.
     */
    private suspend fun setDocument(d: OpenDocument, replace: Boolean = false) {
        val current = doc
        val at = current?.let { docs.indexOf(it) } ?: -1
        // Con la vista doble, se abre en la vista activa.
        d.side = current?.side ?: 0
        if (at >= 0 && (replace || current!!.pristine)) {
            documents.clearAutosave(current!!.slot)
            docs[at] = d
        } else {
            docs += d
        }
        InstanceRegistry.changed()
        activate(d)
    }

    /** Pasa a la pestaña [d] (RF-044), guardando dónde estaba la vista de la anterior. */
    private fun activate(d: OpenDocument) {
        val previous = doc
        if (previous === d) {
            changed()
            return
        }
        if (equationEdit != null) cancelEquation()
        contextMenuAt = null
        viewTarget = null
        if (cropMode) endCrop()
        brushArmed = false
        styleBrushArmed = false
        paragraphDialog = null
        composer.reset()
        desiredX = null
        // Con la vista doble puesta, cada pestaña se enseña en su vista (Ocram, 2026-12-23).
        val split = splitDocs
        if (split != null) splitDocs = split.withShown(d)
        lastActive = previous
        doc = d
        // Se queda como estaba al salir de esta pestaña, sin ir a buscar el cursor.
        keepView = true
        if (split == null && d.listState.firstVisibleItemIndex == 0 && d.listState.firstVisibleItemScrollOffset == 0) fitWidthPending = true
        focusRequests++
        changed()
    }

    /** Cambia a la pestaña [index] (RF-044). */
    fun switchTo(index: Int) {
        docs.getOrNull(index)?.let(::activate)
    }

    /** Ctrl+Tab: la pestaña siguiente (o la anterior con [back]), en círculo (RF-044). */
    fun nextDocument(back: Boolean = false) {
        if (docs.size < 2) return
        // Con la vista doble, primero las pestañas de la izquierda y luego las de la derecha.
        val order = docs.sortedBy { it.side }
        val i = order.indexOf(doc).coerceAtLeast(0)
        activate(order[(i + (if (back) -1 else 1) + order.size) % order.size])
    }

    /**
     * Cierra la pestaña [d] (RF-044): si tiene cambios, pregunta antes.
     */
    fun closeDocument(d: OpenDocument? = doc, ask: Boolean = true) {
        d ?: return
        if (ask && d.editor.modified) {
            activate(d)
            confirmDiscard = { closeDocument(d, ask = false) }
            return
        }
        val i = docs.indexOf(d)
        if (i < 0) return
        documents.clearAutosave(d.slot)
        if (docs.size == 1) {
            // La última: la ventana se queda sin documento, como al arrancar.
            docs.removeAt(0)
            doc = null
            show(null)
            InstanceRegistry.changed()
            changed()
            return
        }
        removeTab(d)
        InstanceRegistry.changed()
        changed()
    }

    // ------------------------------------------------------------ Ventana nueva y vista doble (RF-051, RF-044)

    /** La pestaña que estaba activa antes de la de ahora. */
    private var lastActive: OpenDocument? = null

    /** El documento que se ve en cada vista (izquierda y derecha) de la vista doble, o null. */
    private var splitDocs by mutableStateOf<Pair<OpenDocument, OpenDocument>?>(null)

    /** Vista doble (Ocram, 2026-12-23): los dos documentos que se ven a la vez; null si solo se ve uno. */
    val split: Pair<OpenDocument, OpenDocument>? get() = splitDocs?.takeIf { !viewing }

    /** Parte de la ventana que ocupa la vista de la izquierda. */
    var splitFraction by mutableFloatStateOf(0.5f)

    /** Al cambiar el sitio de los documentos, se ajustan otra vez al ancho. */
    var refitOnResize = false

    /** Pestañas de una vista de la vista doble: 0, izquierda; 1, derecha. */
    fun tabsOf(side: Int): List<OpenDocument> = docs.filter { it.side == side }

    private fun Pair<OpenDocument, OpenDocument>.withShown(d: OpenDocument) = if (d.side == 0) d to second else first to d

    /** La pestaña que queda a la vista al quitar [d] de su barra: la que se veía antes o la de al lado. */
    private fun neighbour(d: OpenDocument): OpenDocument? {
        val bar = tabsOf(d.side)
        val rest = bar.filter { it !== d }
        return lastActive?.takeIf { splitDocs != null && it in rest } ?: rest.getOrNull(minOf(bar.indexOf(d), rest.size - 1))
    }

    /**
     * Vista doble (Ocram, 2026-12-23): [d] pasa a la vista de la derecha y las demás pestañas se
     * quedan en la de la izquierda. Con la vista doble ya puesta, [d] pasa a la otra vista.
     */
    fun addToSplit(d: OpenDocument) {
        if (splitDocs != null) return moveToOtherView(d)
        val left = neighbourForSplit(d) ?: return
        for (o in docs) o.side = if (o === d) 1 else 0
        splitDocs = left to d
        splitFraction = 0.5f
        refitOnResize = true
        focusRequests++
        changed()
    }

    /** El documento que acompaña a [d] al empezar la vista doble: el activo o, si es él, el que se veía antes. */
    private fun neighbourForSplit(d: OpenDocument): OpenDocument? =
        doc?.takeIf { it !== d } ?: lastActive?.takeIf { it !== d && it in docs } ?: docs.firstOrNull { it !== d }

    /** Pasa la pestaña [d] a la otra vista y la activa; si su vista se queda sin pestañas, se acaba la vista doble. */
    fun moveToOtherView(d: OpenDocument) {
        val pair = splitDocs ?: return
        val next = neighbour(d)
        if (next == null) {
            activate(d)
            closeSplit()
            return
        }
        val left = if (pair.first === d || pair.second === d) pair.withShown(next) else pair
        d.side = 1 - d.side
        splitDocs = left.withShown(d)
        activate(d)
        focusRequests++
        changed()
    }

    /** Vuelve a verse solo el documento activo, con todas las pestañas en una barra. */
    fun closeSplit() {
        if (splitDocs == null) return
        endSplit()
        focusRequests++
        changed()
    }

    private fun endSplit() {
        splitDocs = null
        for (o in docs) o.side = 0
        refitOnResize = true
    }

    /** Ajusta otra vez las páginas al ancho del documento activo. */
    fun refit() {
        if (viewportWidth > 100f) zoom = minOf(1.5f, fitWidthZoom(editor?.pages?.firstOrNull(), viewportWidth))
    }

    /**
     * [d] se cierra o se va a otra ventana: sale de su barra de pestañas y queda a la vista la de
     * al lado. Si era la última de su vista, se acaba la vista doble; si era la única, la ventana
     * se queda sin documento, como al arrancar.
     */
    private fun removeTab(d: OpenDocument) {
        val wasActive = doc === d
        val pair = splitDocs
        val next = neighbour(d) ?: pair?.let { if (d.side == 0) it.second else it.first }
        if (lastActive === d) lastActive = null
        if (pair != null && next != null) {
            if (next.side != d.side) endSplit()
            else if (pair.first === d || pair.second === d) splitDocs = pair.withShown(next)
        }
        docs.remove(d)
        d.side = 0
        if (wasActive) {
            doc = null
            next?.let(::activate)
        }
    }

    /** Pulsar en el documento de la vista doble que no está activo: pasa a estarlo y recibe la pulsación. */
    fun pointerOnOther(d: OpenDocument, p: PagePointer) {
        if (p.kind == PagePointer.Kind.HOVER || p.kind == PagePointer.Kind.DRAG || p.kind == PagePointer.Kind.RELEASE) return
        activate(d)
        onPointer(p)
        // Lo que siga del gesto lo recibe ya la otra vista: aquí termina.
        if (p.kind == PagePointer.Kind.PRESS || p.kind == PagePointer.Kind.LONG_PRESS) {
            onPointer(PagePointer(p.page, p.x, p.y, PagePointer.Kind.RELEASE, p.clicks, p.shift, p.ctrl, p.gapPt, p.viewX, p.viewY, p.touch))
        }
    }

    fun canMoveToNewWindow(): Boolean = InstanceRegistry.openWindow != null && docs.size > 1

    /**
     * Abrir la pestaña [d] en una ventana nueva (RF-051): se lleva el documento tal como está, con
     * sus cambios sin guardar y su Deshacer, y desaparece de esta ventana.
     */
    fun moveToNewWindow(d: OpenDocument) {
        val open = InstanceRegistry.openWindow ?: return show("Esta plataforma no puede abrir otra ventana.", true)
        if (busy || docs.size < 2) return
        val i = docs.indexOf(d)
        if (i < 0) return
        prepareToLeave(d)
        removeTab(d)
        d.detachView()
        val ticket = InstanceRegistry.hand(d)
        if (runCatching { open(null, ticket) }.isFailure) {
            InstanceRegistry.take(ticket)?.let { back ->
                docs.add(i.coerceAtMost(docs.size), back)
                activate(back)
            }
            show("No se ha podido abrir la ventana nueva.", true)
            return
        }
        InstanceRegistry.changed()
        changed()
    }

    /** Antes de llevarse [d] a otra ventana: lo que esté a medias se termina y queda copia de recuperación (RF-004). */
    private fun prepareToLeave(d: OpenDocument) {
        if (d === doc) {
            if (equationEdit != null) cancelEquation()
            if (cropMode) endCrop()
        }
        autosave()
    }

    /** Las otras ventanas abiertas, a las que se puede pasar un documento, con su nombre (RF-051). */
    val otherWindows: List<Pair<String, AppState>>
        get() = InstanceRegistry.others(this).map { w ->
            val more = w.docs.size - 1
            (w.doc?.name ?: "Ventana sin documentos") + (if (more > 0) " y $more más" else "") to w
        }

    /**
     * Pasa la pestaña [d] a la ventana [target], ya abierta, y trae esa ventana al frente (Ocram,
     * 2026-12-23): con sus cambios sin guardar y su Deshacer. Si era el único documento de esta
     * ventana, la ventana se cierra.
     */
    fun moveToWindow(d: OpenDocument, target: AppState) {
        if (busy || target === this || d !in docs) return
        if (target.busy) return show("La otra ventana está ocupada. Inténtalo otra vez.", true)
        prepareToLeave(d)
        removeTab(d)
        d.detachView()
        target.receive(d)
        InstanceRegistry.changed()
        changed()
        InstanceRegistry.moved(from = this, to = target)
    }

    /** Ventana recién abierta para el documento que otra le pasa ([moveToNewWindow]). */
    fun adopt(ticket: Int) {
        InstanceRegistry.take(ticket)?.let(::receive)
    }

    /** Un documento que llega de otra ventana, como pestaña nueva y activa. */
    private fun receive(d: OpenDocument) {
        // Guardar pide permisos desde la ventana que tiene el documento, no desde la que se quedó atrás.
        val location = d.location
        if (d.writer != null && location != null) runCatching { files.reopen(location) }.getOrNull()?.write?.let { d.writer = it }
        val current = doc
        d.side = current?.side ?: 0
        val at = current?.takeIf { it.pristine }?.let { docs.indexOf(it) } ?: -1
        if (at >= 0) {
            documents.clearAutosave(current!!.slot)
            docs[at] = d
        } else {
            docs += d
        }
        activate(d)
        fitWidthPending = true
        keepView = true
        focusRequests++
        changed()
    }

    /** Documentos con cambios sin guardar (para salir de la app, RF-044). */
    val modifiedDocs: List<OpenDocument> get() = docs.filter { it.editor.modified }

    /** Guarda uno a uno todos los documentos con cambios y después hace [then] (Guardar y salir). */
    fun saveAll(then: () -> Unit) {
        val next = modifiedDocs.firstOrNull() ?: return then()
        activate(next)
        save { if (!next.editor.modified) saveAll(then) }
    }

    /** Si el documento de [location] ya está abierto, en esta ventana o en otra, lo activa y la trae al frente. */
    private fun activateOpen(location: String): Boolean {
        docs.firstOrNull { it.location == location }?.let {
            activate(it)
            show("${it.name} ya estaba abierto.")
            return true
        }
        return InstanceRegistry.bringToFront(location, except = this)
    }

    /** Lo pide otra ventana: este documento ya está abierto aquí (RF-051). */
    internal fun showOpen(location: String): Boolean {
        val d = docs.firstOrNull { it.location == location } ?: return false
        activate(d)
        show("${d.name} ya estaba abierto en esta ventana.")
        return true
    }

    /** Documento nuevo en blanco (RF-001). */
    fun newDocument(@Suppress("UNUSED_PARAMETER") ask: Boolean = true) {
        scope.launch {
            val fonts = DocumentFonts.catalog(storage)
            val editor = DocxEditor(DocxDocument.open(BlankDocument.create(config.styles)), fonts).also { it.stylesConfig = config.styles }
            setDocument(OpenDocument(untitledName(), null, editor, null, emptyList()))
            show(null)
        }
    }

    /** Documento1, Documento2…: el primer número que no usa otra pestaña de ninguna ventana, como Word. */
    private fun untitledName(): String {
        val used = InstanceRegistry.allDocuments().map { it.name } + docs.map { it.name }
        var n = 1
        while ("Documento$n.docx" in used) n++
        return "Documento$n.docx"
    }

    /** Guardar (Ctrl+S): encima del archivo de origen; si no se puede, Guardar como (RF-003). */
    fun save(then: (() -> Unit)? = null) {
        val d = doc ?: return
        val writer = d.writer
        if (writer == null) {
            saveAs(then)
            return
        }
        write(d, d.name, writer, then)
    }

    fun saveAs(then: (() -> Unit)? = null) {
        val d = doc ?: return
        files.pickSaveTarget(d.name) { target: SaveTarget? ->
            if (target != null) {
                // Guardar como .docx una plantilla abierta la vuelve documento (y .dotx al revés), RF-041.
                val ext = target.name.substringAfterLast('.', "").lowercase()
                if (ext == "dotx" || ext == "dotm") d.editor.setTemplate(true)
                if (ext == "docx" || ext == "docm") d.editor.setTemplate(false)
                write(d, target.name, target.write, then, newWriter = target.write, newLocation = target.location, newPlace = target.place)
            }
        }
    }

    /** Guardar como plantilla (RF-041): el mismo contenido como .dotx, que luego sirve para Nuevo desde plantilla. */
    fun saveAsTemplate() {
        val d = doc ?: return
        val base = d.name.substringBeforeLast('.')
        files.pickTemplateTarget("$base.dotx") { target: SaveTarget? ->
            if (target != null) {
                d.editor.setTemplate(true)
                write(d, target.name, target.write, null, newWriter = target.write, newLocation = target.location, newPlace = target.place)
            }
        }
    }

    private fun write(
        d: OpenDocument,
        name: String,
        writer: (ByteArray) -> Unit,
        then: (() -> Unit)?,
        newWriter: ((ByteArray) -> Unit)? = null,
        newLocation: String? = null,
        newPlace: String = "",
    ) {
        busy = true
        scope.launch {
            try {
                val problem = withContext(Dispatchers.Default) {
                    val bytes = d.editor.document.save()
                    // Antes de escribir se comprueba que no se pierde nada (DOCX-001): solo puede
                    // cambiar el documento principal, y el resultado se tiene que poder volver a abrir.
                    val previous = d.savedBytes
                    if (previous != null) {
                        // Partes que la edición puede cambiar: el documento y, si se añadieron estilos o
                        // listas, styles.xml, numbering.xml y sus registros (RF-009, RF-010).
                        val allowed = d.editor.touchedParts
                        val report = RoundTripCheck.compare(previous, bytes)
                        val real = report.differences.filter { diff ->
                            allowed.none { diff == "La parte $it ha cambiado" || diff == "Parte nueva inesperada: $it" }
                        }
                        if (real.isNotEmpty()) return@withContext "No se ha guardado porque se perdería información:\n" + real.joinToString("\n")
                    }
                    try {
                        DocxModelReader.read(DocxDocument.open(bytes))
                    } catch (e: Exception) {
                        return@withContext "No se ha guardado: el resultado no se podría volver a abrir (${e.message})."
                    }
                    try {
                        writer(bytes)
                    } catch (e: Exception) {
                        // No se puede escribir el archivo (solo lectura…): queda una copia local en
                        // el historial hasta que se guarde de verdad (Ocram, 2026-12-15).
                        d.location?.let { loc -> runCatching { documents.addVersion(loc, bytes, com.procesadortexto.shared.nowMillis(), ui.historyVersions, LOCAL_COPY_NOTE) } }
                        throw e
                    }
                    d.savedBytes = bytes
                    // Historial (RF-032): cada guardado deja una copia en el almacenamiento de la app.
                    (newLocation ?: d.location)?.let { loc ->
                        // Guardado de verdad: fuera las copias locales de cuando no se podía.
                        runCatching { documents.removeVersions(loc) { it.note == LOCAL_COPY_NOTE } }
                        runCatching { documents.addVersion(loc, bytes, com.procesadortexto.shared.nowMillis(), ui.historyVersions) }
                        cleanHistory()
                    }
                    null
                }
                if (problem != null) {
                    show(problem, true)
                } else {
                    d.name = name
                    if (newWriter != null) d.writer = newWriter
                    if (newLocation != null) { d.location = newLocation; d.place = newPlace }
                    d.location?.let { documents.addRecent(com.procesadortexto.shared.storage.RecentDocument(name, it, d.place, com.procesadortexto.shared.nowMillis())) }
                    recentsVersion++
                    // Guardado: la copia de recuperación ya no hace falta (RF-004).
                    documents.clearAutosave(d.slot)
                    d.autosavedRevision = d.editor.revision
                    d.editor.modified = false
                    changed()
                    show("Guardado: $name.")
                    then?.invoke()
                }
            } catch (e: com.procesadortexto.shared.ReadOnlyLocationException) {
                busy = false
                // Último recurso (revisión 23 de la 0.29.0): se abre Guardar como directamente.
                show("No se puede guardar en ${d.name}: ${e.message}. Elige dónde guardarlo.", true)
                saveAs()
            } catch (e: Exception) {
                show("No se ha podido guardar en ${d.name}: ${e.message}. Prueba con Guardar como.", true)
            } finally {
                busy = false
            }
        }
    }

    // ------------------------------------------------------------ Autoguardado (RF-004)

    /**
     * Copia de recuperación de cada documento con cambios sin guardar, en el almacenamiento privado
     * de la app (no toca el archivo, como el Autorrecuperar de Word). La app la hace cada 30 s,
     * para todas las pestañas (RF-044).
     */
    fun autosave() {
        for (d in docs.toList()) {
            val e = d.editor
            if (!e.modified || e.readOnly || e.revision == d.autosavedRevision || (d === doc && equationEdit != null)) continue
            val bytes = try { e.document.save() } catch (_: Exception) { continue }
            d.autosavedRevision = e.revision
            val time = com.procesadortexto.shared.nowMillis()
            val slot = d.slot
            scope.launch(Dispatchers.Default) { runCatching { documents.writeAutosave(d.name, d.location, time, bytes, slot) } }
        }
    }

    /** Documento que se puede recuperar al arrancar (la app se cerró con cambios sin guardar). */
    var recovery by mutableStateOf<com.procesadortexto.shared.storage.AutosaveData?>(null)

    /** Al arrancar: si quedó una copia de recuperación, se ofrece recuperarla. */
    fun checkRecovery() {
        recovery = findRecovery(openSlots())
    }

    /** [checkRecovery] leyendo las copias en segundo plano: no retrasa la primera pantalla. */
    suspend fun checkRecoveryInBackground() {
        val open = openSlots()
        recovery = withContext(Dispatchers.Default) { findRecovery(open) }
    }

    // Las copias de documentos abiertos en otra ventana de la app no son para recuperar (RF-051).
    private fun openSlots(): Set<String> = (InstanceRegistry.allDocuments() + docs).map { it.slot }.toSet()

    private fun findRecovery(open: Set<String>) =
        runCatching { documents.readAutosaves().firstOrNull { it.slot !in open } }.getOrNull()

    /** Recuperar: abre la copia con sus cambios sin guardar; Guardar la escribe en su archivo si se puede. */
    fun recover() {
        val r = recovery ?: return
        recovery = null
        scope.launch {
            try {
                val fonts = DocumentFonts.catalog(storage)
                val origin = r.location?.let { runCatching { files.reopen(it) }.getOrNull() }
                val d = withContext(Dispatchers.Default) {
                    val document = DocxDocument.open(r.bytes)
                    val editor = DocxEditor(document, fonts).also { it.stylesConfig = config.styles }
                    // La referencia para no perder nada al guardar (DOCX-001) es la propia copia recuperada:
                    // ya trae los cambios sin guardar, que el original no tiene.
                    OpenDocument(r.name, r.bytes, editor, origin?.write, document.inventory.warnings, r.location, origin?.place ?: "")
                }
                d.editor.modified = true
                setDocument(d)
                // La copia pasa a ser la de su pestaña; luego se ofrece la siguiente, si hay más.
                documents.writeAutosave(d.name, d.location, r.time, r.bytes, d.slot)
                documents.clearAutosave(r.slot)
                checkRecovery()
                show("Recuperado ${r.name} (copia del ${com.procesadortexto.shared.formatDateTime(r.time)}). Guárdalo para no perder los cambios.")
            } catch (e: Exception) {
                show("No se ha podido recuperar el documento: ${e.message}", true)
            }
        }
    }

    fun discardRecovery() {
        val r = recovery ?: return
        recovery = null
        documents.clearAutosave(r.slot)
        checkRecovery()
    }

    // ------------------------------------------------------------ Recientes (RF-040)

    /** Cambia cuando cambia la lista de recientes (para redibujarla). */
    var recentsVersion by mutableIntStateOf(0)
        private set

    fun recentDocuments(): List<com.procesadortexto.shared.storage.RecentDocument> {
        @Suppress("UNUSED_VARIABLE") val v = recentsVersion
        return runCatching { documents.recents() }.getOrDefault(emptyList())
    }

    /** La x de un reciente: lo quita de la lista sin preguntar (no toca el archivo). */
    fun removeRecent(r: com.procesadortexto.shared.storage.RecentDocument) {
        runCatching { documents.removeRecent(r.location) }
        recentsVersion++
    }

    /** Papelera: vacía la lista de recientes (tras confirmarlo; los archivos no se tocan). */
    var confirmClearRecents by mutableStateOf(false)

    // ------------------------------------------------------------ PDF e impresión (RF-026, RF-049)

    /** Exportar encontró un PDF con el mismo nombre: se pregunta si reemplazarlo. */
    var confirmReplacePdf by mutableStateOf<com.procesadortexto.shared.SiblingFile?>(null)

    /** La carpeta del documento no admite crear archivos (o es nuevo): se ofrece elegir carpeta. */
    var pdfNeedsFolder by mutableStateOf(false)

    /** Nota de las versiones que son solo copia local: el archivo no se pudo guardar. */
    private val LOCAL_COPY_NOTE = "Copia local (el archivo no se pudo guardar)"

    // ------------------------------------------- Limpieza del historial (RF-032, Ocram 2026-12-14)

    /** Tope de 500 MB y fuera los historiales de documentos sin abrir en 90 días; una vez por sesión y tras guardar. */
    fun cleanHistory() {
        runCatching { documents.cleanHistory(com.procesadortexto.shared.nowMillis()) }
    }

    /** Espacio que ocupa el historial, en bytes (Opciones > Archivos). */
    fun historySize(): Long = runCatching { documents.historySize() }.getOrDefault(0L)

    fun clearHistory() {
        runCatching { documents.clearHistory() }
        show("Historial vaciado.")
    }

    /** Imprimir a PDF: el usuario elige carpeta y nombre. */
    fun printToPdf() {
        val d = doc ?: return
        pdfNeedsFolder = false
        files.pickPdfTarget(com.procesadortexto.shared.export.PdfExport.pdfName(d.name)) { t -> t?.let(::writePdf) }
    }

    /** Exportar: el PDF con el mismo nombre que el .docx y en su carpeta, sin preguntar (salvo si ya existe). */
    fun exportPdf() {
        val d = doc ?: return
        val location = d.location
        if (location == null) {
            pdfNeedsFolder = true
            return
        }
        files.siblingFile(location, com.procesadortexto.shared.export.PdfExport.pdfName(d.name)) { s ->
            when {
                s == null -> pdfNeedsFolder = true
                s.exists -> confirmReplacePdf = s
                else -> writePdf(s.target)
            }
        }
    }

    fun replacePdf() {
        val s = confirmReplacePdf ?: return
        confirmReplacePdf = null
        writePdf(s.target)
    }

    private fun writePdf(target: SaveTarget) {
        val d = doc ?: return
        val pages = d.editor.pages
        val title = d.name.substringBeforeLast('.')
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching { target.write(com.procesadortexto.shared.export.PdfExport.create(pages, title)) }
            }
            busy = false
            result.fold(
                onSuccess = {
                    // El nombre es un vínculo que abre el PDF con la app predeterminada (Ocram, 2026-12-13).
                    val at = target.location
                    if (at != null && files.canOpenFile(at)) {
                        // Al lado, un icono de carpeta abre la carpeta del PDF en el explorador (Ocram, 2026-12-18).
                        val folder = if (files.canOpenFolderOf(at)) {
                            { if (!files.openFolderOf(at)) show("No se ha podido abrir la carpeta de ${target.name}.", true) }
                        } else null
                        showLink("PDF guardado: ", target.name, folder) { if (!files.openFile(at, "application/pdf")) show("No hay ninguna app para abrir ${target.name}.", true) }
                    } else show("PDF guardado: ${target.name}")
                },
                onFailure = { show("No se ha podido crear el PDF: ${it.message ?: it::class.simpleName}", error = true) },
            )
        }
    }

    /** Imprimir: el mismo PDF, al sistema de impresión. */
    fun printDocument() {
        val d = doc ?: return
        val pages = d.editor.pages
        val name = d.name.substringBeforeLast('.')
        busy = true
        scope.launch {
            val bytes = withContext(Dispatchers.Default) { runCatching { com.procesadortexto.shared.export.PdfExport.create(pages, name) } }
            busy = false
            val pdf = bytes.getOrNull()
            if (pdf == null || !files.print(name, pdf)) show("No se puede imprimir en este dispositivo.", error = true)
        }
    }

    fun clearRecents() {
        runCatching { documents.clearRecents() }
        recentsVersion++
        confirmClearRecents = false
    }

    fun openRecent(r: com.procesadortexto.shared.storage.RecentDocument) {
        val picked = runCatching { files.reopen(r.location) }.getOrNull()
        if (picked == null) {
            documents.removeRecent(r.location)
            recentsVersion++
            show("${r.name} ya no se puede abrir desde aquí (se ha movido o falta el permiso). Ábrelo con Abrir.", true)
            return
        }
        open(picked)
    }

    // ------------------------------------------------------------ Historial de versiones (RF-032)

    var historyOpen by mutableStateOf(false)

    /** Versión que se está viendo (vista previa del historial), con su documento ya maquetado. */
    var versionPreview by mutableStateOf<Pair<com.procesadortexto.shared.storage.SavedVersion, DocxEditor>?>(null)

    fun versions(): List<com.procesadortexto.shared.storage.SavedVersion> {
        @Suppress("UNUSED_VARIABLE") val v = recentsVersion
        val loc = doc?.location ?: return emptyList()
        return runCatching { documents.versions(loc) }.getOrDefault(emptyList())
    }

    fun openHistory() {
        val d = doc ?: return
        if (d.location == null) {
            show("El historial empieza cuando el documento se guarda por primera vez.")
            return
        }
        historyOpen = true
    }

    fun previewVersion(v: com.procesadortexto.shared.storage.SavedVersion) {
        val loc = doc?.location ?: return
        scope.launch {
            val fonts = DocumentFonts.catalog(storage)
            val editor = withContext(Dispatchers.Default) {
                documents.versionBytes(loc, v)?.let { b -> runCatching { editorFor(b, fonts) }.getOrNull() }
            }
            if (editor == null) show("No se puede leer esa versión.", true) else versionPreview = v to editor
        }
    }

    /**
     * Restaurar una versión (RF-032): el archivo pasa a tener exactamente los bytes de esa
     * versión y el historial guarda esa restauración como versión nueva.
     */
    fun restoreVersion(v: com.procesadortexto.shared.storage.SavedVersion, ask: Boolean = true) {
        val d = doc ?: return
        if (ask) {
            guardUnsaved { restoreVersion(v, ask = false) }
            return
        }
        val loc = d.location ?: return
        val bytes = documents.versionBytes(loc, v) ?: run { show("No se puede leer esa versión.", true); return }
        busy = true
        scope.launch {
            try {
                val fonts = DocumentFonts.catalog(storage)
                val editor = withContext(Dispatchers.Default) {
                    val editor = editorFor(bytes, fonts).also { it.stylesConfig = config.styles }
                    d.writer?.invoke(bytes)
                    documents.addVersion(loc, bytes, com.procesadortexto.shared.nowMillis(), ui.historyVersions, "Restaurada la del ${com.procesadortexto.shared.formatDateTime(v.time)}")
                    editor
                }
                // Sin archivo donde escribir (solo lectura), la versión queda abierta para guardarla con Guardar como.
                val restored = OpenDocument(d.name, bytes, editor, d.writer, emptyList(), d.location, d.place)
                if (d.writer == null) editor.modified = true
                versionPreview = null
                historyOpen = false
                setDocument(restored)
                recentsVersion++
                show("Restaurada la versión del ${com.procesadortexto.shared.formatDateTime(v.time)}.")
            } catch (e: Exception) {
                show("No se ha podido restaurar: ${e.message}", true)
            } finally {
                busy = false
            }
        }
    }

    /** Guarda una copia de una versión como archivo nuevo, sin cambiar el documento abierto. */
    fun saveVersionCopy(v: com.procesadortexto.shared.storage.SavedVersion) {
        val d = doc ?: return
        val loc = d.location ?: return
        val bytes = documents.versionBytes(loc, v) ?: return
        files.pickSaveTarget(d.name.removeSuffix(".docx") + " (versión).docx") { target ->
            if (target == null) return@pickSaveTarget
            scope.launch {
                try {
                    withContext(Dispatchers.Default) { target.write(bytes) }
                    show("Copia guardada: ${target.name}.")
                } catch (e: Exception) {
                    show("No se ha podido guardar la copia: ${e.message}", true)
                }
            }
        }
    }

    private fun editorFor(bytes: ByteArray, fonts: com.procesadortexto.shared.fonts.FontCatalog): DocxEditor = DocxEditor(DocxDocument.open(bytes), fonts)

    // ------------------------------------------------------------ Comandos (RNF-012)

    /** Lo que hace cada comando; los que no están aquí llegarán en fases posteriores. */
    val handlers: Map<String, CommandHandler> by lazy { buildHandlers() }

    /** Inserta una tabla desde el cuadro "Insertar tabla" (RF-011). */
    fun insertTable(rows: Int, cols: Int) {
        editing { insertTable(rows, cols) }
        focusRequests++
    }

    private fun editing(block: DocxEditor.() -> Boolean): Boolean {
        val e = editor ?: return false
        if (e.readOnly) return false
        val r = e.block()
        desiredX = null
        changed()
        return r
    }

    private fun canEdit(): Boolean = editor?.readOnly == false

    /** Página del cursor (o la del encabezado o pie que se edita). */
    private fun cursorPage(): Int {
        val e = editor ?: return 0
        if (e.story != null) return e.storyPage
        return caretMap?.find(e.selection.focus)?.page ?: 0
    }

    /**
     * Encabezados y pies con el ratón o el dedo (RF-033), como Word: doble clic en la zona del
     * encabezado o del pie lo abre; mientras se edita, el cuerpo no responde salvo con doble clic,
     * que lo cierra, y un clic en otro encabezado o pie pasa a él.
     */
    private fun storyPointer(p: PagePointer): Boolean {
        val e = editor ?: return false
        if (e.readOnly) return false
        val press = p.kind == PagePointer.Kind.PRESS || p.kind == PagePointer.Kind.TAP
        val (page, y) = pageOf(p)
        val pg = e.pages.getOrNull(page) ?: return false
        val zone: Boolean? = when {
            y < pg.bodyTop -> true
            y > pg.bodyBottom -> false
            else -> null
        }
        // Notas al pie (RF-038), como Word: un clic en una nota la abre y coloca el cursor; un doble
        // clic en el texto vuelve a él.
        val inFootnotes = pg.notes?.let { y >= it.top && y <= it.bottom } == true
        // Notas al final (RF-038): su zona, detrás del último párrafo.
        val inEndnotes = !inFootnotes && pg.endnotes?.let { y >= it.top && y <= it.bottom } == true
        val inNotes = if (e.editingEndnotes) inEndnotes else if (e.editingNotes) inFootnotes else inFootnotes || inEndnotes
        if (e.editingNotes && !inNotes && (inFootnotes || inEndnotes) && press) {
            // De las notas al pie a las del final (o al revés).
            composer.reset()
            e.exitStory()
            e.enterNotes(endnote = inEndnotes)
            caretMap?.hit(page, p.x, y)?.let { e.select(Selection(it)) }
            changed()
            return true
        }
        if (e.story == null && inNotes) {
            if (!press) return false
            composer.reset()
            e.enterNotes(endnote = inEndnotes)
            caretMap?.hit(page, p.x, y)?.let { e.select(Selection(it)) }
            changed()
            return true
        }
        if (e.editingNotes) {
            if (inNotes) return false
            if (press && p.clicks >= 2) {
                composer.reset()
                if (zone == null) {
                    e.exitStory()
                    caretMap?.hit(page, p.x, y)?.let { e.select(Selection(it)) }
                } else e.enterStory(page, zone)
                changed()
            }
            return p.kind != PagePointer.Kind.HOVER
        }
        if (e.story == null) {
            if (!press || p.clicks < 2 || zone == null) return false
            composer.reset()
            e.enterStory(page, zone)
            e.caretPages.getOrNull(page)?.let { _ -> caretMap?.hit(page, p.x, y)?.let { e.select(Selection(it)) } }
            changed()
            return true
        }
        val current = e.storyIsHeader
        if (zone == null) {
            if (press && p.clicks >= 2) {
                e.exitStory()
                caretMap?.hit(page, p.x, y)?.let { e.select(Selection(it)) }
                changed()
            }
            return p.kind != PagePointer.Kind.HOVER
        }
        if (press && (zone != current || page != e.storyPage)) {
            composer.reset()
            e.enterStory(page, zone)
            changed()
        }
        return false
    }

    // ---------------------------------------------------------- Ecuaciones (RF-019 a RF-022)

    /** Ecuación que se está editando en la barra de ecuación: su texto lineal al abrirla y si es nueva. */
    class EquationEdit(val initial: String, val ref: DocxEditor.EquationRef, val isNew: Boolean)

    var equationEdit by mutableStateOf<EquationEdit?>(null)
        private set

    /**
     * Texto lineal de la ecuación que se edita y su cursor. Se escribe en el propio documento,
     * como en Word (las teclas del documento van aquí); la barra lo muestra sin construir y
     * también deja escribir en él.
     */
    private var equationState by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))

    /** Al cambiar el texto, la ecuación del documento se reconstruye al momento (como Word). */
    var equationValue: androidx.compose.ui.text.input.TextFieldValue
        get() = equationState
        private set(v) {
            val old = equationState
            // Deshacer dentro de la ecuación (RF-019): cada cambio del texto se puede deshacer con Ctrl+Z.
            if (v.text != old.text && equationEdit != null && !replayingEquation) {
                equationUndo.addLast(old)
                if (equationUndo.size > 500) equationUndo.removeFirst()
                equationRedo.clear()
            }
            equationState = snapToPlaceholder(v)
            if (v.text != old.text && equationEdit != null) previewEquation(v.text) else if (v != old) changed()
        }

    private val equationUndo = ArrayDeque<androidx.compose.ui.text.input.TextFieldValue>()
    private val equationRedo = ArrayDeque<androidx.compose.ui.text.input.TextFieldValue>()
    private var replayingEquation = false

    /** Ctrl+Z / Ctrl+Y dentro de la ecuación: el paso anterior o siguiente de lo escrito en ella. */
    fun undoInEquation(redo: Boolean = false): Boolean {
        val from = if (redo) equationRedo else equationUndo
        val to = if (redo) equationUndo else equationRedo
        val v = from.removeLastOrNull() ?: return false
        to.addLast(equationState)
        replayingEquation = true
        try {
            equationValue = v
        } finally {
            replayingEquation = false
        }
        return true
    }

    private fun clearEquationHistory() {
        equationUndo.clear()
        equationRedo.clear()
    }

    /**
     * Tab dentro de una ecuación (RF-019): sale de la estructura en la que está el cursor (raíz,
     * índice, fracción, función…) y lo deja detrás de ella, nunca en la estructura siguiente.
     * Devuelve la posición, o null si el cursor no está dentro de ninguna.
     */
    internal fun exitStructure(text: String, caret: Int): Int? {
        // Grupo 〖…〗 sin cerrar a la izquierda del cursor: el hueco de la estructura donde está.
        var depth = 0
        var start = -1
        for (k in caret - 1 downTo 0) {
            when (text[k]) {
                '〗' -> depth++
                '〖' -> if (depth == 0) { start = k; break } else depth--
            }
        }
        if (start < 0) return null
        fun closeOf(at: Int): Int {
            var d = 0
            for (k in at until text.length) {
                when (text[k]) {
                    '〖' -> d++
                    '〗' -> { d--; if (d == 0) return k }
                }
            }
            return text.length - 1
        }
        var end = closeOf(start)
        // La estructura sigue si detrás va otra de sus partes: denominador, índice, superíndice, cuerpo…
        while (end + 2 < text.length && text[end + 1] in STRUCTURE_JOINERS && text[end + 2] == '〖') end = closeOf(end + 2)
        return (end + 1).coerceAtMost(text.length)
    }

    /** Tab en la ecuación: sale de la estructura actual (también si llega por el teclado en pantalla). */
    private fun equationTab() {
        composer.reset()
        val v = equationValue
        exitStructure(v.text, v.selection.min)?.let { setEquationCaret(it) }
    }

    /** Un cursor que cae justo en un hueco ⬚ lo selecciona, para escribir encima (como Word). */
    private fun snapToPlaceholder(v: androidx.compose.ui.text.input.TextFieldValue): androidx.compose.ui.text.input.TextFieldValue {
        val k = v.selection.start
        if (!v.selection.collapsed || k >= v.text.length) return v
        if (v.text.startsWith(com.procesadortexto.shared.math.LinearMath.PLACEHOLDER, k)) {
            return v.copy(selection = TextRange(k, k + com.procesadortexto.shared.math.LinearMath.PLACEHOLDER.length))
        }
        return v
    }

    /** Texto lineal que hay ahora en la ecuación. */
    val equationText: String get() = equationValue.text

    /** Cambia el texto de la ecuación; si se ha escrito un carácter, aplica la autocorrección (\alpha + espacio…). */
    fun editEquationValue(v: androidx.compose.ui.text.input.TextFieldValue) {
        val old = equationValue
        val grew = v.text.length == old.text.length + 1 && v.selection.collapsed
        val fixed = if (grew) com.procesadortexto.shared.math.LinearMath.autocorrect(v.text, v.selection.start, equationShortcuts, grouped = true) else null
        equationValue = if (fixed != null) androidx.compose.ui.text.input.TextFieldValue(fixed.text, androidx.compose.ui.text.TextRange(fixed.start, fixed.end)) else v
    }

    /** Escribe [text] en el cursor de la ecuación (en lugar de lo seleccionado). */
    fun typeInEquation(text: String) {
        val v = equationValue
        val a = v.selection.min
        val b = v.selection.max
        // Índice, subíndice, fracción o raíz escritos a mano: su hueco va en un grupo, y lo que se
        // escriba después se queda dentro hasta pulsar Tab o → (como Word, RF-019).
        if (text in STRUCTURE_KEYS) {
            val r = com.procesadortexto.shared.math.LinearMath.insert(v.text, a, b, text + com.procesadortexto.shared.math.LinearMath.PLACEHOLDER, grouped = true)
            equationValue = androidx.compose.ui.text.input.TextFieldValue(r.text, androidx.compose.ui.text.TextRange(r.start, r.end))
            return
        }
        val ph = com.procesadortexto.shared.math.LinearMath.PLACEHOLDER
        val emptyArg = functionArgStart(v.text, a)?.takeIf { v.text.substring(a, b) == ph }
        if (emptyArg != null) {
            // Argumento de función aún vacío (sin⁡〖⬚〗): una letra que completa otro nombre lo cambia
            // (sin → sinh); el espacio no hace nada (como "sin x" en Word); "(" abre paréntesis dentro.
            val nameStart = emptyArg - 1
            var n = nameStart
            while (n > 0 && v.text[n - 1].isLetter()) n--
            val longer = v.text.substring(n, nameStart) + text
            if (text.length == 1 && text[0].isLetter() && longer in com.procesadortexto.shared.math.MathChars.FUNCTIONS) {
                val t = v.text.substring(0, nameStart) + text + v.text.substring(nameStart)
                equationValue = androidx.compose.ui.text.input.TextFieldValue(t, androidx.compose.ui.text.TextRange(a + 1, b + 1))
                return
            }
            if (text == " ") return
            if (text == "(") {
                val t = v.text.substring(0, a) + "(" + ph + ")" + v.text.substring(b)
                equationValue = androidx.compose.ui.text.input.TextFieldValue(t, androidx.compose.ui.text.TextRange(a + 1, a + 1 + ph.length))
                return
            }
        }
        // Espacio dentro del argumento de una función: sale de él, como Tab o → (Ocram, 2026-12-11).
        // El grupo se queda, por si luego se escribe algo más dentro.
        if (text == " " && a == b && functionArgStart(v.text, a) != null) {
            exitStructure(v.text, a)?.let { setEquationCaret(it); return }
        }
        // Nombre de función (sin, cos, log…) seguido de espacio o paréntesis: se convierte en la
        // estructura de función, con el argumento en un hueco del que se sale con Tab (RF-019).
        if ((text == " " || text == "(") && a == b) {
            var i = a
            while (i > 0 && v.text[i - 1].isLetter()) i--
            val name = v.text.substring(i, a)
            val free = i == 0 || !v.text[i - 1].isLetter() && v.text[i - 1] != '\\'
            if (free && name in com.procesadortexto.shared.math.MathChars.FUNCTIONS) {
                val apply = com.procesadortexto.shared.math.LinearMath.FUNCTION_APPLY
                val slot = if (text == "(") "〖(⬚)〗" else "〖⬚〗"
                val t = v.text.substring(0, a) + apply + slot + v.text.substring(a)
                val hole = a + apply.length + slot.indexOf('⬚')
                equationValue = androidx.compose.ui.text.input.TextFieldValue(t, androidx.compose.ui.text.TextRange(hole, hole + 1))
                return
            }
        }
        // ")" escrito justo antes de un ")" que ya estaba: se pasa por encima, como al cerrar el argumento.
        if (text == ")" && a == b && v.text.getOrNull(a) == ')') {
            equationValue = v.copy(selection = androidx.compose.ui.text.TextRange(a + 1))
            return
        }
        editEquationValue(androidx.compose.ui.text.input.TextFieldValue(v.text.substring(0, a) + text + v.text.substring(b), androidx.compose.ui.text.TextRange(a + text.length)))
        // Al acabar de escribir el nombre de una función (sin, log…), el cursor entra en su argumento
        // (Ocram, 2026-12-11): sin⁡〖⬚〗 con el hueco seleccionado.
        if (text.length == 1 && text[0].isLetter()) functionAfterName()
    }

    /** Retroceso con el argumento de una función vacío: quita el argumento y deja el nombre como texto. */
    private fun removeEmptyFunctionArg(): Boolean {
        val v = equationValue
        val ph = com.procesadortexto.shared.math.LinearMath.PLACEHOLDER
        val a = v.selection.min
        val open = functionArgStart(v.text, a) ?: return false
        val empty = v.text.substring(a, v.selection.max) == ph && open == a - 1 && v.text.startsWith("〗", v.selection.max) ||
            v.selection.collapsed && open == a - 1 && v.text.startsWith("〗", a)
        if (!empty) return false
        val from = open - com.procesadortexto.shared.math.LinearMath.FUNCTION_APPLY.length
        val to = v.text.indexOf('〗', a) + 1
        // El nombre se queda como texto con todas sus letras (Ocram, 2026-12-11): un separador
        // invisible detrás evita que se vuelva a leer como función.
        val t = v.text.substring(0, from) + NAME_END + v.text.substring(to)
        equationValue = androidx.compose.ui.text.input.TextFieldValue(t, androidx.compose.ui.text.TextRange(from + 1))
        return true
    }

    /** Retroceso justo detrás de un nombre dejado como texto: borra su última letra (y el separador invisible). */
    private fun backspaceAfterName(): Boolean {
        val v = equationValue
        val a = v.selection.start
        if (!v.selection.collapsed || a < 2 || v.text[a - 1] != NAME_END || !v.text[a - 2].isLetter()) return false
        equationValue = androidx.compose.ui.text.input.TextFieldValue(v.text.removeRange(a - 2, a), androidx.compose.ui.text.TextRange(a - 2))
        return true
    }

    /** Funciones que no se convierten solas al escribir su nombre (llevan límite debajo, o son operadores). */
    private val manualFunctions = setOf("lim", "max", "min", "sup", "inf", "mod")

    /** Si justo antes del cursor hay un nombre de función completo, abre su argumento. */
    private fun functionAfterName() {
        val v = equationValue
        if (!v.selection.collapsed) return
        val a = v.selection.start
        if (a < v.text.length && v.text[a].isLetter()) return
        var i = a
        while (i > 0 && v.text[i - 1].isLetter()) i--
        val name = v.text.substring(i, a)
        if (i > 0 && v.text[i - 1] == '\\') return
        if (name !in com.procesadortexto.shared.math.MathChars.FUNCTIONS || name in manualFunctions) return
        // Dentro de un texto entre comillas no es una función.
        if (v.text.substring(0, i).count { it == '"' } % 2 == 1) return
        if (v.text.startsWith(com.procesadortexto.shared.math.LinearMath.FUNCTION_APPLY, a)) return
        val slot = com.procesadortexto.shared.math.LinearMath.FUNCTION_APPLY + "〖" + com.procesadortexto.shared.math.LinearMath.PLACEHOLDER + "〗"
        val t = v.text.substring(0, a) + slot + v.text.substring(a)
        val hole = a + slot.indexOf(com.procesadortexto.shared.math.LinearMath.PLACEHOLDER)
        equationValue = androidx.compose.ui.text.input.TextFieldValue(t, androidx.compose.ui.text.TextRange(hole, hole + com.procesadortexto.shared.math.LinearMath.PLACEHOLDER.length))
    }

    /**
     * Si el cursor está directamente dentro del argumento de una función (name⁡〖…〗), devuelve la
     * posición del '〖' de ese argumento; si no, null.
     */
    internal fun functionArgStart(text: String, caret: Int): Int? {
        var depth = 0
        for (k in caret - 1 downTo 0) {
            when (text[k]) {
                '〗' -> depth++
                '〖' -> if (depth == 0) {
                    return k.takeIf { k > 0 && text.startsWith(com.procesadortexto.shared.math.LinearMath.FUNCTION_APPLY, k - com.procesadortexto.shared.math.LinearMath.FUNCTION_APPLY.length) }
                } else depth--
            }
        }
        return null
    }

    /** Inserta lo que manda el panel de ecuaciones (puede llevar huecos ⬚, que quedan seleccionados). */
    private fun insertInEquation(text: String) {
        val v = equationValue
        val r = com.procesadortexto.shared.math.LinearMath.insert(v.text, v.selection.min, v.selection.max, text, grouped = true)
        equationValue = androidx.compose.ui.text.input.TextFieldValue(r.text, androidx.compose.ui.text.TextRange(r.start, r.end))
    }


    /** Pasos de deshacer que ha dejado la vista previa de la ecuación (se quitan al cambiarla). */
    private var equationSteps = 0

    /** Atajos de simbolos.json (\alpha, \frac…), RF-020. */
    val equationShortcuts: Map<String, String> get() = config.symbols.shortcuts

    /**
     * Insertar > Ecuación (o doble clic en una): abre la barra de ecuación con la ecuación
     * seleccionada o con una nueva en el cursor. Lo escrito se ve en el documento al momento.
     */
    fun openEquation(text: String? = null, caretAtStart: Boolean = false) {
        val e = editor ?: return
        if (!canEdit()) return
        if (equationEdit != null) {
            text?.let { insertInEquation(it) }
            return
        }
        val ref = e.selectedEquation()
        if (ref != null) {
            clearEquationHistory()
            equationEdit = EquationEdit(com.procesadortexto.shared.math.LinearMath.write(ref.equation.row, grouped = true), ref, isNew = false)
            val t = equationEdit!!.initial
            equationState = androidx.compose.ui.text.input.TextFieldValue(t, androidx.compose.ui.text.TextRange(if (caretAtStart) 0 else t.length))
            previewEquation(t)
        } else {
            val before = e.undoDepth
            editing { insertEquation(emptyList()) }
            val created = e.selectedEquation() ?: return
            equationSteps = if (e.undoDepth > before) 1 else 0
            clearEquationHistory()
            equationEdit = EquationEdit("", created, isNew = true)
            // Los símbolos de ecuación empiezan cerrados al crear una (se abren con su botón).
            if (ui.equationPane) saveUi(ui.copy(equationPane = false))
            equationState = androidx.compose.ui.text.input.TextFieldValue("")
            previewEquation("")
        }
        text?.let { insertInEquation(it) }
        // Se escribe en el documento, como en Word.
        focusRequests++
        changed()
    }

    /** Recuadro en la página de la ecuación que se está escribiendo (vacía: un hueco pequeño en el cursor). */
    fun editingEquationFrame(): ImageFrame? {
        val ref = equationEdit?.ref ?: return null
        val e = editor ?: return null
        for ((k, page) in e.pages.withIndex()) for (item in page.items) {
            if (item is EquationBox && item.paragraph == ref.paragraph && item.offset == ref.offset) {
                return ImageFrame(k, item.x, item.y, maxOf(item.width, 8f), maxOf(item.height, 12f))
            }
        }
        // Ecuación nueva todavía vacía: donde está el cursor.
        val placed = caretMap?.find(DocPos(ref.paragraph, ref.offset)) ?: return null
        val l = placed.line
        return ImageFrame(placed.page, l.xOf(ref.offset), l.baseline - l.ascent, 10f, l.ascent + l.descent)
    }

    // ------------------------------------------------ Cursor dentro de la ecuación (RF-019)

    /** Dónde puede ir el cursor en la ecuación que se edita, ya en coordenadas de su página. */
    private class EquationStops(val page: Int, val stops: List<com.procesadortexto.shared.math.MathStop>)

    private var stopsCache: Pair<String, EquationStops?>? = null

    private fun equationStops(): EquationStops? {
        val d = equationEdit ?: return null
        val e = editor ?: return null
        val text = equationText
        var found: Pair<Int, EquationBox>? = null
        for ((k, page) in e.pages.withIndex()) for (item in page.items) {
            if (item is EquationBox && item.paragraph == d.ref.paragraph && item.offset == d.ref.offset) found = k to item
        }
        val (page, box) = found ?: return null
        val key = "$text|$page|${box.x}|${box.baseline}|${box.sizePt}|${box.display}"
        stopsCache?.takeIf { it.first == key }?.let { return it.second }
        val face = e.mathFace ?: return null
        val row = runCatching { com.procesadortexto.shared.math.LinearMath.parseTracked(text, equationShortcuts) }.getOrNull() ?: return null
        val laid = com.procesadortexto.shared.math.MathLayout(face, box.sizePt, 0xFF000000).layout(com.procesadortexto.shared.math.MathEquation(row, box.display))
        val stops = EquationStops(page, laid.stops.map { it.copy(x = it.x + box.x, right = it.right + box.x, top = it.top + box.baseline, bottom = it.bottom + box.baseline) })
        stopsCache = key to stops
        return stops
    }

    /** Sitio del cursor para la posición [offset] del texto lineal (o el más cercano por delante). */
    private fun stopFor(stops: List<com.procesadortexto.shared.math.MathStop>, offset: Int): com.procesadortexto.shared.math.MathStop? =
        stops.firstOrNull { it.offset == offset && it.isPlaceholder } ?: stops.firstOrNull { it.offset == offset }
            ?: stops.filter { it.offset <= offset }.maxByOrNull { it.offset } ?: stops.minByOrNull { it.offset }

    /** Cursor de la ecuación (una raya) y lo seleccionado en ella, para dibujarlos en la página. */
    fun equationCaret(): Pair<ImageFrame?, List<ImageFrame>>? {
        equationEdit ?: return null
        val all = equationStops()
        if (all == null || all.stops.isEmpty()) {
            val f = editingEquationFrame() ?: return null
            return ImageFrame(f.page, f.x + 1f, f.y, 0f, f.height) to emptyList()
        }
        val sel = equationValue.selection
        val ph = all.stops.firstOrNull { it.isPlaceholder && it.offset == sel.min && it.placeholderEnd == sel.max && it.placeholderEnd > it.offset }
        if (ph != null) {
            return ImageFrame(all.page, ph.x + 0.5f, ph.top, 0f, ph.bottom - ph.top) to listOf(ImageFrame(all.page, ph.x, ph.top, ph.right - ph.x, ph.bottom - ph.top))
        }
        val c = stopFor(all.stops, sel.end) ?: return null
        val caret = ImageFrame(all.page, c.x, c.top, 0f, c.bottom - c.top)
        if (sel.collapsed) return caret to emptyList()
        val inside = all.stops.filter { it.offset in sel.min..sel.max }
        if (inside.isEmpty()) return caret to emptyList()
        val x0 = inside.minOf { it.x }
        val x1 = inside.maxOf { it.right }
        val y0 = inside.minOf { it.top }
        val y1 = inside.maxOf { it.bottom }
        return caret to listOf(ImageFrame(all.page, x0, y0, x1 - x0, y1 - y0))
    }

    /** Pone el cursor de la ecuación en [offset] (con Mayús, amplía la selección). */
    private fun setEquationCaret(offset: Int, extend: Boolean = false) {
        val v = equationValue
        val c = offset.coerceIn(0, v.text.length)
        equationValue = v.copy(selection = if (extend) TextRange(v.selection.start, c) else TextRange(c))
    }

    /** Posición siguiente (o anterior) del cursor dentro de la ecuación construida; null si se sale de ella. */
    private fun neighbourOffset(forward: Boolean): Int? {
        val v = equationValue
        val sel = v.selection
        val stops = equationStops()?.stops ?: return if (forward) (sel.max + 1).takeIf { it <= v.text.length } else (sel.min - 1).takeIf { it >= 0 }
        val offsets = stops.map { it.offset }.distinct().sorted()
        return if (forward) {
            val from = if (!sel.collapsed) sel.max - 1 else sel.end
            offsets.firstOrNull { it > from && it >= sel.max }
        } else {
            val from = if (!sel.collapsed) sel.min else sel.end
            offsets.lastOrNull { it < from }
        }
    }

    /** Arriba o abajo dentro de la ecuación (de numerador a denominador, de base a índice…). */
    private fun verticalOffset(up: Boolean): Int? {
        val all = equationStops() ?: return null
        val cur = stopFor(all.stops, equationValue.selection.end) ?: return null
        val mid = (cur.top + cur.bottom) / 2
        val candidates = all.stops.filter { val m = (it.top + it.bottom) / 2; if (up) m < mid - 1f else m > mid + 1f }
        return candidates.minByOrNull { kotlin.math.abs(it.x - cur.x) + 3f * kotlin.math.abs((it.top + it.bottom) / 2 - mid) }?.offset
    }

    /** Clic dentro de la ecuación que se edita: el cursor va al sitio más cercano (como Word). */
    private fun placeEquationCaret(page: Int, x: Float, y: Float, extend: Boolean = false): Boolean {
        val all = equationStops() ?: return false
        if (all.page != page || all.stops.isEmpty()) return false
        val best = all.stops.minByOrNull { st ->
            val dy = when {
                y < st.top -> st.top - y
                y > st.bottom -> y - st.bottom
                else -> 0f
            }
            val dx = if (st.isPlaceholder && x >= st.x && x <= st.right) 0f else kotlin.math.abs(x - st.x)
            dx + 2f * dy
        } ?: return false
        setEquationCaret(best.offset, extend)
        return true
    }

    /** Doble clic sobre una ecuación: la selecciona y abre el editor. */
    fun editEquationAt(paragraph: Int, offset: Int) {
        val e = editor ?: return
        e.equationSelection(paragraph, offset)?.let { e.select(it) } ?: return
        changed()
        openEquation()
    }

    /** Vista previa en vivo: la ecuación del documento pasa a ser [text] (formato lineal). */
    fun previewEquation(text: String) {
        val d = equationEdit ?: return
        val e = editor ?: return
        val keep = if (d.isNew) 1 else 0
        while (equationSteps > keep) {
            e.undo()
            equationSteps--
        }
        if (d.isNew || text != d.initial) {
            val row = com.procesadortexto.shared.math.LinearMath.parse(text, equationShortcuts)
            val before = e.undoDepth
            e.replaceEquation(d.ref, row)
            if (e.undoDepth > before) equationSteps++
        }
        e.select(Selection(DocPos(d.ref.paragraph, d.ref.offset), DocPos(d.ref.paragraph, d.ref.offset + 1)))
        keepView = true
        changed()
    }

    /** Aceptar (Intro): la ecuación queda escrita, en un solo paso de deshacer. */
    fun acceptEquation(text: String) {
        val d = equationEdit ?: return
        val e = editor ?: return
        while (equationSteps > 0) {
            e.undo()
            equationSteps--
        }
        val row = com.procesadortexto.shared.math.LinearMath.parse(text, equationShortcuts)
        // Una ecuación que se queda vacía al salir de ella desaparece (como en Word).
        val empty = row.isEmpty() || text.isBlank()
        if (empty) {
            if (!d.isNew) e.equationSelection(d.ref.paragraph, d.ref.offset)?.let { e.select(it); e.deleteSelection() }
        } else {
            // Cada cambio hecho dentro de la ecuación queda como un paso de deshacer, para poder
            // deshacerlos uno a uno también después de salir de ella (RF-019, Ocram 2026-12-10).
            val steps = equationPath(d, text)
            if (d.isNew) e.insertEquation(com.procesadortexto.shared.math.LinearMath.parse(steps.first(), equationShortcuts))
            e.batch {
                for (t in steps.drop(if (d.isNew) 1 else 0)) e.replaceEquation(d.ref, com.procesadortexto.shared.math.LinearMath.parse(t, equationShortcuts))
            }
        }
        // El cursor queda detrás de la ecuación, para seguir escribiendo (o donde estaba, si se ha quitado).
        if (!empty) e.select(Selection(DocPos(d.ref.paragraph, d.ref.offset + 1)))
        else if (!d.isNew) e.select(Selection(DocPos(d.ref.paragraph, d.ref.offset)))
        equationEdit = null
        keepView = true
        changed()
        focusRequests++
    }

    /**
     * Textos por los que ha pasado la ecuación hasta [final], en orden y sin repetir, quitando el
     * de partida (y los vacíos del principio de una nueva): cada uno será un paso de deshacer.
     */
    private fun equationPath(d: EquationEdit, final: String): List<String> {
        val out = ArrayList<String>()
        for (t in equationUndo.map { it.text } + final) {
            if (out.isEmpty() && (if (d.isNew) t.isBlank() else t == d.initial)) continue
            if (out.lastOrNull() != t) out += t
        }
        // Sin cambios: una nueva se inserta tal cual; una que ya estaba no deja ningún paso.
        if (out.isEmpty() && d.isNew) out += final
        return out.takeLast(MAX_EQUATION_STEPS)
    }

    /** Cancelar (Esc): el documento queda como estaba antes de abrir la barra. */
    fun cancelEquation() {
        val e = editor
        while (equationSteps > 0 && e != null) {
            e.undo()
            equationSteps--
        }
        equationEdit = null
        keepView = true
        changed()
        focusRequests++
    }

    /** Botón del panel de ecuaciones: va a la barra de ecuación (y la abre si hace falta). */
    fun insertEquationSymbol(text: String) {
        if (equationEdit != null) insertInEquation(text) else openEquation(text)
    }


    // ---------------------------------------------------------- Buscar y reemplazar (RF-013)

    /** Buscar abierto, en el panel de navegación; [findReplace] = también la parte de reemplazar (Ctrl+H). */
    var findOpen by mutableStateOf(false)
    var findReplace by mutableStateOf(false)
    var findQuery by mutableStateOf("")
    var replaceText by mutableStateOf("")
    var findMatchCase by mutableStateOf(false)
    var findWholeWord by mutableStateOf(false)
    var findFocusRequests by mutableIntStateOf(0)

    /** La última búsqueda y sus coincidencias: las piden el documento, el contador y la lista del panel. */
    private var lastFind: Pair<List<Any>, List<Selection>>? = null

    /** Coincidencias resaltadas en el documento, como el panel de búsqueda de Word. */
    fun findMatches(): List<Selection> {
        val e = editor ?: return emptyList()
        @Suppress("UNUSED_VARIABLE") val v = version
        if (!findOpen) return emptyList()
        val asked = listOf(e, e.revision, e.paragraphs, findQuery, findMatchCase, findWholeWord)
        lastFind?.let { (key, found) -> if (key.size == asked.size && key.indices.all { k -> if (k == 0 || k == 2) key[k] === asked[k] else key[k] == asked[k] }) return found }
        return e.findAll(findQuery, findMatchCase, findWholeWord).also { lastFind = asked to it }
    }

    /** Cuál de [all] está seleccionada en el documento, o -1. */
    fun currentMatch(all: List<Selection> = findMatches()): Int {
        val s = editor?.selection ?: return -1
        val k = all.binarySearch { it.start.compareTo(s.start) }
        return if (k >= 0 && all[k].end == s.end) k else -1
    }

    /** Clic en un resultado del panel: queda seleccionado en el documento y a la vista. */
    fun goToMatch(match: Selection) {
        val e = editor ?: return
        if (match.end.paragraph >= e.paragraphs.size || match.end.offset > e.source(match.end.paragraph).text.length) return
        e.select(match)
        changed()
    }

    /** Lo que rodea a [match] en su párrafo, para la lista de resultados. */
    fun matchSnippet(match: Selection): FindSnippet? = editor?.let { e ->
        if (match.end.paragraph >= e.paragraphs.size) null else FindSnippet.of(e.source(match.end.paragraph).text, match.start.offset, match.end.offset)
    }

    /** "3 de 12": la coincidencia seleccionada y el total. */
    fun findStatus(): String {
        val all = findMatches()
        if (findQuery.isEmpty()) return ""
        if (all.isEmpty()) return "Sin resultados"
        val k = currentMatch(all)
        return if (k >= 0) "${k + 1} de ${all.size}" else "${all.size} resultados"
    }

    fun findNext(backward: Boolean = false) {
        val e = editor ?: return
        if (e.findNext(findQuery, findMatchCase, findWholeWord, backward) == null && findQuery.isNotEmpty()) show("No se encuentra \"$findQuery\".")
        changed()
    }

    fun replaceOne() {
        editing { replaceCurrent(findQuery, replaceText, findMatchCase, findWholeWord) }
        changed()
    }

    fun replaceAll() {
        val e = editor ?: return
        if (e.readOnly) return
        val n = e.replaceAll(findQuery, replaceText, findMatchCase, findWholeWord)
        show(if (n == 0) "No se encuentra \"$findQuery\"." else "Se han reemplazado $n coincidencias.")
        // Reemplazar todo no mueve la vista del documento.
        keepView = true
        changed()
    }

    /** Cierra Buscar: en el panel vuelven los títulos, también si estaba oculto o sin fijar (Ocram, 2026-12-27). */
    fun closeFind() {
        findOpen = false
        titlesAfterFind = !shownBars.navigation
        focusRequests++
    }

    /** El panel sigue a la vista, con los títulos, tras una búsqueda; ✕ lo deja como estaba antes de buscar. */
    var titlesAfterFind by mutableStateOf(false)
        private set

    private fun openFind(replace: Boolean) {
        findOpen = true
        findReplace = replace
        // Como Word: lo seleccionado (si es corto y de un párrafo) pasa a ser lo que se busca.
        editor?.let { e ->
            val s = e.selection
            if (!s.isCollapsed && s.start.paragraph == s.end.paragraph) e.selectedText().takeIf { it.length in 1..80 }?.let { findQuery = it }
        }
        findFocusRequests++
        ownFocus = true
    }

    // ---------------------------------------------------------- Cuadro Estilos (RF-062)

    /** Cuadro Estilos abierto. */
    var stylesDialog by mutableStateOf(false)

    /** Cuadros Título y Referencia cruzada (RF-043). */
    var captionDialog by mutableStateOf(false)
    var crossRefDialog by mutableStateOf(false)

    /** Gestores de títulos y de referencias cruzadas (Referencias > Títulos) y los cuadros Modificar. */
    var captionManager by mutableStateOf(false)
    var crossRefManager by mutableStateOf(false)
    var captionEdit by mutableStateOf<DocxEditor.CaptionEntry?>(null)
    var crossRefEdit by mutableStateOf<DocxEditor.RefEntry?>(null)

    /** Lleva el cursor a [offset] del párrafo [paragraph] y lo muestra. */
    fun goToField(paragraph: Int, offset: Int) {
        val e = editor ?: return
        if (paragraph !in e.paragraphs.indices) return
        e.select(Selection(com.procesadortexto.shared.editing.DocPos(paragraph, offset.coerceAtMost(e.paragraphLength(paragraph)))))
        desiredX = null
        keepView = false
        changed()
    }

    fun editCaption(c: DocxEditor.CaptionEntry, label: String, text: String, styleId: String? = null, align: String? = null) {
        captionEdit = null
        editing { editCaption(c, label, text, styleId, align) }
    }

    fun deleteCaption(c: DocxEditor.CaptionEntry) { editing { deleteCaption(c) } }

    fun deleteCrossReference(r: DocxEditor.RefEntry) { editing { deleteCrossReference(r) } }

    fun replaceCrossReference(r: DocxEditor.RefEntry, kind: String, target: DocxEditor.RefTarget, content: DocxEditor.RefContent) {
        crossRefEdit = null
        editing { replaceCrossReference(r, kind, target, content) }
    }

    fun insertCaption(label: String, extra: String, above: Boolean) {
        captionDialog = false
        editing { insertCaption(label, extra, above) }
    }

    /**
     * Rótulos de esta sesión (RF-043): los nuevos que se crean en el cuadro Título y los
     * cambios de nombre, que se suman a los del documento (como la lista de rótulos de Word).
     */
    private val extraCaptionLabels = mutableListOf<String>()
    private val renamedCaptionLabels = mutableMapOf<String, String>()

    fun captionLabels(): List<String> {
        val e = editor ?: return emptyList()
        val all = (e.captionLabels() + extraCaptionLabels).map { l -> renamedCaptionLabels[l.lowercase()] ?: l }
        return all.distinctBy { it.lowercase() }
    }

    /** Problema con el nombre de rótulo [name], o null si vale (el campo SEQ no admite espacios). */
    fun captionLabelProblem(name: String, except: String? = null, allowExisting: Boolean = false): String? {
        val n = name.trim()
        return when {
            n.isEmpty() -> "Escribe un nombre."
            n.any { it.isWhitespace() || it == '"' || it == '\\' } -> "El rótulo no puede tener espacios, comillas ni barras invertidas."
            allowExisting -> null
            captionLabels().any { it.equals(n, ignoreCase = true) && !it.equals(except, ignoreCase = true) } -> "Ya existe un rótulo con ese nombre."
            else -> null
        }
    }

    /** Nuevo rótulo (botón "Nuevo rótulo…" de Word). */
    fun addCaptionLabel(name: String): Boolean {
        if (captionLabelProblem(name) != null) return false
        extraCaptionLabels += name.trim()
        return true
    }

    /**
     * Cambiar el nombre de un rótulo (Ilustración → Figura, RF-043): en todo el documento
     * (campos SEQ y texto delante del número) y en la lista del cuadro.
     */
    fun renameCaptionLabel(old: String, new: String): Boolean {
        val name = new.trim()
        // Se puede renombrar a un rótulo que ya existe: los títulos se unen y se renumeran.
        if (captionLabelProblem(name, except = old, allowExisting = true) != null || name == old) return false
        if (editor?.captionLabels()?.any { it.equals(old, ignoreCase = true) } == true) editing { renameCaptionLabel(old, name) }
        for ((k, v) in renamedCaptionLabels.toMap()) if (v.equals(old, ignoreCase = true)) renamedCaptionLabels[k] = name
        renamedCaptionLabels[old.lowercase()] = name
        extraCaptionLabels.replaceAll { if (it.equals(old, ignoreCase = true)) name else it }
        return true
    }

    fun insertCrossReference(kind: String, target: DocxEditor.RefTarget, content: DocxEditor.RefContent) {
        editing { insertCrossReference(kind, target, content) }
    }

    /** Modificar estilo (o Nuevo estilo si [id] es null) abierto con [form]. */
    data class StyleEdit(val id: String?, val form: com.procesadortexto.shared.editing.StyleForm)

    var styleEdit by mutableStateOf<StyleEdit?>(null)

    /** Estilos de la lista del cuadro (se recalculan al cambiar el documento). */
    fun styleEntries(): List<com.procesadortexto.shared.editing.StyleEntry> = version.let { editor?.styleList() }.orEmpty()

    /** Estilo del cursor, para marcarlo en la lista. */
    fun currentStyleId(): String? = version.let { editor?.currentStyleId() }

    fun applyStyleEntry(id: String) {
        editing { resolveStyleId(id)?.let { applyStyleById(it) } ?: false }
    }

    fun modifyStyle(id: String) {
        val e = editor ?: return
        val real = e.resolveStyleId(id) ?: return
        changed()
        styleEdit = StyleEdit(real, e.styleForm(real) ?: return)
    }

    fun newStyle(character: Boolean = false) {
        styleEdit = StyleEdit(null, editor?.newStyleForm(character) ?: return)
    }

    /** Aceptar en Modificar estilo: cambia el estilo (y, con [forNewDocuments], también estilos.json). */
    /** Nombre repetido al crear o modificar un estilo: se pregunta si sobrescribir el que ya existe. */
    data class StyleOverwrite(val form: com.procesadortexto.shared.editing.StyleForm, val forNewDocuments: Boolean, val existing: com.procesadortexto.shared.editing.StyleEntry)

    var styleOverwrite by mutableStateOf<StyleOverwrite?>(null)

    fun acceptStyle(form: com.procesadortexto.shared.editing.StyleForm, forNewDocuments: Boolean): Boolean {
        val edit = styleEdit ?: return false
        val e = editor ?: return false
        // Ya hay un estilo con ese nombre: preguntar si sobrescribirlo o cancelar (Ocram, 2026-12-11).
        e.styleNamed(form.name, edit.id)?.let { clash ->
            styleOverwrite = StyleOverwrite(form, forNewDocuments, clash)
            return false
        }
        var id: String? = null
        editing { saveStyle(edit.id, form).also { id = it } != null }
        val saved = id ?: return false
        styleEdit = null
        if (forNewDocuments) saveStyleForNewDocuments(saved)
        return true
    }

    fun cancelStyle() {
        styleEdit = null
    }

    /** Sobrescribir: el formulario se guarda en el estilo que ya tenía ese nombre. */
    fun overwriteStyle() {
        val o = styleOverwrite ?: return
        styleOverwrite = null
        val e = editor ?: return
        var id: String? = null
        if (o.existing.character != o.form.character) {
            // De otro tipo: se borra el anterior y se crea el nuevo con ese nombre (Ocram, 2026-12-11).
            val editId = styleEdit?.id
            editing { replaceStyle(o.existing.id, editId, o.form).also { id = it } != null }
        } else {
            editing { resolveStyleId(o.existing.id)?.let { real -> saveStyle(real, o.form.copy(name = o.existing.name)).also { id = it } } != null }
        }
        val saved = id ?: return
        styleEdit = null
        if (o.forNewDocuments) saveStyleForNewDocuments(saved)
        changed()
    }

    /** Cancelar la sobrescritura: se vuelve al cuadro del estilo para cambiar el nombre. */
    fun cancelOverwrite() {
        styleOverwrite = null
    }

    /** Duplicar estilo (RF-062). */
    fun duplicateStyleEntry(id: String): String? {
        var created: String? = null
        editing { duplicateStyle(id).also { created = it } != null }
        return created
    }

    /** Fuentes y colores que ofrece Modificar estilo (los mismos que la cinta). */
    val styleFonts: List<String> get() = fontNames
    val styleColors: List<Pair<String, String>> get() = Menus.FONT_COLORS

    /** "Documentos nuevos basados en esta plantilla": el estilo pasa también a estilos.json (RF-062). */
    private fun saveStyleForNewDocuments(id: String) {
        val spec = editor?.styleSpecOf(id) ?: return
        try {
            val text = storage.read(AppConfig.ESTILOS) ?: com.procesadortexto.shared.config.Defaults.ESTILOS
            val updated = com.procesadortexto.shared.config.StylesConfig.upsertStyle(text, spec)
            // Solo se guarda si el archivo sigue siendo válido.
            com.procesadortexto.shared.config.StylesConfig.parse(Json.parse(updated))
            storage.write(AppConfig.ESTILOS, updated)
            loadConfig()
            InstanceRegistry.configChanged(this)
            show("Estilo ${spec.name} guardado también en estilos.json para documentos nuevos.")
        } catch (e: Exception) {
            show("No se ha podido guardar el estilo en estilos.json: ${e.message}", true)
        }
    }

    fun deleteStyleEntry(id: String) {
        editing { deleteStyle(id) }
    }

    fun updateStyleFromSelection(id: String) {
        editing { resolveStyleId(id)?.let { updateStyleToMatchSelection(it) } ?: false }
    }

    // ---------------------------------------------------------- Cuadro Párrafo y brocha (RF-008, RF-039)

    /** Cuadro Párrafo abierto con estos valores iniciales, o null. */
    var paragraphDialog by mutableStateOf<DocxEditor.ParagraphFormat?>(null)

    /** La vista previa del cuadro Párrafo ha dejado un paso de deshacer que hay que quitar al cambiarla. */
    private var paragraphPreviewed = false

    /** Vista previa en vivo (RF-008): deshace la anterior y aplica [f]; null = como estaba. */
    fun previewParagraphFormat(f: DocxEditor.ParagraphFormat?) {
        val e = editor ?: return
        if (e.readOnly) return
        if (paragraphPreviewed) {
            e.undo()
            paragraphPreviewed = false
        }
        if (f != null) {
            val depth = e.undoDepth
            e.applyParagraphFormat(f)
            paragraphPreviewed = e.undoDepth > depth
        }
        keepView = true
        changed()
    }

    /** Aceptar: lo que se ve en la vista previa se queda (un paso de deshacer). */
    fun acceptParagraphFormat() {
        paragraphPreviewed = false
        paragraphDialog = null
        focusRequests++
    }

    /** Cancelar o Esc: se quita la vista previa y el párrafo queda como estaba. */
    fun cancelParagraphFormat() {
        previewParagraphFormat(null)
        paragraphDialog = null
        focusRequests++
    }

    /** Brocha armada: la próxima selección con el ratón o el dedo recibe el formato copiado. */
    var brushArmed by mutableStateOf(false)

    /** Con la brocha armada, al soltar el ratón (o tocar) se pega el formato, como en Word. */
    private fun applyBrush() {
        if (styleBrushArmed) {
            styleBrushArmed = false
            show(null)
            editing { pasteStyle() }
            return
        }
        if (!brushArmed) return
        brushArmed = false
        show(null)
        editing { pasteFormat() }
    }

    /** Brocha de Copiar estilo (RF-055) armada: la próxima selección recibe el estilo copiado. */
    var styleBrushArmed by mutableStateOf(false)

    // ---------------------------------------------------------- Símbolos y navegación (RF-042, RF-017)

    /** Cuadro Insertar símbolo abierto. */
    var symbolDialogOpen by mutableStateOf(false)

    /** Inserta [symbol] en el cursor y lo pone el primero de los usados recientemente (interfaz.json). */
    fun insertSymbol(symbol: String) {
        if (!editing { insertSymbol(symbol) }) return
        val recent = (listOf(symbol) + ui.recentSymbols.filter { it != symbol }).take(UiConfig.MAX_RECENT_SYMBOLS)
        if (recent != ui.recentSymbols) saveUi(ui.copy(recentSymbols = recent))
    }

    /** Títulos del panel de navegación; se recalculan con cada cambio del documento. */
    fun headings(): List<DocxEditor.Heading> = version.let { editor?.headings().orEmpty() }

    /** Clic en un título del panel: el cursor va a su principio y el documento salta a él, como en Word. */
    fun goToHeading(h: DocxEditor.Heading) {
        val e = editor ?: return
        if (h.paragraph >= e.paragraphs.size) return
        // En el modo visualización se mueve la página HTML; el cursor del documento se queda donde estaba.
        if (viewing) {
            showInView(h.paragraph)
            return
        }
        e.select(Selection(DocPos(h.paragraph, 0)))
        desiredX = null
        changed()
        focusRequests++
    }

    /**
     * Línea guía mientras se arrastra un marcador de la regla (RF-054), en píxeles desde el
     * borde izquierdo de la vista; se dibuja de arriba abajo sobre el documento, como en Word.
     */
    var rulerGuide by mutableStateOf<Float?>(null)

    /** Medida que se enseña junto a la guía de la regla (p. ej. "Sangría izquierda: 2,25 cm"). */
    var rulerGuideLabel by mutableStateOf<String?>(null)

    /** Sangrías arrastradas en la regla (RF-054), en puntos; un solo paso de deshacer. */
    fun applyIndents(left: Float?, firstLine: Float?, right: Float?) {
        editing { setIndents(left, firstLine, right) }
        focusRequests++
    }

    /** Pluma de bordes de la pestaña Tabla (estilo, grosor y color), como en Word. */
    var borderPen by mutableStateOf(DocxEditor.BorderPen())

    /** Cuadro de números abierto (dividir celdas, ancho, alto, sangría), o null. */
    var numberPrompt by mutableStateOf<NumberPrompt?>(null)

    // ---------------------------------------------------------- Modo visualización (RF-063)

    private var viewMode by mutableStateOf(false)

    /** Se está leyendo el documento en HTML, sin editarlo. */
    val viewing: Boolean get() = viewMode && doc != null

    /**
     * Barras fijas en el modo visualización: al entrar, ninguna (salen por su borde). El menú ☰ cambia
     * estas y [viewVisible] solo mientras se lee; las de la edición (interfaz.json) no cambian.
     */
    private var viewPinned by mutableStateOf(NO_BARS)
    private var viewVisible by mutableStateOf(NO_BARS)

    private val editingBars get() = ShownBars(ui.topBar, ui.toolBar, ui.bottomBar, ui.navigationPane)

    /** Barras que no están ocultas, fijas o no: la casilla de "Ver barra…". */
    val visibleBars: ShownBars
        get() = if (viewing) viewVisible else editingBars

    /** El pin de cada barra (RF-063). */
    val pinnedBars: ShownBars
        get() = if (viewing) viewPinned else ShownBars(ui.topBarPinned, ui.toolBarPinned, ui.bottomBarPinned, ui.navigationPinned)

    /** Barras fijas de lo que se está viendo: la edición o la lectura. */
    val shownBars: ShownBars get() = visibleBars and pinnedBars

    /** Barras sin fijar: salen al llevar el ratón a su lado o al pulsarlo. */
    val autoBars: ShownBars get() = visibleBars and !pinnedBars

    private fun setBars(visible: ShownBars = visibleBars, pinned: ShownBars = pinnedBars) {
        titlesAfterFind = false
        if (viewing) {
            viewVisible = visible
            viewPinned = pinned
        } else saveUi(
            ui.copy(
                topBar = visible.top, toolBar = visible.tools, bottomBar = visible.bottom,
                topBarPinned = pinned.top, toolBarPinned = pinned.tools, bottomBarPinned = pinned.bottom,
                navigationPane = visible.navigation, navigationPinned = pinned.navigation,
            ),
        )
    }

    /** Sitio de la página HTML al que ir. */
    var viewTarget by mutableStateOf<HtmlTarget?>(null)
        private set

    /** Zoom del texto en el modo visualización; el del documento paginado ([zoom]) no cambia. */
    private var viewZoom by mutableFloatStateOf(1f)

    /** Zoom de lo que se está viendo: es el que mueve la barra inferior (RF-036). */
    var shownZoom: Float
        get() = if (viewing) viewZoom else zoom
        set(value) {
            if (viewing) viewZoom = value else zoom = value
        }

    private fun showInView(paragraph: Int) {
        viewTarget = HtmlTarget(com.procesadortexto.shared.export.HtmlPage.paragraphId(paragraph), (viewTarget?.request ?: 0) + 1)
    }

    /** Pasa al modo visualización, por la página que se estaba viendo, o vuelve a la edición donde se dejó. */
    fun toggleViewMode() {
        val e = editor ?: return
        if (viewing) {
            viewMode = false
            return
        }
        // Lo que esté a medias en el documento se cierra antes.
        if (equationEdit != null) cancelEquation()
        if (cropMode) endCrop()
        if (findOpen) closeFind()
        titlesAfterFind = false
        if (e.story != null) e.exitStory()
        brushArmed = false
        styleBrushArmed = false
        contextMenuAt = null
        viewVisible = editingBars
        viewPinned = NO_BARS
        viewMode = true
        viewTarget = null
        val page = listState.firstVisibleItemIndex
        if (page > 0) e.pages.getOrNull(page)?.items?.firstNotNullOfOrNull { it as? CaretLine }?.let { showInView(it.paragraph) }
        changed()
    }

    /** El documento como página HTML (se crea fuera del hilo de la interfaz). */
    suspend fun htmlPage(d: OpenDocument): com.procesadortexto.shared.export.HtmlPage {
        val fonts = DocumentFonts.catalog(storage)
        val e = d.editor
        val levels = e.headings().associate { it.paragraph to it.level }
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.procesadortexto.shared.export.HtmlExport(e.model, e.document, fonts, levels, d.name).build()
        }
    }

    /** Botones de la cinta: en el modo visualización, los que editan se ven atenuados. */
    val shownHandlers: Map<String, CommandHandler>
        get() = if (viewing) viewHandlers else handlers
    private val viewHandlers by lazy {
        handlers.mapValues { (id, h) -> if (id in VIEW_COMMANDS) h else CommandHandler(enabled = { false }, checked = h.checked, menu = h.menu, text = h.text) }
    }

    // ---------------------------------------------------------- Hipervínculos (RF-037, DOCX-008)

    /** Cuadro Insertar/Modificar hipervínculo abierto, o null. */
    var hyperlinkPrompt by mutableStateOf<HyperlinkPrompt?>(null)

    /** Abre una dirección web o de correo en el navegador del sistema (lo pone App). */
    var uriOpener: ((String) -> Unit)? = null

    /** Vínculo en el cursor (o que contiene toda la selección), o null. */
    private fun hyperlinkAtSelection(): DocxEditor.HyperlinkInfo? {
        val e = editor ?: return null
        val s = e.selection
        return e.hyperlinkAt(s.start)?.takeIf { s.isCollapsed || (it.range.start <= s.start && s.end <= it.range.end) }
    }

    fun openHyperlinkDialog() {
        val e = editor ?: return
        val link = hyperlinkAtSelection()
        val s = e.selection
        hyperlinkPrompt = when {
            link != null -> HyperlinkPrompt(link.text, link.address, editing = true)
            s.start.paragraph == s.end.paragraph -> HyperlinkPrompt(e.selectedText(), "", editing = false)
            else -> HyperlinkPrompt("", "", editing = false)
        }
        ownFocus = true
    }

    fun acceptHyperlink(text: String, address: String) {
        editing { setHyperlink(text, address) }
        focusRequests++
    }

    fun removeHyperlink() {
        editing { removeHyperlink() }
        focusRequests++
    }

    /** Sigue un vínculo (Ctrl+clic, como Word): un marcador lleva a su sitio; lo demás se abre fuera. */
    fun followHyperlink(link: DocxEditor.HyperlinkInfo) {
        val e = editor ?: return
        if (link.address.startsWith("#")) {
            val pos = e.bookmarkPosition(link.address.substring(1))
            if (pos == null) {
                show("No se encuentra el marcador ${link.address.substring(1)}.")
                return
            }
            e.select(Selection(pos))
            desiredX = null
            // Ir al destino sí mueve la vista (aunque haya sido con un clic).
            keepView = false
            changed()
            return
        }
        val opener = uriOpener
        if (opener == null) show("No se puede abrir ${link.address}.") else opener(link.address)
    }

    private fun hyperlinkCommands(m: MutableMap<String, CommandHandler>) {
        m["hipervinculo"] = CommandHandler(enabled = { canEdit() }) { openHyperlinkDialog() }
        m["abrirVinculo"] = CommandHandler(enabled = { hyperlinkAtSelection() != null }) { hyperlinkAtSelection()?.let { followHyperlink(it) } }
        // Referencias > Índice (RF-018).
        m["indice"] = CommandHandler(enabled = { canEdit() }) { editing { insertTableOfContents() } }
        m["actualizarIndice"] = CommandHandler(enabled = { canEdit() && editor?.hasTableOfContents() == true }) { editing { updateTableOfContents() } }
        m["quitarVinculo"] = CommandHandler(enabled = { canEdit() && hyperlinkAtSelection() != null }) { editing { removeHyperlink() } }
    }

    /** Disposición > Saltos y Página (RF-029, RF-030, DOCX-007), como en Word. */
    private fun pageCommands(m: MutableMap<String, CommandHandler>) {
        val cm = 72f / 2.54f
        val edit = { canEdit() }
        m["saltoColumna"] = CommandHandler(enabled = edit) { editing { insertColumnBreak() } }
        m["saltoSeccionPagina"] = CommandHandler(enabled = edit) { editing { insertSectionBreak(continuous = false) } }
        m["saltoSeccionContinuo"] = CommandHandler(enabled = edit) { editing { insertSectionBreak(continuous = true) } }
        fun current() = version.let { editor?.currentSection() }
        for ((id, n) in listOf("unaColumna" to 1, "dosColumnas" to 2, "tresColumnas" to 3)) {
            m[id] = CommandHandler(enabled = edit, checked = { current()?.columns == n }) { editing { setColumns(n) } }
        }
        fun near(a: Float, b: Float) = kotlin.math.abs(a - b) < 1f
        m["margenes"] = CommandHandler(
            enabled = edit,
            menu = {
                val c = current()
                Menus.MARGINS.map { (name, v) ->
                    val (t, b, l, r) = v.map { it * cm }
                    MenuOption(
                        "$name   ${v.joinToString(" · ") { formatNumber(it, false) }} cm",
                        checked = c != null && near(c.marginTop, t) && near(c.marginBottom, b) && near(c.marginLeft, l) && near(c.marginRight, r),
                    ) { editing { setMargins(t, b, l, r) } }
                } + MenuOption("Márgenes personalizados…") {
                    val c2 = current() ?: return@MenuOption
                    numberPrompt = NumberPrompt(
                        "Márgenes (cm)",
                        listOf(
                            NumberField("Superior", c2.marginTop / cm, 0f, 50f),
                            NumberField("Inferior", c2.marginBottom / cm, 0f, 50f),
                            NumberField("Izquierdo", c2.marginLeft / cm, 0f, 50f),
                            NumberField("Derecho", c2.marginRight / cm, 0f, 50f),
                        ),
                    ) { v -> editing { setMargins(v[0] * cm, v[1] * cm, v[2] * cm, v[3] * cm) }; focusRequests++ }
                }
            },
        )
        m["orientacion"] = CommandHandler(
            enabled = edit,
            menu = {
                val landscape = current()?.let { it.pageWidth > it.pageHeight } == true
                listOf(
                    MenuOption("Vertical", checked = !landscape) { editing { setLandscape(false) } },
                    MenuOption("Horizontal", checked = landscape) { editing { setLandscape(true) } },
                )
            },
        )
        m["tamanoPapel"] = CommandHandler(
            enabled = edit,
            menu = {
                val c = current()
                Menus.PAPER.map { (name, wh) ->
                    val (w, h) = wh.first * cm to wh.second * cm
                    val isIt = c != null && ((near(c.pageWidth, w) && near(c.pageHeight, h)) || (near(c.pageWidth, h) && near(c.pageHeight, w)))
                    MenuOption("$name   ${formatNumber(wh.first, false)} × ${formatNumber(wh.second, false)} cm", checked = isIt) {
                        editing { setPaperSize(w, h) }
                    }
                }
            },
        )
    }

    /** Pestaña Tabla (RF-011): celdas, bordes, tamaño y tabla. */
    private fun tableCommands(m: MutableMap<String, CommandHandler>) {
        val inTable = { canEdit() && version.let { editor?.inTable() == true } }
        fun prompt(title: String, fields: List<NumberField>, accept: DocxEditor.(List<Float>) -> Boolean) {
            numberPrompt = NumberPrompt(title, fields) { values -> editing { accept(values) }; focusRequests++ }
        }
        m["combinarCeldas"] = CommandHandler(enabled = { inTable() && version.let { editor?.canMergeCells() == true } }) { editing { mergeCells() } }
        m["dividirCeldas"] = CommandHandler(enabled = inTable) {
            val (c, r) = editor?.splitCellsDefaults() ?: (2 to 1)
            prompt(
                "Dividir celdas",
                listOf(NumberField("Número de columnas", c.toFloat(), 1f, 63f, integer = true), NumberField("Número de filas", r.toFloat(), 1f, 63f, integer = true)),
            ) { splitCells(it[0].toInt(), it[1].toInt()) }
        }
        m["alineacionCelda"] = CommandHandler(
            enabled = inTable,
            menu = {
                val current = version.let { editor?.cellAlignment() }
                Menus.CELL_ALIGNMENTS.map { (label, v, h) ->
                    MenuOption(label, checked = current == (v to h)) { editing { setCellAlignment(v, h) } }
                }
            },
        )
        m["sombreadoCelda"] = CommandHandler(
            enabled = inTable,
            menu = {
                val current = version.let { editor?.cellShading() }
                (Menus.SHADING + Menus.FONT_COLORS).map { (name, hex) ->
                    MenuOption(name, checked = current.equals(hex, ignoreCase = true), swatch = 0xFF000000L or hex.toLong(16)) { editing { setCellShading(hex) } }
                } + MenuOption("Sin color", checked = current == null) { editing { setCellShading(null) } }
            },
        )
        m["estiloBorde"] = CommandHandler(
            enabled = inTable,
            text = { Menus.BORDER_STYLES.firstOrNull { it.second == borderPen.style }?.first },
            menu = {
                Menus.BORDER_STYLES.map { (label, v) -> MenuOption(label, checked = borderPen.style == v) { borderPen = borderPen.copy(style = v) } }
            },
        )
        m["grosorBorde"] = CommandHandler(
            enabled = inTable,
            text = { Menus.BORDER_SIZES.firstOrNull { it.second == borderPen.size }?.first },
            menu = {
                Menus.BORDER_SIZES.map { (label, v) -> MenuOption(label, checked = borderPen.size == v) { borderPen = borderPen.copy(size = v) } }
            },
        )
        m["colorBorde"] = CommandHandler(
            enabled = inTable,
            menu = {
                listOf(MenuOption("Automático", checked = borderPen.color == "auto", swatch = 0xFF000000) { borderPen = borderPen.copy(color = "auto") }) +
                    Menus.FONT_COLORS.map { (name, hex) ->
                        MenuOption(name, checked = borderPen.color.equals(hex, ignoreCase = true), swatch = 0xFF000000L or hex.toLong(16)) {
                            borderPen = borderPen.copy(color = hex)
                        }
                    }
            },
        )
        m["bordesTabla"] = CommandHandler(
            enabled = inTable,
            menu = {
                Menus.BORDER_TARGETS.map { (label, target) -> MenuOption(label) { editing { applyCellBorders(target, borderPen) } } } +
                    MenuOption("Toda la tabla: todos los bordes") { editing { applyTableBorders(borderPen) } } +
                    MenuOption("Toda la tabla: sin bordes") { editing { applyTableBorders(null) } }
            },
        )
        m["anchoColumna"] = CommandHandler(enabled = inTable) {
            prompt("Ancho de columna", listOf(NumberField("Ancho (cm)", editor?.columnWidthCm() ?: 3f, 0.05f, 55.87f))) { setColumnWidth(it[0]) }
        }
        m["altoFila"] = CommandHandler(enabled = inTable) {
            prompt("Alto de fila", listOf(NumberField("Alto mínimo (cm), 0 = automático", editor?.rowHeightCm() ?: 0f, 0f, 55.87f))) { setRowHeight(it[0]) }
        }
        m["distribuirColumnas"] = CommandHandler(enabled = inTable) { editing { distributeColumns() } }
        m["ajustarContenido"] = CommandHandler(enabled = inTable) { editing { autofitContents() } }
        m["alineacionTabla"] = CommandHandler(
            enabled = inTable,
            menu = {
                val current = version.let { editor?.tableAlignment() }
                listOf("Izquierda" to "left", "Centro" to "center", "Derecha" to "right").map { (label, v) ->
                    MenuOption(label, checked = current == v) { editing { setTableAlignment(v) } }
                }
            },
        )
        m["sangriaTabla"] = CommandHandler(enabled = inTable) {
            prompt("Sangría de la tabla", listOf(NumberField("Desde la izquierda (cm)", editor?.tableIndentCm() ?: 0f, -55.87f, 55.87f))) { setTableIndent(it[0]) }
        }
        m["filaEncabezado"] = CommandHandler(enabled = inTable, checked = { version.let { editor?.isHeaderRow() == true } }) { editing { toggleHeaderRows() } }
    }

    private fun buildHandlers(): Map<String, CommandHandler> {
        val m = LinkedHashMap<String, CommandHandler>()
        val hasDoc = { doc != null }
        fun toggle(id: String, t: Toggle) {
            m[id] = CommandHandler(enabled = ::canEdit, checked = { version.let { editor?.isActive(t) } }) { editing { toggle(t) } }
        }
        fun align(id: String, a: ParagraphAlign, al: Alignment) {
            m[id] = CommandHandler(enabled = ::canEdit, checked = { version.let { editor?.currentAlignment() == al } }) { editing { align(a) } }
        }
        m["nuevo"] = CommandHandler { newDocument() }
        // Cada documento abierto va a su pestaña (RF-044): el actual no se cierra ni se pierde.
        m["abrir"] = CommandHandler { files.pickFileToOpen { it?.let { f -> open(f, ask = false) } } }
        m["guardar"] = CommandHandler(enabled = hasDoc) { save() }
        m["guardarComo"] = CommandHandler(enabled = hasDoc) { saveAs() }
        // Plantillas (RF-041).
        m["nuevoDesdePlantilla"] = CommandHandler { files.pickFileToOpen { it?.let { f -> open(f, ask = false, asTemplate = true) } } }
        m["guardarComoPlantilla"] = CommandHandler(enabled = hasDoc) { saveAsTemplate() }
        // PDF (RF-026, RF-049): las mismas páginas que se ven, sin marcas ni cursor.
        m["imprimirPdf"] = CommandHandler(enabled = hasDoc) { printToPdf() }
        m["exportarPdf"] = CommandHandler(enabled = hasDoc) { exportPdf() }
        m["imprimir"] = CommandHandler(enabled = hasDoc) { printDocument() }
        m["historialVersiones"] = CommandHandler(enabled = hasDoc) { openHistory() }
        // Documentos recientes (RF-040): menú con los últimos abiertos o guardados.
        m["recientes"] = CommandHandler(menu = {
            val list = recentDocuments()
            list.map { r -> MenuOption(r.name + (if (r.place.isNotEmpty()) "  ·  " + r.place else ""), remove = { removeRecent(r) }) { openRecent(r) } } +
                (if (list.isNotEmpty()) listOf(MenuOption("Borrar la lista de recientes…") { confirmClearRecents = true }) else emptyList())
                .ifEmpty { listOf(MenuOption("(ninguno todavía)") {}) }
        })
        m["opciones"] = CommandHandler {
            optionsTab = OptionsTab.TOP
            optionsOpen = true
        }
        m["recargarConfiguracion"] = CommandHandler { reloadConfig() }
        m["archivosConfiguracion"] = CommandHandler { configFilesDialog = true }
        // Documentos en pestañas (RF-044) y ventanas (RF-051).
        m["cambiarDocumento"] = CommandHandler(enabled = { docs.size > 1 }) { nextDocument() }
        m["documentosAbiertos"] = CommandHandler(
            menu = {
                docs.mapIndexed { i, d ->
                    MenuOption((if (d.editor.modified) "• " else "") + d.name, checked = d === doc, remove = { closeDocument(d) }) { switchTo(i) }
                }
            },
        )
        m["cerrarDocumento"] = CommandHandler(enabled = { doc != null }) { closeDocument() }
        m["nuevaVentana"] = CommandHandler(enabled = { InstanceRegistry.openWindow != null }) { InstanceRegistry.openWindow?.invoke(null, null) }
        // Vista doble (Ocram, 2026-12-23): dos pestañas a la vez en la misma ventana.
        m["vistaDoble"] = CommandHandler(
            enabled = { !viewing && docs.size > 1 && doc != null },
            checked = { splitDocs != null },
        ) { if (splitDocs != null) closeSplit() else doc?.let(::neighbourForSplit)?.let(::addToSplit) }
        // El documento activo, a otra ventana ya abierta, como pestaña (Ocram, 2026-12-23).
        m["pasarAVentana"] = CommandHandler(
            enabled = { !viewing && doc != null && InstanceRegistry.others(this).isNotEmpty() },
            menu = { otherWindows.map { (name, w) -> MenuOption(name) { doc?.let { moveToWindow(it, w) } } } },
        )
        // Dentro de una ecuación, deshacer y rehacer van paso a paso por lo escrito en ella (RF-019).
        m["deshacer"] = CommandHandler(enabled = { version.let { equationEdit != null || editor?.canUndo == true } }) {
            if (equationEdit != null) undoInEquation() else editing { undo() }
        }
        m["rehacer"] = CommandHandler(enabled = { version.let { equationEdit != null || editor?.canRedo == true } }) {
            if (equationEdit != null) undoInEquation(redo = true) else editing { redo() }
        }
        m["copiar"] = CommandHandler(enabled = hasDoc) { copy() }
        m["cortar"] = CommandHandler(enabled = ::canEdit) { cut() }
        m["pegar"] = CommandHandler(enabled = ::canEdit) { paste() }
        // Pegado especial (RF-039): las tres opciones de pegar de Word.
        m["pegadoEspecial"] = CommandHandler(
            enabled = ::canEdit,
            menu = {
                listOf(
                    MenuOption("Mantener formato de origen") { paste(PasteMode.KEEP_SOURCE) },
                    MenuOption("Combinar formato") { paste(PasteMode.MERGE) },
                    MenuOption("Mantener solo texto") { paste(PasteMode.TEXT_ONLY) },
                )
            },
        )
        m["seleccionarTodo"] = CommandHandler(enabled = hasDoc) { editor?.let { it.select(it.selectAll()); changed() } }
        // Buscar y reemplazar (RF-013).
        m["buscar"] = CommandHandler(enabled = hasDoc, checked = { findOpen && !findReplace }) { openFind(replace = false) }
        m["reemplazar"] = CommandHandler(enabled = { canEdit() }, checked = { findOpen && findReplace }) { openFind(replace = true) }
        // Cuadro Párrafo (RF-008).
        m["parrafo"] = CommandHandler(enabled = { canEdit() }) { paragraphDialog = editor?.currentParagraphFormat() }
        // Copiar formato (RF-039): la brocha copia y espera la próxima selección; Ctrl+Mayús+V lo pega.
        m["copiarFormato"] = CommandHandler(enabled = { canEdit() }, checked = { brushArmed }) {
            if (brushArmed) {
                brushArmed = false
            } else if (editor?.copyFormat() == true) {
                styleBrushArmed = false
                brushArmed = true
                show("Copiar formato: selecciona el texto que debe tomar el formato (Esc para cancelar).")
            }
        }
        // Copiar estilo (RF-055): como la brocha, pero con los estilos con nombre.
        m["copiarEstilo"] = CommandHandler(enabled = { canEdit() }, checked = { styleBrushArmed }) {
            if (styleBrushArmed) {
                styleBrushArmed = false
                show(null)
            } else if (editor?.copyStyle() == true) {
                brushArmed = false
                styleBrushArmed = true
                show("Copiar estilo (${editor?.copiedStyleName ?: "Normal"}): selecciona dónde aplicarlo (Esc para cancelar).")
            }
        }
        m["pegarFormato"] = CommandHandler(enabled = { canEdit() && version.let { editor?.hasCopiedFormat == true } }) {
            brushArmed = false
            editing { pasteFormat() }
        }
        toggle("negrita", Toggle.BOLD)
        toggle("cursiva", Toggle.ITALIC)
        toggle("subrayado", Toggle.UNDERLINE)
        toggle("tachado", Toggle.STRIKE)
        toggle("subindice", Toggle.SUBSCRIPT)
        toggle("superindice", Toggle.SUPERSCRIPT)
        align("alinearIzquierda", ParagraphAlign.LEFT, Alignment.LEFT)
        align("centrar", ParagraphAlign.CENTER, Alignment.CENTER)
        align("alinearDerecha", ParagraphAlign.RIGHT, Alignment.RIGHT)
        align("justificar", ParagraphAlign.JUSTIFY, Alignment.JUSTIFY)
        // Formato de carácter con menú (RF-007) y borrar formato (RF-016).
        fun props() = version.let { editor?.currentRunProps() }
        m["fuente"] = CommandHandler(
            enabled = ::canEdit,
            text = { props()?.fontName },
            menu = {
                val current = props()?.fontName
                (fontNames + listOfNotNull(current?.takeIf { it !in fontNames })).map { name ->
                    MenuOption(name, checked = name == current, separatorBefore = name == ownFonts.firstOrNull()) { editing { setFont(name) } }
                }
            },
        )
        m["tamanoFuente"] = CommandHandler(
            enabled = ::canEdit,
            text = { props()?.sizePt?.let { Menus.formatPoints(it) } },
            menu = {
                val current = props()?.sizePt
                WORD_FONT_SIZES.map { pt -> MenuOption(Menus.formatPoints(pt), checked = pt == current) { editing { setSize(pt) } } }
            },
        )
        m["aumentarTamano"] = CommandHandler(enabled = ::canEdit) { editing { growFont(true) } }
        m["reducirTamano"] = CommandHandler(enabled = ::canEdit) { editing { growFont(false) } }
        m["colorFuente"] = CommandHandler(
            enabled = ::canEdit,
            menu = {
                val current = props()?.color
                listOf(MenuOption("Automático", checked = current == null, swatch = 0xFF000000) { editing { setColor(null) } }) +
                    Menus.FONT_COLORS.map { (name, hex) ->
                        val argb = 0xFF000000L or hex.toLong(16)
                        MenuOption(name, checked = current == argb, swatch = argb) { editing { setColor(hex) } }
                    }
            },
        )
        m["resaltado"] = CommandHandler(
            enabled = ::canEdit,
            menu = {
                val current = props()?.highlight
                Menus.HIGHLIGHTS.map { (name, value) ->
                    val argb = Ooxml.highlightColor(value)
                    MenuOption(name, checked = argb != null && current == argb, swatch = argb) { editing { setHighlight(value) } }
                } + MenuOption("Sin color", checked = current == null) { editing { setHighlight(null) } }
            },
        )
        m["borrarFormato"] = CommandHandler(enabled = ::canEdit) { editing { clearFormatting() } }
        // Formato de párrafo (RF-008) y marcas de formato (RF-031).
        m["aumentarSangria"] = CommandHandler(enabled = ::canEdit) { editing { indent(true) } }
        m["disminuirSangria"] = CommandHandler(enabled = ::canEdit) { editing { indent(false) } }
        m["interlineado"] = CommandHandler(
            enabled = ::canEdit,
            menu = {
                val current = version.let { editor?.currentLineSpacing() }
                Menus.LINE_SPACINGS.map { v ->
                    MenuOption(Menus.formatPoints(v).let { if ('.' in it || ',' in it) it else "$it,0" }, checked = current != null && kotlin.math.abs(current - v) < 0.01f) {
                        editing { setLineSpacing(v) }
                    }
                }
            },
        )
        // Tablas (RF-011): insertar con filas y columnas, y la pestaña Tabla.
        m["tabla"] = CommandHandler(enabled = ::canEdit) { insertTableOpen = true }
        // Encabezados y pies (RF-033): se escriben en su sitio, como con el doble clic de Word.
        m["encabezado"] = CommandHandler(enabled = ::canEdit) { editing { enterStory(cursorPage(), header = true) } }
        m["piePagina"] = CommandHandler(enabled = ::canEdit) { editing { enterStory(cursorPage(), header = false) } }
        m["numeroPagina"] = CommandHandler(
            enabled = ::canEdit,
            menu = {
                // Solo hay un número de página: elegir otra posición lo mueve y volver a pulsar la marcada lo quita.
                val pos = editor?.pageNumberPosition()
                listOfNotNull(
                    MenuOption("Principio de página", checked = pos == true) {
                        editing { if (pos == true) removePageNumbers() else addPageNumber(cursorPage(), top = true) }
                    },
                    MenuOption("Final de página", checked = pos == false) {
                        editing { if (pos == false) removePageNumbers() else addPageNumber(cursorPage(), top = false) }
                    },
                    // Como Word: "Posición actual" solo dentro del encabezado o pie.
                    MenuOption("Posición actual") { editing { pageNumberAtCursor() } }.takeIf { editor?.story != null },
                    MenuOption("Quitar números de página") { editing { removePageNumbers() } }.takeIf { pos != null },
                )
            },
        )
        val inStory = { canEdit() && version.let { editor?.story != null } }
        m["primeraPaginaDiferente"] = CommandHandler(enabled = inStory, checked = { version.let { editor?.differentFirstPage() } }) {
            editing { setDifferentFirstPage(!differentFirstPage()) }
        }
        m["paresImparesDiferentes"] = CommandHandler(enabled = inStory, checked = { version.let { editor?.differentOddEven() } }) {
            editing { setDifferentOddEven(!differentOddEven()) }
        }
        m["cerrarEncabezado"] = CommandHandler(enabled = inStory) {
            editor?.exitStory()
            changed()
        }
        m["imagen"] = CommandHandler(enabled = ::canEdit) { files.pickImage { it?.let { f -> insertImages(listOf(f)) } } }
        val onImage = { canEdit() && version.let { editor?.selectedImage() != null } }
        m["ajusteTexto"] = CommandHandler(
            enabled = onImage,
            menu = {
                val current = editor?.selectedImageWrap()
                WRAP_OPTIONS.map { (wrap, label) -> MenuOption(label, checked = current == wrap) { editing { setImageWrap(wrap) } } }
            },
        )
        // Recortar (RF-027): como en Word, tiradores de recorte que se arrastran con el ratón o el dedo.
        val onPicture = { onImage() && editor?.selectedImageCrop() != null && editor?.shapeSelected() == false }
        m["recortar"] = CommandHandler(enabled = onPicture, checked = { cropMode }) { if (cropMode) endCrop() else startCrop() }
        m["recortarMedidas"] = CommandHandler(enabled = onPicture) { openCrop() }
        m["bordeImagen"] = CommandHandler(enabled = { onImage() && editor?.canOutlineSelected() == true }) { openImageBorder() }
        // Relleno de una forma (DOCX-013), con los colores de Word.
        m["rellenoForma"] = CommandHandler(
            enabled = { onImage() && editor?.canFillShape() == true },
            menu = {
                val current = version.let { editor?.shapeFill() }
                (listOf("Blanco" to "FFFFFF") + Menus.FONT_COLORS).map { (name, hex) ->
                    val argb = 0xFF000000L or hex.toLong(16)
                    MenuOption(name, checked = current == argb, swatch = argb) { editing { setShapeFill(hex) } }
                } + MenuOption("Sin relleno", checked = current == null, separatorBefore = true) { editing { setShapeFill(null) } }
            },
        )
        m["tamanoImagen"] = CommandHandler(enabled = { canEdit() && version.let { editor?.selectedImage() != null } }) { openImageSize() }
        fun table(id: String, op: DocxEditor.() -> Boolean) {
            m[id] = CommandHandler(enabled = { canEdit() && version.let { editor?.inTable() == true } }) { editing(op) }
        }
        table("insertarFilaArriba") { insertRow(below = false) }
        table("insertarFilaAbajo") { insertRow(below = true) }
        table("insertarColumnaIzquierda") { insertColumn(right = false) }
        table("insertarColumnaDerecha") { insertColumn(right = true) }
        table("eliminarFila") { deleteRows() }
        table("eliminarColumna") { deleteColumn() }
        table("eliminarTabla") { deleteTable() }
        tableCommands(m)
        // Estilos y listas (RF-009, RF-010).
        m["estilos"] = CommandHandler(
            enabled = ::canEdit,
            text = {
                version.let { editor?.currentStyleWordName() }?.let { w -> config.styles.byWordName(w)?.name ?: w }
            },
            menu = {
                val current = version.let { editor?.currentStyleWordName() }
                val fromConfig = config.styles.styles.filter { !it.character }.map { st ->
                    MenuOption(st.name, checked = current.equals(st.wordName, ignoreCase = true)) { editing { applyStyle(st.wordName) } }
                }
                // Los estilos de párrafo propios del documento (creados en el cuadro Estilos) también salen.
                val known = config.styles.styles.map { it.wordName.lowercase() }.toSet()
                val own = version.let { editor?.styleList() }.orEmpty().filter { !it.character && !it.builtIn && it.wordName.lowercase() !in known }.map { st ->
                    MenuOption(st.name, checked = current.equals(st.wordName, ignoreCase = true)) { editing { applyStyleById(st.id) } }
                }
                // Estilos de carácter al final, tras una línea (Ocram, 2026-12-11).
                val charId = version.let { editor?.currentCharacterStyleId() }
                val chars = version.let { editor?.styleList() }.orEmpty().filter { it.character }.mapIndexed { k, st ->
                    MenuOption(st.name, checked = charId != null && charId == st.id, separatorBefore = k == 0) { applyStyleEntry(st.id) }
                }
                fromConfig + own + chars
            },
        )
        // Notas al pie (RF-038).
        m["notaPie"] = CommandHandler(enabled = { canEdit() && version.let { editor?.story == null } }) { editing { insertFootnote() } }
        m["notaFinal"] = CommandHandler(enabled = { canEdit() && version.let { editor?.story == null } }) { editing { insertEndnote() } }
        // Títulos (pies de figura y tabla) y referencias cruzadas (RF-043).
        // Actualizar campos (F9): numeración de títulos y referencias cruzadas (RF-043).
        m["actualizarCampos"] = CommandHandler(enabled = { canEdit() && version.let { editor?.story == null } }) {
            val changed = editing { updateFields() }
            // Lo que no se puede arreglar al actualizar, con un vínculo a cada sitio (Ocram, 2026-12-14).
            val problems = editor?.fieldProblems().orEmpty()
            when {
                problems.isNotEmpty() -> showLinks(
                    (if (problems.size == 1) "Hay un problema" else "Hay ${problems.size} problemas") + " con los campos:",
                    problems.map { pr -> "${pr.message}, párrafo ${pr.paragraph + 1}" to { goToField(pr.paragraph, pr.offset) } },
                )
                !changed -> show("Los títulos y las referencias ya estaban al día.")
            }
        }
        m["administrarTitulos"] = CommandHandler(enabled = { canEdit() && version.let { editor?.story == null } }) { captionManager = true }
        m["administrarReferencias"] = CommandHandler(enabled = { canEdit() && version.let { editor?.story == null } }) { crossRefManager = true }
        m["modificarTitulo"] = CommandHandler(enabled = { canEdit() && version.let { editor?.let { it.story == null && it.captionAt() != null } } == true }) {
            captionEdit = editor?.captionAt()
        }
        m["modificarReferencia"] = CommandHandler(enabled = { canEdit() && version.let { editor?.let { it.story == null && it.crossRefAt() != null } } == true }) {
            crossRefEdit = editor?.crossRefAt()
        }
        m["insertarTitulo"] = CommandHandler(enabled = { canEdit() && version.let { editor?.story == null } }) { captionDialog = true }
        m["referenciaCruzada"] = CommandHandler(enabled = { canEdit() && version.let { editor?.story == null } }) { crossRefDialog = true }
        // Cuadro Estilos (RF-062): crear, modificar y eliminar estilos.
        m["cuadroEstilos"] = CommandHandler(enabled = ::canEdit) { stylesDialog = true }
        m["vinetas"] = CommandHandler(enabled = ::canEdit, checked = { version.let { editor?.isList(bullet = true) } }) { editing { toggleList(bullet = true) } }
        m["listaNumerada"] = CommandHandler(enabled = ::canEdit, checked = { version.let { editor?.isList(bullet = false) } }) { editing { toggleList(bullet = false) } }
        m["mostrarTodo"] = CommandHandler(checked = { showMarks }) { showMarks = !showMarks }
        m["saltoPagina"] = CommandHandler(enabled = ::canEdit) { editing { insertPageBreak() } }
        pageCommands(m)
        hyperlinkCommands(m)
        m["zoom100"] = CommandHandler { shownZoom = 1f }
        m["anchoPagina"] = CommandHandler(enabled = hasDoc) { zoom = fitWidthZoom(editor?.pages?.firstOrNull(), viewportWidth) }
        m["paginaCompleta"] = CommandHandler(enabled = hasDoc) { zoom = fitPageZoom(editor?.pages?.firstOrNull(), viewportWidth, viewportHeight) }
        // Menú ☰ (RF-063): barras a la vista y modo visualización. Poner el pin de una barra oculta también la enseña (Ocram, 2026-12-27).
        m["verBarraSuperior"] = CommandHandler(checked = { visibleBars.top }) { setBars(visible = visibleBars.copy(top = !visibleBars.top)) }
        m["fijarBarraSuperior"] = CommandHandler(checked = { shownBars.top }) { if (shownBars.top) setBars(pinned = pinnedBars.copy(top = false)) else setBars(visibleBars.copy(top = true), pinnedBars.copy(top = true)) }
        m["verBarraHerramientas"] = CommandHandler(checked = { visibleBars.tools }) { setBars(visible = visibleBars.copy(tools = !visibleBars.tools)) }
        m["fijarBarraHerramientas"] = CommandHandler(checked = { shownBars.tools }) { if (shownBars.tools) setBars(pinned = pinnedBars.copy(tools = false)) else setBars(visibleBars.copy(tools = true), pinnedBars.copy(tools = true)) }
        m["verBarraInferior"] = CommandHandler(checked = { visibleBars.bottom }) { setBars(visible = visibleBars.copy(bottom = !visibleBars.bottom)) }
        m["fijarBarraInferior"] = CommandHandler(checked = { shownBars.bottom }) { if (shownBars.bottom) setBars(pinned = pinnedBars.copy(bottom = false)) else setBars(visibleBars.copy(bottom = true), pinnedBars.copy(bottom = true)) }
        // Un toque pasa la barra al lado siguiente en el sentido de las agujas del reloj.
        m["girarBarraSuperior"] = CommandHandler { saveUi(ui.copy(topBarSide = ui.topBarSide.clockwise)) }
        m["girarBarraHerramientas"] = CommandHandler { saveUi(ui.copy(toolBarSide = ui.toolBarSide.clockwise)) }
        m["girarBarraInferior"] = CommandHandler { saveUi(ui.copy(bottomBarSide = ui.bottomBarSide.clockwise)) }
        m["girarPanelNavegacion"] = CommandHandler { saveUi(ui.copy(navigationSide = ui.navigationSide.clockwise)) }
        m["modoVisualizacion"] = CommandHandler(enabled = hasDoc, checked = { viewing }) { toggleViewMode() }
        m["modoOscuro"] = CommandHandler(checked = { dark }) { saveUi(ui.copy(dark = !dark, followSystem = false)) }
        m["modoTactil"] = CommandHandler(checked = { ui.touchMode }) { saveUi(ui.copy(touchMode = !ui.touchMode)) }
        // Regla (RF-054): mostrarla u ocultarla no cambia el documento.
        m["regla"] = CommandHandler(checked = { ui.ruler }) { saveUi(ui.copy(ruler = !ui.ruler)) }
        // Vista > Revisión (RF-034, Ocram 2026-12-13): rojo, azul, diccionario personal e idioma.
        m["revisarOrtografia"] = CommandHandler(checked = { ui.spellCheck }) { saveUi(ui.copy(spellCheck = !ui.spellCheck)) }
        m["revisarGramatica"] = CommandHandler(checked = { ui.grammarCheck }) { saveUi(ui.copy(grammarCheck = !ui.grammarCheck)) }
        m["diccionarioPersonal"] = CommandHandler { personalDictionaryDialog = true }
        m["idiomaRevision"] = CommandHandler { proofLanguageDialog = true }
        // Botón a la derecha de las pestañas (RF-060): pantalla completa o con las barras del sistema.
        m["pantallaCompleta"] = CommandHandler(checked = { ui.fullScreen }) { saveUi(ui.copy(fullScreen = !ui.fullScreen)) }
        // Panel de navegación (RF-017) e Insertar símbolo (RF-042).
        m["panelNavegacion"] = CommandHandler(checked = { visibleBars.navigation || titlesAfterFind }) {
            // Los títulos que quedan tras una búsqueda se cierran sin cambiar cuándo se ve el panel.
            if (titlesAfterFind) titlesAfterFind = false else setBars(visible = visibleBars.copy(navigation = !visibleBars.navigation))
        }
        m["fijarPanelNavegacion"] = CommandHandler(checked = { shownBars.navigation }) { if (shownBars.navigation) setBars(pinned = pinnedBars.copy(navigation = false)) else setBars(visibleBars.copy(navigation = true), pinnedBars.copy(navigation = true)) }
        m["simbolo"] = CommandHandler(enabled = { canEdit() }) { symbolDialogOpen = true }
        m["ecuacion"] = CommandHandler(enabled = { canEdit() }) { openEquation() }
        m["panelSimbolos"] = CommandHandler(checked = { ui.equationPane }) { saveUi(ui.copy(equationPane = !ui.equationPane)) }
        return m
    }

    private object Menus {
        /** Fuentes de Word con equivalente libre de las mismas medidas (DT-004). */
        val FONT_MENU = listOf("Calibri", "Calibri Light", "Cambria", "Arial", "Times New Roman", "Courier New")

        /** Sombreados claros de la paleta de Word, para celdas. */
        /** Márgenes predefinidos de Word (superior, inferior, izquierdo, derecho), en cm. */
        val MARGINS = listOf(
            "Normal" to listOf(2.5f, 2.5f, 3f, 3f),
            "Estrecho" to listOf(1.27f, 1.27f, 1.27f, 1.27f),
            "Moderado" to listOf(2.54f, 2.54f, 1.91f, 1.91f),
            "Ancho" to listOf(2.54f, 2.54f, 5.08f, 5.08f),
        )

        /** Tamaños de papel de Word (ancho × alto en vertical), en cm. */
        val PAPER = listOf(
            "Carta" to (21.59f to 27.94f),
            "Legal" to (21.59f to 35.56f),
            "A3" to (29.7f to 42f),
            "A4" to (21f to 29.7f),
            "A5" to (14.8f to 21f),
            "B5 (JIS)" to (18.2f to 25.7f),
        )

        val SHADING = listOf("Blanco" to "FFFFFF", "Gris 5 %" to "F2F2F2", "Gris 15 %" to "D9D9D9", "Gris 25 %" to "BFBFBF")

        /** Las nueve alineaciones de celda de Word: (nombre, w:vAlign, w:jc). */
        val CELL_ALIGNMENTS = listOf(
            Triple("Arriba a la izquierda", "top", "left"), Triple("Arriba en el centro", "top", "center"), Triple("Arriba a la derecha", "top", "right"),
            Triple("Centro a la izquierda", "center", "left"), Triple("Centro", "center", "center"), Triple("Centro a la derecha", "center", "right"),
            Triple("Abajo a la izquierda", "bottom", "left"), Triple("Abajo en el centro", "bottom", "center"), Triple("Abajo a la derecha", "bottom", "right"),
        )

        /** Estilos de línea de la pluma de bordes (w:val). */
        val BORDER_STYLES = listOf("Sencillo" to "single", "Doble" to "double", "Punteado" to "dotted", "Discontinuo" to "dashed")

        /** Grosores de la pluma, como en Word (w:sz en octavos de punto). */
        val BORDER_SIZES = listOf(
            "¼ pt" to 2, "½ pt" to 4, "¾ pt" to 6, "1 pt" to 8, "1 ½ pt" to 12, "2 ¼ pt" to 18, "3 pt" to 24, "4 ½ pt" to 36, "6 pt" to 48,
        )

        /** Opciones del botón Bordes, que se aplican a las celdas seleccionadas. */
        val BORDER_TARGETS = listOf(
            "Todos los bordes" to DocxEditor.BorderTarget.ALL,
            "Bordes externos" to DocxEditor.BorderTarget.OUTSIDE,
            "Bordes internos" to DocxEditor.BorderTarget.INSIDE,
            "Borde superior" to DocxEditor.BorderTarget.TOP,
            "Borde inferior" to DocxEditor.BorderTarget.BOTTOM,
            "Borde izquierdo" to DocxEditor.BorderTarget.LEFT,
            "Borde derecho" to DocxEditor.BorderTarget.RIGHT,
            "Borde horizontal interior" to DocxEditor.BorderTarget.INSIDE_H,
            "Borde vertical interior" to DocxEditor.BorderTarget.INSIDE_V,
            "Sin borde" to DocxEditor.BorderTarget.NONE,
        )

        /** Colores estándar de la paleta de Word. */
        val FONT_COLORS = listOf(
            "Rojo oscuro" to "C00000", "Rojo" to "FF0000", "Naranja" to "FFC000", "Amarillo" to "FFFF00",
            "Verde claro" to "92D050", "Verde" to "00B050", "Azul claro" to "00B0F0", "Azul" to "0070C0",
            "Azul oscuro" to "002060", "Púrpura" to "7030A0",
        )

        /** Los colores de resaltado de Word (w:highlight). */
        val HIGHLIGHTS = listOf(
            "Amarillo" to "yellow", "Verde brillante" to "green", "Turquesa" to "cyan", "Rosa" to "magenta",
            "Azul" to "blue", "Rojo" to "red", "Azul oscuro" to "darkBlue", "Verde azulado" to "darkCyan",
            "Verde" to "darkGreen", "Violeta" to "darkMagenta", "Rojo oscuro" to "darkRed", "Amarillo oscuro" to "darkYellow",
            "Gris 50 %" to "darkGray", "Gris 25 %" to "lightGray", "Negro" to "black",
        )

        val LINE_SPACINGS = listOf(1.0f, 1.15f, 1.5f, 2.0f, 2.5f, 3.0f)

        /** 11 → "11"; 10.5 → "10,5"; 1.15 → "1,15". */
        fun formatPoints(v: Float): String {
            val r = kotlin.math.round(v * 100) / 100
            return if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString().replace('.', ',')
        }
    }

    /** Ejecuta un comando por su nombre (botón de la cinta o atajo). */
    fun run(id: String) {
        if (id == MENU_DONE) {
            focusRequests++
            return
        }
        val h = handlers[id]
        if (h == null) {
            val info = CommandCatalog.info(id)
            show("${info?.label ?: id}: llegará en una fase posterior${info?.requirement?.let { " ($it)" } ?: ""}.")
            return
        }
        if (viewing && id !in VIEW_COMMANDS) {
            show("En el modo visualización no se puede editar. Para volver a la edición: ☰ > Modo visualización.")
            return
        }
        if (!h.enabled()) return
        h.run()
        // Un comando que abre su propio campo de texto (Buscar) se queda con el foco.
        if (ownFocus) ownFocus = false else focusRequests++
    }

    /** El último comando ha llevado el foco a un campo suyo: no se devuelve al documento. */
    private var ownFocus = false

    fun copy() {
        val e = editor ?: return
        // Una imagen seleccionada se recuerda para pegarla dentro de la app (RF-012).
        copiedImage = e.selectedImageData()
        // Con sus cambios (tamaño, recorte, ajuste) si se pega en el mismo documento.
        copiedDrawing = (e.selectedDrawingCopy() ?: e.selectedEquationCopy())?.let { it to e }
        // Una forma no tiene imagen: se pega su dibujo (DOCX-013).
        if (copiedImage == null && copiedDrawing?.first?.localName == "drawing") copiedImage = ByteArray(0)
        // Una ecuación sola se copia como su formato lineal (se pega igual en otra app).
        e.selectedEquation()?.let { ref ->
            val linear = com.procesadortexto.shared.math.LinearMath.write(ref.equation.row)
            clipboard?.setText(linear)
            copiedImageMark = linear
            copiedImage = ByteArray(0)
            return
        }
        val text = e.selectedText()
        // Con su formato, para pegarlo igual dentro de la app (RF-005, RF-039).
        copiedRich = if (text.isNotEmpty()) e.copyRich()?.let { it to text } else null
        if (text.length > SYSTEM_CLIP_LIMIT) {
            // Android pasa el portapapeles entre apps en bloques de 1 MB como mucho: con más, copiar
            // se atasca y pegar cierra la app (revisión 34 de la 0.29.0). Se queda solo en la app.
            val mark = "[${e.selectedParagraphCount()} párrafos copiados en PiWord: demasiado texto para el portapapeles del sistema; se pegan solo dentro de la app]"
            copiedRich = copiedRich?.let { it.first to mark }
            bigTextClip = text.takeIf { copiedRich == null }?.let { mark to it }
            runCatching { clipboard?.setText(mark) }
            show("Hay mucho texto copiado: se puede pegar dentro de la app, pero no en otras apps.")
            return
        }
        bigTextClip = null
        if (text.isNotEmpty()) runCatching { clipboard?.setText(text) }
        else if (copiedImage != null) runCatching { clipboard?.setText(IMAGE_MARK.also { copiedImageMark = it }) }
    }

    /** Texto muy largo copiado sin formato (marca que se puso en el portapapeles y el texto). */
    private var bigTextClip: Pair<String, String>? = null

    /** Lo último copiado con formato y su texto (si el portapapeles ya tiene otro texto, no se usa). */
    private var copiedRich: Pair<DocxEditor.RichClip, String>? = null

    /** Cómo pegar (Pegado especial, RF-039). */
    enum class PasteMode { KEEP_SOURCE, MERGE, TEXT_ONLY }

    /** Lo copiado con formato, si el portapapeles sigue teniendo ese mismo texto. */
    private fun richClip(text: String?): DocxEditor.RichClip? =
        copiedRich?.takeIf { text != null && it.second.replace("\r\n", "\n") == text.replace("\r\n", "\n") }?.first

    private var copiedImage: ByteArray? = null
    private val SYSTEM_CLIP_LIMIT = 200_000
    private var copiedDrawing: Pair<com.procesadortexto.shared.docx.xml.XmlElement, DocxEditor>? = null
    private var copiedImageMark: String? = null

    fun cut() {
        copy()
        editing { deleteSelection() }
    }

    fun paste(mode: PasteMode = PasteMode.KEEP_SOURCE) {
        if (!canEdit()) return
        // Leer un portapapeles enorme de otra app puede fallar: mejor un aviso que un cierre.
        val read = runCatching { clipboard?.getText() }
        if (read.isFailure) {
            show("No se puede leer el portapapeles (¿demasiado texto?): ${read.exceptionOrNull()?.let { it::class.simpleName }}", true)
            return
        }
        var text = read.getOrNull()
        bigTextClip?.let { (mark, big) -> if (text == mark) text = big }
        // Texto copiado en la app: con su formato (Ctrl+V = mantener formato de origen, como Word).
        val rich = richClip(text)
        if (rich != null && mode != PasteMode.TEXT_ONLY) {
            withMemoryGuard { editing { pasteRich(rich, keepSource = mode == PasteMode.KEEP_SOURCE) } }
            return
        }
        // Lo copiado aquí mismo manda; si no, una imagen copiada en otra app (RF-012).
        val own = copiedImage
        if (own != null && text == copiedImageMark) {
            val drawing = copiedDrawing?.takeIf { it.second === editor }?.first
            if (drawing != null && (drawing.localName == "oMath" || drawing.localName == "oMathPara")) {
                editing { pasteEquation(drawing) }
                return
            }
            if (own.isEmpty() && copiedDrawing?.first?.localName == "drawing") {
                editing { pasteDrawing(copiedDrawing!!.first) }
                return
            }
            if (own.isEmpty()) {
                // Una ecuación copiada de otro documento: se vuelve a construir desde su formato lineal.
                editing { insertEquation(com.procesadortexto.shared.math.LinearMath.parse(text ?: "", equationShortcuts)) }
                return
            }
            editing { if (drawing != null) pasteDrawing(drawing) else insertImage(own) }
            return
        }
        // Contenido con formato copiado en otra app (Chrome, Gmail, Word, OneNote…): su HTML (RF-005).
        if (mode != PasteMode.TEXT_ONLY) {
            val html = runCatching { files.clipboardHtml() }.getOrNull()
            if (!html.isNullOrBlank()) {
                val blocks = runCatching { com.procesadortexto.shared.editing.HtmlImport.convert(html) }.getOrNull().orEmpty()
                if (blocks.isNotEmpty()) {
                    pasteHtml(blocks, keepSource = mode == PasteMode.KEEP_SOURCE)
                    return
                }
            }
        }
        if (text.isNullOrEmpty()) {
            files.clipboardImage()?.let { insertImages(listOf(it)); return }
            return
        }
        withMemoryGuard { editing { type(text) } }
    }

    /**
     * Pega lo convertido del HTML (RF-005). Las imágenes que están en internet se descargan antes,
     * fuera del hilo de la interfaz; las que no se pueden descargar se quedan fuera, con un aviso.
     */
    private fun pasteHtml(blocks: List<com.procesadortexto.shared.editing.HtmlImport.Block>, keepSource: Boolean) {
        val remote = com.procesadortexto.shared.editing.HtmlImport.imageSources(blocks)
            .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }.distinct()
        if (remote.isEmpty()) {
            withMemoryGuard { editing { pasteHtml(blocks, emptyMap(), keepSource) } }
            return
        }
        val target = editor ?: return
        busy = true
        scope.launch {
            val images = withContext(Dispatchers.Default) {
                remote.mapNotNull { url ->
                    runCatching { com.procesadortexto.shared.net.httpCall("GET", url) }.getOrNull()
                        ?.takeIf { it.ok && it.body.isNotEmpty() && it.body.size < 30_000_000 }?.let { url to it.body }
                }.toMap()
            }
            busy = false
            if (editor !== target) return@launch
            withMemoryGuard { editing { pasteHtml(blocks, images, keepSource) } }
            val missing = remote.count { it !in images }
            if (missing > 0) show("No se ha podido descargar $missing imagen(es) de lo pegado: se han quedado fuera.", true)
        }
    }

    /**
     * Pegar muchísimo texto puede agotar la memoria: en vez de cerrarse, la app deshace el pegado
     * y lo avisa (revisión 34 de la 0.29.0).
     */
    private fun withMemoryGuard(block: () -> Unit) {
        val before = editor?.revision
        try {
            block()
        } catch (e: OutOfMemoryError) {
            val ed = editor
            if (ed != null && ed.revision != before) runCatching { ed.undo() }
            changed()
            show("No hay memoria suficiente para pegar tanto texto de una vez. Pégalo en partes más pequeñas.", true)
        }
    }

    // ------------------------------------------------------------ Imágenes (RF-012, RF-027)

    /** Inserta imágenes en el cursor, una tras otra (Insertar > Imagen, pegar o soltar). */
    fun insertImages(images: List<PickedFile>) {
        if (images.isEmpty() || !canEdit()) return
        scope.launch {
            for (picked in images) {
                val bytes = try {
                    withContext(Dispatchers.Default) { picked.read() }
                } catch (e: Exception) {
                    show("No se ha podido leer la imagen: ${e.message}", true)
                    continue
                }
                val name = picked.name.substringBeforeLast('.').ifBlank { "Imagen" }
                editing { insertImage(bytes, name) }
            }
            focusRequests++
        }
    }

    /** Cuadro "Tamaño de imagen" abierto: tamaño actual y original de la imagen, en puntos. */
    class ImageSizeInit(val width: Float, val height: Float, val originalWidth: Float, val originalHeight: Float)

    var imageSizeDialog by mutableStateOf<ImageSizeInit?>(null)
    private var imageSizePreviewed = false

    /** Tamaño de imagen (RF-027): ancho y alto en cm con vista previa en vivo, como el cuadro Párrafo. */
    /** Borde de imagen abierto (RF-027): el borde que tenía la imagen al abrirlo (en una lista: puede ser null). */
    var imageBorderDialog by mutableStateOf<List<com.procesadortexto.shared.model.ImageBorder?>?>(null)
    private var imageBorderPreviewed = false

    fun openImageBorder() {
        val e = editor ?: return
        if (e.selectedImage() == null) return
        imageBorderPreviewed = false
        imageBorderDialog = listOf(e.selectedImageBorder())
    }

    /** Vista previa: deshace la anterior y pone el borde [border] (null = sin borde). */
    fun previewImageBorder(border: com.procesadortexto.shared.model.ImageBorder?) {
        val e = editor ?: return
        if (e.readOnly) return
        if (imageBorderPreviewed) {
            e.undo()
            imageBorderPreviewed = false
        }
        if (border != imageBorderDialog?.firstOrNull()) {
            val depth = e.undoDepth
            e.setImageBorder(border)
            imageBorderPreviewed = e.undoDepth > depth
        }
        keepView = true
        changed()
    }

    fun acceptImageBorder() {
        imageBorderPreviewed = false
        imageBorderDialog = null
        focusRequests++
    }

    fun cancelImageBorder() {
        if (imageBorderPreviewed) {
            editor?.undo()
            imageBorderPreviewed = false
            changed()
        }
        imageBorderDialog = null
        focusRequests++
    }

    fun openImageSize() {
        val e = editor ?: return
        val img = e.selectedImage() ?: return
        val (ow, oh) = e.selectedImageOriginalSize() ?: (img.width to img.height)
        imageSizePreviewed = false
        imageSizeDialog = ImageSizeInit(img.width, img.height, ow, oh)
    }

    /** Vista previa: deshace la anterior y aplica el tamaño [size] (puntos); null = como estaba. */
    fun previewImageSize(size: Pair<Float, Float>?) {
        val e = editor ?: return
        if (e.readOnly) return
        if (imageSizePreviewed) {
            e.undo()
            imageSizePreviewed = false
        }
        if (size != null) {
            val depth = e.undoDepth
            e.resizeImage(size.first, size.second)
            imageSizePreviewed = e.undoDepth > depth
        }
        keepView = true
        changed()
    }

    fun acceptImageSize() {
        imageSizePreviewed = false
        imageSizeDialog = null
        focusRequests++
    }

    fun cancelImageSize() {
        previewImageSize(null)
        imageSizeDialog = null
        focusRequests++
    }

    /**
     * Recortar (RF-027): cuánto se quita de cada lado, en cm de la imagen a su tamaño actual,
     * como los campos de recorte del panel "Formato de imagen" de Word.
     */
    fun openCrop() {
        val e = editor ?: return
        val img = e.selectedImage() ?: return
        val c = e.selectedImageCrop() ?: return
        val cm = 72f / 2.54f
        val fullW = img.width / (1f - c.left - c.right) / cm
        val fullH = img.height / (1f - c.top - c.bottom) / cm
        numberPrompt = NumberPrompt(
            "Recortar (cm)",
            listOf(
                NumberField("Izquierda", c.left * fullW, 0f, fullW),
                NumberField("Arriba", c.top * fullH, 0f, fullH),
                NumberField("Derecha", c.right * fullW, 0f, fullW),
                NumberField("Abajo", c.bottom * fullH, 0f, fullH),
            ),
        ) { v ->
            val crop = com.procesadortexto.shared.model.ImageCrop(v[0] / fullW, v[1] / fullH, v[2] / fullW, v[3] / fullH)
            if (!editing { setImageCrop(crop) } && crop != c) show("No se puede recortar tanto: debe quedar algo de la imagen.", true)
            focusRequests++
        }
    }

    /** Modo recortar (RF-027): la imagen seleccionada muestra tiradores de recorte en lugar de los de tamaño. */
    var cropMode by mutableStateOf(false)

    fun startCrop() {
        if (selectedImageItem() == null) return
        cropMode = true
        show("Arrastra los tiradores negros para recortar. Esc, Intro o un clic fuera para terminar.")
        changed()
    }

    fun endCrop() {
        if (!cropMode) return
        cropMode = false
        show(null)
        changed()
    }

    /** Rectángulo de la imagen original entera (sin recortar) de [item], en su página. */
    fun uncroppedFrame(page: Int, item: ImageItem): ImageFrame {
        val c = item.crop ?: return ImageFrame(page, item.x, item.y, item.width, item.height)
        val fullW = item.width / (1f - c.left - c.right)
        val fullH = item.height / (1f - c.top - c.bottom)
        return ImageFrame(page, item.x - c.left * fullW, item.y - c.top * fullH, fullW, fullH)
    }

    /** Imagen seleccionada, en la página: marco y tiradores (RF-027). */
    fun selectedImageItem(): Pair<Int, ImageItem>? {
        val e = editor ?: return null
        val img = e.selectedImage() ?: return null
        for ((k, page) in e.pages.withIndex()) {
            for (item in page.items) {
                if (item is ImageItem && item.paragraph == img.paragraph && item.offset == img.offset) return k to item
            }
        }
        return null
    }

    /**
     * Tirador que se arrastra: [hx], [hy] = -1, 0 o 1 (izquierda/centro/derecha, arriba/centro/abajo).
     * 0 y 0 = mover una imagen flotante desde ([startX], [startY]).
     */
    private class ImageDrag(val page: Int, val item: ImageItem, val hx: Int, val hy: Int, val startX: Float = 0f, val startY: Float = 0f, val crop: Boolean = false)
    private var imageDrag: ImageDrag? = null

    /** Se pulsó sobre una imagen: el arrastre no selecciona texto (mover imágenes llega con el ajuste de texto). */
    private var imagePressed = false

    /** Rectángulo provisional mientras se cambia el tamaño: página, x, y, ancho, alto (puntos). */
    var imageResizePreview by mutableStateOf<ImageFrame?>(null)

    /** Posición del texto donde caerá la imagen en línea que se arrastra (RF-012). */
    var imageDropCaret by mutableStateOf<DocPos?>(null)

    /**
     * Imagen bajo el punto. En una imagen agrupada con su título solo cuenta la imagen: sobre el
     * título se pone el cursor para seleccionar o cambiar su texto (revisión de la 0.31.0).
     */
    private fun imageAt(page: Int, x: Float, y: Float): ImageItem? {
        val items = editor?.pages?.getOrNull(page)?.items ?: return null
        val hit = items.lastOrNull {
            if (it !is ImageItem || it.paragraph < 0) return@lastOrNull false
            // Una línea fina (una flecha horizontal) también se puede pulsar.
            val padX = ((8f - it.width) / 2).coerceAtLeast(0f)
            val padY = ((8f - it.height) / 2).coerceAtLeast(0f)
            val (hx, hy) = it.turn?.undo(x, y) ?: (x to y)
            hx >= it.x - padX && hx <= it.x + it.width + padX && hy >= it.y - padY && hy <= it.y + it.height + padY &&
                it.picture.let { r -> r == null || (y >= r[1] && y <= r[1] + r[3]) }
        } as ImageItem? ?: return null
        // Forma con texto (DOCX-013): sobre una línea de su texto se pone el cursor, como en Word.
        if (hit.hasText && hit.picture == null && items.any {
                if (it !is CaretLine) return@any false
                val (lx, ly) = it.local(x, y)
                ly >= it.top && ly <= it.top + it.height && it.top >= hit.y && it.top + it.height <= hit.y + hit.height + 1f &&
                    it.xs.isNotEmpty() && lx >= it.xs.first() - 2f && lx <= maxOf(it.xs.last(), it.xs.first() + 6f) + 2f &&
                    it.xs.first() >= hit.x && it.xs.first() <= hit.x + hit.width
            }
        ) return null
        return hit
    }

    /** Tirador de la imagen seleccionada bajo el puntero ([touch]: zona mayor para el dedo). */
    private fun imageHandleAt(page: Int, x: Float, y: Float, touch: Boolean): ImageDrag? {
        val (p, item) = selectedImageItem() ?: return null
        if (p != page) return null
        val r = (if (touch) 14f else 8f) / zoomFactor()
        val (lx, ly) = item.turn?.undo(x, y) ?: (x to y)
        for (hx in -1..1) for (hy in -1..1) {
            if (hx == 0 && hy == 0) continue
            val cx = item.x + item.width * (hx + 1) / 2f
            val cy = item.y + item.height * (hy + 1) / 2f
            if (abs(lx - cx) <= r && abs(ly - cy) <= r) return ImageDrag(page, item, hx, hy, crop = cropMode)
        }
        return null
    }

    /** Escala del dibujo (para que los tiradores midan lo mismo en pantalla con cualquier zoom). */
    private fun zoomFactor(): Float = zoom.coerceAtLeast(0.1f)

    /** El dedo empieza sobre un tirador: el arrastre cambia el tamaño en vez de desplazar. */
    fun capturesTouch(p: PagePointer): Boolean {
        // Modo táctil (RF-048): los tiradores de la selección se arrastran.
        if (ui.touchMode && editor != null) {
            if (touchHandleAt(p) != null) return true
        }
        if (!canEdit()) return false
        val (page, y) = pageOf(p)
        if (imageHandleAt(page, p.x, y, touch = true) != null) return true
        // Una imagen flotante ya seleccionada se mueve con el dedo.
        val sel = selectedImageItem() ?: return false
        val item = imageAt(page, p.x, y) ?: return false
        return sel.first == page && item.paragraph == sel.second.paragraph && item.offset == sel.second.offset
    }

    private fun resizeFrame(d: ImageDrag, p: PagePointer): ImageFrame {
        var y = p.y
        var page = p.page
        while (page < d.page) { y -= (editor!!.pages[page].height + p.gapPt); page++ }
        while (page > d.page) { page--; y += editor!!.pages[page].height + p.gapPt }
        val it = d.item
        if (d.hx == 0 && d.hy == 0) return ImageFrame(d.page, it.x + p.x - d.startX, it.y + y - d.startY, it.width, it.height, it.rotation)
        if (d.crop) {
            // Recorte: cada borde se mueve por separado, sin salirse de la imagen original.
            val full = uncroppedFrame(d.page, it)
            var l = it.x
            var t = it.y
            var r = it.x + it.width
            var b = it.y + it.height
            when (d.hx) { -1 -> l = p.x.coerceIn(full.x, r - 4f); 1 -> r = p.x.coerceIn(l + 4f, full.x + full.width) }
            when (d.hy) { -1 -> t = y.coerceIn(full.y, b - 4f); 1 -> b = y.coerceIn(t + 4f, full.y + full.height) }
            return ImageFrame(d.page, l, t, r - l, b - t)
        }
        val left = it.x
        val top = it.y
        val right = it.x + it.width
        val bottom = it.y + it.height
        // En una forma girada se mide a lo largo de sus propios lados.
        val turn = it.turn
        val px = turn?.undo(p.x, y)?.first ?: p.x
        if (turn != null) y = turn.undo(p.x, y).second
        var w = when (d.hx) { 1 -> px - left; -1 -> right - px; else -> it.width }.coerceAtLeast(4f)
        var h = when (d.hy) { 1 -> y - top; -1 -> bottom - y; else -> it.height }.coerceAtLeast(4f)
        // Una línea sin alto (o sin ancho) no crece en esa dirección: no hay proporción que mantener.
        if (d.hx != 0 && d.hy != 0 && editor?.shapeSelected() != true && it.width > 0f && it.height > 0f) {
            // Esquina: mantiene la proporción, como Word.
            val k = maxOf(w / it.width, h / it.height)
            w = it.width * k
            h = it.height * k
        }
        val x = if (d.hx == -1) right - w else left
        val ty = if (d.hy == -1) bottom - h else top
        // El centro nuevo, girado alrededor del de antes: así el lado contrario no se mueve.
        val (ncx, ncy) = turn?.apply(x + w / 2, ty + h / 2) ?: (x + w / 2 to ty + h / 2)
        return ImageFrame(d.page, ncx - w / 2, ncy - h / 2, w, h, it.rotation)
    }

    /**
     * Deja visible de la imagen [item] solo el rectángulo [f] (recortar arrastrando, RF-027): el
     * recorte y el tamaño en un paso de deshacer; una imagen flotante no se mueve de sitio.
     */
    private fun applyCropFrame(page: Int, item: ImageItem, f: ImageFrame) {
        val e = editor ?: return
        val full = uncroppedFrame(page, item)
        val crop = com.procesadortexto.shared.model.ImageCrop(
            ((f.x - full.x) / full.width).coerceIn(0f, 1f),
            ((f.y - full.y) / full.height).coerceIn(0f, 1f),
            ((full.x + full.width - f.x - f.width) / full.width).coerceIn(0f, 1f),
            ((full.y + full.height - f.y - f.height) / full.height).coerceIn(0f, 1f),
        )
        if (crop == (item.crop ?: com.procesadortexto.shared.model.ImageCrop(0f, 0f, 0f, 0f))) return
        // Flotante: el borde que no se ha tocado se queda donde estaba (se desplaza la imagen en el mismo paso).
        val shift = if (item.floating) (f.x - item.x) to (f.y - item.y) else null
        editing { setImageCrop(crop, shift) }
    }

    /** Pulsar, arrastrar y soltar sobre la imagen o sus tiradores; true si el puntero era suyo. */
    private fun imagePointer(p: PagePointer): Boolean {
        val e = editor ?: return false
        when (p.kind) {
            PagePointer.Kind.PRESS, PagePointer.Kind.TAP -> {
                imageDrag = null
                imagePressed = false
                imageResizePreview = null
                if (p.shift) return false
                val (page, y) = pageOf(p)
                val handle = if (canEdit()) imageHandleAt(page, p.x, y, p.touch) else null
                if (handle != null) {
                    imageDrag = handle
                    return true
                }
                val item = imageAt(page, p.x, y)
                val same = item != null && selectedImageItem()?.second?.let { it.paragraph == item.paragraph && it.offset == item.offset } == true
                // Un clic fuera de la imagen (o en otra) termina el recorte, como en Word.
                if (cropMode && !same) endCrop()
                if (item == null) return false
                // En modo recortar, arrastrar la imagen no la mueve.
                if (cropMode) return true
                val sel = e.imageSelection(item.paragraph, item.offset) ?: return false
                // Una imagen se mueve arrastrándola, como en Word: la flotante a otro sitio de la
                // página (RF-027) y la que va en línea a otro punto del texto (RF-012).
                val wasSelected = selectedImageItem()?.second?.let { it.paragraph == item.paragraph && it.offset == item.offset } == true
                if (canEdit() && (item.floating || !p.touch || wasSelected)) imageDrag = ImageDrag(page, item, 0, 0, p.x, y)
                composer.reset()
                desiredX = null
                contextMenuAt = null
                dragAnchor = null
                e.select(sel)
                // Seleccionar una imagen no mueve la vista (Ocram, 2026-12-11).
                keepView = true
                imagePressed = p.kind == PagePointer.Kind.PRESS && imageDrag == null
                changed()
                return true
            }
            PagePointer.Kind.DRAG -> {
                if (imagePressed) return true
                val d = imageDrag ?: return false
                imageResizePreview = resizeFrame(d, p)
                if (d.hx == 0 && d.hy == 0 && !d.item.floating) imageDropCaret = hit(p)
                return true
            }
            PagePointer.Kind.RELEASE -> {
                if (imagePressed) {
                    imagePressed = false
                    return true
                }
                val d = imageDrag ?: return false
                val f = imageResizePreview
                val drop = imageDropCaret
                imageDrag = null
                imageResizePreview = null
                imageDropCaret = null
                if (f != null) {
                    if (d.hx == 0 && d.hy == 0 && !d.item.floating) {
                        if (drop != null) editing { moveInlineImage(drop) }
                    } else if (d.hx == 0 && d.hy == 0) {
                        if (abs(f.x - d.item.x) > 0.5f || abs(f.y - d.item.y) > 0.5f) {
                            // La página y el punto donde se suelta (puede ser otra página).
                            val (page, y) = pageOf(p)
                            editing { moveFloatingImageTo(page, f.x, y - (d.startY - d.item.y)) }
                        }
                    } else if (d.crop) {
                        applyCropFrame(d.page, d.item, f)
                    } else {
                        editing { resizeImage(f.width, f.height, corner = if (d.item.floating) f.x to f.y else null) }
                    }
                }
                return true
            }
            PagePointer.Kind.SECONDARY -> {
                val (page, y) = pageOf(p)
                val item = imageAt(page, p.x, y) ?: return false
                e.imageSelection(item.paragraph, item.offset)?.let(e::select)
                contextMenuAt = p.viewX to p.viewY
                changed()
                return true
            }
            else -> return false
        }
    }

    // ------------------------------------------------------------ Teclado

    private fun chordKey(key: Key): String? = when (key) {
        Key.Enter, Key.NumPadEnter -> "Intro"
        Key.Tab -> "Tab"
        Key.Spacebar -> "Espacio"
        Key.Delete -> "Supr"
        Key.Backspace -> "Retroceso"
        Key.MoveHome -> "Inicio"
        Key.MoveEnd -> "Fin"
        Key.PageUp -> "RePág"
        Key.PageDown -> "AvPág"
        Key.Escape -> "Esc"
        Key.Insert -> "Insert"
        Key.F1 -> "F1"; Key.F2 -> "F2"; Key.F3 -> "F3"; Key.F4 -> "F4"; Key.F5 -> "F5"; Key.F6 -> "F6"
        Key.F7 -> "F7"; Key.F8 -> "F8"; Key.F9 -> "F9"; Key.F10 -> "F10"; Key.F11 -> "F11"; Key.F12 -> "F12"
        else -> LETTERS[key] ?: DIGITS[key]
    }

    /** Atajos de atajos.json, estén donde estén el foco (RF-023). */
    fun onShortcut(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val altGr = event.isAltGr()
        val alt = event.isAltPressed && !altGr
        if (!event.isCtrlPressed && !alt && !event.isMetaPressed) {
            // Sin Ctrl ni Alt solo cuentan las teclas F.
            val k = chordKey(event.key) ?: return false
            if (!k.startsWith("F")) return false
        }
        if (altGr && !event.isCtrlPressed) return false
        val key = chordKey(event.key) ?: return false
        val chord = KeyChord(event.isCtrlPressed || event.isMetaPressed, event.isShiftPressed, alt, key)
        val id = config.shortcuts.commandFor(chord) ?: return false
        run(id)
        return true
    }

    /** Teclas del documento: movimiento, borrado y escritura (RF-005, RF-024). */
    fun onDocumentKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val e = editor ?: return false
        if (equationEdit != null) return onEquationKey(event)
        if (onShortcut(event)) return true
        if (enterEquationWithArrow(event)) return true
        val shift = event.isShiftPressed
        val ctrl = event.isCtrlPressed
        val map = caretMap
        fun move(to: DocPos, keepX: Boolean = false) {
            if (!keepX) desiredX = null
            composer.reset()
            e.select(if (shift) Selection(e.selection.anchor, to) else Selection(to))
            changed()
        }
        val focus = e.selection.focus
        if (cropMode && (event.key == Key.Enter || event.key == Key.NumPadEnter)) {
            endCrop()
            return true
        }
        // Imagen flotante seleccionada: las flechas la mueven (RF-027), como en Word: un paso de
        // la cuadrícula de dibujo (0,32 cm) o, con Ctrl, un píxel.
        if (!shift && canEdit() && event.key in ARROWS && selectedImageItem()?.second?.floating == true) {
            val step = if (ctrl) 0.75f else 9f
            val (dx, dy) = when (event.key) {
                Key.DirectionLeft -> -step to 0f
                Key.DirectionRight -> step to 0f
                Key.DirectionUp -> 0f to -step
                else -> 0f to step
            }
            editing { moveFloatingImage(dx, dy) }
            return true
        }
        when (event.key) {
            Key.DirectionLeft -> {
                // Al principio de una tabla sin nada encima no hay adónde ir: Intro abre un párrafo (RF-011).
                if (!shift && !ctrl && e.selection.isCollapsed && e.tableToOpenAbove() != null) {
                    show("Pulsa Intro para añadir un párrafo encima de la tabla.")
                    return true
                }
                // Sin Mayús, con selección, la flecha va a su principio (como Word).
                if (!shift && !e.selection.isCollapsed && !ctrl) move(e.selection.start) else move(if (ctrl) e.wordLeft(focus) else e.step(focus, false))
                return true
            }
            Key.DirectionRight -> {
                if (!shift && !e.selection.isCollapsed && !ctrl) move(e.selection.end) else move(if (ctrl) e.wordRight(focus) else e.step(focus, true))
                return true
            }
            Key.DirectionUp, Key.DirectionDown -> {
                val down = event.key == Key.DirectionDown
                if (ctrl) {
                    // Ctrl+↑/↓: principio del párrafo actual o del siguiente.
                    val to = if (down) {
                        if (focus.paragraph + 1 < e.paragraphs.size) DocPos(focus.paragraph + 1, 0) else e.lastPosition()
                    } else {
                        if (focus.offset > 0) DocPos(focus.paragraph, 0) else DocPos((focus.paragraph - 1).coerceAtLeast(0), 0)
                    }
                    move(to)
                } else if (map != null) {
                    val x = desiredX ?: map.xOf(focus) ?: 0f
                    desiredX = x
                    var to = map.vertical(focus, x, down)
                    // En una tabla, al salir de la celda se pasa a la de abajo o la de arriba (RF-011).
                    e.verticalCellTarget(focus.paragraph, to.paragraph, down)?.let { p ->
                        map.inParagraph(p, x, first = down)?.let { to = it }
                    }
                    move(to, keepX = true)
                }
                return true
            }
            Key.MoveHome -> {
                move(if (ctrl) DocPos(0, 0) else map?.lineStart(focus) ?: DocPos(focus.paragraph, 0))
                return true
            }
            Key.MoveEnd -> {
                move(if (ctrl) e.lastPosition() else map?.lineEnd(focus) ?: DocPos(focus.paragraph, e.paragraphLength(focus.paragraph)))
                return true
            }
            Key.PageUp, Key.PageDown -> {
                if (map != null) {
                    val x = desiredX ?: map.xOf(focus) ?: 0f
                    desiredX = x
                    var p = focus
                    // Aproximadamente una pantalla de líneas.
                    val lines = ((viewportHeight / (zoom * PT_TO_DP)) / 15f).toInt().coerceAtLeast(1)
                    repeat(lines) { p = map.vertical(p, x, event.key == Key.PageDown) }
                    move(p, keepX = true)
                }
                return true
            }
            Key.Escape -> {
                composer.reset()
                if (brushArmed || styleBrushArmed) {
                    brushArmed = false
                    styleBrushArmed = false
                    show(null)
                    return true
                }
                if (cropMode) {
                    endCrop()
                    return true
                }
                if (findOpen) {
                    closeFind()
                    return true
                }
                // Esc cierra el encabezado o pie y vuelve al cuerpo, como en Word (RF-033).
                if (e.story != null) {
                    e.exitStory()
                    changed()
                    return true
                }
                if (!e.selection.isCollapsed) move(focus)
                return true
            }
        }
        if (e.readOnly) return false
        when (event.key) {
            Key.Backspace -> {
                composer.reset()
                editing { backspace(word = ctrl) }
                return true
            }
            Key.Delete -> {
                composer.reset()
                editing { delete(word = ctrl) }
                return true
            }
            Key.Enter, Key.NumPadEnter -> {
                composer.reset()
                editing { if (shift) insertLineBreak() else newParagraph() }
                return true
            }
            Key.Tab -> {
                if (ctrl) return false
                composer.reset()
                editing { tab(shift) }
                return true
            }
        }
        if (ctrl && !event.isAltGr()) return false
        if (event.isAltPressed && !event.isAltGr()) return false
        val text = typedText(event) ?: return false
        val out = composer.feed(text, config.keyboard.current ?: return typeNow(text))
        if (out.isNotEmpty()) typeNow(out)
        return true
    }

    /**
     * Teclas mientras se escribe una ecuación en el documento (RF-019), como en Word: el texto
     * entra en la ecuación, Intro y un clic fuera la aceptan, Esc la cancela, Tab salta al
     * siguiente hueco y las flechas al salir por un extremo la aceptan y dejan el cursor fuera.
     */
    private fun onEquationKey(event: KeyEvent): Boolean {
        val v = equationValue
        val text = v.text
        val sel = v.selection
        val shift = event.isShiftPressed
        val ctrl = event.isCtrlPressed || event.isMetaPressed
        fun moveTo(k: Int) {
            val c = k.coerceIn(0, text.length)
            equationValue = v.copy(selection = if (shift) TextRange(sel.start, c) else TextRange(c))
        }
        fun leave(after: Boolean) {
            val ref = equationEdit?.ref ?: return
            acceptEquation(text)
            // Si estaba vacía, ya no existe: el cursor se queda donde estaba.
            if (text.isBlank()) return
            editor?.let { e ->
                val at = DocPos(ref.paragraph, ref.offset + if (after) 1 else 0)
                if (at.offset <= e.paragraphLength(at.paragraph)) e.select(Selection(at))
            }
            changed()
        }
        when (event.key) {
            Key.Enter, Key.NumPadEnter -> { composer.reset(); acceptEquation(text); return true }
            Key.Escape -> { composer.reset(); cancelEquation(); return true }
            Key.Tab -> {
                // Tab: sale de la estructura en la que está el cursor (raíz, fracción, índice, función…),
                // igual en todas; fuera de cualquier estructura no hace nada (Ocram, 2026-12-10).
                equationTab()
                return true
            }
            // Las flechas recorren la ecuación ya construida (numerador, índices, huecos…), como Word;
            // al pasar del principio o del final, el cursor sale al texto.
            Key.DirectionLeft, Key.DirectionRight -> {
                val forward = event.key == Key.DirectionRight
                val placeholder = !sel.collapsed && text.substring(sel.min, sel.max) == com.procesadortexto.shared.math.LinearMath.PLACEHOLDER
                if (shift) {
                    moveTo(if (forward) sel.end + 1 else sel.end - 1)
                } else if (!sel.collapsed && !placeholder) {
                    moveTo(if (forward) sel.max else sel.min)
                } else {
                    val k = neighbourOffset(forward)
                    if (k == null) leave(after = forward) else setEquationCaret(k)
                }
                return true
            }
            Key.DirectionUp, Key.DirectionDown -> {
                verticalOffset(event.key == Key.DirectionUp)?.let { setEquationCaret(it, shift) }
                return true
            }
            Key.MoveHome -> { moveTo(equationStops()?.stops?.minOfOrNull { it.offset } ?: 0); return true }
            Key.MoveEnd -> { moveTo(equationStops()?.stops?.maxOfOrNull { it.offset } ?: text.length); return true }
            Key.Backspace -> {
                composer.reset()
                // Sin nada dentro, retroceso quita la ecuación entera.
                if (text.isEmpty() || text == com.procesadortexto.shared.math.LinearMath.PLACEHOLDER) {
                    acceptEquation("")
                    return true
                }
                if (removeEmptyFunctionArg() || backspaceAfterName()) return true
                if (!sel.collapsed) typeInEquation("")
                else if (sel.start > 0) equationValue = TextFieldValue(text.removeRange(sel.start - 1, sel.start), TextRange(sel.start - 1))
                return true
            }
            Key.Delete -> {
                composer.reset()
                if (!sel.collapsed) typeInEquation("")
                else if (sel.start < text.length) equationValue = TextFieldValue(text.removeRange(sel.start, sel.start + 1), TextRange(sel.start))
                return true
            }
        }
        if (ctrl && !event.isAltGr()) {
            if (event.key == Key.A) equationValue = v.copy(selection = TextRange(0, text.length))
            // Ctrl+Z / Ctrl+Y: deshacen y rehacen lo escrito en la ecuación, paso a paso (RF-019).
            if (event.key == Key.Z) undoInEquation(redo = shift)
            if (event.key == Key.Y) undoInEquation(redo = true)
            // El resto de atajos con Ctrl no se aplican dentro de la ecuación.
            return true
        }
        if (event.isAltPressed && !event.isAltGr()) return onShortcut(event)
        val typed = typedText(event) ?: return onShortcut(event)
        val out = composer.feed(typed, config.keyboard.current ?: run { typeInEquation(typed); return true })
        if (out.isNotEmpty()) typeInEquation(out)
        return true
    }

    /**
     * Al llegar con las flechas a una ecuación, el cursor entra en ella y sigue moviéndose dentro
     * (RF-019, como Word): → justo antes de la ecuación, o ← justo detrás.
     */
    private fun enterEquationWithArrow(event: KeyEvent): Boolean {
        val e = editor ?: return false
        if (event.isShiftPressed || event.isCtrlPressed || event.isAltPressed || !canEdit()) return false
        val forward = when (event.key) {
            Key.DirectionRight -> true
            Key.DirectionLeft -> false
            else -> return false
        }
        val s = e.selection
        if (!s.isCollapsed) return false
        val at = s.start
        val target = if (forward) at.offset else at.offset - 1
        if (target < 0) return false
        val sel = e.equationSelection(at.paragraph, target) ?: return false
        composer.reset()
        e.select(sel)
        openEquation(caretAtStart = forward)
        return true
    }

    private fun typeNow(text: String): Boolean {
        editing { type(text) }
        return true
    }

    /** Lo que escribe la tecla: según teclado.json si se conoce su posición, si no lo que diga el sistema. */
    private fun typedText(event: KeyEvent): String? {
        val layout = config.keyboard.current
        val code = event.physicalKey()
        if (layout != null && code != null) {
            layout.charFor(code, event.isShiftPressed, event.isAltGr(), event.isCapsLock())?.let { return it.ifEmpty { null } }
        }
        val cp = event.utf16CodePoint
        // Android marca las teclas muertas con el bit alto (KeyCharacterMap.COMBINING_ACCENT).
        if (cp < 0 && layout?.directCircumflex == true && (cp and 0x7FFFFFFF) in setOf(0x302, 0x5E, 0x2C6)) return "^"
        if (cp <= 0 || cp < 0x20 || cp == 0x7F) return null
        val raw = if (cp > 0xFFFF) {
            val v = cp - 0x10000
            charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
        } else {
            cp.toChar().toString()
        }
        return layout?.normalize(raw) ?: raw
    }

    // ------------------------------------------------------------ Teclado en pantalla (RF-048)

    /** Veces que se ha pedido el teclado en pantalla con un toque en el texto. */
    var keyboardRequests by mutableStateOf(0)
        private set

    /**
     * Tras el toque o el clic [p] en el documento, en modo táctil vuelve a salir el teclado en pantalla si
     * estaba escondido (RF-048, Ocram 2026-12-27). Al seleccionar una imagen, no: ahí no se escribe.
     */
    fun askKeyboard(p: PagePointer) {
        val tap = p.kind == PagePointer.Kind.TAP || p.kind == PagePointer.Kind.PRESS && !p.touch
        if (tap && ui.touchMode && canEdit() && editor?.selectedImage() == null) keyboardRequests++
    }

    val softKeyboard = object : SoftKeyboardSink {
        override fun commitText(raw: String) {
            // El sistema puede mandar ˆ (tecla muerta de Android): se escribe ^ (teclado.json).
            val text = config.keyboard.current?.normalize(raw) ?: raw
            if (equationEdit != null) {
                // El sistema puede mandar la tecla Tab como texto: en la ecuación sale de la estructura.
                if (text == "\t") equationTab() else typeInEquation(text)
            } else editing { type(text) }
        }

        override fun deleteBefore(count: Int) {
            if (equationEdit != null) {
                val v = equationValue
                if (v.text.isEmpty() || v.text == com.procesadortexto.shared.math.LinearMath.PLACEHOLDER) {
                    acceptEquation("")
                    return
                }
                if (removeEmptyFunctionArg() || backspaceAfterName()) return
                if (!v.selection.collapsed) typeInEquation("") else {
                    val k = (v.selection.start - count).coerceAtLeast(0)
                    equationValue = TextFieldValue(v.text.removeRange(k, v.selection.start), TextRange(k))
                }
                return
            }
            repeat(count) { editing { backspace() } }
        }

        override fun deleteAfter(count: Int) {
            if (equationEdit != null) {
                val v = equationValue
                val k = (v.selection.max + count).coerceAtMost(v.text.length)
                equationValue = TextFieldValue(v.text.removeRange(v.selection.min, k), TextRange(v.selection.min))
                return
            }
            repeat(count) { editing { delete() } }
        }

        override fun enter() {
            if (equationEdit != null) acceptEquation(equationText) else editing { newParagraph() }
        }
    }

    // ------------------------------------------------------------ Ratón

    /** Posición del documento bajo el puntero, siguiendo a otras páginas si se sale de la suya. */
    private fun hit(p: PagePointer): DocPos? {
        val e = editor ?: return null
        val map = caretMap ?: return null
        var page = p.page
        var y = p.y
        while (y < 0 && page > 0) {
            page--
            y += e.pages[page].height + p.gapPt
        }
        while (page < e.pages.size - 1 && y > e.pages[page].height) {
            y -= e.pages[page].height + p.gapPt
            page++
        }
        return map.hit(page, p.x, y)
    }

    private var dragMode = 1
    private var dragAnchor: Selection? = null

    /** Zona de tabla bajo el ratón (para el puntero) y tabla sobre la que está (para su icono). */
    var hoverZone by mutableStateOf<TableZone?>(null)
    var hoverTable by mutableStateOf<Int?>(null)

    /** Tirador de imagen bajo el ratón (hx, hy), o null. */
    var hoverImage by mutableStateOf<Pair<Int, Int>?>(null)

    /** El ratón está sobre una imagen: flecha normal, como en Word. */
    var hoverOnImage by mutableStateOf(false)
    private var tableDrag: TableZone? = null

    /** Página y y del puntero, siguiendo a otras páginas si se sale de la suya. */
    // ------------------------------------------------ Selección táctil (RF-048)

    /** Tirador que se arrastra (0 = inicio, 1 = final) y el extremo que se queda quieto. */
    private var touchHandleDrag: Int? = null
    private var touchHandleFixed: DocPos? = null

    /** Radio de los tiradores en puntos del documento con el zoom actual. */
    private fun touchHandleRadiusPt(): Float = TOUCH_HANDLE_DP / (zoom * PT_TO_DP)

    /** Tirador de la selección (0 = inicio, 1 = final) bajo el dedo, o null. */
    private fun touchHandleAt(p: PagePointer): Int? {
        val e = editor ?: return null
        val sel = e.selection
        if (sel.isCollapsed || e.selectedCellParagraphs() != null) return null
        val map = caretMap ?: return null
        val (page, y) = pageOf(p)
        val r = touchHandleRadiusPt()
        var best: Int? = null
        var bestD = Float.MAX_VALUE
        for ((k, pos) in listOf(sel.start, sel.end).withIndex()) {
            val placed = map.find(pos) ?: continue
            if (placed.page != page) continue
            val l = placed.line
            val cx = l.xOf(pos.offset) + if (k == 0) -r else r
            val cy = l.baseline + l.descent + r
            val (lx, ly) = l.local(p.x, y)
            val d = kotlin.math.hypot(lx - cx, ly - cy)
            if (d < r * 2.4f && d < bestD) { best = k; bestD = d }
        }
        return best
    }

    /** Seleccionar la palabra pulsada (RF-065), arrastre tras ello y, en modo táctil, los tiradores. true = atendido. */
    private fun touchPointer(p: PagePointer): Boolean {
        val e = editor ?: return false
        if (!ui.touchMode && p.kind != PagePointer.Kind.LONG_PRESS && p.kind != PagePointer.Kind.LINE) return false
        when (p.kind) {
            PagePointer.Kind.LONG_PRESS, PagePointer.Kind.LINE -> {
                val pos = hit(p) ?: return true
                composer.reset()
                desiredX = null
                contextMenuAt = null
                touchHandleDrag = null
                val line = p.kind == PagePointer.Kind.LINE
                val sel = if (line) caretMap?.lineSelection(pos) ?: Selection(pos) else e.wordSelection(pos)
                // Arrastrar sin levantar el dedo amplía por palabras o por líneas (DRAG normal con dragMode 2 o 4).
                dragMode = if (line) 4 else 2
                dragAnchor = sel
                e.select(sel)
                keepView = true
                changed()
                return true
            }
            PagePointer.Kind.PRESS -> {
                if (!p.touch) return false
                val h = touchHandleAt(p) ?: return false
                touchHandleDrag = h
                touchHandleFixed = if (h == 0) e.selection.end else e.selection.start
                return true
            }
            PagePointer.Kind.DRAG -> {
                if (touchHandleDrag == null) return false
                val fixed = touchHandleFixed ?: return true
                // El dedo tapa el tirador, que cuelga bajo la línea: se mira un poco más arriba.
                val up = (TOUCH_HANDLE_DP + 10f) / (zoom * PT_TO_DP)
                val shifted = PagePointer(p.page, p.x, p.y - up, p.kind, p.clicks, false, false, p.gapPt, p.viewX, p.viewY, touch = true)
                val pos = hit(shifted) ?: return true
                if (pos != fixed) e.select(Selection(fixed, pos))
                keepView = true
                changed()
                return true
            }
            PagePointer.Kind.RELEASE -> {
                if (touchHandleDrag == null) return false
                touchHandleDrag = null
                touchHandleFixed = null
                return true
            }
            else -> return false
        }
    }

    private fun pageOf(p: PagePointer): Pair<Int, Float> {
        val e = editor ?: return p.page to p.y
        var page = p.page
        var y = p.y
        while (y < 0 && page > 0) {
            page--
            y += e.pages[page].height + p.gapPt
        }
        while (page < e.pages.size - 1 && y > e.pages[page].height) {
            y -= e.pages[page].height + p.gapPt
            page++
        }
        return page to y
    }

    private fun boxes(page: Int): List<CellBox> = editor?.pages?.getOrNull(page)?.items?.filterIsInstance<CellBox>().orEmpty()

    private fun tableZone(page: Int, x: Float, y: Float): TableZone? = tableZoneAt(boxes(page), x, y)

    private fun tableAt(page: Int, x: Float, y: Float): Int? = tableAtPoint(boxes(page), x, y)

    /**
     * Seleccionar con el icono de la tabla o los selectores de fila y columna no mueve la vista,
     * como en Word (el cursor queda en la última celda, que puede estar fuera de la pantalla).
     */
    private var keepView = false

    /** true una sola vez tras una selección que no debe desplazar el documento. */
    fun consumeKeepView(): Boolean = keepView.also { keepView = false }

    /** Tabla cuyo icono de selección se ve: la del ratón o, si no, la del cursor (en modo táctil no hay ratón). */
    fun handleTable(): Int? = hoverTable ?: version.let { editor?.focusTableKey() }

    /** Se arrastra desde un selector de fila o de columna: amplía por filas o columnas, como Word. */
    private fun dragTable(zone: TableZone, p: PagePointer): Boolean {
        val e = editor ?: return false
        val (page, y) = pageOf(p)
        val bs = boxes(page).filter { cellTable(it, zone) }
        val sel = when (zone) {
            is TableZone.Row -> bs.firstOrNull { y >= it.y && y < it.y + it.height }?.let { e.rowSelection(zone.paragraph, it.firstParagraph) }
            is TableZone.Column -> bs.firstOrNull { p.x >= it.x && p.x < it.x + it.width }?.let { e.columnSelection(zone.paragraph, it.firstParagraph) }
            is TableZone.Handle -> null
        } ?: return true
        e.select(sel)
        keepView = true
        changed()
        return true
    }

    private fun cellTable(box: CellBox, zone: TableZone): Boolean {
        val e = editor ?: return false
        return e.tableKeyOf(box.firstParagraph) == e.tableKeyOf(zone.paragraph)
    }

    fun onPointer(p: PagePointer) {
        val e = editor ?: return
        if (p.kind == PagePointer.Kind.HOVER) {
            val (page, y) = pageOf(p)
            // Sobre los tiradores de la imagen seleccionada: flechas de cambiar el tamaño (RF-027).
            // Sobre una imagen flotante: flecha de mover (se arrastra).
            hoverImage = if (canEdit()) imageHandleAt(page, p.x, y, touch = false)?.let { it.hx to it.hy }
                ?: (0 to 0).takeIf { imageAt(page, p.x, y)?.floating == true } else null
            hoverOnImage = imageAt(page, p.x, y) != null
            hoverZone = tableZone(page, p.x, y)
            hoverTable = hoverZone?.let { e.tableKeyOf(it.paragraph) } ?: tableAt(page, p.x, y)
            return
        }
        if (p.kind == PagePointer.Kind.PASTE) {
            // Como pulsar ahí y luego Ctrl+V.
            onPointer(PagePointer(p.page, p.x, p.y, PagePointer.Kind.TAP, 1, p.shift, false, p.gapPt, p.viewX, p.viewY, p.touch))
            run("pegar")
            return
        }
        if (touchPointer(p)) return
        if (storyPointer(p)) return
        if (editor?.story == null && imagePointer(p)) return
        if (editor?.story == null && equationPointer(p)) return
        if (p.kind == PagePointer.Kind.PRESS || p.kind == PagePointer.Kind.TAP) {
            tableDrag = null
            val (page, y) = pageOf(p)
            val zone = if (p.shift) null else tableZone(page, p.x, y)
            val sel = when (zone) {
                is TableZone.Handle -> e.tableSelection(zone.paragraph)
                is TableZone.Row -> e.rowSelection(zone.paragraph)
                is TableZone.Column -> e.columnSelection(zone.paragraph)
                null -> null
            }
            if (sel != null) {
                composer.reset()
                desiredX = null
                contextMenuAt = null
                tableDrag = zone
                e.select(sel)
                keepView = true
                changed()
                return
            }
        }
        if (p.kind == PagePointer.Kind.DRAG) tableDrag?.let { if (dragTable(it, p)) return }
        if (p.kind == PagePointer.Kind.RELEASE) tableDrag = null
        val pos = hit(p) ?: return
        composer.reset()
        desiredX = null
        val map = caretMap
        val inLeftMargin = p.x < e.model.finalSection.marginLeft - 4f
        when (p.kind) {
            PagePointer.Kind.TAP -> {
                e.select(Selection(pos))
                // Un clic o un toque no mueve la vista, como en Word (también en tablas e imágenes).
                keepView = true
                applyBrush()
            }
            PagePointer.Kind.PRESS -> {
                keepView = true
                contextMenuAt = null
                // Ctrl+clic en un vínculo lo sigue, como en Word (RF-037).
                if (p.ctrl && !p.shift && p.clicks == 1) e.hyperlinkAt(pos)?.let { link ->
                    dragAnchor = null
                    followHyperlink(link)
                    return
                }
                // Ctrl+clic en una referencia cruzada (REF/PAGEREF \h) va a su destino, como en Word (RF-043).
                if (p.ctrl && !p.shift && p.clicks == 1) e.fieldBookmarkAt(pos)?.let { name ->
                    dragAnchor = null
                    followHyperlink(DocxEditor.HyperlinkInfo("", "#$name", Selection(pos)))
                    return
                }
                dragMode = p.clicks
                val sel = when {
                    p.shift -> Selection(e.selection.anchor, pos)
                    inLeftMargin && map != null -> map.lineSelection(pos).also { dragMode = 4 }
                    p.clicks == 2 -> e.wordSelection(pos)
                    p.clicks == 3 -> e.paragraphSelection(pos)
                    p.ctrl -> e.sentenceSelection(pos)
                    else -> Selection(pos)
                }
                dragAnchor = sel
                e.select(sel)
            }
            PagePointer.Kind.DRAG -> {
                val a = dragAnchor ?: Selection(pos)
                // Con doble o triple clic, arrastrar amplía por palabras o párrafos, como Word.
                val unit = when (dragMode) {
                    2 -> e.wordSelection(pos)
                    3 -> e.paragraphSelection(pos)
                    4 -> map?.lineSelection(pos) ?: Selection(pos)
                    else -> Selection(pos)
                }
                e.select(if (unit.start < a.start) Selection(a.end, unit.start) else Selection(a.start, maxOf(unit.end, a.end)))
            }
            PagePointer.Kind.RELEASE -> applyBrush()
            PagePointer.Kind.LONG_PRESS, PagePointer.Kind.LINE, PagePointer.Kind.HOVER, PagePointer.Kind.PASTE -> {}
            PagePointer.Kind.SECONDARY -> {
                // Clic derecho fuera de la selección coloca el cursor (como Word) y abre el menú.
                val s = e.selection
                if (s.isCollapsed || pos < s.start || pos > s.end) e.select(Selection(pos))
                keepView = true
                contextMenuAt = p.viewX to p.viewY
            }
        }
        changed()
    }

    private fun equationBoxAt(page: Int, x: Float, y: Float): EquationBox? =
        editor?.pages?.getOrNull(page)?.items?.lastOrNull { it is EquationBox && x >= it.x && x <= it.x + it.width && y >= it.y && y <= it.y + it.height } as EquationBox?

    /**
     * Clic sobre una ecuación (RF-019): la selecciona; doble clic (o doble toque) la abre en el
     * editor; clic derecho la selecciona y abre el menú. Con la barra de ecuación abierta, un
     * clic en otra parte del documento acepta la ecuación, como al salir de ella en Word.
     */
    private fun equationPointer(p: PagePointer): Boolean {
        val e = editor ?: return false
        if (equationEdit != null && (p.kind == PagePointer.Kind.DRAG || p.kind == PagePointer.Kind.RELEASE)) {
            // Arrastrar dentro de la ecuación selecciona parte de ella.
            if (p.kind == PagePointer.Kind.DRAG) pageOf(p).let { (page, y) -> placeEquationCaret(page, p.x, y, extend = true) }
            return true
        }
        val press = p.kind == PagePointer.Kind.PRESS || p.kind == PagePointer.Kind.TAP || p.kind == PagePointer.Kind.SECONDARY
        if (!press) return false
        val (page, y) = pageOf(p)
        val box = if (p.shift) null else equationBoxAt(page, p.x, y)
        val editing = equationEdit
        if (editing != null) {
            if (box != null && box.paragraph == editing.ref.paragraph && box.offset == editing.ref.offset) {
                if (p.kind != PagePointer.Kind.SECONDARY) placeEquationCaret(page, p.x, y)
                focusRequests++
                return true
            }
            acceptEquation(equationText)
        }
        if (box == null) return false
        val sel = e.equationSelection(box.paragraph, box.offset) ?: return false
        composer.reset()
        desiredX = null
        e.select(sel)
        keepView = true
        when {
            p.kind == PagePointer.Kind.SECONDARY -> contextMenuAt = p.viewX to p.viewY
            canEdit() -> {
                // Un clic en la ecuación pone el cursor dentro de ella, donde se ha pulsado (como Word).
                contextMenuAt = null
                changed()
                openEquation()
                placeEquationCaret(page, p.x, y)
                return true
            }
            else -> contextMenuAt = null
        }
        changed()
        return true
    }

    // ------------------------------------------------------------ Barra inferior

    fun pageText(currentPage: Int): String {
        val total = (editor ?: return "").pages.size
        return "Página ${currentPage.coerceIn(1, total)} de $total"
    }

    /** Palabras del documento y, si hay selección, las seleccionadas (RF-035). */
    fun wordsText(): String {
        val e = editor ?: return ""
        val words = e.wordCount(false)
        return if (e.selection.isCollapsed) "$words palabras" else "${e.wordCount(true)} de $words palabras"
    }

    private companion object {
        /** Lo último que se supo del ratón y el teclado en este proceso, en cualquier ventana. */
        var lastInputDevices: Boolean? = null

        /** Comandos que no editan el documento: los únicos que funcionan en el modo visualización (RF-063). */
        val VIEW_COMMANDS = setOf(
            "modoVisualizacion", "verBarraSuperior", "verBarraHerramientas", "verBarraInferior",
            "fijarBarraSuperior", "fijarBarraHerramientas", "fijarBarraInferior",
            "girarBarraSuperior", "girarBarraHerramientas", "girarBarraInferior", "girarPanelNavegacion", "nuevo", "nuevoDesdePlantilla", "abrir", "recientes",
            "guardar", "guardarComo", "guardarComoPlantilla", "imprimirPdf", "exportarPdf", "imprimir", "historialVersiones", "opciones",
            "archivosConfiguracion", "recargarConfiguracion", "panelNavegacion", "fijarPanelNavegacion", "zoom100", "documentosAbiertos", "cambiarDocumento",
            "cerrarDocumento", "nuevaVentana", "modoOscuro", "modoTactil", "pantallaCompleta",
        )

        /** Texto que se deja en el portapapeles al copiar solo una imagen (para reconocerla al pegar). */
        const val IMAGE_MARK = "\uFFFC"
        /** Nombre de un documento nuevo, sin guardar todavía (RF-001). */
        const val UNTITLED = "Documento1.docx"

        /** Separador invisible del formato lineal: detrás de un nombre de función lo deja como texto. */
        const val NAME_END = '\u200B'

        /** Opciones de "Ajustar texto", en el orden de Word. */
        val WRAP_OPTIONS = listOf(
            com.procesadortexto.shared.model.ImageWrap.INLINE to "En línea con el texto",
            com.procesadortexto.shared.model.ImageWrap.SQUARE to "Cuadrado",
            com.procesadortexto.shared.model.ImageWrap.TIGHT to "Estrecho",
            com.procesadortexto.shared.model.ImageWrap.TOP_AND_BOTTOM to "Arriba y abajo",
            com.procesadortexto.shared.model.ImageWrap.BEHIND to "Detrás del texto",
            com.procesadortexto.shared.model.ImageWrap.IN_FRONT to "Delante del texto",
        )
        val ARROWS = setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)

        /** Teclas que abren una estructura con hueco al escribir una ecuación. */
        /** Lo que une las partes de una estructura en el formato lineal: fracción, índices, n-aria, límites. */
        private val STRUCTURE_JOINERS = setOf('/', '^', '_', '▒', '┬', '┴', '¦')

        /** Pasos de deshacer que deja una ecuación al salir de ella (los más recientes). */
        const val MAX_EQUATION_STEPS = 200
        val STRUCTURE_KEYS = setOf("^", "_", "/", "√")
        val LETTERS: Map<Key, String> = mapOf(
            Key.A to "A", Key.B to "B", Key.C to "C", Key.D to "D", Key.E to "E", Key.F to "F", Key.G to "G",
            Key.H to "H", Key.I to "I", Key.J to "J", Key.K to "K", Key.L to "L", Key.M to "M", Key.N to "N",
            Key.O to "O", Key.P to "P", Key.Q to "Q", Key.R to "R", Key.S to "S", Key.T to "T", Key.U to "U",
            Key.V to "V", Key.W to "W", Key.X to "X", Key.Y to "Y", Key.Z to "Z",
        )
        val DIGITS: Map<Key, String> = mapOf(
            Key.Zero to "0", Key.One to "1", Key.Two to "2", Key.Three to "3", Key.Four to "4",
            Key.Five to "5", Key.Six to "6", Key.Seven to "7", Key.Eight to "8", Key.Nine to "9",
        )
    }
}
