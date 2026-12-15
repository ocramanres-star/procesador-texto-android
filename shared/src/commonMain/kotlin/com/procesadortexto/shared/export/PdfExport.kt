package com.procesadortexto.shared.export

import com.procesadortexto.shared.layout.PageLayout
import org.jetbrains.compose.resources.decodeToImageBitmap

/** Exportar a PDF (RF-026, RF-049): las páginas tal como se ven, con las imágenes descodificadas como en pantalla. */
object PdfExport {
    fun decode(bytes: ByteArray): RgbaImage? = runCatching {
        val bmp = bytes.decodeToImageBitmap()
        val buf = IntArray(bmp.width * bmp.height)
        bmp.readPixels(buf)
        RgbaImage(bmp.width, bmp.height, buf)
    }.getOrNull()

    fun create(pages: List<PageLayout>, title: String): ByteArray = PdfWriter(::decode).write(pages, title)

    /** Nombre del PDF de un documento: informe.docx → informe.pdf. */
    fun pdfName(docName: String): String {
        val base = docName.substringBeforeLast('.', docName).ifEmpty { "documento" }
        return "$base.pdf"
    }
}
