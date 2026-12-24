package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.model.ImageBorder

/** Trazos del borde, con su a:prstDash y su línea compuesta, en el orden del menú "Guiones" de Word. */
internal val IMAGE_BORDER_STYLES = listOf(
    "Sin borde" to null,
    "Continuo" to ("solid" to "sng"),
    "Puntos" to ("sysDot" to "sng"),
    "Guiones cortos" to ("sysDash" to "sng"),
    "Guiones" to ("dash" to "sng"),
    "Guion y punto" to ("dashDot" to "sng"),
    "Guiones largos" to ("lgDash" to "sng"),
    "Doble" to ("solid" to "dbl"),
)

/** Grosores del menú "Grosor" de Word, en puntos. */
internal val IMAGE_BORDER_WIDTHS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2.25f, 3f, 4.5f, 6f)

/** Colores: negro, grises y los estándar de la paleta de Word. */
internal val IMAGE_BORDER_COLORS = listOf(
    "Negro" to 0xFF000000L, "Gris 50 %" to 0xFF7F7F7FL, "Gris 25 %" to 0xFFBFBFBFL, "Blanco" to 0xFFFFFFFFL,
    "Rojo oscuro" to 0xFFC00000L, "Rojo" to 0xFFFF0000L, "Naranja" to 0xFFFFC000L, "Amarillo" to 0xFFFFFF00L,
    "Verde claro" to 0xFF92D050L, "Verde" to 0xFF00B050L, "Azul claro" to 0xFF00B0F0L, "Azul" to 0xFF0070C0L,
    "Azul oscuro" to 0xFF002060L, "Púrpura" to 0xFF7030A0L,
)

/**
 * Borde de imagen (RF-027), como "Borde de imagen" de Word: trazo, grosor y color. Cada cambio
 * se ve al momento en el documento; Aceptar lo deja en un paso de deshacer y Cancelar lo quita.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageBorderDialog(
    title: String,
    init: ImageBorder?,
    onPreview: (ImageBorder?) -> Unit,
    onAccept: () -> Unit,
    onCancel: () -> Unit,
) {
    var style by remember { mutableStateOf(init?.let { it.dash to it.compound }) }
    var width by remember { mutableStateOf(init?.width ?: 0.75f) }
    var color by remember { mutableStateOf(init?.color ?: 0xFF000000L) }
    val border = style?.let { (dash, cmpd) -> ImageBorder(width, color, dash, cmpd) }
    LaunchedEffect(border) { onPreview(border) }

    MovableDialog(
        title = title,
        onDismiss = onCancel,
        onConfirm = onAccept,
        buttons = {
            TextButton(onClick = onCancel) { Text("Cancelar") }
            TextButton(onClick = onAccept) { Text("Aceptar") }
        },
    ) {
        Text("Estilo", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((label, value) in IMAGE_BORDER_STYLES) {
                FilterChip(selected = style == value, onClick = { style = value }, label = { Text(label, maxLines = 1, softWrap = false) })
            }
        }
        Text("Grosor", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (w in IMAGE_BORDER_WIDTHS) {
                FilterChip(
                    selected = style != null && width == w,
                    enabled = style != null,
                    onClick = { width = w },
                    label = { Text(formatNumber(w, false) + " pt", maxLines = 1, softWrap = false) },
                )
            }
        }
        Text("Color", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((_, argb) in IMAGE_BORDER_COLORS) {
                val selected = style != null && color == argb
                Box(
                    Modifier.size(28.dp)
                        .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Gray)
                        .padding(3.dp)
                        .background(Color(argb.toInt()))
                        .clickable(enabled = style != null) { color = argb },
                ) {}
            }
        }
    }
}
