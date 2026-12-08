package com.procesadortexto.shared.layout

import com.procesadortexto.shared.model.Alignment
import com.procesadortexto.shared.model.DocumentModel
import com.procesadortexto.shared.model.Inline
import com.procesadortexto.shared.model.LineRule
import com.procesadortexto.shared.model.PageBreak
import com.procesadortexto.shared.model.Paragraph
import com.procesadortexto.shared.model.ParagraphProps
import com.procesadortexto.shared.model.RunProps
import com.procesadortexto.shared.model.SectionSetup
import com.procesadortexto.shared.model.SectionStart
import com.procesadortexto.shared.model.TabChar
import com.procesadortexto.shared.model.TabKind
import com.procesadortexto.shared.model.TabLeader
import com.procesadortexto.shared.model.TabStop
import com.procesadortexto.shared.model.TextRun
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Reglas de maquetación de Word en documentos construidos a mano (DT-003, RF-008, RF-014, RF-029). */
class MaquetacionTest {
    private val motor = LayoutEngine(PruebaFuentes.catalogo)
    private val calibri = RunProps(fontName = "Calibri", sizePt = 11f)
    private val sencillo = ParagraphProps(lineRule = LineRule.AUTO, lineValue = 1f, widowControl = false)
    private val carta = SectionSetup() // 612 × 792 pt, márgenes de 72 pt

    private fun p(text: String, props: ParagraphProps = sencillo, vararg extra: Inline) =
        Paragraph(props, listOf<Inline>(TextRun(text, calibri)) + extra, calibri)

    private fun maquetar(vararg bloques: Paragraph, seccion: SectionSetup = carta) =
        motor.layout(DocumentModel(bloques.toList(), seccion))

    private fun lineas(pagina: PageLayout) = pagina.items.filterIsInstance<TextItem>().groupBy { it.baseline }.toSortedMap()

    @Test
    fun primeraLineaEnElMargenSuperior() {
        val paginas = maquetar(p("Hola mundo"))
        assertEquals(1, paginas.size)
        val primera = paginas[0].items.filterIsInstance<TextItem>().first()
        assertEquals(72f, primera.x, 0.01f)
        // Línea base = margen + ascendente de Calibri (1950/2048 × 11).
        assertEquals(72f + 1950f / 2048f * 11f, primera.baseline, 0.01f)
    }

    @Test
    fun lasLineasNoPasanDelMargenDerecho() {
        val texto = (1..200).joinToString(" ") { "palabra$it" }
        val pagina = maquetar(p(texto)).first()
        val lineas = lineas(pagina)
        assertTrue(lineas.size > 10)
        for (items in lineas.values) {
            val fin = items.maxOf { it.x + it.width }
            assertTrue(fin <= 612f - 72f + 0.01f, "la línea acaba en $fin")
        }
    }

    @Test
    fun paginaLlenaConInterlineadoSencillo() {
        // 648 pt útiles / 13,43 pt por línea = 48 líneas por página.
        val parrafos = Array(100) { p("Línea ${it + 1}") }
        val paginas = maquetar(*parrafos)
        assertEquals(48, lineas(paginas[0]).size)
        assertEquals(3, paginas.size)
        assertEquals("Línea", lineas(paginas[1]).values.first().first().text)
        assertEquals("49", lineas(paginas[1]).values.first()[1].text)
    }

    @Test
    fun saltoDePaginaManual() {
        val paginas = maquetar(p("Antes", sencillo, PageBreak(calibri)), p("Después"))
        assertEquals(2, paginas.size)
        assertEquals("Después", paginas[1].items.filterIsInstance<TextItem>().first().text)
        // Tras un salto al final del párrafo no queda una línea vacía arriba de la página siguiente.
        assertEquals(72f + 1950f / 2048f * 11f, paginas[1].items.filterIsInstance<TextItem>().first().baseline, 0.01f)
    }

