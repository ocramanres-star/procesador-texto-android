package com.procesadortexto.shared.ui

import com.procesadortexto.shared.config.PartColor
import com.procesadortexto.shared.config.ThemePart
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Ancho del panel de navegación, en dp. */
const val NAVIGATION_PANE_DP = 240f

/**
 * Panel de navegación (RF-017), a la izquierda como en Word: los títulos del documento con
 * sangría según su nivel. Un clic lleva el cursor y la vista al título; el título donde está el
 * cursor se resalta; la lista cambia al editar los títulos. ✕ lo oculta (igual que Vista > Mostrar).
 */
@Composable
fun NavigationPane(state: AppState, modifier: Modifier = Modifier) {
    val headings = state.headings()
    val current = state.version.let { state.editor?.currentHeading(headings) }
    val colors = MaterialTheme.colorScheme
    Column(modifier.width(NAVIGATION_PANE_DP.dp).fillMaxHeight().background(colors.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Navegación", Modifier.weight(1f), style = partTextStyle(ThemePart.PANEL_TITLES, MaterialTheme.typography.titleSmall), color = LocalAppTheme.current.of(ThemePart.PANEL_TITLES, PartColor.TEXT), maxLines = 1, softWrap = false)
            TextButton(onClick = { state.run("panelNavegacion") }) { Text("✕") }
        }
        Text("Títulos", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelMedium, color = colors.primary)
        if (headings.isEmpty()) {
            Text(
                "No hay títulos. Aplica un estilo de título (Título 1, Título 2…) para que aparezca aquí.",
                Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            LazyColumn(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                itemsIndexed(headings, key = { _, h -> h.paragraph }) { _, h ->
                    val selected = h == current
                    Box(
                        Modifier.fillMaxWidth()
                            .clickable { state.goToHeading(h) }
                            .background(if (selected) colors.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                            .padding(start = (8 + 14 * (h.level - 1).coerceAtMost(6)).dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                    ) {
                        Text(
                            h.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (h.level == 1) FontWeight.SemiBold else FontWeight.Normal,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}
