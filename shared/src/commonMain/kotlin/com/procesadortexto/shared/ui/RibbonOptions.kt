package com.procesadortexto.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.procesadortexto.shared.commands.CommandCatalog
import com.procesadortexto.shared.commands.CommandInfo
import com.procesadortexto.shared.config.ButtonPlace
import com.procesadortexto.shared.config.RibbonConfig
import com.procesadortexto.shared.config.RibbonEdit
import kotlin.math.roundToInt

/** Una línea de la lista de la cinta: una pestaña (o la barra rápida), un grupo o una herramienta. */
internal sealed interface RibbonItem {
    data class Tab(val tab: Int) : RibbonItem
    data class Group(val tab: Int, val group: Int) : RibbonItem
    data class Button(val place: ButtonPlace) : RibbonItem
}

/** Lo que se arrastra: una herramienta de la lista de todas o algo que ya está en la cinta. */
internal sealed interface RibbonLoad {
    data class Command(val id: String) : RibbonLoad
    data class Item(val item: RibbonItem) : RibbonLoad
}

/** Líneas de la lista de la cinta con solo la pestaña [open] desplegada ([ButtonPlace.QUICK]: la barra rápida). */
internal fun ribbonItems(r: RibbonConfig, open: Int?): List<RibbonItem> = buildList {
    add(RibbonItem.Tab(ButtonPlace.QUICK))
    if (open == ButtonPlace.QUICK) r.quickAccess.indices.forEach { add(RibbonItem.Button(ButtonPlace.quick(it))) }
    r.tabs.forEachIndexed { t, tab ->
        add(RibbonItem.Tab(t))
        if (t == open) tab.groups.forEachIndexed { g, group ->
            add(RibbonItem.Group(t, g))
            group.commands.indices.forEach { add(RibbonItem.Button(ButtonPlace(t, g, it))) }
        }
    }
}

/**
 * La cinta tras soltar [load] sobre la línea [over] ([after]: en su mitad de abajo), con [open]
 * desplegada; null si ahí no se puede.
 */
internal fun dropOnRibbon(r: RibbonConfig, load: RibbonLoad, over: RibbonItem, after: Boolean, open: Int?): RibbonConfig? {
    val half = if (after) 1 else 0
    val item = (load as? RibbonLoad.Item)?.item
    val new = when (item) {
        is RibbonItem.Tab -> {
            val at = when (over) {
                is RibbonItem.Tab -> if (over.tab == ButtonPlace.QUICK) 0 else over.tab + half
                is RibbonItem.Group -> over.tab + 1
                is RibbonItem.Button -> if (over.place.isQuick) 0 else over.place.tab + 1
            }
            RibbonEdit.moveTab(r, item.tab, if (at > item.tab) at - 1 else at)
        }
        is RibbonItem.Group -> when (over) {
            is RibbonItem.Tab -> if (over.tab == ButtonPlace.QUICK) return null else RibbonEdit.moveGroup(r, item.tab, item.group, over.tab, if (over.tab == open) 0 else Int.MAX_VALUE)
            is RibbonItem.Group -> RibbonEdit.moveGroup(r, item.tab, item.group, over.tab, over.group)
            is RibbonItem.Button -> if (over.place.isQuick) return null else RibbonEdit.moveGroup(r, item.tab, item.group, over.place.tab, over.place.group + 1)
        }
        is RibbonItem.Button, null -> {
            val to = when (over) {
                is RibbonItem.Button -> over.place.copy(index = over.place.index + half)
                is RibbonItem.Group -> ButtonPlace(over.tab, over.group, 0)
                is RibbonItem.Tab -> endOf(r, over.tab, first = over.tab == open) ?: return null
            }
            if (item is RibbonItem.Button) RibbonEdit.move(r, item.place, to) else RibbonEdit.add(r, (load as RibbonLoad.Command).id, to)
        }
    }
    return new.takeIf { it !== r }
}

