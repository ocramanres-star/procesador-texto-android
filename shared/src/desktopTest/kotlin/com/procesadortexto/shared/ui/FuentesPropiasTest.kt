package com.procesadortexto.shared.ui

import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.export.PdfExport
import com.procesadortexto.shared.fonts.BundledFonts
import com.procesadortexto.shared.fonts.FontCatalog
import com.procesadortexto.shared.fonts.TrueTypeFont
import com.procesadortexto.shared.fonts.UserFonts
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fuentes que el usuario copia en la carpeta fuentes/ (RF-047). */
class FuentesPropiasTest {
    private class Archivos : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private val created = ArrayList<AppState>()

    @AfterTest
    fun limpiar() = created.forEach { InstanceRegistry.unregister(it) }

    private fun bytes(key: String) = File("src/commonMain/composeResources/" + BundledFonts.path(key)).readBytes()

    /** Caladea con otro nombre de familia de siete letras: hace de fuente del usuario. */
    private fun renamed(name: String, key: String = "caladea_regular"): ByteArray {
        val out = bytes(key)
        for (charset in listOf(Charsets.UTF_16BE, Charsets.US_ASCII)) {
            val from = "Caladea".toByteArray(charset)
            val to = name.toByteArray(charset)
            assertEquals(from.size, to.size)
            for (i in 0..out.size - from.size) if (from.indices.all { out[i + it] == from[it] }) to.copyInto(out, i)
        }
        return out
    }

    private fun catalog(storage: MemoryConfigStorage): FontCatalog {
        val user = UserFonts.load(storage, UserFonts.files(storage)) { PruebaFuentes.catalogo.face("carlito_regular")!!.font }
        assertEquals(emptyList(), user.problems)
        return FontCatalog(PruebaFuentes.catalogo.allFaces + user.faces)
    }

    @Test
    fun laFamiliaYLaVarianteDeCadaFuenteIncluidaSonLasDeSuArchivo() {
        for (face in PruebaFuentes.catalogo.allFaces) {
            val info = TrueTypeFont.readInfo(bytes(face.key))
            assertEquals(listOf(info.familyName, info.isBold, info.isItalic), listOf(face.familyName, face.isBold, face.isItalic), face.key)
            assertEquals(info.familyName, face.font.familyName)
        }
    }

    @Test
    fun laOriginalSustituyeASuEquivalente() {
        val storage = MemoryConfigStorage()
        storage.writeBytes("fuentes/calibri.TTF", renamed("Calibri"))
        val c = catalog(storage)
        assertEquals("usuario/calibri.TTF", c.resolve("Calibri", false, false).key)
        // La negrita no se ha copiado: la de Carlito, que mide lo mismo.
        assertEquals("carlito_bold", c.resolve("Calibri", true, false).key)
        assertFalse(c.resolve("Calibri", true, false).fakeBold)
        assertEquals("carlito_regular", c.resolve("Calibri Light", false, false).key)
        assertEquals("carlito_regular", PruebaFuentes.catalogo.resolve("Calibri", false, false).key)
    }

    @Test
    fun sinNegritaNiCursivaSeSimulanEnElPdf() {
        val storage = MemoryConfigStorage()
        storage.writeBytes("fuentes/mia.ttf", renamed("MiLetra"))
        val c = catalog(storage)
        assertEquals(listOf("MiLetra"), c.userFamilies)
        val both = c.resolve("miletra", true, true)
        assertTrue(both.fakeBold && both.fakeItalic)
        assertFalse(c.resolve("MiLetra", false, false).let { it.fakeBold || it.fakeItalic })
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), c)
        e.setFont("MiLetra")
        e.type("normal")
        val drawn = e.pages.flatMap { it.drawItems }.filterIsInstance<com.procesadortexto.shared.layout.TextItem>()
        assertTrue(drawn.isNotEmpty() && drawn.all { it.face.key == "usuario/mia.ttf" })
        e.toggle(com.procesadortexto.shared.editing.Toggle.BOLD)
        e.toggle(com.procesadortexto.shared.editing.Toggle.ITALIC)
        e.type(" las dos")
        val pdf = PdfExport.create(e.pages, "p").toString(Charsets.ISO_8859_1)
        // Las páginas van comprimidas: se comprueba lo que dibuja cada trozo.
        val last = e.pages.flatMap { it.drawItems }.filterIsInstance<com.procesadortexto.shared.layout.TextItem>().last()
        assertTrue(last.face.fakeBold && last.face.fakeItalic, last.text)
        assertTrue("+MiLetra" in pdf)
    }

    @Test
    fun unArchivoQueNoEsUnaFuenteSeAvisaYNoImpideUsarLasDemas() {
        val storage = MemoryConfigStorage()
        storage.writeBytes("fuentes/buena.ttf", renamed("MiLetra"))
        storage.writeBytes("fuentes/cortada.ttf", bytes("caladea_regular").copyOf(200))
        storage.writeBytes("fuentes/rota.otf", "no soy una fuente".toByteArray())
        storage.writeBytes("fuentes/nota.txt", "nada".toByteArray())
        val r = UserFonts.load(storage, UserFonts.files(storage)) { error("no hace falta") }
        assertEquals(listOf("usuario/buena.ttf"), r.faces.map { it.key })
        assertEquals(listOf("cortada.ttf", "rota.otf"), r.problems.map { it.substringAfter('/').substringBefore(':') })
    }

    @Test
    fun salenEnElMenuFuenteTrasReiniciar() = runBlocking {
        val storage = MemoryConfigStorage("fuentes propias")
        fun window() = AppState(Archivos(), storage, CoroutineScope(Dispatchers.Unconfined)).also { it.loadConfig(); InstanceRegistry.register(it) {}; created += it }
        val first = window()
        first.loadFonts()
        // La carpeta se crea sola, con una nota.
        assertEquals(listOf("LEEME.txt"), storage.list("fuentes"))
        assertFalse("MiLetra" in first.styleFonts)
        storage.writeBytes("fuentes/calibri.ttf", renamed("Calibri"))
        storage.writeBytes("fuentes/mia.ttf", renamed("MiLetra"))
        val second = window()
        second.loadFonts()
        assertNull(second.message)
        assertEquals(1, second.styleFonts.count { it == "Calibri" })
        assertEquals("MiLetra", second.styleFonts.last())
        second.newDocument()
        assertEquals("MiLetra", second.handlers["fuente"]!!.menu!!().last().label)
        val e = second.editor!!
        e.type("con Calibri")
        assertTrue(e.pages.flatMap { it.drawItems }.filterIsInstance<com.procesadortexto.shared.layout.TextItem>().all { it.face.key == "usuario/calibri.ttf" })
    }
}
