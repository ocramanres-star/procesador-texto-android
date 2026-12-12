package com.procesadortexto.shared.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Revisor ortográfico y gramatical (RF-034). */
class RevisorTest {
    private class Dict(val words: Set<String>) : WordChecker {
        override fun isCorrect(word: String) = word.lowercase() in words
        override fun suggest(word: String, max: Int) = if (word == "prueva") listOf("prueba") else emptyList()
    }

    private val dict = Dict(setOf("hola", "mundo", "esto", "es", "una", "prueba", "qué", "tal", "estás", "el", "perro", "come", "ladra"))

    @Test
    fun ejemploDeLaEspecificacion() {
        val text = "Hola  mundo ,esto es es una prueva"
        val p = Proofreader(dict)
        val issues = p.check(text)
        val blue = issues.filter { !it.spelling }.map { it.message }
        assertTrue("Espacios de más" in blue, blue.toString())
        assertTrue(blue.any { it.startsWith("Espacio antes de") }, blue.toString())
        assertTrue("Palabra repetida" in blue, blue.toString())
        val red = issues.filter { it.spelling }
        assertEquals(listOf("prueva"), red.map { it.word })
        assertEquals("prueba", p.fixesFor(red.single()).single().text)
        // Arreglos: aplicados de atrás hacia delante dejan el texto bien.
        var fixed = text
        for (x in issues.sortedByDescending { it.start }) {
            val f = p.fixesFor(x).first()
            fixed = fixed.substring(0, f.start) + f.text + fixed.substring(f.end)
        }
        assertEquals("Hola mundo,esto es una prueba", fixed)
    }

    @Test
    fun signosDeAperturaYMayusculas() {
        val p = Proofreader(dict)
        val a = p.check("Hola. qué tal estás?")
        assertTrue(a.any { it.message.startsWith("Mayúscula") && it.word == "qué" }, a.toString())
        val q = a.first { it.message.startsWith("Falta el signo de apertura de interrogación") }
        assertEquals("¿", q.fixes.single().text)
        assertEquals(6, q.fixes.single().start)
        // Con ¿ y mayúscula, nada.
        assertTrue(p.check("Hola. ¿Qué tal estás?").none { !it.spelling }, p.check("Hola. ¿Qué tal estás?").toString())
        // Tras una abreviatura no hace falta mayúscula.
        assertTrue(p.grammar("Vino el Sr. perro, p. ej. el que ladra.").none { it.message.startsWith("Mayúscula") })
        // ¡ que falta.
        assertTrue(p.grammar("Qué perro!").any { it.message.contains("¡") })
    }

    @Test
    fun signosRepetidosYPuntosSuspensivos() {
        val p = Proofreader()
        assertTrue(p.grammar("El perro,, come.").any { it.message == "Signo repetido" })
        assertTrue(p.grammar("El perro come..").any { it.message == "Signo repetido" })
        assertTrue(p.grammar("El perro come...").none { it.message == "Signo repetido" })
        // Decimales y direcciones no cortan la oración.
        assertTrue(p.grammar("Cuesta 3.5 euros en www.ejemplo.es hoy.").none { it.message.startsWith("Mayúscula") })
    }

    @Test
    fun seOmitenMayusculasNumerosDireccionesYAceptadas() {
        val p = Proofreader(dict) { setOf("Ocram") }
        val t = "Hola ONU mundo2 ocram@correo.es https://x.es/abc Ocram xyzzy"
        assertEquals(listOf("xyzzy"), p.check(t).filter { it.spelling }.map { it.word })
    }
}
