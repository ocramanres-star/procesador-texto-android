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
