package com.procesadortexto.shared.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily
import com.procesadortexto.shared.fonts.BundledFonts
import com.procesadortexto.shared.config.ConfigStorage
import com.procesadortexto.shared.fonts.FontCatalog
import com.procesadortexto.shared.fonts.FontFace
import com.procesadortexto.shared.fonts.TrueTypeFont
import com.procesadortexto.shared.fonts.UserFonts
import com.procesadortexto.shared.resources.Res
import com.procesadortexto.shared.resources.allFontResources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.Font

/**
 * Medidas de las fuentes incluidas (DT-004), una sola vez para todas las ventanas. Cada archivo se lee
 * cuando un documento lo necesita: leer los 21 al empezar retrasaba el primer documento (RNF-002).
 */
object DocumentFonts {
    private val mutex = Mutex()
    private val bundled: FontCatalog by lazy { BundledFonts.catalog { key -> runBlocking { Res.readBytes(BundledFonts.path(key)) } } }

    /** Lo cargado: de qué carpeta y con qué archivos de fuentes/ (RF-047). */
    private class Loaded(val location: String, val files: List<String>, val catalog: FontCatalog, val problems: List<String>)

    private var loaded: Loaded? = null

    /** Las fuentes incluidas y las de la carpeta fuentes/ de [storage]. */
    suspend fun catalog(storage: ConfigStorage): FontCatalog = mutex.withLock {
        loaded?.takeIf { it.location == storage.location } ?: withContext(Dispatchers.Default) { load(storage) }.also { loaded = it }
    }.catalog

    private fun load(storage: ConfigStorage): Loaded {
        val files = UserFonts.files(storage)
        if (files.isEmpty()) return Loaded(storage.location, files, bundled, emptyList())
        val user = UserFonts.load(storage, files) { bundled.face(BundledFonts.common.first())!!.font }
        return Loaded(storage.location, files, FontCatalog(bundled.allFaces + user.faces), user.problems)
    }

    /**
     * Al abrir una ventana, en segundo plano: crea la carpeta fuentes/, vuelve a mirar qué fuentes hay en
     * ella y lee las de un documento nuevo. Devuelve los archivos que no se pueden usar.
     */
    suspend fun refresh(storage: ConfigStorage): List<String> = withContext(Dispatchers.Default) {
        UserFonts.createFolder(storage)
        val now = mutex.withLock {
            loaded?.takeIf { it.location == storage.location && it.files == UserFonts.files(storage) } ?: load(storage).also { loaded = it }
        }
        for (bold in listOf(false, true)) now.catalog.resolve("Calibri", bold, italic = false).font
        now.problems
    }
}

/** Familias de Compose para dibujar cada archivo de fuente, por su clave (p. ej. "carlito_bold"). */
@Composable
internal fun rememberDocumentFontFamilies(): Map<String, FontFamily> {
    val fonts = Res.allFontResources.entries.sortedBy { it.key }.map { (key, resource) -> key to Font(resource) }
    return remember(fonts) { fonts.associate { (key, font) -> key to FontFamily(font) } }
}

/** Familias de las fuentes del usuario (RF-047), por su archivo: se crean al dibujar la primera vez. */
private val userFamilies = HashMap<String, Pair<TrueTypeFont, FontFamily>>()

/** Con qué se dibuja [face]: una de las incluidas ([bundled]) o la del usuario. */
internal fun fontFamilyOf(face: FontFace, bundled: Map<String, FontFamily>): FontFamily? {
    if (!face.user) return bundled[face.key]
    userFamilies[face.key]?.let { (font, family) -> if (font === face.font) return family }
    return runCatching { com.procesadortexto.shared.fontFamilyFrom(face.key, face.font.data) }.getOrNull()?.also { userFamilies[face.key] = face.font to it }
}

/** Diccionario de ortografía en español (RF-034, RLA-ES de LibreOffice), cargado una sola vez para todas las ventanas. */
object SpellingDictionary {
    private val mutex = Mutex()
    private var es: com.procesadortexto.shared.editing.Hunspell? = null

    suspend fun spanish(): com.procesadortexto.shared.editing.Hunspell = mutex.withLock {
        es ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.procesadortexto.shared.editing.Hunspell(
                Res.readBytes("files/diccionarios/es_ES.aff").decodeToString(),
                Res.readBytes("files/diccionarios/es_ES.dic").decodeToString(),
            )
        }.also { es = it }
    }

    private val others = HashMap<String, com.procesadortexto.shared.editing.Hunspell>()

    /** Diccionario de [code]: el español incluido o el de la carpeta diccionarios/ de [storage] (RF-034). */
    suspend fun load(code: String, storage: com.procesadortexto.shared.config.ConfigStorage): com.procesadortexto.shared.editing.Hunspell {
        if (code == com.procesadortexto.shared.editing.ProofLanguages.BUILTIN) return spanish()
        return mutex.withLock {
            others[code] ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val dir = com.procesadortexto.shared.editing.ProofLanguages.DIR
                val aff = storage.readBytes("$dir/$code.aff") ?: error("falta $dir/$code.aff")
                val dic = storage.readBytes("$dir/$code.dic") ?: error("falta $dir/$code.dic")
                com.procesadortexto.shared.editing.Hunspell(
                    com.procesadortexto.shared.editing.ProofLanguages.decode(aff, aff),
                    com.procesadortexto.shared.editing.ProofLanguages.decode(dic, aff),
                )
            }.also { others[code] = it }
        }
    }
}
