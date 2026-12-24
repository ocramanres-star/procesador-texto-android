package com.procesadortexto.shared.config

/**
 * Sitio de un botón: pestaña (número en [RibbonConfig.tabs], o [QUICK] para la barra rápida),
 * grupo y posición dentro del grupo.
 */
data class ButtonPlace(val tab: Int, val group: Int, val index: Int) {
    val isQuick: Boolean get() = tab == QUICK

    companion object {
        const val QUICK = -1

        fun quick(index: Int) = ButtonPlace(QUICK, 0, index)
    }
}

/**
 * Cambios de la cinta hechos desde la app (RF-061): clic derecho en una herramienta y Opciones >
 * Cinta. Cada operación devuelve una cinta nueva, o la misma si no hay nada que cambiar.
 */
object RibbonEdit {
    private fun RibbonConfig.with(quickAccess: List<String> = this.quickAccess, tabs: List<RibbonTab> = this.tabs) =
        RibbonConfig(quickAccess, tabs, version, icons)

    private fun <T> List<T>.replaced(i: Int, value: T): List<T> = mapIndexed { k, x -> if (k == i) value else x }

    private fun <T> List<T>.inserted(i: Int, value: T): List<T> = i.coerceIn(0, size).let { take(it) + value + drop(it) }

    private fun <T> List<T>.moved(from: Int, to: Int): List<T> {
        if (from !in indices || to !in indices || from == to) return this
        val x = this[from]
        return filterIndexed { k, _ -> k != from }.inserted(to, x)
    }

    /** Botones del grupo (o de la barra rápida) de [p]; null si ese grupo no existe. */
    private fun RibbonConfig.commandsAt(p: ButtonPlace): List<String>? =
        if (p.isQuick) quickAccess else tabs.getOrNull(p.tab)?.groups?.getOrNull(p.group)?.commands

    private fun RibbonConfig.withCommands(p: ButtonPlace, commands: List<String>): RibbonConfig {
        if (p.isQuick) return with(quickAccess = commands)
        val t = tabs[p.tab]
        return with(tabs = tabs.replaced(p.tab, RibbonTab(t.name, t.groups.replaced(p.group, RibbonGroup(t.groups[p.group].name, commands)), t.context)))
    }

    fun commandAt(r: RibbonConfig, p: ButtonPlace): String? = r.commandsAt(p)?.getOrNull(p.index)

    fun remove(r: RibbonConfig, p: ButtonPlace): RibbonConfig {
        val list = r.commandsAt(p) ?: return r
        return if (p.index !in list.indices) r else r.withCommands(p, list.filterIndexed { i, _ -> i != p.index })
    }

    /** Pone [command] en [at]. Un grupo no repite herramienta: si ya la tiene, la cinta no cambia. */
    fun add(r: RibbonConfig, command: String, at: ButtonPlace): RibbonConfig {
        val list = r.commandsAt(at) ?: return r
        return if (command in list) r else r.withCommands(at, list.inserted(at.index, command))
    }

    /** Lleva el botón de [from] a [to]; [to] se cuenta con el botón todavía en su sitio. */
    fun move(r: RibbonConfig, from: ButtonPlace, to: ButtonPlace): RibbonConfig {
        val command = commandAt(r, from) ?: return r
        val sameGroup = from.tab == to.tab && (from.isQuick || from.group == to.group)
        if (!sameGroup) {
            val target = r.commandsAt(to) ?: return r
            return if (command in target) r else add(remove(r, from), command, to)
        }
        val list = r.commandsAt(from)!!
        val at = if (to.index > from.index) to.index - 1 else to.index
        return if (at == from.index) r else r.withCommands(from, list.moved(from.index, at.coerceIn(list.indices)))
    }

