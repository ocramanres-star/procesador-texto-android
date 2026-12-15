package com.procesadortexto.shared.ui

import com.procesadortexto.shared.FileAccess
import com.procesadortexto.shared.PickedFile
import com.procesadortexto.shared.SaveTarget
import com.procesadortexto.shared.config.MemoryConfigStorage
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.editing.DocPos
import com.procesadortexto.shared.editing.DocxEditor
import com.procesadortexto.shared.editing.Selection
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.math.LinearMath
import com.procesadortexto.shared.math.MathEquation
import com.procesadortexto.shared.math.MathLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ecuaciones escritas en el propio documento (RF-019, RF-020), como en Word: sin barra aparte,
 * con el cursor dentro de la ecuación construida.
 */
class EditorEcuacionesTest {
    private object SinArchivos : FileAccess {
        override fun pickFileToOpen(onPicked: (PickedFile?) -> Unit) = onPicked(null)
        override fun pickSaveTarget(suggestedName: String, onPicked: (SaveTarget?) -> Unit) = onPicked(null)
    }

    private fun estado(): AppState {
        val state = AppState(SinArchivos, MemoryConfigStorage(), CoroutineScope(Dispatchers.Unconfined))
        state.loadConfig()
        state.doc = OpenDocument("prueba.docx", null, DocxEditor(DocxDocument.open(BlankDocument.create()), PruebaFuentes.catalogo), null, emptyList())
        return state
    }

    private fun AppState.body() = editor!!.document.mainDocument!!.root.toXmlString()

    private fun AppState.write(text: String) {
        for (c in text) softKeyboard.commitText(c.toString())
    }

    @Test
    fun escribirConAtajosSeVeAlMomentoYAceptar() {
        val state = estado()
        val depth = state.editor!!.undoDepth
        state.openEquation()
        state.write("x^2")
        // Dentro del índice hasta pulsar → (o Tab).
        state.pressRight()
        state.write("+\\alpha ")
        assertEquals("x^〖2〗+α", state.equationText)
        // Se construye al momento en el documento, sin esperar.
        assertTrue("<m:sSup>" in state.body() && "α" in state.body(), state.body())
        state.softKeyboard.enter()
        assertNull(state.equationEdit)
        assertTrue("<m:oMathPara>" in state.body(), "en un párrafo vacío va en su propia línea")
        // Cada cambio hecho dentro queda como un paso de deshacer (RF-019).
        assertTrue(state.editor!!.undoDepth > depth + 1)
    }

    @Test
    fun cancelarDejaLaEcuacionComoEstaba() {
        val state = estado()
        state.openEquation("a/b")
        state.softKeyboard.enter()
        val before = state.body()
        assertTrue("<m:f>" in before, before)
        state.editor!!.select(state.editor!!.equationSelection(0, 0)!!)
        state.openEquation()
        assertEquals("〖a〗/〖b〗", state.equationText)
        state.write("+c")
        assertTrue(state.body() != before)
        state.cancelEquation()
        assertEquals(before, state.body())
    }

    @Test
    fun cursorDentroDeLaEcuacionConstruida() {
        val state = estado()
        state.openEquation()
        state.write("a/b")
        // Hay sitios para el cursor en el numerador (arriba) y el denominador (abajo).
        val (caret, _) = state.equationCaret()!!
        assertNotNull(caret)
        state.editor!!.let { assertTrue(it.pages.isNotEmpty()) }
        // Al final (detrás de la b, en el denominador), dentro del recuadro de la ecuación dibujada.
        val atEnd = caret!!
        val frame = state.editingEquationFrame()!!
        assertTrue(atEnd.x > frame.x && atEnd.x <= frame.x + frame.width + 0.5f, "$atEnd en $frame")
        assertTrue(atEnd.y >= frame.y - 1f && atEnd.y + atEnd.height <= frame.y + frame.height + 3f, "$atEnd en $frame")
        // Flecha izquierda: antes de la b (en el denominador); otra vez: detrás de la a (numerador).
        assertEquals("a/〖b〗", state.equationText)
        state.pressLeft()
        assertEquals(3, state.equationValue.selection.end)
        state.pressLeft()
        assertEquals(1, state.equationValue.selection.end)
        val (inNumerator, _) = state.equationCaret()!!
        assertTrue(inNumerator!!.y < atEnd.y, "el numerador está más arriba que el denominador")
        // Escribir ahí va al numerador.
        state.write("c")
        assertEquals("ac/〖b〗", state.equationText)
    }

