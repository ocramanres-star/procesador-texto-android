package com.procesadortexto.shared.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** RF-032 (Ocram, 2026-12-14): tope total del historial, caducidad a los 90 días y Vaciar historial. */
class LimpiezaHistorialTest {
    private val day = DocumentStore.DAY_MS

    @Test
    fun caducaYTopeYVaciar() {
        val data = MemoryDataStore()
        val s = DocumentStore(data)
        val now = 400 * day
        // A: guardado hace 100 días; B: hace 20 y 10; C: hace 200, pero abierto hoy.
        s.addVersion("a.docx", ByteArray(100), now - 100 * day, keep = 10)
        s.addVersion("b.docx", ByteArray(100), now - 20 * day, keep = 10)
        s.addVersion("b.docx", ByteArray(100), now - 10 * day, keep = 10)
        s.addVersion("c.docx", ByteArray(100), now - 200 * day, keep = 10)
        s.touchHistory("c.docx", now)
        assertEquals(400L, s.historySize() - indexBytes(data))
        val freed = s.cleanHistory(now, maxBytes = 10_000)
        assertTrue(freed >= 100)
        assertTrue(s.versions("a.docx").isEmpty())
        assertEquals(2, s.versions("b.docx").size)
        assertEquals(1, s.versions("c.docx").size)
        // Tope: se van las versiones más antiguas (la de C y luego la primera de B).
        s.cleanHistory(now, maxBytes = 150)
        assertTrue(s.versions("c.docx").isEmpty())
        assertEquals(listOf(now - 10 * day), s.versions("b.docx").map { it.time })
        s.clearHistory()
        assertEquals(0L, s.historySize())
        assertTrue(s.versions("b.docx").isEmpty())
    }

    private fun indexBytes(data: MemoryDataStore) = data.files.filterKeys { it.endsWith(DocumentStore.INDEX) }.values.sumOf { it.size.toLong() }
}
