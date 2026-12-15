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
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Autoguardado (RF-004), documentos recientes (RF-040) e historial de versiones (RF-032). */
class GuardadoHistorialTest {
    /** "Disco" en memoria: archivos por ubicación. */
    private class Disco : FileAccess {
        val archivos = HashMap<String, ByteArray>()
        fun archivo(loc: String) = PickedFile(loc.substringAfterLast('/'), write = { archivos[loc] = it }, location = loc, place = "Pruebas") { archivos[loc]!! }
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) =
            onPicked(SaveTarget("copia.docx", "mem:/copia.docx", "Pruebas") { archivos["mem:/copia.docx"] = it })
        override fun reopen(location: String): PickedFile? = if (location in archivos) archivo(location) else null
    }

    private fun esperar(what: String, cond: () -> Boolean) {
        repeat(400) { if (cond()) return; Thread.sleep(25) }
        throw AssertionError("No llega: $what")
    }

    private fun estado(disco: Disco, datos: MemoryDataStore) = AppState(disco, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined), datos)

    private fun AppState.abrir(disco: Disco, loc: String) {
        open(disco.archivo(loc), ask = false)
        esperar("abrir") {
            if (messageIsError) throw AssertionError(message)
            doc?.location == loc && !busy
        }
    }

    private fun AppState.guardar() {
        val before = doc!!.savedBytes
        save()
        esperar("guardar") { !busy && doc!!.savedBytes !== before && editor?.modified == false }
    }

    @Test
    fun restaurarLaPrimeraVersionDejaElArchivoIgualByteAByte() {
        val disco = Disco()
        disco.archivos["mem:/informe.docx"] = BlankDocument.create()
        val state = estado(disco, MemoryDataStore())
        state.abrir(disco, "mem:/informe.docx")
        val guardados = ArrayList<ByteArray>()
        for (t in listOf("uno", "dos", "tres")) {
            state.editor!!.type(t)
            state.guardar()
            guardados += disco.archivos["mem:/informe.docx"]!!
        }
        val versions = state.versions()
        assertEquals(3, versions.size)
        // La primera de la lista es la última guardada.
        state.restoreVersion(versions.last(), ask = false)
        esperar("restaurar") { !state.busy && state.versions().size == 4 }
        assertContentEquals(guardados.first(), disco.archivos["mem:/informe.docx"])
        assertTrue(state.versions().first().note.startsWith("Restaurada"))
        assertEquals("uno", state.editor!!.source(0).text)
        // Guardar una copia de una versión como archivo nuevo.
        state.saveVersionCopy(state.versions()[2])
        esperar("copia") { "mem:/copia.docx" in disco.archivos }
        assertContentEquals(guardados[1], disco.archivos["mem:/copia.docx"])
    }

    @Test
    fun seConservanSoloLasUltimasVersiones() {
        val store = DocumentStore(MemoryDataStore())
        for (k in 1..5) store.addVersion("doc", byteArrayOf(k.toByte()), 1000L + k, keep = 3)
        val v = store.versions("doc")
        assertEquals(listOf(1005L, 1004L, 1003L), v.map { it.time })
        assertContentEquals(byteArrayOf(5), store.versionBytes("doc", v.first()))
    }

    @Test
    fun autoguardadoYRecuperacionTrasUnCierre() {
        val disco = Disco()
        disco.archivos["mem:/carta.docx"] = BlankDocument.create()
        val datos = MemoryDataStore()
        val state = estado(disco, datos)
        state.abrir(disco, "mem:/carta.docx")
        state.editor!!.type("Texto sin guardar")
        state.autosave()
        esperar("autoguardado") { DocumentStore(datos).readAutosave() != null }
        // La app se cierra sin guardar; al volver a abrirla se ofrece recuperar.
        val again = estado(disco, datos)
        again.checkRecovery()
        assertNotNull(again.recovery)
        again.recover()
        esperar("recuperar") { again.doc != null }
        assertEquals("Texto sin guardar", again.editor!!.source(0).text)
        assertTrue(again.editor!!.modified)
        // Guardar escribe en el archivo original y borra la copia de recuperación.
        again.guardar()
        assertNull(DocumentStore(datos).readAutosave())
        val third = estado(disco, datos)
        third.checkRecovery()
        assertNull(third.recovery)
    }

    @Test
    fun quitarUnRecienteYBorrarLaLista() {
        val disco = Disco()
        disco.archivos["mem:/a.docx"] = BlankDocument.create()
        disco.archivos["mem:/b.docx"] = BlankDocument.create()
        val state = estado(disco, MemoryDataStore())
        state.abrir(disco, "mem:/a.docx")
        state.abrir(disco, "mem:/b.docx")
        // La x quita uno sin preguntar; los archivos siguen ahí.
        state.removeRecent(state.recentDocuments().first())
        assertEquals(listOf("a.docx"), state.recentDocuments().map { it.name })
        state.confirmClearRecents = true
        state.clearRecents()
        assertTrue(state.recentDocuments().isEmpty())
        assertTrue("mem:/a.docx" in disco.archivos && "mem:/b.docx" in disco.archivos)
        // Historial: 10 copias por omisión (Opciones > Archivos).
        assertEquals(10, com.procesadortexto.shared.config.UiConfig().historyVersions)
    }

    @Test
    fun recientesConUbicacionYFecha() {
        val disco = Disco()
        disco.archivos["mem:/a.docx"] = BlankDocument.create()
        disco.archivos["mem:/b.docx"] = BlankDocument.create()
        val datos = MemoryDataStore()
        val state = estado(disco, datos)
        state.abrir(disco, "mem:/a.docx")
        state.abrir(disco, "mem:/b.docx")
        val r = state.recentDocuments()
        assertEquals(listOf("b.docx", "a.docx"), r.map { it.name })
        assertEquals("Pruebas", r.first().place)
        assertTrue(r.first().time > 0)
        // Abrir uno reciente (en otra sesión).
        val again = estado(disco, datos)
        again.openRecent(again.recentDocuments().last())
        esperar("reciente") { again.doc?.name == "a.docx" }
        // Uno que ya no existe se quita de la lista.
        disco.archivos.remove("mem:/b.docx")
        again.openRecent(again.recentDocuments().first { it.name == "b.docx" })
        assertEquals(listOf("a.docx"), again.recentDocuments().map { it.name })
    }

    /** Ocram (2026-12-15): si el archivo no se puede guardar, queda una copia local en el historial, que se quita al guardar de verdad. */
    @Test
    fun copiaLocalCuandoNoSePuedeGuardar() {
        val disco = Disco()
        disco.archivos["mem:/nube.docx"] = BlankDocument.create()
        val state = estado(disco, MemoryDataStore())
        var falla = true
        state.open(PickedFile("nube.docx", write = { if (falla) throw IllegalStateException("solo lectura") else disco.archivos["mem:/nube.docx"] = it }, location = "mem:/nube.docx", place = "Pruebas") { disco.archivos["mem:/nube.docx"]!! }, ask = false)
        esperar("abrir") { state.doc?.location == "mem:/nube.docx" && !state.busy }
        state.editor!!.type("hola")
        state.save()
        esperar("fallo") { !state.busy && state.messageIsError }
        assertEquals(1, state.versions().size)
        assertTrue(state.versions().first().note.startsWith("Copia local"))
        falla = false
        state.guardar()
        assertEquals(1, state.versions().size)
        assertEquals("", state.versions().first().note)
    }
}
