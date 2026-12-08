package com.procesadortexto.shared.docx

import com.procesadortexto.shared.docx.zip.ZipArchive
import com.procesadortexto.shared.docx.zip.ZipEntry
import com.procesadortexto.shared.docx.zip.ZipWriter

/** Construye .docx mínimos en memoria para las pruebas del código común. */
object DocxDePrueba {
    const val TIPO_DOCUMENTO = "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"
    const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"

    fun minimo(
        documento: String = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n" +
            "<w:document xmlns:w=\"$W\"><w:body><w:p><w:r><w:t>Hola</w:t></w:r></w:p></w:body></w:document>",
        tipoPrincipal: String = TIPO_DOCUMENTO,
        extra: List<Pair<String, ByteArray>> = emptyList(),
    ): ByteArray = ZipWriter.write(
        ZipArchive(
            listOf(
                ZipEntry.create(
                    "[Content_Types].xml",
                    ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                        "<Override PartName=\"/word/document.xml\" ContentType=\"$tipoPrincipal\"/></Types>").encodeToByteArray(),
                ),
                ZipEntry.create(
                    "_rels/.rels",
                    ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
                        "</Relationships>").encodeToByteArray(),
                ),
                ZipEntry.create("word/document.xml", documento.encodeToByteArray()),
            ) + extra.map { (nombre, datos) -> ZipEntry.create(nombre, datos) },
        ),
    )
}
