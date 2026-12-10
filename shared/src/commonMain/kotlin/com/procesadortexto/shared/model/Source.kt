package com.procesadortexto.shared.model

import com.procesadortexto.shared.docx.xml.XmlElement

/** Qué se puede hacer con un trozo del texto de un párrafo al editar (RF-005). */
enum class PieceKind {
    /** Caracteres de un w:t: se escriben y se borran letra a letra. */
    TEXT,

    /** Un solo elemento (tabulación, salto, imagen, símbolo): se borra entero. */
    ATOM,

    /** Contenido que esta fase todavía no edita (ecuaciones, llamadas de nota): ni se borra ni se parte. */
    PROTECTED,
}

/**
 * Un trozo del texto visible del párrafo y el elemento XML del que sale.
 * [start] y [length] se cuentan en unidades UTF-16 desde el principio del párrafo.
 */
class TextPiece(val start: Int, val length: Int, val node: XmlElement, val kind: PieceKind) {
    val end: Int get() = start + length
}

/**
 * Enlace entre un párrafo dibujado y su w:p del .docx, para poder editarlo sin perder
 * nada (DOCX-001): las posiciones del cursor se cuentan sobre [text].
 */
class ParagraphSource(
    /** El elemento w:p. */
    val element: XmlElement,
    /** Número de orden del párrafo en el documento (incluidos los de las tablas). */
    val index: Int,
    val pieces: List<TextPiece>,
    /** Texto visible: tabulación = '\t', salto = '\n', imagen = U+FFFC. */
    val text: String,
    /** Parte del encabezado o pie de donde sale, o null si es del cuerpo del documento (RF-033). */
    val story: String? = null,
) {
    val length: Int get() = text.length
}
