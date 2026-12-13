package com.procesadortexto.shared.ui

import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.AppConfig
import com.procesadortexto.shared.config.ConfigException
import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.JsonText
import com.procesadortexto.shared.config.KeyChord
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.config.UiConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Iconos y atajos de cada herramienta desde su menú (RF-061). */
class IconosAtajosTest {
    private class Archivos : FileAccess {
        var image: PickedFile? = null
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
        override fun pickImage(onPicked: (PickedFile?) -> Unit) = onPicked(image)
    }

    private val created = ArrayList<AppState>()

    @AfterTest
    fun limpiar() = created.forEach { InstanceRegistry.unregister(it) }

    private fun ventana(storage: MemoryConfigStorage = MemoryConfigStorage(), files: Archivos = Archivos()): AppState {
        val s = AppState(files, storage, CoroutineScope(Dispatchers.Unconfined))
        s.loadConfig()
        InstanceRegistry.register(s) {}
        created += s
        return s
    }

    @Test
    fun jsonTextConservaComentariosYOrden() {
        val t = """
            {
              // comentario
              "version": 3,
              "iconos": {},
              "otro": [1, 2], // fin
            }
        """.trimIndent()
        val a = JsonText.setMember(t, listOf("iconos", "guardar"), "💾")
        assertTrue("// comentario" in a && "// fin" in a)
        assertEquals("💾", ((Json.parse(a) as Map<*, *>)["iconos"] as Map<*, *>)["guardar"])
        val b = JsonText.setMember(a, listOf("iconos", "abrir"), "#guardar")
        val c = JsonText.setMember(b, listOf("iconos", "guardar"), null)
        assertEquals(mapOf("abrir" to "#guardar"), (Json.parse(c) as Map<*, *>)["iconos"])
        val d = JsonText.setMember(c, listOf("iconos", "abrir"), null)
        assertEquals(emptyMap<String, Any?>(), (Json.parse(d) as Map<*, *>)["iconos"])
        // Sin la sección: se crea.
        val e = JsonText.setMember("{ \"a\": 1 }", listOf("iconos", "x"), "★")
        assertEquals(mapOf("x" to "★"), (Json.parse(e) as Map<*, *>)["iconos"])
        // Sustituir un valor que es una lista.
        val f = JsonText.setMember("{\"atajos\": {\"negrita\": [\"Ctrl+N\", \"Ctrl+B\"], \"z\": \"Ctrl+Z\"}}", listOf("atajos", "negrita"), listOf("Ctrl+Mayús+G"))
        assertEquals(listOf("Ctrl+Mayús+G"), ((Json.parse(f) as Map<*, *>)["atajos"] as Map<*, *>)["negrita"])
        assertEquals("Ctrl+Z", ((Json.parse(f) as Map<*, *>)["atajos"] as Map<*, *>)["z"])
    }

    @Test
    fun cambiarYRestaurarIconoConUnEmoji() {
        val storage = MemoryConfigStorage()
        val w = ventana(storage)
        assertEquals(IconSource.Builtin("guardar"), CommandIcons.resolve("guardar", w.config.ribbon.icons, w.config.iconFiles.keys))
        w.customize("guardar", ButtonAction.CHANGE_ICON)
        assertEquals("guardar", w.iconPickerFor)
        w.setCommandIcon("guardar", IconSource.Glyph("💾"))
        assertNull(w.iconPickerFor)
        assertEquals("💾", w.config.ribbon.icons["guardar"])
        assertTrue(w.iconIsCustom("guardar"))
        assertTrue("// \"iconos\"" in storage.files[AppConfig.CINTA]!!, "Se conservan los comentarios de cinta.json")
        // Otra ventana lo ve al momento (RF-051).
        val otra = ventana(storage)
        assertEquals("💾", otra.config.ribbon.icons["guardar"])
        // El icono de serie de otro comando.
        w.setCommandIcon("abrir", IconSource.Builtin("buscar"))
        assertEquals(IconSource.Builtin("buscar"), CommandIcons.resolve("abrir", w.config.ribbon.icons, w.config.iconFiles.keys))
        w.customize("guardar", ButtonAction.RESTORE_ICON)
        assertFalse(w.iconIsCustom("guardar"))
        assertEquals(IconSource.Builtin("guardar"), CommandIcons.resolve("guardar", w.config.ribbon.icons, w.config.iconFiles.keys))
    }