/** Principio ([first]) o final de la pestaña [tab] o de la barra rápida; null si la pestaña no tiene grupos. */
private fun endOf(r: RibbonConfig, tab: Int, first: Boolean): ButtonPlace? {
    if (tab == ButtonPlace.QUICK) return ButtonPlace.quick(if (first) 0 else r.quickAccess.size)
    val groups = r.tabs[tab].groups
    if (groups.isEmpty()) return null
    return if (first) ButtonPlace(tab, 0, 0) else ButtonPlace(tab, groups.size - 1, groups.last().commands.size)
}

/** Herramientas cuyo nombre contiene [query], sin distinguir mayúsculas ni tildes. */
internal fun searchCommands(all: List<CommandInfo>, query: String): List<CommandInfo> {
    val words = plain(query).split(' ').filter { it.isNotEmpty() }
    return all.filter { c -> plain(c.label).let { l -> words.all { it in l } } }
}

internal fun plain(s: String): String = s.lowercase().map { c -> "áéíóúüñ".indexOf(c).let { if (it < 0) c else "aeiouun"[it] } }.joinToString("")

/** Lo que se está arrastrando en el cuadro, dónde está el puntero (en la ventana) y sobre qué línea. */
private class RibbonDrag {
    var load by mutableStateOf<RibbonLoad?>(null)
    var start: RibbonLoad? = null
    var at by mutableStateOf(Offset.Zero)
    var over by mutableStateOf<Pair<RibbonItem, Boolean>?>(null)
    var removing by mutableStateOf(false)
    val items = HashMap<RibbonItem, Rect>()
    val commands = HashMap<String, Rect>()
    var ribbonList = Rect.Zero
    var commandList = Rect.Zero

    /** Hacia dónde se desliza sola la lista de la cinta: -1 arriba, 1 abajo, 0 quieta. */
    var scrolling by mutableStateOf(0)

    /** Busca la línea que hay debajo del puntero. */
    fun findOver() {
        over = if (load == null || !ribbonList.contains(at)) null
        else items.entries.firstOrNull { it.value.contains(at) }?.let { it.key to (at.y > it.value.center.y) }
    }

    fun moveTo(p: Offset, margin: Float) {
        at = p
        findOver()
        scrolling = when {
            !ribbonList.contains(p) -> 0
            p.y < ribbonList.top + margin -> -1
            p.y > ribbonList.bottom - margin -> 1
            else -> 0
        }
    }

    fun end() {
        load = null
        start = null
        over = null
        removing = false
        scrolling = 0
    }
}

