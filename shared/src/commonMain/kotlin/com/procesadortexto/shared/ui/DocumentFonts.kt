package com.procesadortexto.shared.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily
import com.procesadortexto.shared.fonts.BundledFonts
import com.procesadortexto.shared.fonts.FontCatalog
import com.procesadortexto.shared.resources.Res
import com.procesadortexto.shared.resources.allFontResources
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.compose.resources.Font

/** Carga una sola vez las medidas de las fuentes incluidas (DT-004). */
object DocumentFonts {
    private val mutex = Mutex()
    private var catalog: FontCatalog? = null

    suspend fun catalog(): FontCatalog = mutex.withLock {
        catalog ?: run {
            val bytes = BundledFonts.keys.associateWith { Res.readBytes(BundledFonts.path(it)) }
            BundledFonts.catalog { bytes.getValue(it) }.also { catalog = it }
        }
    }
}

/** Familias de Compose para dibujar cada archivo de fuente, por su clave (p. ej. "carlito_bold"). */
@Composable
internal fun rememberDocumentFontFamilies(): Map<String, FontFamily> {
    val fonts = Res.allFontResources.entries.sortedBy { it.key }.map { (key, resource) -> key to Font(resource) }
    return remember(fonts) { fonts.associate { (key, font) -> key to FontFamily(font) } }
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
