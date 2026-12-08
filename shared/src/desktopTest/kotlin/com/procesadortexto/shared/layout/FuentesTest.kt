package com.procesadortexto.shared.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Medidas de las fuentes incluidas (DT-004): deben coincidir con las de Word. */
class FuentesTest {
    private val catalogo = PruebaFuentes.catalogo

    @Test
    fun calibriSeDibujaConCarlitoYConElAltoDeLineaDeWord() {
        val cara = catalogo.resolve("Calibri", bold = false, italic = false)
        assertEquals("carlito_regular", cara.key)
        // Word: Calibri 11 pt con interlineado sencillo = 13,43 pt.
        assertEquals(13.43f, cara.lineHeightPt(11f), 0.01f)
    }

    @Test
    fun timesNewRomanSeDibujaConLiberationSerifYMide13coma8() {
        val cara = catalogo.resolve("Times New Roman", bold = false, italic = false)
        assertEquals("liberation_serif_regular", cara.key)
        // Word: Times New Roman 12 pt sencillo = 13,8 pt (incluye el "external leading" de GDI).
        assertEquals(13.80f, cara.lineHeightPt(12f), 0.01f)
    }

    @Test
    fun negritaYCursivaUsanSuPropioArchivo() {
        assertEquals("liberation_sans_bold_italic", catalogo.resolve("Arial", bold = true, italic = true).key)
        assertEquals("caladea_bold", catalogo.resolve("Cambria", bold = true, italic = false).key)
        assertEquals("carlito_italic", catalogo.resolve("Calibri Light", bold = false, italic = true).key)
    }

    @Test
    fun cambriaUsaLasMedidasVerticalesDeCambria() {
        // [SUP-F7] Cambria: 1,172 em de alto de línea, aunque Caladea tenga 1,30 em.
        assertEquals(11f * (1946f + 455f) / 2048f, catalogo.resolve("Cambria", false, false).lineHeightPt(11f), 0.01f)
    }

    @Test
    fun losAnchosSonLosDeLaFuenteOriginal() {
        val carlito = catalogo.resolve("Calibri", false, false).font
        // En Calibri, la "a" mide 981 unidades de 2048 y el espacio 463.
        assertEquals(2048, carlito.unitsPerEm)
        assertEquals(981, carlito.advance('a'.code))
        assertEquals(463, carlito.advance(' '.code))
        assertTrue(carlito.hasGlyph('ñ'.code))
    }

    @Test
    fun fuenteDesconocidaUsaLaClaseGenerica() {
        assertEquals("liberation_serif_regular", catalogo.resolve("Fuente Rara", false, false, com.procesadortexto.shared.fonts.FontGenericFamily.SERIF).key)
        assertEquals("carlito_regular", catalogo.resolve("Fuente Rara", false, false).key)
    }
}
