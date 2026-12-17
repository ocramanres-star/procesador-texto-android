package com.procesadortexto.shared.net

/** Respuesta HTTP: código y cuerpo. */
class HttpResponse(val code: Int, val body: ByteArray) {
    val text: String get() = body.decodeToString()
    val ok: Boolean get() = code in 200..299
}

/**
 * Petición HTTP bloqueante (llamar fuera del hilo de la interfaz). Solo para descargar
 * diccionarios de revisión (RF-034): el resto de la app funciona sin conexión (RNF-006).
 */
expect fun httpCall(method: String, url: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null): HttpResponse
