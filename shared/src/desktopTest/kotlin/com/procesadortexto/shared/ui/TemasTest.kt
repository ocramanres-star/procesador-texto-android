package com.procesadortexto.shared.ui

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import com.procesadortexto.shared.App
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.Defaults
import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.config.PartColor
import com.procesadortexto.shared.config.PartStyle
import com.procesadortexto.shared.config.ThemeColor
import com.procesadortexto.shared.config.ThemePart
import com.procesadortexto.shared.config.Themes
import com.procesadortexto.shared.config.ThemesConfig
import com.procesadortexto.shared.config.UiConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Temas de la interfaz (RF-064): los de serie, temas.json y el configurador de Opciones > Temas. */
@OptIn(ExperimentalTestApi::class)
class TemasTest {
    private val files = object : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    /** Los colores de PiExplorer 0.28.1, calculados aparte, en el orden de [ThemeColor]. */
    @Test
    fun losDeSerieSonLosDePiExplorer() {
        val order = listOf(
            ThemeColor.ACCENT, ThemeColor.WINDOW, ThemeColor.PANEL, ThemeColor.LIST, ThemeColor.FIELD, ThemeColor.TEXT, ThemeColor.SECONDARY,
            ThemeColor.SELECTION, ThemeColor.HOVER, ThemeColor.DROP, ThemeColor.BORDER,
        )
        val expected = mapOf(
            "PiWord claro" to "0F5EA8 DCE5F0 F5F7FA FFFFFF FFFFFF 1B1F24 505A65 CCE2F9 EBF1F8 A5CDF5 D5DBE3",
            "PiWord oscuro" to "8CC3F7 14181D 23282F 191C20 2E343C F1F3F5 B4BDC7 264A6E 2A3038 2F5F8F 3A424C",
            "Arena claro" to "8A4B08 DDDFDD F3F1ED FEFDFA FDFCF8 1B1F24 505A65 E7DBCD EAE9E3 D2BAA1 D8D7D2",
            "Menta claro" to "0B6B45 CCE1E4 E9F3F2 FAFDFC F8FCFA 1B1F24 505A65 CEE1D9 D9EBEA A2C6B8 C6D8D8",
            "Lavanda claro" to "5B3FA8 D4D8EE EEEDF8 FCFBFE FBFAFE 1B1F24 505A65 DED8ED E1E2F5 C0B6DD CECFE3",
            "Rosa claro" to "A32758 DED8E7 F4EEF4 FEFBFC FEFAFB 1B1F24 505A65 ECD3DD EBE3EE DCACBF D8D0DC",
            "Negro oscuro" to "8CC3F7 000000 171A1F 000000 262B32 F1F3F5 B4BDC7 344453 121519 4C6780 1A1D22",
            "Grafito oscuro" to "FFC94D 24272B 2B2F35 1C1E22 31373E F1F3F5 B4BDC7 50452A 363B41 806934 434952",
            "Bosque oscuro" to "8FE0B0 182B26 243133 191F21 2E383D F1F3F5 B4BDC7 354B42 2A3F3D 4E7460 384E4E",
            "Vino oscuro" to "FFA9BF 2D1C26 302832 1D1C21 34333D F1F3F5 B4BDC7 503D46 3F303C 805B67 4C3E4C",
        )
        assertEquals(expected.keys, Themes.BUILTIN.map { "${it.name} ${if (it.dark) "oscuro" else "claro"}" }.toSet())
        for (t in Themes.BUILTIN) assertEquals(expected["${t.name} ${if (t.dark) "oscuro" else "claro"}"], order.joinToString(" ") { Themes.hex(t.colors.getValue(it)).drop(1) }, t.name)
    }

    @Test
    fun losDeSerieSeLeenBien() {
        for (t in Themes.BUILTIN) assertEquals(emptyList(), t.hardToRead(), "${t.name} ${t.dark}")
    }

    @Test
    fun seGuardanYSeLeenEnteros() {
        assertEquals(ThemesConfig(), ThemesConfig.parse(Json.parse(Defaults.TEMAS)))
        val arena = Themes.BUILTIN.first { it.name == "Arena" }
        val mine = ThemesConfig().create(arena, "Mío").let {
            it.replace("Mío", it.own[0].with(ThemeColor.TEXT, 0xFF112233.toInt()).with(ThemePart.MENUS, PartStyle(mapOf(PartColor.BACKGROUND to 0xFF445566.toInt()), "Carlito", true, false, true, true)))
        }
        assertEquals(mine, ThemesConfig.parse(Json.parse(mine.toJson())))
        assertEquals("Mío", mine.active(false).name)
        assertEquals(arena.colors, mine.original(mine.own[0]).colors)
        assertTrue(mine.original(mine.own[0]).parts.isEmpty())
        // Cambiar el nombre del que se usa no lo quita; eliminarlo vuelve al de siempre.
        assertEquals("Otro", mine.replace("Mío", mine.own[0].copy(name = "Otro")).chosen(false))
        assertEquals("PiWord", mine.remove("Mío").chosen(false))
    }

