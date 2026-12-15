package com.procesadortexto.shared.ui

import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Plantillas (RF-041): guardar como .dotx y crear un documento nuevo a partir de una plantilla. */
class PlantillasTest {
    private class Archivos : FileAccess {
        var toOpen: PickedFile? = null
        var picks = 0
        val saved = LinkedHashMap<String, ByteArray>()
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) { picks++; onPicked(toOpen) }
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) =
            onPicked(SaveTarget(suggestedName, "/docs/$suggestedName", "docs") { saved[suggestedName] = it })
    }

    private val template = "application/vnd.openxmlformats-officedocument.wordprocessingml.template.main+xml"

    private fun estado(files: Archivos): AppState {
        val state = AppState(files, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        state.loadConfig()
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        state.doc = OpenDocument("Informe.docx", null, e, null, emptyList())
        e.type("Membrete de la empresa")
        return state
    }

    private fun esperar(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(cond(), "No ha terminado a tiempo")
    }

    @Test
    fun guardarComoPlantillaYCrearDesdeElla() {
        val files = Archivos()
        val state = estado(files)
        state.run("guardarComoPlantilla")
        esperar { "Informe.dotx" in files.saved && !state.busy }
        val bytes = files.saved["Informe.dotx"]!!
        assertTrue(DocxDocument.open(bytes).isTemplate)
        assertEquals(template, DocxDocument.open(bytes).mainPart.contentType)
        assertEquals("Informe.dotx", state.doc!!.name)

        // Nuevo desde plantilla: documento sin título con el mismo contenido; no es plantilla.
        files.toOpen = PickedFile("Informe.dotx", write = { error("no se debe tocar la plantilla") }, location = "/docs/Informe.dotx") { bytes }
        state.run("nuevoDesdePlantilla")
        esperar { state.doc!!.name == "Documento1.docx" && !state.busy }
        val d = state.doc!!
        assertEquals("Documento1.docx", d.name)
        assertNull(d.writer)
        assertFalse(d.editor.document.isTemplate)
        assertEquals("Membrete de la empresa", d.editor.source(0).text)
        // Guardar pide dónde (Guardar como) y escribe un .docx normal.
        state.save()
        esperar { "Documento1.docx" in files.saved && !state.busy }
        val docx = files.saved["Documento1.docx"]!!
        assertFalse(DocxDocument.open(docx).isTemplate)
    }

    @Test
    fun abrirUnDotxLoAbreComoDocumentoNuevo() {
        val files = Archivos()
        val state = estado(files)
        state.run("guardarComoPlantilla")
        esperar { "Informe.dotx" in files.saved && !state.busy }
        files.toOpen = PickedFile("Informe.dotx", location = "/docs/Informe.dotx") { files.saved["Informe.dotx"]!! }
        state.run("abrir")
        esperar { state.doc!!.name == "Documento1.docx" && !state.busy }
        assertEquals("Documento1.docx", state.doc!!.name)
        assertFalse(state.doc!!.editor.document.isTemplate)
    }

    @Test
    fun nuevoDesdePlantillaNoPierdeLosCambiosDelActual() {
        // Con pestañas (RF-044) ya no hace falta preguntar: el documento actual sigue abierto en la suya.
        val files = Archivos()
        val state = estado(files)
        state.run("guardarComoPlantilla")
        esperar { "Informe.dotx" in files.saved && !state.busy }
        val original = state.doc!!
        original.editor.type(" con cambios")
        assertTrue(original.editor.modified)
        files.toOpen = PickedFile("Informe.dotx", location = "/docs/Informe.dotx") { files.saved["Informe.dotx"]!! }
        state.run("nuevoDesdePlantilla")
        esperar { state.doc !== original && !state.busy }
        assertNull(state.confirmDiscard)
        assertEquals(2, state.docs.size)
        assertTrue(original in state.docs && original.editor.modified)
    }
}
