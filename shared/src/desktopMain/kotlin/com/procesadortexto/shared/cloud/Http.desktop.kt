package com.procesadortexto.shared.cloud

import java.net.HttpURLConnection
import java.net.URL

actual fun httpCall(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpResponse {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.requestMethod = method
        c.connectTimeout = 20_000
        c.readTimeout = 120_000
        c.instanceFollowRedirects = true
        for ((k, v) in headers) c.setRequestProperty(k, v)
        if (body != null) {
            c.doOutput = true
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val stream = if (code >= 400) c.errorStream else c.inputStream
        return HttpResponse(code, stream?.use { it.readBytes() } ?: ByteArray(0))
    } finally {
        c.disconnect()
    }
}