/**
 * Personalización de la barra superior ([quick]: la barra rápida) o de la de herramientas (RF-061):
 * todas las herramientas a la izquierda, con buscador, y las de la barra rápida, o las pestañas con
 * sus grupos, a la derecha. Se arrastran de un lado a otro (con el dedo, tras
 * mantenerlas pulsadas) o se usan los botones. Cada cambio se guarda en cinta.json y se ve al
 * momento en todas las ventanas.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RibbonOptions(state: AppState, quick: Boolean) {
    val ribbon = state.config.ribbon
    val all = remember { state.customizableCommands() }
    var query by remember { mutableStateOf("") }
    var command by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<RibbonItem?>(null) }
    var open by remember { mutableStateOf<Int?>(if (quick) ButtonPlace.QUICK else ribbon.tabs.indexOfFirst { it.name == "Inicio" }.coerceAtLeast(0)) }
    var renaming by remember { mutableStateOf<RibbonItem?>(null) }
    var confirmRestore by remember { mutableStateOf(false) }
    val drag = remember { RibbonDrag() }
    val ribbonScroll = rememberLazyListState()
    val current by rememberUpdatedState(ribbon)
    val items = ribbonItems(ribbon, open).filter { quick == (tabOf(it) == ButtonPlace.QUICK) }
    // Un cambio hecho desde otra ventana puede haberse llevado lo elegido.
    val chosen = selected?.takeIf { it in items }

    /** Cambia la cinta y deja elegido [then] (null = nada). */
    fun edit(then: RibbonItem?, change: (RibbonConfig) -> RibbonConfig) {
        state.editRibbon(change)
        selected = then
    }

    if (confirmRestore) ConfirmDialog(
        title = if (quick) "Restaurar la barra rápida original" else "Restaurar la cinta original",
        message = (if (quick) "La barra rápida volverá a ser la de fábrica." else "Las pestañas y los grupos volverán a ser los de fábrica.") + " Los iconos y los atajos que hayas elegido se conservan. Puedes deshacerlo con Cancelar.",
        confirmLabel = "Restaurar",
        onConfirm = {
            confirmRestore = false
            selected = null
            state.restoreRibbon(quick)
        },
        onDismiss = { confirmRestore = false },
    )
    renaming?.let { item ->
        val old = when (item) {
            is RibbonItem.Tab -> ribbon.tabs.getOrNull(item.tab)?.name
            is RibbonItem.Group -> ribbon.tabs.getOrNull(item.tab)?.groups?.getOrNull(item.group)?.name
            is RibbonItem.Button -> null
        }
        NameDialog(if (item is RibbonItem.Tab) "Nombre de la pestaña" else "Nombre del grupo", old.orEmpty(), onDismiss = { renaming = null }) { name ->
            renaming = null
            edit(item) { r ->
                when (item) {
                    is RibbonItem.Tab -> RibbonEdit.renameTab(r, item.tab, name)
                    is RibbonItem.Group -> RibbonEdit.renameGroup(r, item.tab, item.group, name)
                    is RibbonItem.Button -> r
                }
            }
        }
    }

    Text((if (quick) "Arrastra las herramientas a la barra rápida, o" else "Arrastra las herramientas a la cinta, o") + " elige una a cada lado y pulsa Añadir. Con el dedo, mantén pulsado antes de arrastrar.", style = MaterialTheme.typography.bodySmall)
    var box by remember { mutableStateOf<LayoutCoordinates?>(null) }
    AutoScroll(drag, ribbonScroll)
    // Lo que se acaba de crear, añadir o mover queda a la vista.
    LaunchedEffect(chosen) {
        val at = items.indexOf(chosen ?: return@LaunchedEffect)
        val shown = ribbonScroll.layoutInfo.visibleItemsInfo
        val end = ribbonScroll.layoutInfo.viewportEndOffset
        if (shown.none { it.index == at && it.offset >= 0 && it.offset + it.size <= end }) ribbonScroll.animateScrollToItem((at - 2).coerceAtLeast(0))
    }
    Box(
        Modifier.fillMaxWidth().onGloballyPositioned { box = it }.pointerInput(Unit) {
            tabGestures(
                onMenu = {},
                onDown = { p ->
                    val at = box?.localToRoot(p) ?: p
                    drag.start = when {
                        drag.commandList.contains(at) -> drag.commands.entries.firstOrNull { it.value.contains(at) }?.let { RibbonLoad.Command(it.key) }
                        drag.ribbonList.contains(at) -> drag.items.entries.firstOrNull { it.value.contains(at) }?.key
                            ?.takeIf { it != RibbonItem.Tab(ButtonPlace.QUICK) }?.let { RibbonLoad.Item(it) }
                        else -> null
                    }
                },
                onMove = { p ->
                    val load = drag.start
                    if (load != null) {
                        drag.load = load
                        drag.moveTo(box?.localToRoot(p) ?: p, 14.dp.toPx())
                        val item = (load as? RibbonLoad.Item)?.item
                        drag.removing = item is RibbonItem.Button && drag.commandList.contains(drag.at)
                    }
                },
                onEnd = { dropped ->
                    val load = drag.load
                    val over = drag.over
                    if (dropped && load != null) {
                        val item = (load as? RibbonLoad.Item)?.item
                        if (drag.removing && item is RibbonItem.Button) edit(null) { RibbonEdit.remove(it, item.place) }
                        else if (over != null) edit(null) { dropOnRibbon(it, load, over.first, over.second, open) ?: it }
                    }
                    drag.end()
                },
            )
        },
    ) {
        BoxWithConstraints {
            // En una ventana estrecha (tablet en vertical), una lista encima de la otra.
            val wide = maxWidth >= 460.dp
            val commands: @Composable (Modifier, Dp) -> Unit = { m, h ->
                Column(m, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Todas las herramientas", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("buscarHerramienta"), singleLine = true, placeholder = { Text("Buscar") })
                    CommandList(state, searchCommands(all, query), command, drag, Modifier.fillMaxWidth().height(h)) { command = it }
                }
            }
            val tabs: @Composable (Modifier, Dp) -> Unit = { m, h ->
                Column(m, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (quick) "Barra rápida" else "Pestañas y grupos", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    RibbonList(state, ribbon, items, open, chosen, drag, ribbonScroll, Modifier.fillMaxWidth().height(h)) { item ->
                        // Un clic en una pestaña la elige y la despliega, o la recoge si ya estaba elegida.
                        if (item is RibbonItem.Tab && !quick) open = if (open == item.tab && selected == item) null else item.tab
                        selected = item
                    }
                }
            }
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                commands(Modifier.weight(1f), growingHeight(150))
                tabs(Modifier.weight(1f), growingHeight(210))
            } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                commands(Modifier, 130.dp)
                tabs(Modifier, growingHeight(220))
            }
        }
        // Lo que se arrastra, junto al puntero.
        drag.load?.let { load ->
            val p = box?.takeIf { it.isAttached }?.localToRoot(Offset.Zero) ?: Offset.Zero
            Surface(
                Modifier.offset { IntOffset((drag.at.x - p.x).roundToInt() + 12.dp.roundToPx(), (drag.at.y - p.y).roundToInt() + 8.dp.roundToPx()) },
                shape = RoundedCornerShape(6.dp),
                color = LocalAppTheme.current.of(com.procesadortexto.shared.config.ThemeColor.DROP),
                shadowElevation = 6.dp,
            ) {
                Text((if (drag.removing) "Quitar: " else "") + loadName(current, load), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), maxLines = 1, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        @Composable
        fun action(label: String, enabled: Boolean, onClick: () -> Unit) = TextButton(enabled = enabled, onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(label, maxLines = 1, softWrap = false) }
        val target = when (chosen) {
            is RibbonItem.Button -> chosen.place.copy(index = chosen.place.index + 1)
            is RibbonItem.Group -> ButtonPlace(chosen.tab, chosen.group, ribbon.tabs[chosen.tab].groups[chosen.group].commands.size)
            is RibbonItem.Tab -> endOf(ribbon, chosen.tab, first = false)
            null -> open?.takeIf { quick || it < ribbon.tabs.size }?.let { endOf(ribbon, it, first = false) }
        }
        val picked = command
        action("Añadir", picked != null && target != null && RibbonEdit.add(ribbon, picked, target) !== ribbon) {
            if (picked != null && target != null) edit(RibbonItem.Button(target)) { RibbonEdit.add(it, picked, target) }
        }
        action(if (chosen is RibbonItem.Tab || chosen is RibbonItem.Group) "Borrar" else "Quitar", canDelete(ribbon, chosen)) {
            when (chosen) {
                is RibbonItem.Button -> edit(null) { RibbonEdit.remove(it, chosen.place) }
                is RibbonItem.Group -> edit(null) { RibbonEdit.removeGroup(it, chosen.tab, chosen.group) }
                is RibbonItem.Tab -> {
                    if (open == chosen.tab) open = null else open?.let { if (it > chosen.tab) open = it - 1 }
                    edit(null) { RibbonEdit.removeTab(it, chosen.tab) }
                }
                null -> {}
            }
        }
        for (forward in listOf(false, true)) {
            val next = chosen?.let { step(ribbon, it, forward) }
            action(if (forward) "Bajar" else "Subir", next != null) {
                if (next != null) {
                    if (chosen is RibbonItem.Tab && next.first is RibbonItem.Tab) {
                        // La pestaña desplegada sigue siendo la misma.
                        val to = (next.first as RibbonItem.Tab).tab
                        open = when (open) {
                            chosen.tab -> to
                            to -> chosen.tab
                            else -> open
                        }
                    }
                    edit(next.first) { next.second }
                }
            }
        }
        if (!quick) action("Cambiar nombre…", chosen is RibbonItem.Group || chosen is RibbonItem.Tab && chosen.tab != ButtonPlace.QUICK) { renaming = chosen }
        if (!quick) action("Pestaña nueva", true) {
            // Detrás de la elegida o, sin ninguna, detrás de la última que se ve siempre.
            val tab = tabOf(chosen).takeIf { it != null && it >= 0 }
            val at = (tab ?: ribbon.tabs.indexOfLast { it.context == null }) + 1
            open = at
            edit(RibbonItem.Tab(at)) { RibbonEdit.addTab(it, RibbonEdit.NEW_TAB, at) }
        }
        val groupTab = (tabOf(chosen) ?: open)?.takeIf { it in ribbon.tabs.indices }
        if (!quick) action("Grupo nuevo", groupTab != null) {
            if (groupTab != null) {
                val at = when (chosen) {
                    is RibbonItem.Group -> chosen.group + 1
                    is RibbonItem.Button -> chosen.place.group + 1
                    else -> ribbon.tabs[groupTab].groups.size
                }
                open = groupTab
                edit(RibbonItem.Group(groupTab, at)) { RibbonEdit.addGroup(it, groupTab, RibbonEdit.NEW_GROUP, at) }
            }
        }
        action(if (quick) "Restaurar la barra rápida original…" else "Restaurar la cinta original…", true) { confirmRestore = true }
    }
    if (chosen is RibbonItem.Tab && ribbon.tabs.getOrNull(chosen.tab)?.context != null) {
        Text("Esta pestaña solo sale cuando hace falta (en una tabla, una imagen o un encabezado) y no se puede borrar.", style = MaterialTheme.typography.bodySmall)
    }
}

