package com.procesadortexto.shared.layout

import com.procesadortexto.shared.fonts.BundledFonts
import com.procesadortexto.shared.fonts.FontCatalog
import java.io.File

/** Carga las fuentes incluidas directamente desde composeResources para las pruebas. */
object PruebaFuentes {
    val catalogo: FontCatalog by lazy {
        BundledFonts.catalog { key -> File("src/commonMain/composeResources/" + BundledFonts.path(key)).readBytes() }
    }
}
