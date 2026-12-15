package com.procesadortexto.shared.editing

import com.procesadortexto.shared.config.EquationSymbolsConfig
import com.procesadortexto.shared.docx.BlankDocument
import com.procesadortexto.shared.docx.DocxDePrueba
import com.procesadortexto.shared.docx.DocxDocument
import com.procesadortexto.shared.docx.RoundTripCheck
import com.procesadortexto.shared.docx.xml.XmlDocument
import com.procesadortexto.shared.layout.EquationBox
import com.procesadortexto.shared.layout.PruebaFuentes
import com.procesadortexto.shared.layout.TextItem
import com.procesadortexto.shared.math.LinearMath
import com.procesadortexto.shared.math.MAcc
import com.procesadortexto.shared.math.MDelim
import com.procesadortexto.shared.math.MFrac
import com.procesadortexto.shared.math.MFunc
import com.procesadortexto.shared.math.MLim
import com.procesadortexto.shared.math.MMatrix
import com.procesadortexto.shared.math.MNary
import com.procesadortexto.shared.math.MRad
import com.procesadortexto.shared.math.MScript
import com.procesadortexto.shared.math.MText
import com.procesadortexto.shared.math.MathEquation
import com.procesadortexto.shared.math.OmmlReader
import com.procesadortexto.shared.math.OmmlWriter
import com.procesadortexto.shared.model.EquationInline
import com.procesadortexto.shared.model.Paragraph
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ecuaciones: OMML, formato lineal, autocorrección, editor, dibujo y simbolos.json (RF-019 a RF-022, DOCX-014). */
class EcuacionesTest {
    private val m = "http://schemas.openxmlformats.org/officeDocument/2006/math"
    private val rpr = "<w:rPr><w:rFonts w:ascii=\"Cambria Math\" w:hAnsi=\"Cambria Math\"/></w:rPr>"
    private fun r(t: String) = "<m:r>$rpr<m:t>$t</m:t></m:r>"

    /** Como la escribe Word: x = (−b ± √(b²−4ac)) / 2a, en su propia línea. */
    private val formulaWord = "<m:oMathPara><m:oMath>" + r("x=") +
        "<m:f><m:num>" + r("−b±") + "<m:rad><m:radPr><m:degHide m:val=\"1\"/></m:radPr><m:deg/><m:e>" +
        "<m:sSup><m:e>" + r("b") + "</m:e><m:sup>" + r("2") + "</m:sup></m:sSup>" + r("−4ac") +
        "</m:e></m:rad></m:num><m:den>" + r("2a") + "</m:den></m:f></m:oMath></m:oMathPara>"

    private fun docWith(body: String) = DocxDePrueba.minimo(
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n" +
            "<w:document xmlns:w=\"${DocxDePrueba.W}\" xmlns:m=\"$m\"><w:body>$body</w:body></w:document>",
    )

    private fun editor(bytes: ByteArray) = DocxEditor(DocxDocument.open(bytes), PruebaFuentes.catalogo)
    private fun DocxEditor.body() = document.mainDocument!!.root.toXmlString()

    @Test
    fun leeLasEcuacionesDeWordComoArbol() {
        val e = editor(docWith("<w:p>$formulaWord</w:p><w:p><w:r><w:t>Fin</w:t></w:r></w:p>"))
        val p = e.model.blocks.first() as Paragraph
        val eq = (p.inlines.single() as EquationInline).equation
        assertTrue(eq.display)
        val frac = eq.row.last()
        assertIs<MFrac>(frac)
        val rad = frac.num.last()
        assertIs<MRad>(rad)
        assertNull(rad.degree)
        assertIs<MScript>(rad.base.first())
        assertEquals(1, e.source(0).length, "una ecuación ocupa una sola posición")
        assertTrue(e.model.notices.none { "ecuaci" in it }, "ya no se avisa de que las ecuaciones son texto plano")
    }