private fun tabOf(item: RibbonItem?): Int? = when (item) {
    is RibbonItem.Tab -> item.tab
    is RibbonItem.Group -> item.tab
    is RibbonItem.Button -> item.place.tab
    null -> null
}

private fun canDelete(r: RibbonConfig, item: RibbonItem?): Boolean = when (item) {
    null -> false
    is RibbonItem.Tab -> item.tab != ButtonPlace.QUICK && RibbonEdit.canRemoveTab(r, item.tab)
    else -> true
}

/** Lo que queda al mover [item] un paso, y su sitio nuevo; null si no puede moverse. */
internal fun step(r: RibbonConfig, item: RibbonItem, forward: Boolean): Pair<RibbonItem, RibbonConfig>? {
    val d = if (forward) 1 else -1
    return when (item) {
        is RibbonItem.Tab -> if (item.tab == ButtonPlace.QUICK || item.tab + d !in r.tabs.indices) null
            else RibbonItem.Tab(item.tab + d) to RibbonEdit.moveTab(r, item.tab, item.tab + d)
        is RibbonItem.Group -> if (item.group + d !in r.tabs[item.tab].groups.indices) null
            else RibbonItem.Group(item.tab, item.group + d) to RibbonEdit.moveGroup(r, item.tab, item.group, item.tab, if (forward) item.group + 2 else item.group - 1)
        is RibbonItem.Button -> RibbonEdit.nextPlace(r, item.place, forward)?.let { RibbonItem.Button(it) to RibbonEdit.shift(r, item.place, forward) }
    }
}

