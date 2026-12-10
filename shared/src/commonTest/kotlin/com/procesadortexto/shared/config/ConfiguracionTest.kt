package com.procesadortexto.shared.config

import com.procesadortexto.shared.commands.CommandCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Archivos de configuración (DT-006, RF-023, RF-024, RF-025, RF-046). */
class ConfiguracionTest {
    @Test
    fun losArchivosPorOmisionSonValidosYSeCrean() {
        val storage = MemoryConfigStorage()
        val c = AppConfig.load(storage, CommandCatalog.ids)
        assertEquals(emptyList(), c.errors)
        assertEquals(setOf("atajos.json", "cinta.json", "interfaz.json", "teclado.json", "estilos.json", "simbolos.json"), storage.files.keys)
        assertEquals("negrita", c.shortcuts.commandFor(KeyChord(ctrl = true, shift = false, alt = false, key = "N")))
        assertEquals("saltoPagina", c.shortcuts.commandFor(KeyChord.parse("Ctrl+Intro")))
        assertEquals("mostrarTodo", c.shortcuts.commandFor(KeyChord.parse("Ctrl+Mayús+8")))
        assertEquals(listOf("Archivo", "Inicio", "Insertar", "Disposición", "Referencias", "Vista", "Tabla", "Formato de imagen"), c.ribbon.tabs.map { it.name })
    }

    @Test
    fun unErrorDiceLaLineaYSeUsanLosValoresPorOmision() {
        val storage = MemoryConfigStorage()
        storage.files["interfaz.json"] = "{\n  \"tamanoTexto\": 20\n  \"tema\": \"oscuro\"\n}"
        val c = AppConfig.load(storage, CommandCatalog.ids)
        assertTrue(c.errors.single().startsWith("interfaz.json, línea 3"), c.errors.toString())
        assertEquals(UiConfig(), c.ui)
    }

    @Test
    fun cambiarUnAtajoEnElArchivo() {
        val storage = MemoryConfigStorage()
        storage.files["atajos.json"] = "{ \"atajos\": { \"negrita\": [\"Ctrl+B\"], \"noExiste\": \"Ctrl+W\", } }"
        val c = AppConfig.load(storage, CommandCatalog.ids)
        assertEquals("negrita", c.shortcuts.commandFor(KeyChord.parse("Ctrl+B")))
        assertNull(c.shortcuts.commandFor(KeyChord.parse("Ctrl+N")))
        assertTrue(c.errors.any { "noExiste" in it })
    }

    @Test
    fun tecladoEspanolConAcentos() {
        val k = KeyboardConfig.parse(Json.parse(Defaults.TECLADO)).current!!
        assertEquals("ñ", k.charFor("Semicolon", shift = false, altGr = false, capsLock = false))
        assertEquals("Ñ", k.charFor("Semicolon", shift = false, altGr = false, capsLock = true))
        assertEquals("@", k.charFor("Digit2", shift = false, altGr = true, capsLock = false))
        assertEquals("\"", k.charFor("Digit2", shift = true, altGr = false, capsLock = false))
        assertEquals("€", k.charFor("KeyE", shift = false, altGr = true, capsLock = false))
        assertEquals("A", k.charFor("KeyA", shift = true, altGr = false, capsLock = false))
        val d = DeadKeyComposer()
        assertEquals("", d.feed(k.charFor("Quote", false, false, false)!!, k))
        assertEquals("á", d.feed("a", k))
        assertEquals("", d.feed("´", k))
        assertEquals("´", d.feed(" ", k))
        d.feed("¨", k)
        assertEquals("ü", d.feed("u", k))
    }

    @Test
    fun mayusAcentoGraveEscribeCircunflejoAlMomento() {
        val k = KeyboardConfig.parse(Json.parse(Defaults.TECLADO)).current!!
        val d = DeadKeyComposer()
        val caret = k.charFor("BracketLeft", shift = true, altGr = false, capsLock = false)!!
        assertEquals("^", d.feed(caret, k), "no espera a la letra siguiente")
        assertEquals("a", d.feed("a", k))
        assertEquals("x^2", k.normalize("x\u02C62"), "el ˆ del sistema se escribe ^")
        assertEquals("^", k.normalize("\u0302"))
        // Con "circunflejoDirecto": false vuelve a ser tecla muerta (â).
        val muerta = KeyboardConfig.parse(Json.parse(Defaults.TECLADO.replace("\"circunflejoDirecto\": true", "\"circunflejoDirecto\": false"))).current!!
        assertEquals("", d.feed("^", muerta))
        assertEquals("â", d.feed("a", muerta))
        assertEquals("x\u02C62", muerta.normalize("x\u02C62"))
    }

    @Test
    fun interfazIdaYVuelta() {
        val ui = UiConfig(font = "Carlito", textSize = 18f, dark = true, touchMode = true)
        assertEquals(ui, UiConfig.parse(Json.parse(ui.toJson())))
    }
}
