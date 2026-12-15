package com.procesadortexto.shared.editing

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ortografía con el diccionario español RLA-ES y el lector Hunspell propio (RF-034). */
class DiccionarioTest {
    companion object {
        val es: Hunspell by lazy {
            val dir = listOf("src/commonMain/composeResources/files/diccionarios", "shared/src/commonMain/composeResources/files/diccionarios").map(::File).first { it.isDirectory }
            Hunspell(File(dir, "es_ES.aff").readText(), File(dir, "es_ES.dic").readText())
        }
    }

    @Test
    fun palabrasCorrectasConSufijosYPrefijos() {
        val ok = listOf(
            "casa", "casas", "creación", "creaciones", "hablábamos", "comeríamos", "escribiendo", "dímelo", "árboles",
            "Madrid", "rápidamente", "deshacer", "niños", "programación", "corrector", "ortográfico", "españolas", "Hola",
            "está", "pingüe", "ciudadanos", "mundo", "una", "prueba",
        )
        val bad = ok.filterNot { es.isCorrect(it) }
        assertTrue(bad.isEmpty(), "No reconoce: $bad")
        for (w in listOf("prueva", "cassa", "haver", "ola", "madrid")) {
            if (w == "ola") continue // "ola" existe (la del mar).
            assertFalse(es.isCorrect(w), w)
        }
    }

    @Test
    fun sugerencias() {
        assertEquals("prueba", es.suggest("prueva").first())
        assertTrue("haber" in es.suggest("haver"), es.suggest("haver").toString())
        assertTrue("también" in es.suggest("tambien"), es.suggest("tambien").toString())
        assertEquals("Madrid", es.suggest("madrid").first())
    }

    @Test
    fun revisorConElDiccionario() {
        val issues = Proofreader(es).check("Hola  mundo ,esto es es una prueva")
        assertEquals(listOf("prueva"), issues.filter { it.spelling }.map { it.word })
        assertEquals(3, issues.count { !it.spelling })
    }
}
