package com.procesadortexto.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pruebas de la Fase 0 (RNF-004, RNF-009). */
class AppInfoTest {
    @Test
    fun nombreEnEspanol() {
        assertEquals("Procesador de texto", AppInfo.NAME)
    }

    @Test
    fun versionConFormatoSemantico() {
        assertTrue(Regex("""\d+\.\d+\.\d+""").matches(AppInfo.VERSION), "Versión no válida: ${AppInfo.VERSION}")
    }

    @Test
    fun androidMinimoEsApi26() {
        // RNF-004 / SUP-8: Android 8.0 (API 26) o superior
        assertEquals(26, AppInfo.MIN_ANDROID_API)
    }
}

/** Nombre propuesto al "Guardar como" en la pantalla de prueba de la Fase 1 (RF-003). */
class SuggestedNameTest {
    @Test
    fun copiaConservaLaExtension() {
        assertEquals("informe (copia).docx", suggestedCopyName("informe.docx"))
        assertEquals("macros (copia).docm", suggestedCopyName("macros.docm"))
        assertEquals("sin extensión (copia).docx", suggestedCopyName("sin extensión"))
    }
}
