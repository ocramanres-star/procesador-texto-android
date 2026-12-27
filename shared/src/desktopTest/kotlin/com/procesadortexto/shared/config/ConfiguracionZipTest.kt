package com.procesadortexto.shared.config

import kotlin.test.*

/** Controles de interfaz.json (RF-065) y exportar o importar la configuración en un zip (RF-066). */
class ConfiguracionZipTest {
    @Test
    fun losControlesVanYVuelven() {
        val c = Controls(
            TouchControls(hold = GestureAction.MENU, twoFingers = GestureAction.PASTE, pinchZoom = false, holdMs = 700),
            MouseControls(middle = GestureAction.PASTE, wheelZoom = false, dragDp = 6),
            PenControls(asMouse = false, button = GestureAction.WORD, hover = false),
        )
        val ui = UiConfig(controls = c, topBarPinned = false)
        assertEquals(ui, UiConfig.parse(Json.parse(ui.toJson())))
        assertEquals(Controls(), Controls.parse(null))
        val e = assertFailsWith<ConfigException> { Controls.parse(Json.parse("{ \"raton\": { \"botonDerecho\": \"volar\" } }")) }
        assertTrue("botonDerecho" in e.message!!, e.message)
        assertFailsWith<ConfigException> { Controls.parse(Json.parse("{ \"tactil\": { \"tiempoMantener\": 5 } }")) }
    }

    @Test
    fun exportarElegirEImportarSoloLoElegido() {
        val origin = MemoryConfigStorage()
        origin.files["interfaz.json"] = UiConfig(font = "Caladea").toJson()
        origin.files["diccionario.json"] = "{ \"palabras\": [\"piword\"] }"
        val parts = ConfigPackage.available(origin)
        assertTrue(parts.any { it.name == "interfaz.json" } && parts.any { it.name == "diccionario.json" }, parts.map { it.name }.toString())
        val read = ConfigPackage.read(ConfigPackage.zip(parts))
        assertEquals(parts.map { it.name }, read.map { it.name })
        assertTrue(read.all { it.error == null }, read.map { it.error }.toString())

        val target = MemoryConfigStorage()
        target.files["diccionario.json"] = "{ \"palabras\": [\"ocram\"] }"
        ConfigPackage.apply(read.filter { it.name == "diccionario.json" }, target)
        assertNull(target.files["interfaz.json"], "no se eligió")
        assertEquals(setOf("ocram", "piword"), ConfigPackage.words(target.files["diccionario.json"]!!))
        ConfigPackage.apply(read, target)
        assertEquals("Caladea", UiConfig.parse(Json.parse(target.files["interfaz.json"]!!)).font)
    }

    @Test
    fun unZipConErroresORutasRaras() {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { z ->
            for ((n, t) in listOf("iconos/../../x.svg" to "<svg/>", "otra.txt" to "hola", "atajos.json" to "{ roto")) {
                z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry()
            }
        }
        val read = ConfigPackage.read(out.toByteArray())
        assertEquals(listOf("atajos.json"), read.map { it.name })
        assertNotNull(read.single().error)
        assertTrue(runCatching { ConfigPackage.read("no soy un zip".encodeToByteArray()) }.let { it.isFailure || it.getOrThrow().isEmpty() })
    }
}
