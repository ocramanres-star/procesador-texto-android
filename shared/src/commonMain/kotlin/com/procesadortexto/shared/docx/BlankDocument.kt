package com.procesadortexto.shared.docx

import com.procesadortexto.shared.config.StylesConfig
import com.procesadortexto.shared.docx.zip.ZipArchive
import com.procesadortexto.shared.editing.StyleDefinitions
import com.procesadortexto.shared.docx.zip.ZipEntry
import com.procesadortexto.shared.docx.zip.ZipWriter

/**
 * Documento nuevo en blanco (RF-001): un .docx mínimo y válido como el que crea Word en
 * español: A4, márgenes de 2,5 cm arriba y abajo y 3 cm a los lados, y los estilos de
 * estilos.json ("Estilos iniciales": Normal en Calibri 11, interlineado 1,15, 0 pt antes y 8 pt después).
 */
object BlankDocument {
    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n"

    private val CONTENT_TYPES = HEADER +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
        "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>" +
        "<Override PartName=\"/word/settings.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml\"/>" +
        "</Types>"

    private val ROOT_RELS = HEADER +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
        "</Relationships>"

    private val DOCUMENT_RELS = HEADER +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/settings\" Target=\"settings.xml\"/>" +
        "</Relationships>"

    private fun document(body: String) = HEADER +
        "<w:document xmlns:w=\"$W\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"" +
        " xmlns:m=\"http://schemas.openxmlformats.org/officeDocument/2006/math\">" +
        "<w:body>$body" +
        "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
        "<w:pgMar w:top=\"1417\" w:right=\"1701\" w:bottom=\"1417\" w:left=\"1701\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>" +
        "<w:cols w:space=\"708\"/><w:docGrid w:linePitch=\"360\"/></w:sectPr>" +
        "</w:body></w:document>"

    private val SETTINGS = HEADER +
        "<w:settings xmlns:w=\"$W\"><w:defaultTabStop w:val=\"708\"/><w:hyphenationZone w:val=\"425\"/>" +
        "<w:characterSpacingControl w:val=\"doNotCompress\"/>" +
        "<w:compat><w:compatSetting w:name=\"compatibilityMode\" w:uri=\"http://schemas.microsoft.com/office/word\" w:val=\"15\"/></w:compat>" +
        "<w:decimalSymbol w:val=\",\"/><w:listSeparator w:val=\";\"/></w:settings>"

    /** [styles]: estilos.json; Normal va en los valores por omisión y el resto se añade al usarlo (RF-009). */
    fun create(styles: StylesConfig = StylesConfig.DEFAULT, body: String = "<w:p/>"): ByteArray = ZipWriter.write(
        ZipArchive(
            listOf(
                ZipEntry.create("[Content_Types].xml", CONTENT_TYPES.encodeToByteArray()),
                ZipEntry.create("_rels/.rels", ROOT_RELS.encodeToByteArray()),
                ZipEntry.create("word/document.xml", document(body).encodeToByteArray()),
                ZipEntry.create("word/_rels/document.xml.rels", DOCUMENT_RELS.encodeToByteArray()),
                ZipEntry.create("word/styles.xml", StyleDefinitions.blankStylesXml(styles).encodeToByteArray()),
                ZipEntry.create("word/settings.xml", SETTINGS.encodeToByteArray()),
            ),
        ),
    )
}