    @Test
    fun formatoLinealComoWord() {
        val sq = LinearMath.parse("x^2+y^2=r^2")
        assertEquals(5, sq.size)
        assertEquals(MScript(listOf(MText("x")), null, listOf(MText("2"))), sq[0])
        assertEquals(MText("+"), sq[1])
        val frac = LinearMath.parse("(a+b)/2").single()
        assertEquals(MFrac(listOf(MText("a"), MText("+"), MText("b")), listOf(MText("2"))), frac)
        // "2ab/c": el numerador es todo lo que va desde el último operador.
        assertEquals(MFrac(listOf(MText("2"), MText("ab")), listOf(MText("c"))), LinearMath.parse("2ab/c").single())
        val sum = LinearMath.parse("∑_(i=1)^n▒i").single()
        assertIs<MNary>(sum)
        assertEquals("undOvr", sum.limLoc)
        assertEquals(listOf(MText("n")), sum.sup)
        assertIs<MNary>(LinearMath.parse("∫_0^1▒x dx").first()).also { assertEquals("subSup", it.limLoc) }
        val mat = LinearMath.parse("(■(a&b@c&d))").single()
        assertIs<MDelim>(mat)
        assertEquals(2, (mat.items.single().single() as MMatrix).rows.size)
        val sin = LinearMath.parse("sin⁡x").single()
        assertIs<MFunc>(sin)
        assertEquals(MText("sin", upright = true), sin.name.single())
        val lim = LinearMath.parse("lim┬(n→∞) a_n").single()
        assertIs<MFunc>(lim)
        assertIs<MLim>(lim.name.single())
        assertIs<MAcc>(LinearMath.parse("x̂").single())
        assertEquals(MRad(listOf(MText("3")), listOf(MText("8"))), LinearMath.parse("∛8").single())
        assertEquals(MRad(listOf(MText("n")), listOf(MText("x"))), LinearMath.parse("√(n&x)").single())
        // "ab^2": el índice solo para la b, como Word.
        assertEquals(listOf(MText("a"), MScript(listOf(MText("b")), null, listOf(MText("2")))), LinearMath.parse("ab^2"))
        assertEquals(listOf(MText("−"), MText("x")), LinearMath.parse("-x"))
    }

    @Test
    fun formatoLinealDeIdaYVuelta() {
        val casos = listOf(
            "x^2+y^2=r^2", "(a+b)/2", "x=(−b±√(b^2−4ac))/2a", "∑_(i=1)^n▒i=n(n+1)/2", "∫_0^∞▒e^(−x^2) dx",
            "(■(a&b@c&d))", "lim┬(n→∞)⁡(1+1/n)^n=e", "x̂+v⃗", "√(n&x)", "|x|", "sin⁡θ+cos^2⁡θ", "a_(ij)", "f(x)=\"si \"x>0",
            "{█(x+y=1@x−y=0)┤", "‾(AB)", "⏟(a+b)", "x_i^2", "e^x/2",
        )
        for (c in casos) {
            val tree = LinearMath.parse(c)
            val again = LinearMath.parse(LinearMath.write(tree))
            assertEquals(tree, again, "\"$c\" → \"${LinearMath.write(tree)}\"")
            // Con los huecos agrupados (al volver a editarla, RF-019) se lee igual.
            val grouped = LinearMath.write(tree, grouped = true)
            assertEquals(tree, LinearMath.parse(grouped), "\"$c\" → \"$grouped\"")
        }
    }

    @Test
    fun ommlDeIdaYVueltaConLosElementosDeWord() {
        val casos = listOf("x=(−b±√(b^2−4ac))/2a", "∑_(i=1)^n▒i", "∫_0^1▒x dx", "(■(a&b@c&d))", "lim┬(n→∞)⁡a_n", "x̂", "√(3&8)", "[a│b]", "‾(x)")
        for (c in casos) {
            val eq = MathEquation(LinearMath.parse(c))
            val xml = OmmlWriter().equation(eq).toXmlString()
            val back = OmmlReader.equation(XmlDocument.parse("<w:p xmlns:w=\"${DocxDePrueba.W}\" xmlns:m=\"$m\">$xml</w:p>").root.childElements.single())
            assertEquals(eq.row, back.row, "$c\n$xml")
        }
        val xml = OmmlWriter().equation(MathEquation(LinearMath.parse("∑_(i=1)^n▒i"))).toXmlString()
        assertTrue("<m:naryPr><m:chr m:val=\"∑\"/><m:limLoc m:val=\"undOvr\"/>" in xml, xml)
        assertTrue("<w:rFonts w:ascii=\"Cambria Math\" w:hAnsi=\"Cambria Math\"/>" in xml, xml)
    }

    @Test
    fun atajosConEspacioComoLaAutocorreccionDeWord() {
        val atajos = EquationSymbolsConfig.DEFAULT.shortcuts
        assertEquals("α", atajos["\\alpha"])
        val a = LinearMath.autocorrect("x+\\alpha ", 9, atajos)!!
        assertEquals("x+α", a.text)
        assertEquals(3, a.start)
        val f = LinearMath.autocorrect("\\frac ", 6, atajos)!!
        assertEquals("(⬚)/(⬚)", f.text)
        assertEquals(1 to 2, f.start to f.end, "queda seleccionado el primer hueco")
        assertNull(LinearMath.autocorrect("\\nada ", 6, atajos))
        assertEquals(5, LinearMath.nextPlaceholder(f.text, 2))
        // Un atajo sin espacio al final también vale al aceptar la ecuación.
        assertEquals(listOf(MText("x"), MText("≤"), MText("π")), LinearMath.parse("x\\le\\pi", atajos))
    }

