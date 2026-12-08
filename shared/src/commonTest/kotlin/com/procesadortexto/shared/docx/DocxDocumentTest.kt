package com.procesadortexto.shared.docx

import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.docx.xml.XmlText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Abrir y guardar .docx (RF-002, RF-003, DOCX-001, DOCX-010, DOCX-017). */
class DocxDocumentTest {
    @Test
    fun abrirYGuardarSinCambiosNoPierdeNada() {
        val original = DocxDePrueba.minimo(extra = listOf("word/desconocido.bin" to byteArrayOf(1, 2, 3)))
        val doc = DocxDocument.open(original)
        assertTrue(doc.inventory.mainDocumentParsed)
        assertEquals(1, doc.inventory.paragraphCount)
        val guardado = doc.save()
        assertTrue(RoundTripCheck.compare(original, guardado).isLossless)
    }

    @Test
    fun loQueSeEditaSeGuarda() {
        val doc = DocxDocument.open(DocxDePrueba.minimo())
        val t = assertNotNull(doc.mainDocument).root.descendantsAndSelf().first { it.localName == "t" }
        (t.children.single() as XmlText).text = "Adiós & hasta luego"
        val guardado = doc.save()
        val informe = RoundTripCheck.compare(DocxDePrueba.minimo(), guardado)
        assertEquals(listOf("La parte word/document.xml ha cambiado"), informe.differences)
        val reabierto = DocxDocument.open(guardado)
        val t2 = assertNotNull(reabierto.mainDocument).root.descendantsAndSelf().first { it.localName == "t" }
        assertEquals("Adiós & hasta luego", (t2.children.single() as XmlText).text)
    }

    @Test
    fun cuentaRevisiones() {
        val doc = DocxDocument.open(
            DocxDePrueba.minimo(
                documento = "<w:document xmlns:w=\"${DocxDePrueba.W}\"><w:body><w:p>" +
                    "<w:ins w:id=\"1\" w:author=\"A\"><w:r><w:t>a</w:t></w:r></w:ins>" +
                    "<w:del w:id=\"2\" w:author=\"A\"><w:r><w:delText>b</w:delText></w:r></w:del>" +
                    "<x:ins xmlns:x=\"urn:otro\"/></w:p></w:body></w:document>",
            ),
        )
        assertEquals(2, doc.inventory.revisionCount)
        assertTrue(doc.inventory.warnings.any { "DOCX-010" in it })
    }

    @Test
    fun documentoPrincipalNoInterpretableSeConserva() {
        // XML mal formado: no se interpreta, pero el archivo se abre y se guarda intacto.
        val original = DocxDePrueba.minimo(documento = "<w:document xmlns:w=\"${DocxDePrueba.W}\"><w:body>")
        val doc = DocxDocument.open(original)
        assertFalse(doc.inventory.mainDocumentParsed)
        assertTrue(doc.inventory.warnings.isNotEmpty())
        assertTrue(RoundTripCheck.compare(original, doc.save()).isLossless)
    }

    @Test
    fun errores() {
        assertFailsWith<DocxException> { DocxDocument.open("no es un zip".encodeToByteArray()) }
        val cfb = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(), 0, 0)
        val e = assertFailsWith<DocxException> { DocxDocument.open(cfb) }
        assertTrue("contraseña" in e.message!!)
        assertFailsWith<DocxException> {
            DocxDocument.open(DocxDePrueba.minimo(tipoPrincipal = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"))
        }
    }

    @Test
    fun recorridoDeElementos() {
        val doc = DocxDocument.open(DocxDePrueba.minimo())
        val nombres = assertNotNull(doc.mainDocument).root.descendantsAndSelf().map(XmlElement::localName).toList()
        assertEquals(listOf("document", "body", "p", "r", "t"), nombres)
    }
}
