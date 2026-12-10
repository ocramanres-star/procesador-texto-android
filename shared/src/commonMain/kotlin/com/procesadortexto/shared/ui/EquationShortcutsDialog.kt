package com.procesadortexto.shared.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.procesadortexto.shared.config.EquationSymbolsConfig
import com.procesadortexto.shared.fonts.BundledFonts

/**
 * Atajos de ecuaciones (RF-022): todos los símbolos de simbolos.json con su atajo y su nombre,
 * en un cuadro que se mueve, sin cerrar el documento. Se puede buscar; un clic en una fila
 * escribe el símbolo en la ecuación (o abre una nueva con él).
 */
@Composable
fun EquationShortcutsDialog(symbols: EquationSymbolsConfig, onInsert: (String) -> Unit, onClose: () -> Unit) {
    val mathFont = rememberDocumentFontFamilies()[BundledFonts.MATH_KEY]
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    val rows = symbols.groups.flatMap { g ->
        val list = g.symbols.filter { s -> q.isEmpty() || s.shortcut.lowercase().contains(q) || s.name.lowercase().contains(q) || s.text.contains(q) }
        if (list.isEmpty()) emptyList() else listOf<Any>(g.name) + list
    }
    MovableDialog(
        title = "Atajos de ecuaciones",
        onDismiss = onClose,
        onConfirm = onClose,
        buttons = { TextButton(onClick = onClose) { Text("Cerrar") } },
    ) {
        OutlinedTextField(query, { query = it }, label = { Text("Buscar (nombre o atajo)", maxLines = 1) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.heightIn(max = 420.dp).fillMaxWidth().padding(top = 6.dp)) {
            items(rows) { r ->
                if (r is String) {
                    Text(r, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                } else {
                    val s = r as com.procesadortexto.shared.config.EquationSymbol
                    Row(Modifier.fillMaxWidth().clickable { onInsert(s.text) }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.buttonText, fontFamily = mathFont, fontSize = 18.sp, maxLines = 1, modifier = Modifier.width(110.dp))
                        Text(s.shortcut, maxLines = 1, softWrap = false, modifier = Modifier.width(150.dp))
                        Text(s.name, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