    @Test
    fun espaciadoEntreParrafosEsElMayor() {
        val a = p("Uno", sencillo.copy(spaceAfter = 10f))
        val b = p("Dos", sencillo.copy(spaceBefore = 24f))
        val ls = lineas(maquetar(a, b)[0]).keys.toList()
        assertEquals(13.43f + 24f, ls[1] - ls[0], 0.02f)
    }

    @Test
    fun centradoYDerecha() {
        val centro = maquetar(p("Centro", sencillo.copy(alignment = Alignment.CENTER)))[0].items.filterIsInstance<TextItem>().first()
        assertEquals(306f, centro.x + centro.width / 2, 0.01f)
        val derecha = maquetar(p("Derecha", sencillo.copy(alignment = Alignment.RIGHT)))[0].items.filterIsInstance<TextItem>().first()
        assertEquals(540f, derecha.x + derecha.width, 0.01f)
    }

    @Test
    fun justificadoLlegaAlMargenSalvoLaUltimaLinea() {
        val texto = (1..60).joinToString(" ") { "texto$it" }
        val ls = lineas(maquetar(p(texto, sencillo.copy(alignment = Alignment.JUSTIFY)))[0]).values.toList()
        for (l in ls.dropLast(1)) assertEquals(540f, l.maxOf { it.x + it.width }, 0.05f)
        assertTrue(ls.last().maxOf { it.x + it.width } < 530f)
    }

    @Test
    fun tabulacionesPorOmisionCadaMediaPulgada() {
        val pagina = maquetar(p("A", sencillo, TabChar(calibri), TextRun("B", calibri)))[0]
        val b = pagina.items.filterIsInstance<TextItem>().first { it.text == "B" }
        assertEquals(72f + 36f, b.x, 0.01f)
    }

    @Test
    fun tabulacionDerechaConRellenoDePuntos() {
        val props = sencillo.copy(tabs = listOf(TabStop(468f, TabKind.RIGHT, TabLeader.DOT)))
        val pagina = maquetar(p("Capítulo", props, TabChar(calibri), TextRun("12", calibri)))[0]
        val textos = pagina.items.filterIsInstance<TextItem>()
        val numero = textos.first { it.text == "12" }
        assertEquals(72f + 468f, numero.x + numero.width, 0.01f)
        assertTrue(textos.any { it.text.startsWith("....") })
    }

    @Test
    fun controlDeViudasYHuerfanas() {
        // 47 líneas de relleno dejan sitio para 1 línea: un párrafo de 3 líneas pasa entero a la página siguiente.
        val relleno = Array(47) { p("Relleno $it") }
        val largo = (1..45).joinToString(" ") { "palabra$it" }
        val conControl = maquetar(*relleno, p(largo, sencillo.copy(widowControl = true)))
        assertEquals(47, lineas(conControl[0]).size)
        val sinControl = maquetar(*relleno, p(largo, sencillo.copy(widowControl = false)))
        assertEquals(48, lineas(sinControl[0]).size)
    }

    @Test
    fun conservarConElSiguiente() {
        val relleno = Array(47) { p("Relleno $it") }
        val titulo = p("Título", sencillo.copy(keepNext = true))
        val paginas = maquetar(*relleno, titulo, p("Texto"))
        assertEquals("Título", paginas[1].items.filterIsInstance<TextItem>().first().text)
    }

    @Test
    fun seccionApaisadaEnPaginaNueva() {
        val apaisada = SectionSetup(pageWidth = 792f, pageHeight = 612f, start = SectionStart.NEXT_PAGE)
        val primera = Paragraph(sencillo, listOf(TextRun("Vertical", calibri)), calibri, sectionEnd = carta)
        val paginas = motor.layout(DocumentModel(listOf(primera, p("Horizontal")), apaisada))
        assertEquals(2, paginas.size)
        assertEquals(612f, paginas[0].width)
        assertEquals(792f, paginas[1].width)
    }

    @Test
    fun palabraMasLargaQueLaLineaSeCorta() {
        val pagina = maquetar(p("x".repeat(400)))[0]
        assertTrue(lineas(pagina).size >= 2)
        for (items in lineas(pagina).values) assertTrue(items.maxOf { it.x + it.width } <= 540.01f)
    }
}
