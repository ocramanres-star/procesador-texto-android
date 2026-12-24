package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.procesadortexto.shared.commands.CommandCatalog
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Iconos de serie (RF-046, RF-061): todas las herramientas tienen el suyo y se ven sobre claro y oscuro. */
class IconosPlanosTest {
    @Test
    fun todasLasHerramientasTienenIcono() {
        assertEquals(emptyList(), CommandCatalog.all.map { it.id }.filterNot(FlatIcons::has))
    }

    @Test
    fun cadaIconoSeVeEnClaroYEnOscuro() {
        for ((paper, ink) in listOf(Color.White to Color.Black, Color(0xFF202020) to Color.White)) for (name in FlatIcons.COMMANDS) {
            val img = ImageComposeScene(48, 48, Density(1f)) {
                Row(Modifier.background(paper)) { FlatIcon(name, 48.dp, color = ink) }
            }.use { it.render() }
            val bmp = org.jetbrains.skia.Bitmap.makeFromImage(img)
            val back = bmp.getColor(0, 47)
            fun part(c: Int, s: Int) = (c shr s) and 0xFF
            var drawn = 0
            for (x in 0 until 48) for (y in 0 until 48) {
                val c = bmp.getColor(x, y)
                if (listOf(0, 8, 16).maxOf { abs(part(c, it) - part(back, it)) } > 90) drawn++
            }
            assertTrue(drawn in 60..1700, "$name no se ve bien ($drawn puntos)")
        }
    }
}
