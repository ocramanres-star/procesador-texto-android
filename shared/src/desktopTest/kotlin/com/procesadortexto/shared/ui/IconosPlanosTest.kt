package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.use
import kotlin.test.Test
import kotlin.test.assertTrue

/** Iconos planos (RF-046): se dibujan con relleno de color y sin sombras (solo colores de la paleta). */
class IconosPlanosTest {
    @Test
    fun cadaIconoTieneRellenoDeColor() {
        for (name in FlatIcons.COMMANDS + "papelera") {
            val img = ImageComposeScene(48, 48, Density(1f)) {
                Row(Modifier.background(Color.White)) { FlatIcon(name, 48.dp) }
            }.use { it.render() }
            val bmp = org.jetbrains.skia.Bitmap.makeFromImage(img)
            var colored = 0
            for (x in 0 until 48 step 2) for (y in 0 until 48 step 2) {
                val c = bmp.getColor(x, y)
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                if (maxOf(r, g, b) - minOf(r, g, b) > 30) colored++
            }
            assertTrue(colored > 20, "$name tiene color ($colored puntos)")
            System.getenv("CAPTURAR_ICONOS")?.let { dir ->
                java.io.File(dir, "$name.png").writeBytes(img.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
            }
        }
    }
}