    @Test
    fun huecoSeleccionadoAlEscribirUnaEstructura() {
        val state = estado()
        state.openEquation("⬚/⬚")
        // El primer hueco queda seleccionado y lo escrito va dentro.
        val sel = state.equationValue.selection
        assertEquals(1, sel.min)
        assertEquals(2, sel.max)
        state.write("x")
        assertEquals("〖x〗/〖⬚〗", state.equationText)
        // Derecha: pasa al hueco del denominador y lo selecciona.
        state.pressRight()
        assertEquals(5, state.equationValue.selection.min)
        assertEquals(6, state.equationValue.selection.max)
    }

    @Test
    fun conLasFlechasSeEntraYSeSaleDeLaEcuacion() {
        val state = estado()
        state.editor!!.type("ab")
        state.editor!!.select(Selection(DocPos(0, 1)))
        state.openEquation()
        state.write("x")
        state.softKeyboard.enter()
        // a [ecuación] b; el cursor está detrás de la ecuación.
        assertEquals(DocPos(0, 2), state.editor!!.selection.start)
        state.pressLeft()
        assertNotNull(state.equationEdit, "← junto a la ecuación entra en ella")
        assertEquals(1, state.equationValue.selection.end)
        state.pressLeft()
        assertEquals(0, state.equationValue.selection.end)
        state.pressLeft()
        assertNull(state.equationEdit, "al pasar del principio se sale al texto")
        assertEquals(DocPos(0, 1), state.editor!!.selection.start)
        state.pressRight()
        assertNotNull(state.equationEdit, "→ justo antes de la ecuación entra por el principio")
        assertEquals(0, state.equationValue.selection.end)
    }

    @Test
    fun dentroDeUnaRaizSeSigueHastaTabOFlechaDerecha() {
        val state = estado()
        state.openEquation()
        state.write("√x+1 ")
        // El espacio y el + se quedan dentro de la raíz.
        assertEquals("√〖x+1 〗", state.equationText)
        state.pressTab()
        state.write("+2")
        assertEquals("√〖x+1 〗+2", state.equationText)
        val row = LinearMath.parse(state.equationText)
        val rad = row.first() as com.procesadortexto.shared.math.MRad
        assertEquals(4, rad.base.size, rad.base.toString())
        // Con → también se sale (en el exponente).
        state.cancelEquation()
        state.openEquation()
        state.write("x^n+1")
        state.pressRight()
        state.write("=y")
        assertEquals("x^〖n+1〗=y", state.equationText)
    }

    @Test
    fun tabSaleDeLaEstructuraActualYNoVaALaSiguiente() {
        val state = estado()
        state.openEquation()
        // Fracción desde el panel: en el numerador, Tab sale de la fracción entera.
        state.openEquation("⬚/⬚")
        state.write("a")
        state.pressTab()
        state.write("+b")
        assertEquals("〖a〗/〖⬚〗+b", state.equationText)
        state.cancelEquation()
        // Función (seno): Tab sale del argumento.
        state.openEquation()
        state.openEquation("sin⁡⬚")
        state.write("x")
        state.pressTab()
        state.write("+1")
        assertEquals("sin⁡〖x〗+1", state.equationText)
        state.cancelEquation()
        // Índice dentro de una raíz: Tab sale primero del índice y luego de la raíz.
        state.openEquation()
        state.write("√x^2")
        state.pressTab()
        state.write("+1")
        state.pressTab()
        state.write("=y")
        assertEquals("√〖x^〖2〗+1〗=y", state.equationText)
        // Fuera de toda estructura, Tab no hace nada.
        val before = state.equationValue
        state.pressTab()
        assertEquals(before, state.equationValue)
    }

