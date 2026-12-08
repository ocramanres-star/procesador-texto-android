package com.procesadortexto.shared.docx

/**
 * Resumen de lo que contiene un .docx y avisos para el usuario.
 *
 * En la Fase 1 sirve para comprobar en la tablet que se conservan las cosas que la
 * app todavía no muestra: comentarios (DOCX-009), control de cambios (DOCX-010),
 * macros y firmas (DOCX-017).
 */
data class DocxInventory(
    val partCount: Int,
    val totalUncompressedSize: Long,
    val commentCount: Int,
    val revisionCount: Int,
    val hasMacros: Boolean,
    val hasDigitalSignature: Boolean,
    /** El documento principal se ha interpretado como árbol XML sin pérdidas. */
    val mainDocumentParsed: Boolean,
    val paragraphCount: Int,
) {
    /** Avisos en español para mostrar al abrir el documento. */
    val warnings: List<String>
        get() = buildList {
            if (commentCount > 0) {
                add("Contiene $commentCount comentario(s). Todavía no se muestran, pero se conservan al guardar (DOCX-009).")
            }
            if (revisionCount > 0) {
                add("Contiene $revisionCount revisión(es) de control de cambios. Se conservan intactas al guardar (DOCX-010).")
            }
            if (hasMacros) add("Contiene macros. No se ejecutan, pero se conservan al guardar (DOCX-017).")
            if (hasDigitalSignature) add("Tiene firma digital. Se conserva, pero dejará de ser válida si se modifica el documento (DOCX-017).")
            if (!mainDocumentParsed) add("El documento principal usa un formato que la app aún no interpreta; se guardará sin cambios.")
        }

    companion object {
        private val WORD_NAMESPACES = setOf(
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main",
            "http://purl.oclc.org/ooxml/wordprocessingml/main",
        )

        /** Elementos de control de cambios de WordprocessingML (ECMA-376, 17.13.5). */
        private val REVISION_ELEMENTS = setOf(
            "ins", "del", "moveFrom", "moveTo",
            "rPrChange", "pPrChange", "sectPrChange", "tblPrChange", "tblPrExChange",
            "trPrChange", "tcPrChange", "tblGridChange", "numberingChange",
            "cellIns", "cellDel", "cellMerge",
        )

        /** Partes con contenido del documento donde puede haber revisiones o comentarios. */
        private val STORY_CONTENT_TYPES = DocxDocument.MAIN_CONTENT_TYPES + setOf(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.footnotes+xml",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.endnotes+xml",
        )

        private const val COMMENTS_CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.comments+xml"

        internal fun of(document: DocxDocument): DocxInventory {
            val pkg = document.pkg
            val parts = pkg.parts.filterNot { it.isDirectory }

            var revisions = 0
            for (part in parts) {
                if (part.contentType !in STORY_CONTENT_TYPES) continue
                val root = part.xml?.root ?: continue
                revisions += root.descendantsAndSelf().count { it.localName in REVISION_ELEMENTS && it.namespaceUri in WORD_NAMESPACES }
            }

            val comments = parts.filter { it.contentType == COMMENTS_CONTENT_TYPE }.sumOf { part ->
                part.xml?.root?.childElements?.count { it.localName == "comment" } ?: 1
            }

            val macros = parts.any {
                it.contentType == "application/vnd.ms-office.vbaProject" || it.name.endsWith("/vbaProject.bin", ignoreCase = true)
            }
            val signature = pkg.relationships("/").any { it.type.endsWith("/digital-signature/origin") }

            val mainRoot = document.mainDocument?.root
            val paragraphs = mainRoot?.descendantsAndSelf()?.count { it.localName == "p" && it.namespaceUri in WORD_NAMESPACES } ?: 0

            return DocxInventory(
                partCount = parts.size,
                totalUncompressedSize = parts.sumOf { it.size },
                commentCount = comments,
                revisionCount = revisions,
                hasMacros = macros,
                hasDigitalSignature = signature,
                mainDocumentParsed = mainRoot != null,
                paragraphCount = paragraphs,
            )
        }
    }
}
