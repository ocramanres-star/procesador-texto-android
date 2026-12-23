package com.procesadortexto.shared

/** Datos básicos de la aplicación, compartidos por Android y escritorio (DT-001). */
object AppInfo {
    /** Nombre visible de la aplicación (RNF-009: interfaz en español). */
    const val NAME: String = "Procesador de texto"

    /** Versión de la aplicación; debe coincidir con versionName de Android. */
    const val VERSION: String = "0.36.1"

    /** Versión mínima de Android admitida: 8.0, API 26 (RNF-004, SUP-8). */
    const val MIN_ANDROID_API: Int = 26
}