    /** Un valor mal escrito a mano no estropea los demás temas. */
    @Test
    fun unColorMalEscritoSeAvisaYSeSalta() {
        val t = ThemesConfig.parse(Json.parse("""{"temas":[{"nombre":"A","colores":{"texto":"rojo","lineas":"#010203","nada":"#000000"}},{"nombre":"Arena"},{"nombre":"B","modo":"oscuro"}]}"""))
        assertEquals(listOf("A", "B"), t.own.map { it.name })
        assertEquals(Themes.LIGHT.colors[ThemeColor.TEXT], t.own[0].colors[ThemeColor.TEXT])
        assertEquals(0xFF010203.toInt(), t.own[0].colors[ThemeColor.BORDER])
        assertEquals(3, t.problems.size)
    }

    @Test
    fun lasPartesHeredan() {
        val t = Themes.LIGHT.with(ThemePart.TOP_BAR, PartStyle(font = "Caladea", italic = true)).with(ThemePart.TOOLS, PartStyle(mapOf(PartColor.BACKGROUND to 0xFF102030.toInt())))
        assertEquals(PartStyle(font = "Caladea", italic = true, bold = true), t.text(ThemePart.ACTIVE_TAB))
        assertEquals(0xFF102030.toInt(), t.color(ThemePart.ACTIVE_TAB, PartColor.BACKGROUND))
        assertTrue(t.hardToRead().any { it.startsWith("Herramientas") })
    }

    @Test
    fun elColorVaYVuelve() {
        for (c in listOf(0xFF0F5EA8, 0xFFFFFFFF, 0xFF000000, 0xFFA32758, 0xFF6CCB9B, 0xFF808080).map { it.toInt() }) assertEquals(Themes.hex(c), Themes.hex(Hsv.of(c).toColor()))
    }

    private fun ComposeUiTest.abrirTemas() {
        onNodeWithContentDescription("Menú").performClick()
        onNodeWithText("Opciones…").performClick()
        waitForIdle()
        onNode(hasText("Temas") and hasClickAction()).performScrollTo().performClick()
        waitForIdle()
    }

    /** El color de la barra superior, tomado de la pantalla. */
    private fun ComposeUiTest.barra(): Int = onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage().let { it.getRGB(it.width / 2, 3) }

    @Test
    fun elegirCrearYCambiarUnTema() = runDesktopComposeUiTest(1300, 1000) {
        val storage = MemoryConfigStorage()
        setContent { App(files, null, storage) }
        waitForIdle()
        val piword = Themes.LIGHT.colors.getValue(ThemeColor.WINDOW)
        val arena = Themes.BUILTIN.first { it.name == "Arena" }
        assertEquals(Themes.hex(piword), Themes.hex(barra()))
        abrirTemas()
        captura("temas")
        onNodeWithContentDescription("Tema claro: Arena").performScrollTo().performClick()
        waitForIdle()
        assertEquals(Themes.hex(arena.colors.getValue(ThemeColor.WINDOW)), Themes.hex(barra()))
        // Cancelar lo deja como estaba.
        onNodeWithText("Cancelar").performClick()
        waitForIdle()
        assertEquals(Themes.hex(piword), Themes.hex(barra()))
        assertEquals(Defaults.TEMAS, storage.files["temas.json"])

        abrirTemas()
        onNodeWithContentDescription("Tema claro: Arena").performScrollTo().performClick()
        onNodeWithText("+ Crear uno a partir de «Arena»").performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("‹ Temas").assertIsDisplayed()
        captura("editor")
        onNode(hasContentDescription("Fondo de las pestañas:", substring = true)).performScrollTo().performClick()
        waitForIdle()
        captura("color")
        onNode(hasSetTextAction()).performTextReplacement("#204060")
        waitForIdle()
        assertEquals("#204060", Themes.hex(barra()))
        onAllNodesWithText("Aceptar").onLast().performClick()
        waitForIdle()
        onNodeWithText("Barra superior").let { onAllNodesWithText("Herramientas").onLast() }.performScrollTo().performClick()
        waitForIdle()
        onNodeWithContentDescription("Herramientas: negrita").performScrollTo().performClick()
        onNodeWithContentDescription("Herramientas: subrayado").performScrollTo().performClick()
        waitForIdle()
        captura("parte")
        onAllNodesWithText("Aceptar").onLast().performClick()
        waitForIdle()
        val saved = ThemesConfig.parse(Json.parse(storage.files["temas.json"]!!))
        assertEquals("Mi tema", saved.light)
        assertEquals("Arena", saved.own.single().base)
        assertEquals("#204060", Themes.hex(saved.own.single().colors.getValue(ThemeColor.WINDOW)))
        assertEquals(mapOf(ThemePart.TOOLS to PartStyle(bold = true, underline = true)), saved.own.single().parts)
        assertEquals("#204060", Themes.hex(barra()))

        // Restaurar el original y eliminar, con confirmación.
        abrirTemas()
        onNodeWithText("Claro  ›").performScrollTo().performClick()
        onNodeWithText("Restaurar el original").performScrollTo().performClick()
        onNodeWithText("Restaurar").performClick()
        waitForIdle()
        assertEquals(Themes.hex(arena.colors.getValue(ThemeColor.WINDOW)), Themes.hex(barra()))
        onNodeWithText("Eliminar").performScrollTo().performClick()
        onAllNodesWithText("Eliminar").onLast().performClick()
        waitForIdle()
        assertEquals(Themes.hex(piword), Themes.hex(barra()))
        onNodeWithText("Claro u oscuro").assertIsDisplayed()
        onNodeWithContentDescription("El documento se ve siempre en blanco, como se imprime: como el sistema").performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("Aceptar").performClick()
        waitForIdle()
        assertTrue(ThemesConfig.parse(Json.parse(storage.files["temas.json"]!!)).own.isEmpty())
        assertTrue(UiConfig.parse(Json.parse(storage.files["interfaz.json"]!!)).followSystem)
    }

