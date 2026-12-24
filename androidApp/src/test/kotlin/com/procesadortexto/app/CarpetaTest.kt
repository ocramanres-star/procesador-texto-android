package com.procesadortexto.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** RF-049: el icono de carpeta del aviso abre el explorador de archivos en la carpeta del PDF. */
class CarpetaTest {
    @Test
    fun `ruta de la carpeta para los exploradores que la piden`() {
        assertEquals("/storage/emulated/0/Documents/Tesis", FolderIntents.pathOf("primary:Documents/Tesis"))
        assertEquals("/storage/emulated/0", FolderIntents.pathOf("primary:"))
        assertEquals("/storage/1A2B-3C4D/Notas", FolderIntents.pathOf("1A2B-3C4D:Notas"))
        assertNull(FolderIntents.pathOf("msf"))
        assertNull(FolderIntents.pathOf(null))
    }
}
