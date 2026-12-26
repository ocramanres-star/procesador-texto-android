package com.procesadortexto.shared.config

import com.procesadortexto.shared.commands.CommandCatalog

/**
 * Dónde se guardan los archivos de configuración (atajos.json, teclado.json, cinta.json,
 * interfaz.json…): una carpeta accesible desde el gestor de archivos (DT-006).
 */
interface ConfigStorage {
    /** Descripción de la carpeta para mostrarla al usuario. */
    val location: String

    fun read(name: String): String?

    fun write(name: String, text: String)

    /** Archivo binario de una subcarpeta ("iconos/guardar.png", RF-061), o null si no existe. */
    fun readBytes(name: String): ByteArray? = null

    fun writeBytes(name: String, bytes: ByteArray): Unit = throw UnsupportedOperationException("Esta carpeta no admite archivos de imagen")

    fun delete(name: String) {}

    /** Nombres de los archivos de la subcarpeta [dir] (sin la carpeta delante). */
    fun list(dir: String): List<String> = emptyList()
}

/** Almacenamiento en memoria (pruebas y vista previa). */
class MemoryConfigStorage(override val location: String = "memoria") : ConfigStorage {
    val files = LinkedHashMap<String, String>()
    override fun read(name: String): String? = files[name]
    override fun write(name: String, text: String) {
        files[name] = text
    }

    val binary = LinkedHashMap<String, ByteArray>()
    override fun readBytes(name: String): ByteArray? = binary[name]
    override fun writeBytes(name: String, bytes: ByteArray) {
        binary[name] = bytes.copyOf()
    }
    override fun delete(name: String) {
        binary.remove(name)
        files.remove(name)
    }
    override fun list(dir: String): List<String> = binary.keys.filter { it.startsWith("$dir/") }.map { it.removePrefix("$dir/") }
}