    /** Con temas.json estropeado a mano, guardar desde Opciones no borra lo que tenía. */
    @Test
    fun noSeSobrescribeUnArchivoConErrores() = runDesktopComposeUiTest(1300, 1000) {
        val storage = MemoryConfigStorage().also { it.files["temas.json"] = "{ \"temas\": [ {\"nombre\": \"Mío\" " }
        setContent { App(files, null, storage) }
        waitForIdle()
        abrirTemas()
        onNodeWithContentDescription("Tema claro: Menta").performScrollTo().performClick()
        onNodeWithText("Aceptar").performClick()
        waitForIdle()
        assertEquals("{ \"temas\": [ {\"nombre\": \"Mío\" ", storage.files["temas.json"])
        assertNull(runCatching { onNode(hasText("No se han guardado los temas", substring = true)).assertExists() }.exceptionOrNull())
    }

    /** En un teléfono, los cuadros nuevos enseñan enteros sus botones (Ocram, 2026-12-24). */
    @Test
    fun elColorSeEligeEnUnTelefono() {
        for ((w, h) in listOf(360 to 740, 740 to 340)) runDesktopComposeUiTest(w, h) {
            setContent { App(files, null, MemoryConfigStorage()) }
            waitForIdle()
            abrirTemas()
            onNode(hasText("+ Crear uno", substring = true)).performScrollTo().performClick()
            waitForIdle()
            onNode(hasContentDescription("Destacado:", substring = true)).performScrollTo().performClick()
            waitForIdle()
            captura("telefono-color-$w")
            for (b in listOf("Cancelar", "Aceptar")) {
                val r = onAllNodesWithText(b).onLast().fetchSemanticsNode()
                assertTrue(r.boundsInRoot.height >= r.size.height - 1 && r.boundsInRoot.width > 40, "$b en $w x $h")
            }
        }
    }

    /** Con CAPTURAR_TEMAS=<carpeta>, cada tema de serie con un documento abierto. */
    @Test
    fun capturarTodos() {
        System.getenv("CAPTURAR_TEMAS") ?: return
        val doc = java.io.File(System.getenv("CAPTURAR_TEMAS_DOCX"))
        for (t in Themes.BUILTIN) runDesktopComposeUiTest(1280, 700) {
            val storage = MemoryConfigStorage()
            storage.files["interfaz.json"] = UiConfig(dark = t.dark, navigationPane = true, ruler = true, buttonMode = "iconoTexto", groupNames = true).toJson()
            storage.files["temas.json"] = ThemesConfig(light = t.name, dark = t.name).toJson()
            setContent { App(files, PickedFile(doc.name) { doc.readBytes() }, storage) }
            Thread.sleep(700)
            waitForIdle()
            captura("tema-${t.name}-${if (t.dark) "oscuro" else "claro"}")
        }
    }

    private fun ComposeUiTest.captura(name: String) {
        val dir = System.getenv("CAPTURAR_TEMAS") ?: return
        val roots = onAllNodes(isRoot())
        val all = roots.fetchSemanticsNodes().size
        val base = roots[0].captureToImage().toAwtImage()
        val g = base.createGraphics()
        for (k in 1 until all) roots.fetchSemanticsNodes()[k].let { n -> g.drawImage(roots[k].captureToImage().toAwtImage(), n.positionOnScreen.x.toInt(), n.positionOnScreen.y.toInt(), null) }
        javax.imageio.ImageIO.write(base, "png", java.io.File(dir, "$name.png"))
    }
}
