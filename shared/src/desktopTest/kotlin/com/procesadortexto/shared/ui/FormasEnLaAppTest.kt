package com.procesadortexto.shared.ui

import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.layout.CaretLine
import com.procesadortexto.shared.layout.ImageItem
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.layout.ShapeItem
import com.procesadortexto.shared.model.PathCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Formas de Word con el ratón (DOCX-013): moverlas, cambiar su tamaño, su contorno y su relleno (Ocram, 2026-12-23). */
class FormasEnLaAppTest {
    private val files = object : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private fun app(): AppState {
        val bytes = javaClass.getResourceAsStream("/docx/muestra-formas.docx")!!.readBytes()
        val s = AppState(files, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        s.loadConfig()
        s.open(PickedFile("formas.docx") { bytes })
        val end = System.currentTimeMillis() + 10_000
        while ((s.doc == null || s.busy) && System.currentTimeMillis() < end) Thread.sleep(20)
        return s
    }

    private fun AppState.frames(): List<Pair<Int, ImageItem>> =
        editor!!.pages.flatMapIndexed { k, p -> p.items.filterIsInstance<ImageItem>().map { k to it } }

    private fun AppState.pointer(kind: PagePointer.Kind, page: Int, x: Float, y: Float) = onPointer(PagePointer(page, x, y, kind, clicks = 1, shift = false, ctrl = false, gapPt = 12f))

    /** Arrastra desde ([x], [y]) lo que dicen [dx] y [dy]. */
    private fun AppState.drag(page: Int, x: Float, y: Float, dx: Float, dy: Float) {
        pointer(PagePointer.Kind.PRESS, page, x, y)
        pointer(PagePointer.Kind.DRAG, page, x + dx / 2, y + dy / 2)
        pointer(PagePointer.Kind.DRAG, page, x + dx, y + dy)
        pointer(PagePointer.Kind.RELEASE, page, x + dx, y + dy)
    }

    @Test
    fun todasLasFormasFlotantesSeMuevenArrastrandolas() {
        val count = app().frames().size
        assertEquals(7, count)
        for (k in 0 until count) {
            val s = app()
            val (page, it) = s.frames()[k]
            if (!it.floating) continue
            // Cerca de una esquina del grupo o del centro de un lado: donde no hay letras.
            val x = it.x + it.width / 2
            val y = it.y + it.height * 0.15f
            s.drag(page, x, y, 30f, 20f)
            val (page2, moved) = assertNotNull(s.selectedImageItem(), "forma ${k + 1}")
            assertEquals(page, page2)
            assertEquals(it.x + 30f, moved.x, 0.6f, "forma ${k + 1}")
            assertEquals(it.y + 20f, moved.y, 0.6f, "forma ${k + 1}")
            s.run("deshacer")
            assertEquals(it.x, s.frames()[k].second.x, 0.6f)
            // Guardado y vuelto a abrir, sigue donde se soltó.
            s.run("rehacer")
            val again = DocxEditor(DocxDocument.open(s.editor!!.document.save()), PruebaFuentes.catalogo)
            assertTrue(again.pages[page].items.any { i -> i is ImageItem && kotlin.math.abs(i.x - moved.x) < 1f && kotlin.math.abs(i.y - moved.y) < 1f }, "forma ${k + 1}")
        }
    }

    @Test
    fun losTiradoresCambianElTamanoSinMoverElOtroLado() {
        for (k in listOf(0, 2)) {
            val s = app()
            val (page, it) = s.frames()[k]
            s.pointer(PagePointer.Kind.PRESS, page, it.x + it.width / 2, it.y + it.height * 0.12f)
            s.pointer(PagePointer.Kind.RELEASE, page, it.x + it.width / 2, it.y + it.height * 0.12f)
            assertNotNull(s.selectedImageItem())
            fun ImageItem.at(x: Float, y: Float) = turn?.apply(x, y) ?: (x to y)
            val from = it.at(it.x, it.y)
            val to = it.at(it.x - 20f, it.y - 10f)
            val fixed = it.at(it.x + it.width, it.y + it.height)
            s.drag(page, from.first, from.second, to.first - from.first, to.second - from.second)
            val after = s.selectedImageItem()!!.second
            assertEquals(it.width + 20f, after.width, 0.5f)
            assertEquals(it.height + 10f, after.height, 0.5f)
            val corner = after.at(after.x + after.width, after.y + after.height)
            assertEquals(fixed.first, corner.first, 1f)
            assertEquals(fixed.second, corner.second, 1f)
        }
    }

    @Test
    fun elClicDerechoSeleccionaLaFormaYSeLeCambiaRellenoYContorno() {
        val s = app()
        val (page, it) = s.frames()[0]
        s.pointer(PagePointer.Kind.SECONDARY, page, it.x + 10f, it.y + 10f)
        assertNotNull(s.contextMenuAt)
        val e = s.editor!!
        assertTrue(e.shapeSelected())
        assertEquals(0xFF2E75B6L, e.shapeFill())
        assertEquals(0xFF1F3864L, e.selectedImageBorder()!!.color)
        assertFalse(s.handlers["recortar"]!!.enabled())
        s.handlers["rellenoForma"]!!.menu!!().first { o -> o.label == "Rojo" }.action()
        assertEquals(0xFFFF0000L, e.shapeFill())
        e.setImageBorder(null)
        assertNull(e.selectedImageBorder())
        val xml = java.util.zip.ZipInputStream(e.document.save().inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.first { z -> z.name == "word/document.xml" }
            String(zip.readBytes())
        }
        assertTrue("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:solidFill><a:srgbClr val=\"FF0000\"/></a:solidFill><a:ln><a:noFill/></a:ln></wps:spPr>" in xml)
        // La flecha no tiene relleno, y al cambiar su contorno conserva la punta.
        val (p2, arrow) = s.frames()[1]
        s.pointer(PagePointer.Kind.SECONDARY, p2, arrow.x + arrow.width / 2, arrow.y + arrow.height / 2)
        assertFalse(s.handlers["rellenoForma"]!!.enabled())
        e.setImageBorder(com.procesadortexto.shared.model.ImageBorder(6f, 0xFF0070C0L))
        assertEquals(2, e.pages[p2].items.filterIsInstance<ShapeItem>()[1].outlines.size)
    }

    @Test
    fun copiarYPegarUnaForma() {
        val s = app()
        val (page, it) = s.frames()[0]
        var clip: String? = null
        s.clipboard = object : TextClipboard {
            override fun getText() = clip
            override fun setText(text: String) { clip = text }
        }
        s.pointer(PagePointer.Kind.SECONDARY, page, it.x + 10f, it.y + 10f)
        s.run("copiar")
        s.editor!!.select(com.procesadortexto.shared.editing.Selection(com.procesadortexto.shared.editing.DocPos(1, 0)))
        s.run("pegar")
        assertEquals(8, s.frames().size)
    }

    @Test
    fun laLineaDeLaFlechaNoAsomaPorLaPunta() {
        val s = app()
        val (page, it) = s.frames()[1]
        val o = s.editor!!.pages[page].items.filterIsInstance<ShapeItem>()[1].outlines
        val end = o[0].commands.last() as PathCommand.LineTo
        val tip = o[1].commands.first() as PathCommand.MoveTo
        // La punta, en el extremo de la línea de Word; el trazo acaba dentro de ella (3 pt de grosor, punta de 9).
        assertEquals(it.x + it.width, tip.x, 0.5f)
        assertEquals(it.y + it.height, tip.y, 0.5f)
        assertEquals(8.1f, hypot(tip.x - end.x, tip.y - end.y), 0.2f)
    }

    @Test
    fun elTextoSigueCentradoEnSuForma() {
        val s = app()
        val e = s.editor!!
        val (page, it) = s.frames()[0]
        val line = e.pages[page].items.filterIsInstance<CaretLine>().first { l -> l.top > it.y && l.top + l.height < it.y + it.height }
        assertEquals(it.x + it.width / 2, (line.xs.first() + line.xs.last()) / 2, 0.6f)
        assertEquals(it.y + it.height / 2, line.top + line.height / 2, 0.6f)
    }
}