    /** Teclas como las del teclado físico de la tablet: cada carácter es una pulsación. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun AppState.keys(text: String) {
        for (c in text) onDocumentKey(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.Unknown, androidx.compose.ui.input.key.KeyEventType.KeyDown, codePoint = c.code))
    }

    @Test
    fun alEscribirElNombreDeUnaFuncionSeEntraEnSuArgumento() {
        // RF-019 (revisión de la 0.22.0): "sin" abre el campo y lo siguiente se escribe dentro.
        val state = estado()
        state.openEquation()
        state.keys("sin")
        assertEquals("sin⁡〖⬚〗", state.equationText)
        state.keys("x")
        assertEquals("sin⁡〖x〗", state.equationText)
        // Espacio, Tab o → salen del campo, que se conserva.
        state.keys(" +1")
        assertEquals("sin⁡〖x〗+1", state.equationText)
        for (salida in listOf("tab", "derecha")) {
            val s = estado()
            s.openEquation()
            s.keys("log2")
            if (salida == "tab") s.pressTab() else s.pressRight()
            s.keys("=y")
            assertEquals("log⁡〖2〗=y", s.equationText, salida)
        }
        // Una letra más que forma otra función la cambia (sin → sinh); "sen" y "ln" también valen.
        val h = estado()
        h.openEquation()
        h.keys("sinh t")
        assertEquals("sinh⁡〖t〗", h.equationText)
        val ln = estado()
        ln.openEquation()
        ln.keys("ln x")
        assertEquals("ln⁡〖x〗", ln.equationText)
        // lim, max, min… no se convierten solos (llevan límite debajo).
        val lim = estado()
        lim.openEquation()
        lim.keys("max")
        assertEquals("max", lim.equationText)
    }

    @Test
    fun argumentoDeFuncionConOperadorVaEntreParentesis() {
        val state = estado()
        state.openEquation()
        state.keys("sinx+1")
        assertEquals("sin⁡〖x+1〗", state.equationText)
        state.acceptEquation(state.equationText)
        val xml = state.body()
        // m:func con el argumento en m:d (paréntesis), como escribe Word sin(x+1).
        val func = xml.substringAfter("<m:func>").substringBefore("</m:func>")
        assertTrue("<m:d>" in func || "<m:d " in func, xml)
        // Sin operador, sin paréntesis.
        val simple = com.procesadortexto.shared.math.LinearMath.parse("sin⁡〖x〗")
        val f = simple.single() as com.procesadortexto.shared.math.MFunc
        assertTrue(f.base.none { it is com.procesadortexto.shared.math.MDelim }, f.toString())
        val with = com.procesadortexto.shared.math.LinearMath.parse("sin⁡〖x+1〗").single() as com.procesadortexto.shared.math.MFunc
        assertEquals("(", (with.base.single() as com.procesadortexto.shared.math.MDelim).beg)
    }

    @Test
    fun retrocesoConElArgumentoVacioQuitaElCampo() {
        val state = estado()
        state.openEquation()
        state.keys("a+cos")
        assertEquals("a+cos⁡〖⬚〗", state.equationText)
        state.pressBackspace()
        // El nombre queda como texto, con todas sus letras, y ya no se ve como función.
        assertEquals("a+cos\u200B", state.equationText)
        val row = com.procesadortexto.shared.math.LinearMath.parse(state.equationText)
        assertTrue(row.none { it is com.procesadortexto.shared.math.MFunc }, row.toString())
        assertTrue(row.any { it is com.procesadortexto.shared.math.MText && it.text == "cos" }, row.toString())
        // Lo siguiente se escribe detrás, sin volver a crear la función.
        state.keys("x")
        assertEquals("a+cos\u200Bx", state.equationText)
        state.pressBackspace()
        state.pressBackspace()
        assertEquals("a+co", state.equationText)
    }

    @Test
    fun tabConElTecladoSaleDeCadaEstructura() {
        // RF-019 (revisión de la 0.21.1): escrito tecla a tecla, Tab sale de la estructura en todas.
        val casos = mapOf(
            "sin x" to "sin⁡〖x〗+1", "cos(x)" to "cos⁡〖(x)〗+1", "x^2" to "x^〖2〗+1", "a/b" to "a/〖b〗+1",
            "√x" to "√〖x〗+1", "x_1" to "x_〖1〗+1", "log y" to "log⁡〖y〗+1",
        )
        for ((typed, expected) in casos) {
            val state = estado()
            state.openEquation()
            state.keys(typed)
            state.pressTab()
            state.keys("+1")
            assertEquals(expected, state.equationText, typed)
            assertTrue("<m:" in state.body())
        }
        // También si el sistema manda el Tab como texto (teclado en pantalla).
        val state = estado()
        state.openEquation()
        state.keys("x^2")
        state.softKeyboard.commitText("\t")
        state.keys("+1")
        assertEquals("x^〖2〗+1", state.equationText)
    }

    @Test
    fun tabAlVolverAEditarUnaEcuacionYaEscrita() {
        val state = estado()
        state.openEquation()
        state.keys("sin x")
        state.pressTab()
        state.keys("+y^2")
        state.pressTab()
        state.softKeyboard.enter()
        assertNull(state.equationEdit)
        // Se vuelve a entrar con la flecha: los huecos siguen agrupados y Tab sale de ellos.
        state.pressLeft()
        assertNotNull(state.equationEdit)
        assertEquals("sin⁡〖x〗+y^〖2〗", state.equationText)
        state.pressLeft()
        state.pressLeft()
        state.pressTab()
        state.keys("−1")
        assertEquals("sin⁡〖x〗+y^〖2〗−1", state.equationText)
        // Y en el argumento de la función.
        state.cancelEquation()
        state.editor!!.select(state.editor!!.equationSelection(0, 0)!!)
        state.openEquation(caretAtStart = true)
        val afterX = state.equationText.indexOf('x') + 1
        repeat(10) { if (state.equationValue.selection.start != afterX) state.pressRight() }
        assertEquals(afterX, state.equationValue.selection.start)
        state.pressTab()
        state.keys("z")
        assertEquals("sin⁡〖x〗z+y^〖2〗", state.equationText)
    }

    @Test
    fun deshacerFueraDeLaEcuacionVaPasoAPaso() {
        // RF-019: tras salir de la ecuación, Ctrl+Z deshace uno a uno los cambios hechos en ella.
        val state = estado()
        val depth = state.editor!!.undoDepth
        state.openEquation()
        state.keys("ab+c")
        state.softKeyboard.enter()
        assertNull(state.equationEdit)
        fun shown() = state.editor!!.equationAt(0, 0)?.let { LinearMath.write(it.equation.row) }
        assertEquals("ab+c", shown())
        state.run("deshacer")
        assertEquals("ab+", shown())
        state.run("deshacer")
        assertEquals("ab", shown())
        state.run("deshacer")
        assertEquals("a", shown())
        state.run("deshacer")
        assertNull(shown(), "el último paso quita la ecuación")
        assertEquals(depth, state.editor!!.undoDepth)
        state.run("rehacer")
        state.run("rehacer")
        assertEquals("ab", shown())
        // Volver a una ecuación sin cambiarla no añade pasos.
        state.editor!!.select(state.editor!!.equationSelection(0, 0)!!)
        val before = state.editor!!.undoDepth
        state.openEquation()
        state.softKeyboard.enter()
        assertEquals(before, state.editor!!.undoDepth)
    }

    @Test
    fun deshacerDentroDeLaEcuacionVaPasoAPaso() {
        val state = estado()
        state.openEquation()
        state.write("ab")
        state.run("deshacer")
        assertEquals("a", state.equationText)
        assertNotNull(state.equationEdit, "deshacer no quita la ecuación")
        state.run("rehacer")
        assertEquals("ab", state.equationText)
        state.run("deshacer")
        state.run("deshacer")
        assertEquals("", state.equationText)
        state.run("deshacer")
        assertNotNull(state.equationEdit, "sin más pasos, deshacer no hace nada")
    }

    @Test
    fun retrocesoEnUnaEcuacionVaciaLaQuitaYUnaVaciaAlSalirTambien() {
        val state = estado()
        state.editor!!.type("ab")
        state.openEquation()
        state.write("x")
        state.softKeyboard.enter()
        assertTrue("<m:oMath>" in state.body())
        // Volver a entrar, borrar la x y pulsar retroceso otra vez: la ecuación desaparece.
        state.pressLeft()
        assertNotNull(state.equationEdit)
        state.softKeyboard.deleteBefore(1)
        assertEquals("", state.equationText)
        state.softKeyboard.deleteBefore(1)
        assertNull(state.equationEdit)
        assertTrue("<m:oMath" !in state.body(), state.body())
        assertEquals(DocPos(0, 2), state.editor!!.selection.start)
        // Una ecuación que se deja vacía al salir con las flechas también desaparece.
        state.openEquation()
        state.write("y")
        state.softKeyboard.enter()
        state.pressLeft()
        state.softKeyboard.deleteBefore(1)
        state.pressRight()
        assertNull(state.equationEdit)
        assertTrue("<m:oMath" !in state.body(), state.body())
    }

    @Test
    fun raizConLetraMinusculaNoBajaElSigno() {
        // Revisión de la 0.24.0: en √x el signo queda en su sitio natural (baja lo mismo que el
        // carácter √ suelto), no desplazado hacia abajo hasta la barra; antes bajaba más de 0,5 em.
        val face = PruebaFuentes.catalogo.mathFace!!
        val x = MathLayout(face, 11f, 0).layout(MathEquation(LinearMath.parse("√x")))
        val b = MathLayout(face, 11f, 0).layout(MathEquation(LinearMath.parse("√b")))
        assertTrue(x.descent < 0.32f * 11f, "√x baja ${x.descent}")
        assertTrue(b.descent <= x.descent, "√b baja ${b.descent}")
    }

    @Test
    fun losEspaciosSeVenEnLaEcuacion() {
        val face = PruebaFuentes.catalogo.mathFace!!
        val with = MathLayout(face, 11f, 0).layout(MathEquation(LinearMath.parse("a b")))
        val without = MathLayout(face, 11f, 0).layout(MathEquation(LinearMath.parse("ab")))
        assertTrue(with.width > without.width + 1f, "el espacio ocupa sitio")
        // Ida y vuelta: el espacio se conserva y los separadores que añade el formato lineal no se ven.
        assertEquals("a b", LinearMath.write(LinearMath.parse("a b")))
        val frac = LinearMath.parse("a/b c")
        assertEquals(frac, LinearMath.parse(LinearMath.write(frac)))
        val two = LinearMath.parse("a/b\u200Bc/d")
        assertEquals(two, LinearMath.parse(LinearMath.write(two)))
        assertTrue(" " !in LinearMath.write(two))
    }

    @Test
    fun clicALaDerechaDeUnaEcuacionAlFinalDeLaLinea() {
        val state = estado()
        state.editor!!.type("ab")
        state.openEquation()
        state.write("x+1")
        state.softKeyboard.enter()
        val e = state.editor!!
        val box = e.pages[0].items.filterIsInstance<com.procesadortexto.shared.layout.EquationBox>().single()
        for (dx in listOf(3f, 40f)) assertEquals(DocPos(0, 3), state.caretMap!!.hit(0, box.x + box.width + dx, box.y + box.height / 2))
        // Una línea que sigue en la siguiente y acaba en la ecuación: la posición de detrás se queda en ella.
        val line = com.procesadortexto.shared.layout.CaretLine(0, 0, 3, false, 0f, 10f, 8f, 8f, 2f, intArrayOf(0, 2, 3), floatArrayOf(0f, 10f, 30f), endsWithObject = true)
        assertTrue(line.contains(3))
    }

    @Test
    fun lasPosicionesDelCursorSonLasDeLaEcuacionDibujada() {
        val face = PruebaFuentes.catalogo.mathFace!!
        for (text in listOf("x^2+y_i", "a/b+√(x+1)", "∑_(i=1)^n▒i", "(a+b)^2", "sin⁡x")) {
            val normal = MathLayout(face, 11f, 0).layout(MathEquation(LinearMath.parse(text)))
            val tracked = MathLayout(face, 11f, 0).layout(MathEquation(LinearMath.parseTracked(text)))
            assertEquals(normal.width, tracked.width, 0.01f, text)
            assertEquals(normal.ascent, tracked.ascent, 0.01f, text)
            assertTrue(tracked.stops.isNotEmpty(), text)
            // Las posiciones van de izquierda a derecha en la misma línea base.
            assertTrue(tracked.stops.all { it.offset in 0..text.length }, text)
        }
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun AppState.pressBackspace() {
        onDocumentKey(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.Backspace, androidx.compose.ui.input.key.KeyEventType.KeyDown))
    }

    private fun AppState.pressLeft() = arrow(false)
    private fun AppState.pressRight() = arrow(true)

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun AppState.pressTab() {
        onDocumentKey(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.Tab, androidx.compose.ui.input.key.KeyEventType.KeyDown))
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun AppState.arrow(right: Boolean) {
        val key = if (right) androidx.compose.ui.input.key.Key.DirectionRight else androidx.compose.ui.input.key.Key.DirectionLeft
        onDocumentKey(androidx.compose.ui.input.key.KeyEvent(key, androidx.compose.ui.input.key.KeyEventType.KeyDown))
    }
}
