package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.Json
import com.procesadortexto.shared.config.RibbonConfig
import com.procesadortexto.shared.config.Defaults
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** RF-034: diccionario personal en las sugerencias, idiomas instalados y grupo Vista > Revisión. */
class IdiomasRevisionTest {
    private object Nada : WordChecker {
        override fun isCorrect(word: String) = false
        override fun suggest(word: String, max: Int) = listOf("Otra")
    }

    @Test
    fun sugierePalabrasDelDiccionarioPersonal() {
        val p = Proofreader(Nada, personal = { setOf("Ocram", "procesador") })
        val issue = p.check("Hola Ocran").first { it.word == "Ocran" }
        val fixes = p.fixesFor(issue)
        assertEquals("Ocram", fixes.first().text)
        assertTrue(fixes.first().personal)
        assertTrue(fixes.any { it.text == "Otra" && !it.personal })
        val lejos = p.fixesFor(p.check("xyz").first())
        assertTrue(lejos.none { it.personal })
    }

    @Test
    fun idiomasInstalados() {
        assertEquals(listOf("es_ES", "en_US"), ProofLanguages.installed(listOf("en_US.aff", "en_US.dic", "fr.aff")))
        assertEquals("Inglés (Estados Unidos)", ProofLanguages.name("en_US"))
        val latin = byteArrayOf('S'.code.toByte(), 'E'.code.toByte(), 'T'.code.toByte(), ' '.code.toByte()) + "ISO8859-1\n".encodeToByteArray()
        assertEquals("ü", ProofLanguages.decode(byteArrayOf(0xFC.toByte()), latin))
    }

    @Test
    fun cintaAntiguaRecibeOpcionesYRevision() {
        val old = RibbonConfig.parse(Json.parse(Defaults.CINTA.replace("\"version\": 13", "\"version\": 11")
            .replace("{ \"nombre\": \"Opciones\", \"botones\": [\"opciones\"] },", "")
            .replace("\"botones\": [\"archivosConfiguracion\"]", "\"botones\": [\"opciones\", \"archivosConfiguracion\"]")
            .replace("{ \"nombre\": \"Revisión\", \"botones\": [\"revisarOrtografia\", \"revisarGramatica\", \"diccionarioPersonal\", \"idiomaRevision\"] },", "")))
        val now = old.withNewButtons()
        val archivo = now.tabs.first { it.name == "Archivo" }
        assertEquals("Opciones", archivo.groups.first().name)
        assertEquals(listOf("archivosConfiguracion"), archivo.groups.first { it.name == "Configuración" }.commands)
        val vista = now.tabs.first { it.name == "Vista" }.groups.map { it.name }
        assertEquals(vista.indexOf("Apariencia") - 1, vista.indexOf("Revisión"))
        assertEquals(4, now.tabs.first { it.name == "Vista" }.groups.first { it.name == "Revisión" }.commands.size)
    }

    @Test
    fun diccionarioIngles() {
        val dir = java.io.File("/tmp/dic")
        if (!java.io.File(dir, "en_US.aff").exists()) return
        for (code in listOf("en_US", "de")) {
            val aff = java.io.File(dir, "$code.aff").readBytes()
            val h = Hunspell(ProofLanguages.decode(aff, aff), ProofLanguages.decode(java.io.File(dir, "$code.dic").readBytes(), aff))
            val words = if (code == "en_US") listOf("houses", "walked", "running", "Tuesday") else listOf("Häuser", "gehen", "schön", "Straße")
            for (w in words) assertTrue(h.isCorrect(w), "$code: $w")
            println("TMP $code sugerencias: " + h.suggest(if (code == "en_US") "hous" else "schon"))
        }
    }
}
