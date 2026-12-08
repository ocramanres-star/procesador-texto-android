package com.procesadortexto.shared.docx

import com.procesadortexto.shared.docx.opc.OpcPackage
import kotlin.test.Test
import kotlin.test.assertEquals

/** Partes y relaciones del paquete OPC (DT-002). */
class OpcPackageTest {
    @Test
    fun nombreDeLasRelaciones() {
        assertEquals("/_rels/.rels", OpcPackage.relationshipsPartName("/"))
        assertEquals("/word/_rels/document.xml.rels", OpcPackage.relationshipsPartName("/word/document.xml"))
    }

    @Test
    fun destinosRelativos() {
        assertEquals("/word/document.xml", OpcPackage.resolveTarget("/", "word/document.xml"))
        assertEquals("/word/styles.xml", OpcPackage.resolveTarget("/word/document.xml", "styles.xml"))
        assertEquals("/customXml/item1.xml", OpcPackage.resolveTarget("/word/document.xml", "../customXml/item1.xml"))
        assertEquals("/word/media/a.png", OpcPackage.resolveTarget("/word/document.xml", "/word/media/a.png"))
        assertEquals("/word/media/a.png", OpcPackage.resolveTarget("/word/document.xml", "./media/a.png"))
    }

    @Test
    fun tiposYRelaciones() {
        val pkg = OpcPackage.read(DocxDePrueba.minimo())
        assertEquals(DocxDePrueba.TIPO_DOCUMENTO, pkg.contentTypeOf("/word/document.xml"))
        assertEquals("application/xml", pkg.contentTypeOf("/word/OTRO.XML"))
        val rel = pkg.relationships("/").single()
        assertEquals("/word/document.xml", rel.targetPartName)
    }
}