/** Toda la configuración cargada, con los errores encontrados (la app arranca igualmente). */
class AppConfig(
    val shortcuts: ShortcutConfig,
    val ribbon: RibbonConfig,
    val ui: UiConfig,
    val keyboard: KeyboardConfig,
    /** estilos.json (RF-009, RF-010). */
    val styles: StylesConfig,
    /** simbolos.json (RF-020 a RF-022). */
    val symbols: EquationSymbolsConfig,
    /** "atajos.json, línea 4, columna 3: falta una coma…" */
    val errors: List<String>,
    val location: String,
    /** Imágenes de la carpeta iconos/ (RF-061): nombre del archivo → contenido. */
    val iconFiles: Map<String, ByteArray> = emptyMap(),
    /** Palabras añadidas al diccionario (RF-034, diccionario.json). */
    val userWords: Set<String> = emptySet(),
    /** temas.json (RF-064). */
    val themes: ThemesConfig = ThemesConfig(),
) {
    companion object {
        const val ATAJOS = "atajos.json"
        const val CINTA = "cinta.json"
        const val INTERFAZ = "interfaz.json"
        const val TECLADO = "teclado.json"
        const val ESTILOS = "estilos.json"
        const val TEMAS = "temas.json"

        /** Carpeta de los iconos propios (RF-061), dentro de la de configuración. */
        const val ICONOS = "iconos"

        /** Diccionario del usuario (RF-034): "Agregar al diccionario". No se restaura a valores de fábrica. */
        const val DICCIONARIO = "diccionario.json"

        /** Los archivos de configuración con lo que guarda cada uno y su contenido de fábrica (RF-025). */
        val FILES: List<Triple<String, String, String>> by lazy {
            listOf(
                Triple(ATAJOS, "Atajos de teclado de cada comando", Defaults.ATAJOS),
                Triple(CINTA, "Pestañas, grupos y botones de la cinta", Defaults.CINTA),
                Triple(INTERFAZ, "Apariencia y opciones (lo mismo que Archivo > Opciones)", Defaults.INTERFAZ),
                Triple(TEMAS, "Temas propios y el elegido para el modo claro y el oscuro", Defaults.TEMAS),
                Triple(TECLADO, "Distribuciones del teclado físico", Defaults.TECLADO),
                Triple(ESTILOS, "Estilos iniciales y niveles de las listas", Defaults.ESTILOS),
                Triple(EquationSymbolsConfig.FILE, "Símbolos y estructuras de las ecuaciones", EquationSymbolsConfig.DEFAULT_JSON),
            )
        }

        /** Vuelve a escribir todos los archivos con los valores de fábrica. Devuelve los que no se pudieron escribir. */
        fun restoreDefaults(storage: ConfigStorage): List<String> =
            FILES.mapNotNull { (name, _, text) -> name.takeIf { runCatching { storage.write(name, text) }.isFailure } }

        val DEFAULT = AppConfig(
            ShortcutConfig.parse(Json.parse(Defaults.ATAJOS)),
            RibbonConfig.parse(Json.parse(Defaults.CINTA)),
            UiConfig.parse(Json.parse(Defaults.INTERFAZ)),
            KeyboardConfig.parse(Json.parse(Defaults.TECLADO)),
            StylesConfig.DEFAULT,
            EquationSymbolsConfig.DEFAULT,
            emptyList(),
            "",
        )

        /**
         * Lee la configuración. Si un archivo no existe se crea con los valores por omisión;
         * si tiene un error, se usan los valores por omisión de ese archivo y se informa de la
         * línea que falla (especificación, "Archivos de configuración").
         */
        fun load(storage: ConfigStorage, knownCommands: Set<String>): AppConfig {
            val errors = ArrayList<String>()
            fun <T> file(name: String, default: String, parse: (Any?) -> T): T {
                val text = try {
                    storage.read(name)
                } catch (e: Exception) {
                    errors += "$name: no se puede leer (${e.message})"
                    null
                } ?: run {
                    runCatching { storage.write(name, default) }
                    default
                }
                return try {
                    parse(Json.parse(text))
                } catch (e: JsonError) {
                    errors += "$name, $e. Se usan los valores por omisión."
                    parse(Json.parse(default))
                } catch (e: ConfigException) {
                    errors += "$name: ${e.message}. Se usan los valores por omisión."
                    parse(Json.parse(default))
                }
            }
            val shortcuts = file(ATAJOS, Defaults.ATAJOS, ShortcutConfig::parse).withMissingDefaults(ShortcutConfig.parse(Json.parse(Defaults.ATAJOS)))
                .let { s -> if (s.bindings.keys.none { it in CommandCatalog.RETIRED }) s else ShortcutConfig(s.bindings.filterKeys { it !in CommandCatalog.RETIRED }, s.problems) }
            val ribbon = file(CINTA, Defaults.CINTA, RibbonConfig::parse).withNewButtons().withMissingContextTabs(RibbonConfig.parse(Json.parse(Defaults.CINTA)))
                .withoutCommands(CommandCatalog.RETIRED)
            val ui = file(INTERFAZ, Defaults.INTERFAZ, UiConfig::parse)
            val keyboard = file(TECLADO, Defaults.TECLADO, KeyboardConfig::parse)
            val styles = file(ESTILOS, Defaults.ESTILOS, StylesConfig::parse)
            val symbols = file(EquationSymbolsConfig.FILE, EquationSymbolsConfig.DEFAULT_JSON, EquationSymbolsConfig::parse)
            val themes = file(TEMAS, Defaults.TEMAS, ThemesConfig::parse)
            errors += themes.problems.map { "$TEMAS: $it" }
            // Referencias a comandos que no existen: avisar, sin impedir arrancar (RNF-012).
            for (id in shortcuts.bindings.keys) if (id !in knownCommands) errors += "$ATAJOS: el comando \"$id\" no existe."
            for (id in ribbon.allCommands()) if (id !in knownCommands) errors += "$CINTA: el comando \"$id\" no existe."
            errors += shortcuts.problems.map { "$ATAJOS: $it" }
            val iconFiles = LinkedHashMap<String, ByteArray>()
            runCatching {
                for (f in storage.list(ICONOS)) if (IconFiles.isImage(f)) storage.readBytes("$ICONOS/$f")?.let { iconFiles[f] = it }
            }
            val userWords = runCatching { storage.read(DICCIONARIO) }.getOrNull()?.let { t ->
                try {
                    (t.let(Json::parse).asObject("El archivo")["palabras"] ?: emptyList<Any?>()).asList("\"palabras\"").map { it.asText("Cada palabra") }.toSet()
                } catch (e: Exception) {
                    errors += "$DICCIONARIO: ${e.message}"
                    emptySet()
                }
            } ?: emptySet()
            return AppConfig(shortcuts, ribbon, ui, keyboard, styles, symbols, errors, storage.location, iconFiles, userWords, themes)
        }
    }
}

/** Contenido válido como JSON pero con un valor incorrecto. */
class ConfigException(message: String) : Exception(message)

internal fun Any?.asObject(what: String): Map<String, Any?> =
    (this as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: throw ConfigException("$what debe ser un objeto { … }")

internal fun Any?.asList(what: String): List<Any?> = this as? List<Any?> ?: throw ConfigException("$what debe ser una lista [ … ]")

internal fun Any?.asText(what: String): String = this as? String ?: throw ConfigException("$what debe ser un texto entre comillas")

/** Archivos de imagen admitidos como iconos de la cinta (RF-061). */
object IconFiles {
    val EXTENSIONS = listOf("svg", "png", "jpg", "jpeg")

    fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in EXTENSIONS

    /** Archivo de iconos/ que sustituye al icono de serie de [command] ("guardar.png"), si hay. */
    fun forCommand(command: String, files: Set<String>): String? =
        EXTENSIONS.firstNotNullOfOrNull { ext -> files.firstOrNull { it.equals("$command.$ext", ignoreCase = true) } }
}
