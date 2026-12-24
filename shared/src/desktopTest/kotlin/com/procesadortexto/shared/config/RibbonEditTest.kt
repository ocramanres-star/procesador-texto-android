package com.procesadortexto.shared.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Cambios de la cinta desde la app (RF-061). */
class RibbonEditTest {
    private val cinta = RibbonConfig(
        quickAccess = listOf("guardar", "deshacer"),
        tabs = listOf(
            RibbonTab("Uno", listOf(RibbonGroup("A", listOf("a", "b", "c")), RibbonGroup("Vacío", emptyList()), RibbonGroup("B", listOf("d", "e")))),
            RibbonTab("Dos", listOf(RibbonGroup("C", listOf("a")))),
            RibbonTab("Tabla", listOf(RibbonGroup("D", listOf("f"))), "tabla"),
        ),
    )

    private fun RibbonConfig.botones(tab: Int, group: Int) = tabs[tab].groups[group].commands

    @Test
    fun moverUnPasoSaltaAlGrupoDeAlLado() {
        val a = ButtonPlace(0, 0, 0)
        assertEquals(listOf("b", "a", "c"), RibbonEdit.shift(cinta, a, true).botones(0, 0))
        assertFalse(RibbonEdit.canShift(cinta, a, false))
        assertSame(cinta, RibbonEdit.shift(cinta, a, false))
        // Del final del grupo pasa al principio del siguiente que se ve, y al revés.
        val c = RibbonEdit.shift(cinta, ButtonPlace(0, 0, 2), true)
        assertEquals(listOf("a", "b"), c.botones(0, 0))
        assertEquals(listOf("c", "d", "e"), c.botones(0, 2))
        assertEquals(ButtonPlace(0, 2, 0), RibbonEdit.nextPlace(cinta, ButtonPlace(0, 0, 2), true))
        assertEquals(cinta.botones(0, 0), RibbonEdit.shift(c, ButtonPlace(0, 2, 0), false).botones(0, 0))
        // La barra rápida no tiene más grupos.
        assertEquals(listOf("deshacer", "guardar"), RibbonEdit.shift(cinta, ButtonPlace.quick(0), true).quickAccess)
        assertNull(RibbonEdit.nextPlace(cinta, ButtonPlace.quick(1), true))
    }

    @Test
    fun moverAnadirYQuitar() {
        assertEquals(listOf("b", "c", "a"), RibbonEdit.move(cinta, ButtonPlace(0, 0, 0), ButtonPlace(0, 0, 3)).botones(0, 0))
        assertSame(cinta, RibbonEdit.move(cinta, ButtonPlace(0, 0, 1), ButtonPlace(0, 0, 2)))
        assertSame(cinta, RibbonEdit.move(cinta, ButtonPlace(0, 0, 0), ButtonPlace(1, 0, 0)), "ese grupo ya la tiene")
        val r = RibbonEdit.move(cinta, ButtonPlace(0, 0, 1), ButtonPlace.quick(1))
        assertEquals(listOf("guardar", "b", "deshacer"), r.quickAccess)
        assertEquals(listOf("a", "c"), r.botones(0, 0))
        assertEquals(listOf("a", "x"), RibbonEdit.add(cinta, "x", ButtonPlace(1, 0, 9)).botones(1, 0))
        assertEquals(listOf("deshacer"), RibbonEdit.toggleQuick(cinta, "guardar").quickAccess)
        assertEquals(listOf("guardar", "deshacer", "x"), RibbonEdit.toggleQuick(cinta, "x").quickAccess)
        assertEquals(listOf("a", "c"), RibbonEdit.remove(cinta, ButtonPlace(0, 0, 1)).botones(0, 0))
    }

