package com.procesadortexto.shared

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.procesadortexto.shared.export.HtmlPage
import com.procesadortexto.shared.ui.HtmlTarget
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

/** Dirección reservada por Android para el contenido propio de una app: nunca sale a la red. */
private const val HOST = "appassets.androidplatform.net"
private const val BASE = "https://$HOST/documento/"
private const val INDEX = "index.html"

/**
 * Modo visualización (RF-063) con el WebView del sistema. La página, sus imágenes y sus fuentes se
 * sirven de la memoria; no hay JavaScript, ni acceso a archivos, ni nada que se cargue de internet.
 */
@Composable
actual fun HtmlView(page: HtmlPage, target: HtmlTarget?, zoom: Float, onExternalLink: (String) -> Unit, modifier: Modifier) {
    val openLink = rememberUpdatedState(onExternalLink)
    val client = remember { DocumentClient { openLink.value(it) } }
    val holder = remember { arrayOfNulls<WebView>(1) }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                // Pellizco para ampliar, sin los botones + y − antiguos.
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                webViewClient = client
                holder[0] = this
            }
        },
        update = { it.settings.textZoom = (zoom * 100).roundToInt() },
        onRelease = {
            holder[0] = null
            it.destroy()
        },
    )
    LaunchedEffect(page, target) {
        val view = holder[0] ?: return@LaunchedEffect
        if (client.page !== page) {
            client.page = page
            // Una dirección nueva para cada versión de la página: con la misma no se recargaría.
            client.load++
        } else if (target == null) return@LaunchedEffect
        // Con la misma página, cambiar solo el ancla la desplaza sin volver a cargarla.
        view.loadUrl("$BASE$INDEX?v=${client.load}" + (target?.let { "#${it.anchor}" } ?: ""))
    }
}

private class DocumentClient(private val onExternalLink: (String) -> Unit) : WebViewClient() {
    @Volatile
    var page: HtmlPage? = null

    var load = 0

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val path = request.url.path?.removePrefix("/documento/")
        val bytes = if (request.url.host != HOST) null else if (path == INDEX) page?.html?.encodeToByteArray() else page?.files?.get(path)
        // Todo lo que no es del documento se responde vacío: la página no puede pedir nada a internet.
        return if (bytes == null) WebResourceResponse("text/plain", "utf-8", 404, "No encontrado", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        else WebResourceResponse(HtmlPage.mimeOf(path!!), "utf-8".takeIf { path == INDEX }, ByteArrayInputStream(bytes))
    }

    /** Los vínculos internos (#…) no pasan por aquí; los demás se abren en su app. */
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url
        if (url.host == HOST) return false
        if (request.hasGesture()) HtmlPage.externalAddress(url.toString())?.let(onExternalLink)
        return true
    }
}
