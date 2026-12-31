package com.procesadortexto.shared

/** Nombre de la plataforma en la que se ejecuta la app ("Android" o "Escritorio"). */
expect fun platformName(): String

/**
 * Botón Atrás del sistema (y Esc cuando nada lo usa): en Android llama a [onBack] en lugar de
 * salir de la app; en escritorio no hay botón Atrás y no hace nada.
 */
@androidx.compose.runtime.Composable
expect fun PlatformBackHandler(onBack: () -> Unit)

/** Cierra la app (Android: termina la actividad); null donde no se cierra así (escritorio). */
@androidx.compose.runtime.Composable
expect fun rememberExitApp(): (() -> Unit)?

/** Pantalla completa (RF-060): oculta las barras del sistema, que vuelven al deslizar desde el borde. */
@androidx.compose.runtime.Composable
expect fun PlatformFullScreen(enabled: Boolean)

/** Hay algún ratón o teclado conectado (RF-048), al día mientras se conectan y se quitan; null donde no se puede saber. */
@androidx.compose.runtime.Composable
expect fun rememberMouseOrKeyboard(): Boolean?

/**
 * Puntero del ratón sobre una imagen (RF-027): flechas dobles sobre sus tiradores, según la
 * esquina o el lado ([hx], [hy] = -1, 0 o 1), y flecha de mover con 0 y 0, como en Word.
 */
expect fun imagePointerIcon(hx: Int, hy: Int): androidx.compose.ui.input.pointer.PointerIcon

/**
 * Modo visualización (RF-063): enseña [page] y va a [target] cuando cambia. [zoom] es el tamaño del
 * texto (1 = 100 %). Los vínculos internos saltan a su sitio; los externos llaman a [onExternalLink].
 */
@androidx.compose.runtime.Composable
expect fun HtmlView(
    page: com.procesadortexto.shared.export.HtmlPage,
    target: com.procesadortexto.shared.ui.HtmlTarget?,
    zoom: Float,
    onExternalLink: (String) -> Unit,
    modifier: androidx.compose.ui.Modifier,
)

/** Hora actual en milisegundos desde 1970 (autoguardado, recientes e historial). */
expect fun nowMillis(): Long

/** Memoria máxima que puede usar la app (para no agotarla con documentos enormes). */
expect fun maxMemoryBytes(): Long

/** Fecha y hora locales para mostrar ("10/12/2026 09:41"). */
expect fun formatDateTime(millis: Long): String

/**
 * Decodifica una imagen del documento reducida (en Android, con inSampleSize) hasta unos
 * [maxPixels]: las fotos de la cámara a tamaño completo agotan la memoria (RNF-001).
 */
expect fun decodeImageScaled(bytes: ByteArray, maxPixels: Int): androidx.compose.ui.graphics.ImageBitmap?

/** Familia de Compose para dibujar con el archivo de fuente [data] (RF-047); [key] la distingue de las demás. */
expect fun fontFamilyFrom(key: String, data: ByteArray): androidx.compose.ui.text.font.FontFamily
