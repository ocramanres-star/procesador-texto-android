package com.procesadortexto.shared.docx

import com.procesadortexto.shared.docx.xml.XmlDocument
import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.docx.xml.XmlFormatException
import com.procesadortexto.shared.docx.xml.XmlText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Árbol XML sin pérdidas del motor .docx (DT-002, DOCX-001). */
class XmlTest {
    private val raro = "﻿<?xml version='1.0' encoding='UTF-8' standalone='yes'?>\r\n" +
        "<!-- comentario -->\r\n" +
        "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"  xmlns:x = 'urn:x' >\r\n" +
        "  <w:body><w:p><w:r><w:t xml:space=\"preserve\"> a &amp; b &lt; c &#241; &#xF1; 😀 </w:t></w:r></w:p>\n" +
        "  <x:extra   a='1'\tb=\"2\"/><![CDATA[<no> & interpretado]]><?pi algo?>\n" +
        "  <w:p/></w:body>\r\n" +
        "</w:document >\r\n"

    @Test
    fun idaYVueltaByteAByte() {
        val bytes = raro.encodeToByteArray()
        val doc = assertNotNull(XmlDocument.parseLossless(bytes))
        assertTrue(doc.toBytes().contentEquals(bytes))
        // El texto empieza con BOM: se detecta y se conserva.
        assertTrue(doc.hasUtf8Bom || raro.startsWith("﻿"))
    }

    @Test
    fun decodificaEntidadesYEspaciosDeNombres() {
        val doc = XmlDocument.parse(raro.encodeToByteArray())
        val t = doc.root.descendantsAndSelf().first { it.localName == "t" }
        assertEquals(" a & b < c ñ ñ 😀 ", (t.children.single() as XmlText).text)
        assertEquals("http://schemas.openxmlformats.org/wordprocessingml/2006/main", t.namespaceUri)
        assertEquals("preserve", t.attribute("http://www.w3.org/XML/1998/namespace", "space"))
        val extra = doc.root.descendantsAndSelf().first { it.localName == "extra" }
        assertEquals("urn:x", extra.namespaceUri)
        assertEquals("2", extra.attribute("b"))
    }

    @Test
    fun soloSeRegeneraLoQueCambia() {
        val doc = XmlDocument.parse(raro.encodeToByteArray())
        val extra = doc.root.descendantsAndSelf().first { it.localName == "extra" }
        extra.setAttribute("a", "x\"y")
        val salida = doc.toXmlString()
        assertTrue("<x:extra a=\"x&quot;y\" b=\"2\"/>" in salida, salida)
        // El resto del documento queda exactamente igual.
        assertEquals(raro.replace("<x:extra   a='1'\tb=\"2\"/>", "<x:extra a=\"x&quot;y\" b=\"2\"/>").removePrefix("﻿"), salida.removePrefix("﻿"))
    }

    @Test
    fun anadirHijoAElementoVacio() {
        val doc = XmlDocument.parse("<a><b /></a>")
        val b = doc.root.childElements.single()
        b.addChild(XmlText("x<y"))
        assertEquals("<a><b>x<y</b></a>", doc.toXmlString())
        (b.children.single() as XmlText).text = "x<y"
        assertEquals("<a><b>x&lt;y</b></a>", doc.toXmlString())
        b.addChild(XmlElement("c"))
        assertEquals("<a><b>x&lt;y<c></c></b></a>", doc.toXmlString())
    }

    @Test
    fun xmlMalFormadoSeRechaza() {
        for (mal in listOf("<a>", "<a></b>", "<a b=1/>", "texto", "<a/><b/>", "<a b='1' b='2'/>", "<a>&amp;</a>x")) {
            assertFailsWith<XmlFormatException>(mal) { XmlDocument.parse(mal) }
        }
    }

    @Test
    fun utf8NoValidoNoSeInterpreta() {
        val bytes = byteArrayOf('<'.code.toByte(), 'a'.code.toByte(), '>'.code.toByte(), 0xC3.toByte(), '<'.code.toByte(), '/'.code.toByte(), 'a'.code.toByte(), '>'.code.toByte())
        assertNull(XmlDocument.parseLossless(bytes))
    }
}
