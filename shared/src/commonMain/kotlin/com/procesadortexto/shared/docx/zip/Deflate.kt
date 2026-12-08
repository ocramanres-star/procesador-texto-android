package com.procesadortexto.shared.docx.zip

/**
 * Compresión Deflate "cruda" (método 8 de ZIP, sin cabecera zlib).
 *
 * Es lo único del motor .docx que depende de la plataforma: Android y escritorio
 * usan java.util.zip, que viene con el sistema (DT-002).
 */
internal expect object Deflate {
    /** Descomprime [data]; [expectedSize] es solo una pista para reservar memoria. */
    fun inflate(data: ByteArray, expectedSize: Int): ByteArray

    /** Comprime [data] con el nivel por defecto. */
    fun deflate(data: ByteArray): ByteArray
}
