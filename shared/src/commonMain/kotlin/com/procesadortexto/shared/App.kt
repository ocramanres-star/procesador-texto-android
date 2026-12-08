package com.procesadortexto.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Pantalla mínima de la Fase 0: solo comprueba que la app arranca con el mismo
 * código en Android y en escritorio (DT-001). Todavía no hay funciones de editor.
 */
@Composable
fun App() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(AppInfo.NAME, style = MaterialTheme.typography.headlineLarge)
                Text("Versión ${AppInfo.VERSION}", style = MaterialTheme.typography.bodyLarge)
                Text(platformName(), style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Fase 0: esqueleto. Todavía no hay funciones de edición.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }
}
