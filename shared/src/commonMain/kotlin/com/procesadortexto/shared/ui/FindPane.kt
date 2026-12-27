package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Una coincidencia con lo que tiene alrededor en su párrafo: "…[before][match][after]…". */
data class FindSnippet(val before: String, val match: String, val after: String) {
    companion object {
        private const val BEFORE = 32
        private const val AFTER = 60

        /** El trozo de [text] que rodea a [start]..[end], sin partir palabras. */
        fun of(text: String, start: Int, end: Int): FindSnippet {
            var from = (start - BEFORE).coerceAtLeast(0)
            // Una palabra más larga que el trozo se parte: si no, no quedaría nada alrededor.
            if (from > 0 && !text[from - 1].isWhitespace()) (from until start).firstOrNull { text[it].isWhitespace() }?.let { from = it }
            var to = (end + AFTER).coerceAtMost(text.length)
            if (to < text.length && !text[to].isWhitespace()) (to - 1 downTo end).firstOrNull { text[it].isWhitespace() }?.let { to = it }
            fun clean(s: String) = s.replace("\uFFFC", "").replace(Regex("\\s"), " ")
            return FindSnippet(clean(text.substring(from, start)).trimStart(), clean(text.substring(start, end)), clean(text.substring(end, to)).trimEnd().removeSuffix("."))
        }
    }
}

/**
 * Buscar (Ctrl+F) y reemplazar (Ctrl+H), RF-013, en el panel de navegación, en el sitio de los
 * títulos. Intro busca la siguiente, Mayús+Intro la anterior y Esc lo cierra; las coincidencias se
 * resaltan en el documento y se ve cuál es la actual ("3 de 12"). [width]: el ancho del panel.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FindControls(state: AppState, width: Dp) {
    val wide = width >= WIDE_PANEL
    // En un teléfono, los botones van junto al recuadro para dejar sitio a los resultados.
    val beside = width >= BESIDE_WIDTH
    val focus = remember { FocusRequester() }
    val replaceFocus = remember { FocusRequester() }
    var findFocused by remember { mutableStateOf(false) }
    // El texto de Buscar con su selección: al pulsar Ctrl+F o Ctrl+H queda todo seleccionado,
    // como en Word, para escribir encima.
    var query by remember { mutableStateOf(TextFieldValue(state.findQuery)) }
    if (query.text != state.findQuery) query = TextFieldValue(state.findQuery, TextRange(state.findQuery.length))
    // Ctrl+F y Ctrl+H dejan el cursor en el campo Buscar, siempre, también con el panel ya
    // abierto (RF-013). Se insiste unos fotogramas hasta que el campo tiene el foco: al abrirse
    // aún no está colocado y el documento puede estar soltándolo.
    LaunchedEffect(state.findFocusRequests) {
        query = TextFieldValue(state.findQuery, TextRange(0, state.findQuery.length))
        repeat(20) {
            withFrameNanos { }
            if (findFocused) return@LaunchedEffect
            runCatching { focus.requestFocus() }
        }
    }
    val keys = Modifier.onPreviewKeyEvent { ev ->
        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (ev.key) {
            Key.Enter, Key.NumPadEnter -> {
                state.findNext(backward = ev.isShiftPressed)
                true
            }
            Key.Escape -> {
                state.closeFind()
                true
            }
            else -> false
        }
    }
    // Tab pasa de Buscar a Reemplazar con, y Mayús+Tab vuelve (RF-013).
    val findKeys = Modifier.onPreviewKeyEvent { ev ->
        if (ev.type != KeyEventType.KeyDown || ev.key != Key.Tab || ev.isShiftPressed || !state.findReplace) return@onPreviewKeyEvent false
        runCatching { replaceFocus.requestFocus() }
        true
    }
    val replaceKeys = Modifier.onPreviewKeyEvent { ev ->
        if (ev.type != KeyEventType.KeyDown || ev.key != Key.Tab || !ev.isShiftPressed) return@onPreviewKeyEvent false
        runCatching { focus.requestFocus() }
        true
    }

    @Composable
    fun button(label: String, description: String? = null, onClick: () -> Unit) =
        TextButton(onClick = onClick, modifier = if (description == null) Modifier else Modifier.semantics { contentDescription = description }) { Text(label, maxLines = 1, softWrap = false) }

    @Composable
    fun arrows() {
        button("▲", "Anterior") { state.findNext(backward = true) }
        button("▼", "Siguiente") { state.findNext() }
    }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(if (wide) Modifier else Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                query,
                { query = it; state.findQuery = it.text },
                label = { Text("Buscar", maxLines = 1) },
                singleLine = true,
                modifier = (if (wide) Modifier.width(260.dp) else Modifier.weight(1f)).focusRequester(focus).onFocusChanged { findFocused = it.isFocused }.then(findKeys).then(keys),
            )
            if (beside) {
                Text(state.findStatus(), Modifier.width(100.dp).padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                arrows()
            }
        }
        if (!beside) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(state.findStatus(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            arrows()
        }
        FilterChip(state.findMatchCase, { state.findMatchCase = !state.findMatchCase }, { Text("Mayúsculas", maxLines = 1, softWrap = false) })
        FilterChip(state.findWholeWord, { state.findWholeWord = !state.findWholeWord }, { Text("Palabras completas", maxLines = 1, softWrap = false) })
        if (!state.findReplace) button("Reemplazar…") { state.findReplace = true }
        else {
            OutlinedTextField(
                state.replaceText, { state.replaceText = it },
                label = { Text("Reemplazar con", maxLines = 1) },
                singleLine = true,
                modifier = (if (wide) Modifier.width(260.dp) else Modifier.fillMaxWidth()).focusRequester(replaceFocus).then(replaceKeys).then(keys),
            )
            button("Reemplazar") { state.replaceOne() }
            button("Reemplazar todo") { state.replaceAll() }
        }
    }
}

/** Con este ancho, el contador y las flechas caben al lado del recuadro Buscar. */
private val BESIDE_WIDTH = 340.dp

/** Los resultados de la búsqueda, cada uno en su frase entre puntos suspensivos: un clic lleva a él. */
@Composable
internal fun FindResults(state: AppState, modifier: Modifier) {
    val matches = state.findMatches()
    val current = state.currentMatch(matches)
    val list = rememberLazyListState()
    // Al ir a la siguiente o a la anterior, su frase queda a la vista en la lista.
    LaunchedEffect(current, matches.size) {
        val shown = list.layoutInfo.visibleItemsInfo
        val whole = shown.filter { it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset }
        if (current >= 0 && whole.none { it.index == current }) list.scrollToItem((current - 1).coerceAtLeast(0))
    }
    val colors = MaterialTheme.colorScheme
    LazyColumn(modifier, list) {
        items(matches.size) { k ->
            val snippet = matches.getOrNull(k)?.let(state::matchSnippet) ?: return@items
            Text(
                buildAnnotatedString {
                    append("…" + snippet.before)
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.primary)) { append(snippet.match) }
                    append(snippet.after + "…")
                },
                Modifier.fillMaxWidth()
                    .clickable { state.goToMatch(matches[k]) }
                    .semantics { selected = k == current }
                    .background(if (k == current) colors.secondaryContainer else Color.Transparent)
                    .padding(horizontal = 12.dp, vertical = if (state.ui.touchMode) 10.dp else 6.dp),
                style = navigationTextStyle(state),
                maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Desde este ancho, con el panel arriba o abajo, los controles de buscar van en una línea. */
private val WIDE_PANEL = 600.dp
