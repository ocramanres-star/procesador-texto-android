package com.procesadortexto.shared.ui

import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.AppConfig
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.editing.DiccionarioTest
import com.procesadortexto.shared.editing.DocPos
import com.procesadortexto.shared.editing.Selection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Revisor en la app (RF-034): subrayados, sugerencias del clic derecho, Omitir y Agregar al diccionario. */
class RevisorEnLaAppTest {
    private class Archivos : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private val created = ArrayList<AppState>()

    @AfterTest
    fun limpiar() = created.forEach { InstanceRegistry.unregister(it) }

    private fun esperar(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(cond(), "No ha terminado a tiempo")
    }

    @Test
    fun marcarArreglarOmitirYAgregar() {
        val storage = MemoryConfigStorage()
        val w = AppState(Archivos(), storage, CoroutineScope(Dispatchers.Unconfined)).also { it.loadConfig(); InstanceRegistry.register(it) {}; created += it }
        w.spellingDictionary = DiccionarioTest.es
        w.newDocument()
        esperar { w.doc != null }
        val e = w.editor!!
        e.type("Hola  mundo ,esto es es una prueva de Ocram")
        // Mientras se escribe la última palabra no se marca.
        assertTrue(w.proofMarks().none { it.first.start.offset >= 38 })
        e.select(Selection(DocPos(0, 0)))
        val marks = w.proofMarks()
        assertEquals(2, marks.count { it.second }, marks.toString()) // prueva y Ocram
        assertEquals(3, marks.count { !it.second })
        // Clic derecho en "prueva": sugerencia "prueba".
        e.select(Selection(DocPos(0, 30)))
        val (para, issue) = assertNotNull(w.proofIssueAtCursor())
        val fix = w.proofreader.fixesFor(issue).first()
        assertEquals("prueba", fix.text)
        w.applyProofFix(para, fix)
        assertTrue("una prueba de" in e.source(0).text, e.source(0).text)
        // Agregar al diccionario: diccionario.json y deja de marcarse, también en otra ventana.
        e.select(Selection(DocPos(0, 40)))
        val ocram = assertNotNull(w.proofIssueAtCursor()).second
        w.addToDictionary(ocram.word)
        assertTrue("Ocram" in storage.files[AppConfig.DICCIONARIO]!!)
        assertEquals(0, w.proofMarks().count { it.second })
        // Omitir un fallo de gramática.
        e.select(Selection(DocPos(0, 5)))
        val doble = assertNotNull(w.proofIssueAtCursor()).second
        w.ignoreProof(doble)
        assertEquals(2, w.proofMarks().count { !it.second })
        // Opciones: sin gramática no hay marcas azules.
        w.saveUi(w.ui.copy(grammarCheck = false))
        assertEquals(0, w.proofMarks().size)
        // Se puede deshacer el arreglo.
        e.undo()
    }
}
