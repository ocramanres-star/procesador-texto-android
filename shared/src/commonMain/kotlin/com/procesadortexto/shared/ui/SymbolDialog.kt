package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.procesadortexto.shared.editing.SymbolSets

/**
 * Cuadro Insertar símbolo (RF-042), como el de Word: símbolos usados recientemente, grupos de
 * caracteres, caracteres especiales con su nombre y "Código de carácter" en hexadecimal.
 * Un clic elige el símbolo y doble clic (o Insertar) lo inserta; el cuadro sigue abierto
 * hasta pulsar Cerrar, como en Word. Se mueve por su barra de título y las listas se desplazan
 * con el dedo, la rueda o el botón central.
 */
@Composable
fun SymbolDialog(recent: List<String>, onInsert: (String) -> Unit, onClose: () -> Unit) {
    var group by remember { mutableStateOf(0) } // -1 = caracteres especiales
    var chosen by remember { mutableStateOf(recent.firstOrNull() ?: SymbolSets.GROUPS[0].symbols[0]) }
    var code by remember { mutableStateOf(SymbolSets.hexOf(chosen)) }

    val chipsScroll = rememberScrollState()

    fun choose(s: String) {
        chosen = s
        code = SymbolSets.hexOf(s)
    }

    @Composable
    fun Cell(s: String) {
        val selected = s == chosen
        Box(
            Modifier.size(36.dp)
                .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                .combinedClickable(onDoubleClick = { choose(s); onInsert(s) }) { choose(s) },
            contentAlignment = Alignment.Center,
        ) { Text(if (s == " ") "°" else s, fontSize = 18.sp, maxLines = 1, softWrap = false) }
    }

    MovableDialog(
        onConfirm = { if (SymbolSets.fromHex(code) != null) onInsert(chosen) },
        title = "Símbolo",
        onDismiss = onClose,
        buttons = {
            TextButton(onClick = onClose) { Text("Cerrar") }
            TextButton(enabled = SymbolSets.fromHex(code) != null, onClick = { onInsert(chosen) }) { Text("Insertar") }
        },
    ) {
        Row(Modifier.horizontalScroll(chipsScroll).mouseWheel(chipsScroll, vertical = false), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SymbolSets.GROUPS.forEachIndexed { i, g ->
                FilterChip(selected = group == i, onClick = { group = i }, label = { Text(g.name, maxLines = 1, softWrap = false) })
            }
            FilterChip(selected = group == -1, onClick = { group = -1 }, label = { Text("Caracteres especiales", maxLines = 1, softWrap = false) })
        }
        // El grupo se copia antes de la rejilla: su contenido se vuelve a calcular cuando cambia
        // el estado, y leer "group" dentro daba GROUPS[-1] al pasar a Caracteres especiales (cierre en Android).
        val shown = group
        val wide = if (LocalDialogGrowth.current == null) Modifier.width(420.dp) else Modifier.fillMaxWidth()
        if (shown >= 0) {
            val symbols = SymbolSets.GROUPS[shown].symbols
            val grid = rememberLazyGridState()
            LazyVerticalGrid(
                GridCells.Adaptive(36.dp),
                wide.height(growingHeight(200)).mouseWheel(grid),
                state = grid,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) { items(symbols) { Cell(it) } }
        } else {
            val list = rememberScrollState()
            Column(wide.heightIn(max = growingHeight(200)).mouseWheel(list).verticalScroll(list)) {
                for ((s, name) in SymbolSets.SPECIAL) {
                    val selected = s == chosen
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                            .combinedClickable(onDoubleClick = { choose(s); onInsert(s) }) { choose(s) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(if (s == "\u00A0") "°" else s, Modifier.width(32.dp), fontSize = 16.sp)
                        Text(name, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        Text("Símbolos usados recientemente:", style = MaterialTheme.typography.labelLarge)
        val recentScroll = rememberScrollState()
        Row(
            Modifier.horizontalScroll(recentScroll).mouseWheel(recentScroll, vertical = false).heightIn(min = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (recent.isEmpty()) Text("(ninguno todavía)", style = MaterialTheme.typography.bodySmall)
            for (s in recent) Cell(s)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = code,
                onValueChange = { v ->
                    code = v.take(6)
                    SymbolSets.fromHex(code)?.let { chosen = it }
                },
                label = { Text("Código de carácter (Unicode hex)") },
                isError = SymbolSets.fromHex(code) == null,
                singleLine = true,
                modifier = Modifier.width(220.dp),
            )
            Text(chosen, fontSize = 32.sp)
        }
    }
}
