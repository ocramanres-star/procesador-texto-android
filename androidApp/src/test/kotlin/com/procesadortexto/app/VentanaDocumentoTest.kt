package com.procesadortexto.app

import android.content.Intent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** RF-051: cómo se abren las ventanas de la app en Android. */
class VentanaDocumentoTest {
    private fun Int.has(flag: Int) = this and flag == flag

    @Test
    fun `un documento de otra app se abre en su propia ventana sin dividir la pantalla`() {
        for (write in listOf(true, false)) {
            val flags = WindowFlags.document(write)
            assertTrue(flags.has(Intent.FLAG_ACTIVITY_NEW_DOCUMENT) && flags.has(Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
            assertEquals(0, flags and Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        }
    }

    @Test
    fun `el documento conserva solo los permisos recibidos`() {
        assertTrue(WindowFlags.document(true).has(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        assertTrue(WindowFlags.document(false).has(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        assertEquals(0, WindowFlags.document(false) and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    @Test
    fun `Nueva ventana se sigue abriendo al lado`() {
        assertTrue(WindowFlags.NEW_WINDOW.has(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT))
    }
}
