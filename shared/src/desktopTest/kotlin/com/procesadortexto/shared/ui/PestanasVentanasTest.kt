package com.procesadortexto.shared.ui

import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.storage.DocumentStore
import com.procesadortexto.shared.storage.MemoryDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Documentos en pestañas (RF-044) y varias ventanas de la app (RF-051). */
class PestanasVentanasTest {
    private class Archivos : FileAccess {
        var toOpen: PickedFile? = null
        val saved = LinkedHashMap<String, ByteArray>()
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(toOpen)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) =
            onPicked(SaveTarget(suggestedName, "/docs/$suggestedName", "docs") { saved[suggestedName] = it })
    }

    private val created = ArrayList<AppState>()

    private fun ventana(files: Archivos = Archivos(), storage: MemoryConfigStorage = MemoryConfigStorage(), data: MemoryDataStore = MemoryDataStore(), front: () -> Unit = {}): AppState {
        val s = AppState(files, storage, CoroutineScope(Dispatchers.Unconfined), data)
        s.loadConfig()
        InstanceRegistry.register(s, bringToFront = front)
        created += s
        return s
    }

    @AfterTest
    fun limpiar() = created.forEach { InstanceRegistry.unregister(it) }

    private fun esperar(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(cond(), "No ha terminado a tiempo")
    }

    private fun archivo(name: String, files: Archivos? = null): PickedFile {
        val bytes = BlankDocument.create()
        return PickedFile(name, write = { files?.saved?.put(name, it) }, location = "/docs/$name", place = "docs") { bytes }
    }

    @Test
    fun abrirVaAUnaPestanaNuevaYCtrlTabCambia() {
        val w = ventana()
        w.newDocument()
        esperar { w.doc != null }
        assertEquals("Documento1.docx", w.doc!!.name)
        // El documento nuevo sin tocar se sustituye al abrir otro, como en Word.
        w.open(archivo("a.docx"))
        esperar { w.doc?.name == "a.docx" && !w.busy }
        assertEquals(listOf("a.docx"), w.docs.map { it.name })
        w.doc!!.editor.type("cambio")
        w.open(archivo("b.docx"))
        esperar { w.doc?.name == "b.docx" && !w.busy }
        assertEquals(listOf("a.docx", "b.docx"), w.docs.map { it.name })
        // a.docx sigue con sus cambios.
        assertTrue(w.docs[0].editor.modified)
        w.run("cambiarDocumento")
        assertEquals("a.docx", w.doc!!.name)
        w.run("cambiarDocumento")
        assertEquals("b.docx", w.doc!!.name)
        // Abrir otra vez a.docx no lo duplica: lo activa.
        w.open(archivo("a.docx"))
        assertEquals("a.docx", w.doc!!.name)
        assertEquals(2, w.docs.size)
        // Nuevo: Documento1 está libre otra vez.
        w.newDocument()
        esperar { w.docs.size == 3 }
        assertEquals("Documento1.docx", w.doc!!.name)
        val menu = assertNotNull(w.handlers["documentosAbiertos"]!!.menu).invoke()
        assertEquals(listOf("• a.docx", "b.docx", "Documento1.docx"), menu.map { it.label })
    }

    @Test
    fun cerrarPestanaPreguntaSiHayCambios() {
        val files = Archivos()
        val w = ventana(files)
        w.open(archivo("a.docx", files))
        esperar { w.doc?.name == "a.docx" && !w.busy }
        w.open(archivo("b.docx", files))
        esperar { w.doc?.name == "b.docx" && !w.busy }
        val a = w.docs[0]
        a.editor.type("x")
        w.closeDocument(a)
        // Activa a.docx y pregunta.
        assertEquals(a, w.doc)
        val next = assertNotNull(w.confirmDiscard)
        w.confirmDiscard = null
        next()
        assertEquals(listOf("b.docx"), w.docs.map { it.name })
        assertEquals("b.docx", w.doc!!.name)
        w.closeDocument()
        assertNull(w.doc)
        assertTrue(w.docs.isEmpty())
    }

    @Test
    fun guardarTodoAntesDeSalir() {
        val files = Archivos()
        val w = ventana(files)
        w.open(archivo("a.docx", files))
        esperar { w.doc?.name == "a.docx" && !w.busy }
        w.open(archivo("b.docx", files))
        esperar { w.doc?.name == "b.docx" && !w.busy }
        w.docs.forEach { it.editor.type("hola") }
        assertEquals(2, w.modifiedDocs.size)
        var exited = false
        w.saveAll { exited = true }
        esperar { exited }
        assertEquals(setOf("a.docx", "b.docx"), files.saved.keys)
        assertTrue(w.modifiedDocs.isEmpty())
    }

    @Test
    fun unDocumentoSoloEnUnaVentana() {
        var fronts = 0
        val a = ventana(front = { fronts++ })
        val b = ventana()
        a.open(archivo("informe.docx"))
        esperar { a.doc?.name == "informe.docx" && !a.busy }
        a.open(archivo("otro.docx"))
        esperar { a.doc?.name == "otro.docx" && !a.busy }
        // Desde B: no se abre una segunda copia; A lo activa y se trae al frente.
        b.open(archivo("informe.docx"))
        assertTrue(b.docs.isEmpty())
        assertEquals("informe.docx", a.doc!!.name)
        assertEquals(1, fronts)
        b.open(archivo("tercero.docx"))
        esperar { b.doc?.name == "tercero.docx" && !b.busy }
        // Editar en B no cambia A.
        b.doc!!.editor.type("solo en B")
        assertFalse(a.docs.any { it.editor.modified })
    }

    @Test
    fun opcionesAlMomentoEnTodasLasVentanas() {
        val storage = MemoryConfigStorage()
        val a = ventana(storage = storage)
        val b = ventana(storage = storage)
        val bigger = a.ui.copy(ribbonScale = a.ui.ribbonScale + 20f)
        a.previewUi(bigger)
        assertEquals(bigger.ribbonScale, b.ui.ribbonScale)
        a.previewUi(null)
        a.saveUi(bigger)
        assertEquals(bigger.ribbonScale, b.config.ui.ribbonScale)
    }

    @Test
    fun recuperacionPorDocumento() {
        val data = MemoryDataStore()
        val w = ventana(data = data)
        w.open(archivo("a.docx"))
        esperar { w.doc?.name == "a.docx" && !w.busy }
        w.open(archivo("b.docx"))
        esperar { w.doc?.name == "b.docx" && !w.busy }
        w.docs.forEach { it.editor.type("sin guardar") }
        w.autosave()
        esperar { DocumentStore(data).readAutosaves().size == 2 }
        // Otra ventana no ofrece recuperar documentos abiertos en esta.
        val other = ventana(data = data)
        other.checkRecovery()
        assertNull(other.recovery)
        // Si esta ventana se cierra (la app se cae), se ofrecen las dos, una tras otra.
        InstanceRegistry.unregister(w)
        val after = ventana(data = data)
        after.checkRecovery()
        assertNotNull(after.recovery)
        after.discardRecovery()
        assertNotNull(after.recovery)
        after.discardRecovery()
        assertNull(after.recovery)
    }

    @Test
    fun editarUnArchivoDeConfiguracionLlegaATodasLasVentanas() {
        val storage = MemoryConfigStorage()
        val a = ventana(storage = storage)
        val b = ventana(storage = storage)
        val name = com.procesadortexto.shared.config.AppConfig.INTERFAZ
        val text = a.configFileText(name)
        assertTrue(text.isNotBlank())
        // Un JSON roto no se guarda.
        assertTrue(a.saveConfigFile(name, "{ roto")!!.startsWith("No se ha guardado"))
        assertEquals(text, storage.files[name])
        val dark = !b.config.ui.dark
        val changed = com.procesadortexto.shared.config.UiConfig.parse(com.procesadortexto.shared.config.Json.parse(text)).copy(dark = dark).toJson()
        assertNull(a.saveConfigFile(name, changed))
        assertEquals(dark, b.config.ui.dark)
    }
}