private fun loadName(r: RibbonConfig, load: RibbonLoad): String = when (load) {
    is RibbonLoad.Command -> CommandCatalog.info(load.id)?.label ?: load.id
    is RibbonLoad.Item -> itemName(r, load.item)
}

private fun itemName(r: RibbonConfig, item: RibbonItem): String = when (item) {
    is RibbonItem.Tab -> if (item.tab == ButtonPlace.QUICK) "Barra rápida" else r.tabs.getOrNull(item.tab)?.name.orEmpty()
    is RibbonItem.Group -> r.tabs.getOrNull(item.tab)?.groups?.getOrNull(item.group)?.name.orEmpty()
    is RibbonItem.Button -> RibbonEdit.commandAt(r, item.place)?.let { CommandCatalog.info(it)?.label ?: it }.orEmpty()
}

/** Desliza la lista de la cinta mientras lo que se arrastra está en uno de sus extremos. */
@Composable
private fun AutoScroll(drag: RibbonDrag, list: LazyListState) {
    val density = LocalDensity.current
    val way = drag.scrolling
    LaunchedEffect(way) {
        val step = with(density) { 6.dp.toPx() } * way
        // Al llegar al final de la lista se para sola.
        while (way != 0 && list.scrollBy(step) != 0f) {
            withFrameNanos { }
            drag.findOver()
        }
    }
}