    @Test
    fun pestanasYGrupos() {
        var r = RibbonEdit.addTab(cinta, "Uno", 1)
        assertEquals(listOf("Uno", "Uno 2", "Dos", "Tabla"), r.tabs.map { it.name })
        r = RibbonEdit.renameTab(r, 1, " Mía ")
        r = RibbonEdit.moveTab(r, 1, 0)
        assertEquals(listOf("Mía", "Uno", "Dos", "Tabla"), r.tabs.map { it.name })
        r = RibbonEdit.moveGroup(r, 1, 2, 0, 0)
        assertEquals(listOf("B", RibbonEdit.NEW_GROUP), r.tabs[0].groups.map { it.name })
        r = RibbonEdit.moveGroup(r, 0, 0, 0, 2)
        assertEquals(listOf(RibbonEdit.NEW_GROUP, "B"), r.tabs[0].groups.map { it.name })
        assertEquals(listOf("d", "e"), r.botones(0, 1))
        r = RibbonEdit.renameGroup(RibbonEdit.removeGroup(r, 0, 0), 0, 0, "Bé")
        assertEquals(listOf("Bé"), r.tabs[0].groups.map { it.name })
        // Ni las de contexto ni la última que se ve siempre se pueden borrar.
        assertFalse(RibbonEdit.canRemoveTab(r, 3))
        for (k in 1..5) r = RibbonEdit.removeTab(r, 0)
        assertEquals(listOf("Dos", "Tabla"), r.tabs.map { it.name })
    }

    /** Lo quitado no vuelve al cargar, y los iconos y comentarios del archivo se quedan. */
    @Test
    fun escribirYVolverALeer() {
        val texto = JsonText.setMember(Defaults.CINTA, listOf("iconos", "guardar"), "#abrir")
        val fabrica = RibbonConfig.parse(Json.parse(texto)).withNewButtons()
        val ventana = fabrica.tabs.indexOfFirst { it.name == "Vista" }
        val grupo = fabrica.tabs[ventana].groups.indexOfFirst { "pasarAVentana" in it.commands }
        val sin = RibbonEdit.remove(fabrica, ButtonPlace(ventana, grupo, fabrica.tabs[ventana].groups[grupo].commands.indexOf("pasarAVentana")))
        val escrito = RibbonEdit.write(texto, sin)
        assertTrue("// Cinta de pestañas (RF-015)" in escrito)
        val leida = RibbonConfig.parse(Json.parse(escrito)).withNewButtons().withMissingContextTabs(RibbonEdit.factory())
        assertTrue(RibbonEdit.sameButtons(sin, leida))
        assertFalse("pasarAVentana" in leida.allCommands())
        assertEquals("#abrir", leida.icons["guardar"])
        assertTrue(RibbonEdit.sameButtons(RibbonEdit.factory(), RibbonConfig.parse(Json.parse(RibbonEdit.write(escrito, RibbonEdit.factory()))).withNewButtons()))
    }

    @Test
    fun filasYPosiciones() {
        val ui = UiConfig(ribbonRows = 3, toolBarSide = BarSide.LEFT, bottomBarSide = BarSide.TOP)
        assertEquals(ui, UiConfig.parse(Json.parse(ui.toJson())))
        assertEquals(5, ui.toolsPerLine(13, vertical = false))
        assertEquals(1, ui.toolsPerLine(2, vertical = false))
        assertEquals(3, ui.toolsPerLine(13, vertical = true))
        assertEquals(4, ui.copy(ribbonPerLine = 4).toolsPerLine(13, vertical = false))
        assertEquals(13, UiConfig().toolsPerLine(13, vertical = false), "de fábrica, una sola fila")
        assertEquals(1, UiConfig().toolsPerLine(13, vertical = true))
        assertEquals(UiConfig(), ui.withDefaultOptions())
        assertFailsWith<ConfigException> { UiConfig.parse(Json.parse("{\"posicionBarraInferior\": \"centro\"}")) }
        assertFailsWith<ConfigException> { UiConfig.parse(Json.parse("{\"filasCinta\": 0}")) }
    }
}
