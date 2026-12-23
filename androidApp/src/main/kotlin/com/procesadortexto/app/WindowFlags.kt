package com.procesadortexto.app

import android.content.Intent

/**
 * Cómo se abre cada ventana de la app en Android (RF-051).
 *
 * FLAG_ACTIVITY_LAUNCH_ADJACENT hace que Android (12L o posterior) divida la pantalla aunque no lo
 * estuviera: solo sirve para Vista > Nueva ventana, nunca para un documento recibido de otra app.
 */
internal object WindowFlags {
    private const val NEW_TASK = Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK

    /** Vista > Nueva ventana: al lado de la actual, para ver las dos a la vez. */
    const val NEW_WINDOW: Int = NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT

    /** Documento recibido de otra app: ventana propia a pantalla completa, con los permisos recibidos. */
    fun document(canWrite: Boolean): Int =
        NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION or (if (canWrite) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
}