@Composable
private fun CommandList(state: AppState, commands: List<CommandInfo>, chosen: String?, drag: RibbonDrag, modifier: Modifier, onChoose: (String) -> Unit) {
    val list = rememberLazyListState()
    LazyColumn(
        modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant).onGloballyPositioned { drag.commandList = it.boundsInRoot() }
            .mouseWheel(list).testTag("todasLasHerramientas"),
        list,
    ) {
        if (commands.isEmpty()) item { Text("Ninguna herramienta se llama así.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall) }
        items(commands, key = { it.id }) { c ->
            DisposableEffect(c.id) { onDispose { drag.commands.remove(c.id) } }
            Line(state, c.label, c.id, 8.dp, c.id == chosen, Modifier.onGloballyPositioned { drag.commands[c.id] = it.boundsInRoot() }) { onChoose(c.id) }
        }
    }
}

@Composable
private fun RibbonList(
    state: AppState, ribbon: RibbonConfig, items: List<RibbonItem>, open: Int?, chosen: RibbonItem?,
    drag: RibbonDrag, list: LazyListState, modifier: Modifier, onChoose: (RibbonItem) -> Unit,
) {
    LazyColumn(
        modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant).onGloballyPositioned { drag.ribbonList = it.boundsInRoot() }
            .mouseWheel(list).testTag("listaCinta"),
        list,
    ) {
        items(items) { item ->
            DisposableEffect(item) { onDispose { drag.items.remove(item) } }
            val mark = MaterialTheme.colorScheme.primary
            val place = Modifier.onGloballyPositioned { drag.items[item] = it.boundsInRoot() }
                // Raya donde caerá lo que se arrastra.
                .drawWithContent {
                    drawContent()
                    val over = drag.over
                    if (over != null && over.first == item) {
                        val y = if (over.second) size.height - 1.dp.toPx() else 1.dp.toPx()
                        drawLine(mark, Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
                    }
                }
            val name = itemName(ribbon, item)
            when (item) {
                is RibbonItem.Tab -> Line(state, (if (item.tab == open) "▾ " else "▸ ") + name, null, 6.dp, item == chosen, place, bold = true) { onChoose(item) }
                is RibbonItem.Group -> Line(state, name, null, 24.dp, item == chosen, place, color = MaterialTheme.colorScheme.onSurfaceVariant) { onChoose(item) }
                is RibbonItem.Button -> Line(state, name, RibbonEdit.commandAt(ribbon, item.place), 36.dp, item == chosen, place) { onChoose(item) }
            }
        }
    }
}

/** Línea de una de las dos listas: icono (si es una herramienta) y nombre. */
@Composable
private fun Line(
    state: AppState, name: String, command: String?, start: Dp, chosen: Boolean, modifier: Modifier,
    bold: Boolean = false, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick)
            .background(if (chosen) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent).padding(start = start, end = 6.dp).height(if (state.ui.touchMode) 40.dp else 30.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (command != null) Box(Modifier.width(28.dp)) { MenuIcon(state, command, 20.dp) }
        Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.Bold else null, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pide un nombre; Intro lo acepta. */
@Composable
internal fun NameDialog(title: String, name: String, onDismiss: () -> Unit, onAccept: (String) -> Unit) {
    var text by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(name, androidx.compose.ui.text.TextRange(0, name.length))) }
    val focus = remember { FocusRequester() }
    val accept = { if (text.text.isBlank()) onDismiss() else onAccept(text.text) }
    MovableDialog(
        title = title,
        onDismiss = onDismiss,
        onConfirm = accept,
        maxWidth = 400,
        pinnable = false,
        buttons = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
            TextButton(enabled = text.text.isNotBlank(), onClick = accept) { Text("Aceptar") }
        },
    ) {
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus).testTag("nombreCinta"), singleLine = true)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
