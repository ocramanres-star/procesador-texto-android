package com.procesadortexto.shared.editing

import com.procesadortexto.shared.commands.CommandCatalog
import com.procesadortexto.shared.config.AppConfig
import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.config.RibbonConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Panel Archivos de configuración (RF-025): restaurar los .json y el botón en la cinta. */
class ArchivosConfiguracionTest {
    @Test
    fun restaurarEscribeTodosLosArchivosDeFabrica() {
        val storage = MemoryConfigStorage()
        AppConfig.load(storage, CommandCatalog.ids)
        storage.files[AppConfig.ATAJOS] = """{ "guardar": ["Ctrl+G"] }"""
        storage.files[AppConfig.CINTA] = "esto no es json"
        assertTrue(AppConfig.load(storage, CommandCatalog.ids).errors.isNotEmpty())
        assertEquals(emptyList(), AppConfig.restoreDefaults(storage))
        assertEquals(7, AppConfig.FILES.size)
        for ((name, _, text) in AppConfig.FILES) assertEquals(text, storage.files[name], name)
        assertEquals(emptyList(), AppConfig.load(storage, CommandCatalog.ids).errors)
    }

    @Test
    fun recargarPasaAlPanelEnCintasAntiguas() {
        val old = RibbonConfig.parse(
            Json.parse("""{ "version": 9, "pestanas": [ { "nombre": "Archivo", "grupos": [ { "nombre": "Configuración", "botones": ["opciones", "recargarConfiguracion"] } ] } ] }"""),
        ).withNewButtons()
        assertEquals(listOf("archivosConfiguracion"), old.tabs.first { it.name == "Archivo" }.groups.first { it.name == "Configuración" }.commands)
        assertEquals(listOf("opciones"), old.tabs.first { it.name == "Archivo" }.groups.first().commands)
        val defaults = AppConfig.DEFAULT.ribbon.allCommands()
        assertTrue("archivosConfiguracion" in defaults && "notaFinal" in defaults && "actualizarCampos" in defaults)
        assertFalse("recargarConfiguracion" in defaults)
        assertTrue("recargarConfiguracion" in CommandCatalog.ids, "el comando sigue existiendo para atajos.json")
    }
}
