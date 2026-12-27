package com.procesadortexto.shared.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import com.procesadortexto.shared.App
import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.layout.PruebaFuentes
import kotlin.test.Test
import kotlin.test.assertTrue

/** RF-048 en la app entera: pulsación larga, arrastre sin levantar el dedo y tiradores. */
@OptIn(ExperimentalTestApi::class)
class TactilEnLaAppTest {
    private val files = object : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private fun documento(): ByteArray {
        val e = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
        e.type((1..60).joinToString("\n") { "Línea $it con varias palabras para tocar con el dedo y seleccionar texto" })
        return e.document.save()
    }

    /** Fuera del modo táctil, mantener pulsado no hace nada; y en él, lo que se haya elegido (RF-065). */
    @Test
    fun laPulsacionLargaDependeDeLosControles() {
        for ((name, json, selects) in listOf(
            Triple("sinTactil", "{ \"modoTactil\": false }", false),
            Triple("nada", "{ \"modoTactil\": true, \"controles\": { \"tactil\": { \"mantenerPulsado\": \"nada\" } } }", false),
            Triple("lenta", "{ \"modoTactil\": true, \"controles\": { \"tactil\": { \"tiempoMantener\": 1000 } } }", false),
            Triple("doble", "{ \"modoTactil\": true, \"controles\": { \"tactil\": { \"dobleToque\": \"palabra\", \"mantenerPulsado\": \"nada\" } } }", true),
        )) runComposeUiTest {
            val bytes = documento()
            setContent { App(files, PickedFile("$name.docx") { bytes }, MemoryConfigStorage().also { it.files["interfaz.json"] = json }) }
            waitUntil(timeoutMillis = 10_000) { InstanceRegistry.allDocuments().any { it.name == "$name.docx" } }
            mainClock.advanceTimeBy(2000)
            waitForIdle()
            val e = InstanceRegistry.allDocuments().first { it.name == "$name.docx" }.editor
            val root = onRoot()
            val size = root.fetchSemanticsNode().size
            val at = Offset(size.width * 0.5f, size.height * 0.6f)
            root.performTouchInput {
                if (selects) doubleClick(at) else { down(at); advanceEventTime(400); moveBy(Offset(0f, 1f)); up() }
            }
            waitForIdle()
            assertTrue(e.selection.isCollapsed != selects, "$name: ${e.selection}")
        }
    }

    /** Tres toques eligen la línea entera, también si dos eligen la palabra o abren el menú (Ocram, 2026-12-27). */
    @Test
    fun tresToquesSeleccionanLaLinea() {
        for ((name, double, triple) in listOf(Triple("t1", "nada", "linea"), Triple("t2", "palabra", "linea"), Triple("t3", "menu", "linea"), Triple("t4", "nada", "nada"))) runComposeUiTest {
            val e0 = DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo)
            e0.type((1..30).joinToString("\n") { "Este párrafo $it es lo bastante largo como para ocupar varias líneas de la página, así que elegir la línea no es lo mismo que elegir el párrafo entero ni una palabra suelta" })
            val bytes = e0.document.save()
            val json = "{ \"modoTactil\": true, \"controles\": { \"tactil\": { \"dobleToque\": \"$double\", \"tripleToque\": \"$triple\" } } }"
            setContent { App(files, PickedFile("$name.docx") { bytes }, MemoryConfigStorage().also { it.files["interfaz.json"] = json }) }
            waitUntil(timeoutMillis = 10_000) { InstanceRegistry.allDocuments().any { it.name == "$name.docx" } }
            mainClock.advanceTimeBy(2000)
            waitForIdle()
            val e = InstanceRegistry.allDocuments().first { it.name == "$name.docx" }.editor
            val root = onRoot()
            val size = root.fetchSemanticsNode().size
            val at = Offset(size.width * 0.5f, size.height * 0.6f)
            root.performTouchInput { repeat(3) { down(at); advanceEventTime(40); up(); advanceEventTime(100) } }
            waitForIdle()
            if (triple == "nada") assertTrue(e.selection.isCollapsed, "$name: ${e.selection}")
            else {
                val text = e.selectedText()
                assertTrue(text.length in 40..150 && e.selection.start.paragraph == e.selection.end.paragraph, "$name: «$text»")
                onNodeWithText("Pegar", substring = true).assertDoesNotExist()
            }
        }
    }

    @Test
    fun pulsacionLargaYArrastre() = runComposeUiTest {
        val bytes = documento()
        val storage = MemoryConfigStorage().also { it.files["interfaz.json"] = "{ \"modoTactil\": true }" }
        setContent { App(files, PickedFile("tactil.docx") { bytes }, storage) }
        waitUntil(timeoutMillis = 10_000) { InstanceRegistry.allDocuments().any { it.name == "tactil.docx" } }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        val e = InstanceRegistry.allDocuments().first { it.name == "tactil.docx" }.editor
        val root = onRoot()
        val size = root.fetchSemanticsNode().size
        val at = Offset(size.width * 0.5f, size.height * 0.6f)
        root.performTouchInput {
            down(at)
            advanceEventTime(400)
            moveBy(Offset(0f, 1f))
        }
        waitForIdle()
        assertTrue(!e.selection.isCollapsed, "pulsación larga: ${e.selection}")
        val first = e.selection
        root.performTouchInput {
            moveBy(Offset(0f, 150f), 100)
            moveBy(Offset(0f, 150f), 100)
            up()
        }
        waitForIdle()
        assertTrue(e.selection.end.paragraph > first.end.paragraph, "arrastre: ${e.selection}")
    }
}