    @Test
    fun insertarEditarYBorrarUnaEcuacion() {
        val e = editor(BlankDocument.create())
        e.type("Antes ")
        assertTrue(e.insertEquation(LinearMath.parse("x^2")))
        var xml = e.body()
        assertTrue("<m:oMath><m:sSup>" in xml && "<m:oMathPara>" !in xml, xml)
        assertTrue("xmlns:m=\"$m\"" in xml)
        val ref = assertNotNull(e.selectedEquation())
        assertEquals(6, ref.offset)
        assertTrue(e.replaceEquation(ref, LinearMath.parse("a/b")))
        xml = e.body()
        assertTrue("<m:f>" in xml && "<m:sSup>" !in xml, xml)
        assertTrue(e.undo())
        assertTrue("<m:sSup>" in e.body())
        // Retroceso detrás de la ecuación la borra entera.
        e.select(Selection(DocPos(0, 7)))
        assertTrue(e.backspace())
        assertTrue("oMath" !in e.body())
        assertEquals("Antes ", e.source(0).text)
    }

    @Test
    fun enUnParrafoVacioVaEnSuPropiaLineaYSeGuardaSinPerderNada() {
        val e = editor(BlankDocument.create())
        assertTrue(e.insertEquation(LinearMath.parse("∑_(i=1)^n▒i")))
        assertTrue("<m:oMathPara><m:oMath><m:nary>" in e.body(), e.body())
        val saved = e.document.save()
        val again = editor(saved)
        val eq = ((again.model.blocks.first() as Paragraph).inlines.single() as EquationInline).equation
        assertTrue(eq.display)
        assertIs<MNary>(eq.row.single())
        // Una ecuación de Word que no se toca se guarda igual (DOCX-001).
        val word = docWith("<w:p>$formulaWord</w:p>")
        val untouched = editor(word)
        untouched.type("")
        assertTrue(RoundTripCheck.compare(word, untouched.document.save()).isLossless)
    }

    @Test
    fun seDibujaConStixCentradaYSeSeleccionaConUnClic() {
        val e = editor(docWith("<w:p>$formulaWord</w:p><w:p><w:r><w:t>Texto</w:t></w:r></w:p>"))
        val page = e.pages.first()
        val box = page.items.filterIsInstance<EquationBox>().single()
        val texts = page.items.filterIsInstance<TextItem>().filter { it.face.key == "stix_two_math_regular" }
        assertTrue(texts.isNotEmpty())
        // 𝑥 en cursiva matemática, como Cambria Math en Word.
        assertTrue(texts.any { "𝑥" in it.text }, texts.joinToString { it.text })
        val section = e.model.finalSection
        val middle = section.marginLeft + (section.pageWidth - section.marginLeft - section.marginRight) / 2
        assertEquals(middle, box.x + box.width / 2, 1f, "presentación: centrada en la línea")
        assertTrue(box.height > 20f, "la fracción ocupa más que una línea de texto")
        val sel = assertNotNull(e.equationSelection(box.paragraph, box.offset))
        e.select(sel)
        assertNotNull(e.selectedEquation())
    }

    @Test
    fun simbolosJsonDaPanelAtajosYReferencia() {
        val config = EquationSymbolsConfig.DEFAULT
        assertTrue(config.groups.size >= 5)
        val font = PruebaFuentes.catalogo.mathFace!!.font
        // Todo lo que el panel enseña se puede dibujar con la fuente de ecuaciones (lo que se ve es lo que se imprime).
        for (g in config.groups) for (s in g.symbols) {
            if (LinearMath.PLACEHOLDER in s.text) continue
            for (c in s.text) if (!c.isSurrogate()) assertTrue(font.hasGlyph(c.code), "${s.name}: ${s.text} (U+${c.code.toString(16)})")
        }
        val atajos = config.groups.flatMap { g -> g.symbols.map { it.shortcut } }.filter { it.isNotEmpty() }
        assertEquals(atajos.size, atajos.toSet().size, "atajos repetidos")
        val reference = editor(EquationReference.create(config))
        val xml = reference.body()
        assertEquals(config.groups.size, Regex("<w:tbl>").findAll(xml).count())
        assertEquals(config.groups.sumOf { it.symbols.size }, Regex("<m:oMath>").findAll(xml).count())
        assertTrue("\\alpha" in xml)
    }
}
