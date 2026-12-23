package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.editing.ProofLanguages

/**
 * Vista > Revisión > Idioma (RF-034): idioma de la revisión ortográfica, entre los instalados;
 * se pueden descargar otros (diccionarios de LibreOffice) o añadirlos desde un archivo .oxt o .zip.
 */
@Composable
fun ProofLanguageDialog(state: AppState) {
    val installed = state.proofLanguages()
    val current = state.ui.proofLanguage
    MovableDialog(
        title = "Idioma de revisión",
        onDismiss = { state.proofLanguageDialog = false },
        onConfirm = { state.proofLanguageDialog = false },
        maxWidth = 520,
        buttons = {
            TextButton(onClick = { state.importProofLanguage() }) { Text("Añadir desde archivo…") }
            TextButton(onClick = { state.proofLanguageDialog = false }) { Text("Cerrar") }
        },
    ) {
        Text("Marca el idioma con el que se revisa la ortografía. La gramática (azul) solo está en español.", style = MaterialTheme.typography.bodySmall)
        Column(Modifier.fillMaxWidth().heightIn(max = growingHeight(360)).verticalScroll(rememberScrollState()).border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            for (code in installed) {
                Text(
                    (if (code == current) "✓ " else "    ") + ProofLanguages.name(code),
                    modifier = Modifier.fillMaxWidth()
                        .background(if (code == current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable { state.setProofLanguage(code) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            val missing = ProofLanguages.DOWNLOADABLE.filter { it.code !in installed }
            if (missing.isNotEmpty()) {
                Text("Para descargar (diccionarios de LibreOffice)", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 10.dp, top = 8.dp))
                for (d in missing) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(d.name, Modifier.weight(1f))
                        TextButton(enabled = !state.busy, onClick = { state.downloadProofLanguage(d) }) { Text("Descargar") }
                    }
                }
            }
        }
    }
}

/** Vista > Revisión > Diccionario personal (RF-034): las palabras de diccionario.json, para añadir o quitar. */
@Composable
fun PersonalDictionaryDialog(state: AppState) {
    val words = state.personalWords()
    var word by remember { mutableStateOf("") }
    val add = { if (word.isNotBlank()) { state.addToDictionary(word); word = "" } }
    MovableDialog(
        title = "Diccionario personal",
        onDismiss = { state.personalDictionaryDialog = false },
        onConfirm = add,
        maxWidth = 460,
        buttons = { TextButton(onClick = { state.personalDictionaryDialog = false }) { Text("Cerrar") } },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(word, { word = it.replace("\n", "") }, label = { Text("Palabra") }, singleLine = true, modifier = Modifier.weight(1f))
            TextButton(enabled = word.isNotBlank(), onClick = add) { Text("Agregar") }
        }
        Column(Modifier.fillMaxWidth().heightIn(max = growingHeight(320)).verticalScroll(rememberScrollState()).border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            if (words.isEmpty()) Text("Todavía no hay palabras. Se añaden con «Agregar al diccionario» en el clic derecho.", Modifier.padding(10.dp), color = MaterialTheme.colorScheme.outline)
            for (w in words) {
                Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(w, Modifier.weight(1f))
                    TextButton(onClick = { state.removeFromDictionary(w) }) { Text("Quitar") }
                }
            }
        }
    }
}
