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
