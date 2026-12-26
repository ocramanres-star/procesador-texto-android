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
        assertEquals(setOf("atajos.json", "cinta.json", "interfaz.json", "teclado.json", "estilos.json", "simbolos.json", "temas.json"), storage.files.keys)
        assertEquals("negrita", c.shortcuts.commandFor(KeyChord(ctrl = true, shift = false, alt = false, key = "N")))
        assertEquals("saltoPagina", c.shortcuts.commandFor(KeyChord.parse("Ctrl+Intro")))
        assertEquals("mostrarTodo", c.shortcuts.commandFor(KeyChord.parse("Ctrl+Mayús+8")))
        assertEquals(listOf("Archivo", "Inicio", "Insertar", "Disposición", "Referencias", "Vista", "Tabla", "Formato de imagen", "Encabezado y pie de página"), c.ribbon.tabs.map { it.name })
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
    fun unAtajosJsonAntiguoRecibeLosAtajosNuevos() {
        // RF-019: el atajo de Insertar ecuación llegó en la 0.17; un archivo anterior no lo tenía.
        val storage = MemoryConfigStorage()
        storage.files["atajos.json"] = "{ \"atajos\": { \"negrita\": [\"Ctrl+B\"], \"cursiva\": [\"Alt+Mayús+0\"] } }"
        val c = AppConfig.load(storage, CommandCatalog.ids)
        assertEquals("panelSimbolos", c.shortcuts.commandFor(KeyChord.parse("Alt+Mayús+S")))
        // Si la combinación ya la usa otro comando del archivo, se respeta la del archivo.
        assertEquals("cursiva", c.shortcuts.commandFor(KeyChord.parse("Alt+Mayús+0")))
        val nuevo = AppConfig.load(MemoryConfigStorage().also { it.files["atajos.json"] = "{ \"atajos\": { \"negrita\": [\"Ctrl+B\"] } }" }, CommandCatalog.ids)
        assertEquals("ecuacion", nuevo.shortcuts.commandFor(KeyChord.parse("Alt+Mayús+0")))
    }

    @Test
    fun cintaAntiguaLlevaElBotonDeSimbolosDeEcuacionAInsertar() {
        val old = Defaults.CINTA.replace("\"version\": 13", "\"version\": 7")
            .replace("[\"ecuacion\", \"simbolo\", \"panelSimbolos\"]", "[\"ecuacion\", \"simbolo\", \"referenciaEcuaciones\"]")
            .replace("[\"panelNavegacion\", \"mostrarTodo\", \"regla\"]", "[\"panelNavegacion\", \"panelSimbolos\", \"mostrarTodo\", \"regla\"]")
        val r = RibbonConfig.parse(Json.parse(old)).withNewButtons()
        val insertar = r.tabs.first { it.name == "Insertar" }.groups.first { it.name == "Símbolos" }.commands
        assertEquals(listOf("ecuacion", "simbolo", "panelSimbolos"), insertar)
        assertTrue("panelSimbolos" !in r.tabs.first { it.name == "Vista" }.groups.flatMap { it.commands })
    }

    /** Versión 13 (Ocram, 2026-12-14): gestores de títulos y referencias. */
    @Test
    fun cintaVersion12RecibeGestores() {
        val old = Defaults.CINTA.replace("\"version\": 13", "\"version\": 12")
            .replace("\"actualizarCampos\", \"administrarTitulos\", \"administrarReferencias\"]", "\"actualizarCampos\"]")
        val r = RibbonConfig.parse(Json.parse(old)).withNewButtons()
        val titulos = r.tabs.first { it.name == "Referencias" }.groups.first { it.name == "Títulos" }.commands
        assertEquals(listOf("insertarTitulo", "referenciaCruzada", "actualizarCampos", "administrarTitulos", "administrarReferencias"), titulos)
    }

    /** Guardado solo local (Ocram, 2026-12-17): los comandos retirados se quitan sin avisar de cinta.json y atajos.json. */
    @Test
    fun comandosRetiradosSeQuitanSinAvisar() {
        val storage = MemoryConfigStorage()
        storage.files["cinta.json"] = Defaults.CINTA
            .replace("\"abrir\", \"recientes\"", "\"abrir\", \"abrirOneDrive\", \"recientes\"")
            .replace("\"guardarComo\", \"guardarComoPlantilla\"", "\"guardarComo\", \"guardarOneDrive\", \"guardarComoPlantilla\"")
        storage.files["atajos.json"] = "{ \"atajos\": { \"negrita\": [\"Ctrl+B\"], \"guardarOneDrive\": \"Ctrl+Alt+F12\" } }"
        assertTrue("abrirOneDrive" in storage.files["cinta.json"]!! && "guardarOneDrive" in storage.files["cinta.json"]!!)
        val c = AppConfig.load(storage, CommandCatalog.ids)
        assertTrue(c.errors.isEmpty(), c.errors.toString())
        assertTrue(CommandCatalog.RETIRED.none { it in c.ribbon.allCommands() || it in c.shortcuts.bindings })
        assertTrue(CommandCatalog.RETIRED.none { it in CommandCatalog.ids })
        val documento = c.ribbon.tabs.first { it.name == "Archivo" }.groups.first { it.name == "Documento" }.commands
        assertTrue("abrir" in documento && "guardarComo" in documento)
    }

    /** interfaz.json con la clave antigua del id. de aplicación de la nube: se ignora y no la vuelve a escribir. */
    @Test
    fun interfazConClaveAntiguaSeLeeSinError() {
        val ui = UiConfig.parse(Json.parse("{ \"oneDriveIdAplicacion\": \"abc\", \"regla\": true }"))
        assertTrue(ui.ruler)
        assertTrue("oneDrive" !in ui.toJson())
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