    /** Sitio al que pasa el botón de [p] al moverlo un paso; en el extremo de un grupo salta al de al lado. */
    private fun shifted(r: RibbonConfig, p: ButtonPlace, forward: Boolean): ButtonPlace? {
        val list = r.commandsAt(p) ?: return null
        val command = list.getOrNull(p.index) ?: return null
        if (forward && p.index < list.size - 1) return p.copy(index = p.index + 2)
        if (!forward && p.index > 0) return p.copy(index = p.index - 1)
        if (p.isQuick) return null
        val groups = r.tabs[p.tab].groups
        val step = if (forward) 1 else -1
        var g = p.group + step
        // Los grupos vacíos no se ven en la cinta, y uno que ya tiene la herramienta no la repite.
        while (g in groups.indices && (groups[g].commands.isEmpty() || command in groups[g].commands)) g += step
        if (g !in groups.indices) return null
        return ButtonPlace(p.tab, g, if (forward) 0 else groups[g].commands.size)
    }

    /** Sitio en el que queda el botón de [p] tras [shift]; null si no puede moverse más. */
    fun nextPlace(r: RibbonConfig, p: ButtonPlace, forward: Boolean): ButtonPlace? =
        shifted(r, p, forward)?.let { if (it.group == p.group && it.index > p.index) it.copy(index = it.index - 1) else it }

    fun canShift(r: RibbonConfig, p: ButtonPlace, forward: Boolean): Boolean = shifted(r, p, forward) != null

    fun shift(r: RibbonConfig, p: ButtonPlace, forward: Boolean): RibbonConfig = shifted(r, p, forward)?.let { move(r, p, it) } ?: r

    /** Añade [command] al final de la barra rápida o, si ya está, lo quita. */
    fun toggleQuick(r: RibbonConfig, command: String): RibbonConfig =
        r.with(quickAccess = if (command in r.quickAccess) r.quickAccess - command else r.quickAccess + command)

    /** [name], o "[name] 2", "[name] 3"… si ya está en [used]: dos pestañas no se llaman igual. */
    private fun unique(name: String, used: List<String>): String {
        if (name !in used) return name
        var n = 2
        while ("$name $n" in used) n++
        return "$name $n"
    }

    fun addTab(r: RibbonConfig, name: String, at: Int = r.tabs.size): RibbonConfig =
        r.with(tabs = r.tabs.inserted(at, RibbonTab(unique(name, r.tabs.map { it.name }), listOf(RibbonGroup(NEW_GROUP, emptyList())))))

    fun renameTab(r: RibbonConfig, tab: Int, name: String): RibbonConfig {
        val t = r.tabs.getOrNull(tab) ?: return r
        val clean = name.trim()
        if (clean.isEmpty() || clean == t.name) return r
        val others = r.tabs.filterIndexed { i, _ -> i != tab }.map { it.name }
        val new = unique(clean, others)
        return r.with(tabs = r.tabs.replaced(tab, RibbonTab(new, t.groups, t.context))).withRenamedTabIcon(t.name, new)
    }

    /**
     * Se puede borrar una pestaña mientras quede otra de las que se ven siempre. Las de contexto
     * (Tabla, imagen, encabezado) no se borran: solo salen cuando hacen falta.
     */
    fun canRemoveTab(r: RibbonConfig, tab: Int): Boolean =
        r.tabs.getOrNull(tab)?.context == null && r.tabs.count { it.context == null } > 1

    fun removeTab(r: RibbonConfig, tab: Int): RibbonConfig =
        if (tab !in r.tabs.indices || !canRemoveTab(r, tab)) r else r.with(tabs = r.tabs.filterIndexed { i, _ -> i != tab })

    fun moveTab(r: RibbonConfig, from: Int, to: Int): RibbonConfig {
        val tabs = r.tabs.moved(from, to)
        return if (tabs === r.tabs) r else r.with(tabs = tabs)
    }

    private fun RibbonConfig.withGroups(tab: Int, groups: List<RibbonGroup>): RibbonConfig =
        with(tabs = tabs.replaced(tab, RibbonTab(tabs[tab].name, groups, tabs[tab].context)))

