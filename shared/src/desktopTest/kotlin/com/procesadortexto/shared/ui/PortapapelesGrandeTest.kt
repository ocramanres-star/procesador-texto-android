package com.procesadortexto.shared.ui

import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.editing.DocPos
import com.procesadortexto.shared.editing.Selection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** RF-005, revisión 34 de la 0.29.0: copiar muchísimo texto no satura el portapapeles del sistema. */
class PortapapelesGrandeTest {
    private class Archivos : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private class Portapapeles : TextClipboard {
        var content: String? = null
        var failRead = false
        override fun getText(): String? = if (failRead) throw RuntimeException("TransactionTooLarge") else content
        override fun setText(text: String) { content = text }
    }

    private val created = ArrayList<AppState>()

    @AfterTest
    fun limpiar() = created.forEach { InstanceRegistry.unregister(it) }

    @Test
    fun copiarYPegarMuchoTexto() {
        val w = AppState(Archivos(), MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined)).also { it.loadConfig(); InstanceRegistry.register(it) {}; created += it }
        val clip = Portapapeles()
        w.clipboard = clip
        w.newDocument()
        val end = System.currentTimeMillis() + 10_000
        while (w.doc == null && System.currentTimeMillis() < end) Thread.sleep(20)
        val e = w.editor!!
        e.type((1..3000).joinToString("\n") { "Párrafo $it con texto suficiente para que el total pase del límite del portapapeles." })
        val n = e.paragraphs.size
        e.select(Selection(DocPos(0, 0), DocPos(n - 1, e.paragraphLength(n - 1))))
        w.copy()
        assertTrue(clip.content!!.length < 1000 && "dentro de la app" in clip.content!!, clip.content!!.take(200))
        e.select(Selection(DocPos(n - 1, e.paragraphLength(n - 1))))
        w.paste()
        assertEquals(2 * n - 1, e.paragraphs.size)
        // Un portapapeles que no se puede leer da un aviso, no un cierre.
        clip.failRead = true
        w.paste()
        assertTrue(w.messageIsError)
        assertEquals(2 * n - 1, e.paragraphs.size)
    }
}