    @Test
    fun imagenDelDispositivoSeCopiaAIconos() {
        val storage = MemoryConfigStorage()
        val files = Archivos()
        val w = ventana(storage, files)
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="M2 2h20v20H2z" fill="#336699"/></svg>"""
        files.image = PickedFile("disco.svg") { svg.encodeToByteArray() }
        w.importCommandIcon("guardar")
        assertTrue("iconos/guardar.svg" in storage.binary)
        assertEquals(IconSource.File("guardar.svg"), CommandIcons.resolve("guardar", w.config.ribbon.icons, w.config.iconFiles.keys))
        // Un archivo iconos/<comando>.png sin tocar cinta.json también vale.
        storage.binary["iconos/negrita.png"] = byteArrayOf(1, 2, 3)
        w.reloadConfig()
        assertEquals(IconSource.File("negrita.png"), CommandIcons.resolve("negrita", w.config.ribbon.icons, w.config.iconFiles.keys))
        // Restaurar borra la imagen.
        w.restoreCommandIcon("guardar")
        assertFalse("iconos/guardar.svg" in storage.binary)
        assertEquals(IconSource.Builtin("guardar"), CommandIcons.resolve("guardar", w.config.ribbon.icons, w.config.iconFiles.keys))
        // Un archivo que no es imagen se rechaza.
        files.image = PickedFile("nota.txt") { byteArrayOf(1) }
        w.importCommandIcon("guardar")
        assertFalse(storage.binary.keys.any { it.startsWith("iconos/guardar") })
    }

    @Test
    fun asignarAtajoQuitaElDeOtraHerramienta() {
        val w = ventana()
        val guardar = w.config.shortcuts.bindings["guardar"]!!.first()
        assertTrue(w.shortcutIsDefault("negrita"))
        assertEquals("guardar", w.shortcutOwner(guardar, "negrita"))
        w.assignShortcut("negrita", guardar)
        assertEquals("negrita", w.config.shortcuts.commandFor(guardar))
        assertTrue(w.config.shortcuts.bindings["guardar"]!!.isEmpty())
        assertFalse(w.shortcutIsDefault("negrita"))
        val nuevo = KeyChord(ctrl = true, shift = true, alt = false, key = "G")
        w.assignShortcut("cursiva", nuevo)
        assertEquals("cursiva", w.config.shortcuts.commandFor(nuevo))
        // Restaurar el de Guardar se lo quita a Negrita.
        w.customize("guardar", ButtonAction.RESTORE_SHORTCUT)
        assertEquals("guardar", w.config.shortcuts.commandFor(guardar))
        assertTrue(w.config.shortcuts.bindings["negrita"]!!.isEmpty())
        w.customize("negrita", ButtonAction.RESTORE_SHORTCUT)
        assertTrue(w.shortcutIsDefault("negrita"))
        w.customize("cursiva", ButtonAction.REMOVE_SHORTCUT)
        assertNull(w.config.shortcuts.label("cursiva"))
        assertNull(w.config.shortcuts.commandFor(nuevo))
        assertTrue(w.config.errors.isEmpty(), w.config.errors.joinToString())
    }

    @Test
    fun modoDeLosBotonesEnOpciones() {
        val ui = UiConfig(buttonMode = "iconoTexto")
        assertEquals("iconoTexto", UiConfig.parse(Json.parse(ui.toJson())).buttonMode)
        assertEquals("icono", UiConfig.parse(Json.parse("{}")).buttonMode)
        assertFailsWith<ConfigException> { UiConfig.parse(Json.parse("{\"modoBotones\": \"grande\"}")) }
        assertEquals("icono", ui.withDefaultOptions().buttonMode)
    }

    @Test
    fun svgDeUnColorTomaElDelTema() {
        val mono = SvgReader.read(
            """<svg xmlns="http://www.w3.org/2000/svg" width="16" height="16"><g transform="translate(1,1) scale(2)"><rect x="0" y="0" width="5" height="5" rx="1"/><circle cx="4" cy="4" r="2"/><polygon points="0,0 3,0 3,3"/></g></svg>""".encodeToByteArray(),
        )
        assertTrue(mono.singleColor)
        assertEquals(16f, mono.vector.viewportWidth)
        val color = SvgReader.read(
            """<svg viewBox="0 0 24 24"><path d="M0 0h10v10z" style="fill:#ff0000"/><path d="M5 5h10v10z" fill="rgb(0,0,255)" stroke="none"/><line x1="0" y1="0" x2="5" y2="5" stroke="#f00" transform="matrix(1,0,0,1,2,2)"/></svg>""".encodeToByteArray(),
        )
        assertFalse(color.singleColor)
        assertFailsWith<Exception> { SvgReader.read("<html/>".encodeToByteArray()) }
    }

    @Test
    fun sustituirIntercambiaLosAtajos() {
        val w = ventana()
        val guardar = w.config.shortcuts.bindings["guardar"]!!.first()
        val negrita = w.config.shortcuts.bindings["negrita"]!!.first()
        w.assignShortcut("negrita", guardar, swap = true)
        assertEquals("negrita", w.config.shortcuts.commandFor(guardar))
        assertEquals("guardar", w.config.shortcuts.commandFor(negrita))
    }

    /** Grabar el atajo con el teclado (fallaba en la 0.28.0: el recuadro no tenía el foco). */
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun grabarAtajoConElTeclado() = androidx.compose.ui.test.runComposeUiTest {
        val w = ventana()
        setContent { ShortcutDialog(w, "cursiva") }
        onNodeWithText("Grabar").performClick()
        mainClock.advanceTimeBy(200)
        waitForIdle()
        onNodeWithText("Grabando… pulsa las teclas").performKeyInput {
            keyDown(androidx.compose.ui.input.key.Key.CtrlLeft)
            keyDown(androidx.compose.ui.input.key.Key.AltLeft)
            keyDown(androidx.compose.ui.input.key.Key.J)
            keyUp(androidx.compose.ui.input.key.Key.J)
            keyUp(androidx.compose.ui.input.key.Key.AltLeft)
            keyUp(androidx.compose.ui.input.key.Key.CtrlLeft)
        }
        waitForIdle()
        onNodeWithText("Asignar").performClick()
        assertEquals("cursiva", w.config.shortcuts.commandFor(KeyChord(ctrl = true, shift = false, alt = true, key = "J")))
    }
}