    fun addGroup(r: RibbonConfig, tab: Int, name: String, at: Int = Int.MAX_VALUE): RibbonConfig {
        val t = r.tabs.getOrNull(tab) ?: return r
        return r.withGroups(tab, t.groups.inserted(at, RibbonGroup(unique(name, t.groups.map { it.name }), emptyList())))
    }

    fun renameGroup(r: RibbonConfig, tab: Int, group: Int, name: String): RibbonConfig {
        val t = r.tabs.getOrNull(tab) ?: return r
        val g = t.groups.getOrNull(group) ?: return r
        val clean = name.trim()
        if (clean.isEmpty() || clean == g.name) return r
        return r.withGroups(tab, t.groups.replaced(group, RibbonGroup(clean, g.commands)))
    }

    fun removeGroup(r: RibbonConfig, tab: Int, group: Int): RibbonConfig {
        val t = r.tabs.getOrNull(tab) ?: return r
        return if (group !in t.groups.indices) r else r.withGroups(tab, t.groups.filterIndexed { i, _ -> i != group })
    }

    /** Lleva un grupo a otra posición, en su pestaña o en otra; [toGroup] se cuenta con el grupo aún en su sitio. */
    fun moveGroup(r: RibbonConfig, tab: Int, group: Int, toTab: Int, toGroup: Int): RibbonConfig {
        val from = r.tabs.getOrNull(tab) ?: return r
        val g = from.groups.getOrNull(group) ?: return r
        val target = r.tabs.getOrNull(toTab) ?: return r
        if (tab == toTab) {
            val at = (if (toGroup > group) toGroup - 1 else toGroup).coerceIn(from.groups.indices)
            return if (at == group) r else r.withGroups(tab, from.groups.moved(group, at))
        }
        return removeGroup(r, tab, group).withGroups(toTab, target.groups.inserted(toGroup, g))
    }

    /** true si las dos cintas tienen la misma barra rápida, pestañas, grupos y botones (sin mirar los iconos). */
    fun sameButtons(a: RibbonConfig, b: RibbonConfig): Boolean =
        a.quickAccess == b.quickAccess && a.tabs.size == b.tabs.size && a.tabs.zip(b.tabs).all { (x, y) ->
            x.name == y.name && x.context == y.context && x.groups.map { it.name to it.commands } == y.groups.map { it.name to it.commands }
        }

    /**
     * Texto de cinta.json con la barra rápida, las pestañas de [r] y los iconos de estas; lo demás
     * (los iconos de las herramientas, los comentarios de la cabecera) se queda como estaba. "version" pasa a la actual para que no vuelvan los
     * botones que se han quitado.
     */
    fun write(text: String, r: RibbonConfig): String {
        var t = JsonText.setMember(text, listOf("version"), RibbonConfig.CURRENT_VERSION)
        t = JsonText.setMember(t, listOf("barraRapida"), r.quickAccess)
        val icons = RibbonConfig.parse(Json.parse(text)).icons
        for (key in (icons.keys + r.icons.keys).filter { RibbonConfig.tabOfIcon(it) != null }) {
            if (icons[key] != r.icons[key]) t = JsonText.setMember(t, listOf("iconos", key), r.icons[key])
        }
        return JsonText.setMember(
            t, listOf("pestanas"),
            r.tabs.map { tab ->
                linkedMapOf<String, Any?>("nombre" to tab.name).apply {
                    if (tab.context != null) put("contexto", tab.context)
                    put("grupos", tab.groups.map { linkedMapOf("nombre" to it.name, "botones" to it.commands) })
                }
            },
        )
    }

    /** La cinta de fábrica, con todos los botones de esta versión. */
    fun factory(): RibbonConfig = RibbonConfig.parse(Json.parse(Defaults.CINTA)).withNewButtons()

    const val NEW_TAB = "Pestaña nueva"
    const val NEW_GROUP = "Grupo nuevo"
}
