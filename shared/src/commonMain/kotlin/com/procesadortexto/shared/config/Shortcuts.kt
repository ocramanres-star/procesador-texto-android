package com.procesadortexto.shared.config

/** Una combinación de teclas como "Ctrl+Mayús+8" (RF-023). [key] es el nombre canónico de la tecla. */
data class KeyChord(val ctrl: Boolean, val shift: Boolean, val alt: Boolean, val key: String) {
    override fun toString(): String = buildString {
        if (ctrl) append("Ctrl+")
        if (shift) append("Mayús+")
        if (alt) append("Alt+")
        append(key)
    }

    companion object {
        private val ALIASES = mapOf(
            "ENTER" to "Intro", "INTRO" to "Intro", "RETURN" to "Intro",
            "TAB" to "Tab", "TABULADOR" to "Tab",
            "SPACE" to "Espacio", "ESPACIO" to "Espacio",
            "DELETE" to "Supr", "SUPR" to "Supr", "SUPRIMIR" to "Supr",
            "BACKSPACE" to "Retroceso", "RETROCESO" to "Retroceso",
            "HOME" to "Inicio", "INICIO" to "Inicio", "END" to "Fin", "FIN" to "Fin",
            "PAGEUP" to "RePág", "REPÁG" to "RePág", "REPAG" to "RePág",
            "PAGEDOWN" to "AvPág", "AVPÁG" to "AvPág", "AVPAG" to "AvPág",
            "ESC" to "Esc", "ESCAPE" to "Esc", "INSERT" to "Insert", "INS" to "Insert",
        )

        /** Nombre canónico de una tecla escrita a mano, o null si no se reconoce. */
        fun canonicalKey(name: String): String? {
            val n = name.trim()
            if (n.length == 1 && (n[0].isLetterOrDigit())) return n.uppercase()
            val u = n.uppercase()
            ALIASES[u]?.let { return it }
            if (u.startsWith("F") && u.drop(1).toIntOrNull() in 1..12) return u
            return null
        }

        /** "Ctrl+Mayús+Intro" → KeyChord; lanza [ConfigException] si no se entiende. */
        fun parse(text: String): KeyChord {
            val parts = text.split('+').map { it.trim() }
            // "Ctrl++" no se admite: las teclas de símbolos no se usan en atajos todavía.
            if (parts.any { it.isEmpty() }) throw ConfigException("atajo \"$text\" no válido")
            var ctrl = false
            var shift = false
            var alt = false
            for (m in parts.dropLast(1)) {
                when (m.lowercase()) {
                    "ctrl", "control", "control izq", "ctrl izq" -> ctrl = true
                    "mayús", "mayus", "shift", "mayúsculas" -> shift = true
                    "alt" -> alt = true
                    else -> throw ConfigException("modificador \"$m\" no válido en \"$text\" (usa Ctrl, Mayús o Alt)")
                }
            }
            val key = canonicalKey(parts.last()) ?: throw ConfigException("tecla \"${parts.last()}\" no válida en \"$text\"")
            return KeyChord(ctrl, shift, alt, key)
        }
    }
}

/** atajos.json: cada comando con sus combinaciones de teclas (RF-023). */
class ShortcutConfig(val bindings: Map<String, List<KeyChord>>, val problems: List<String> = emptyList()) {
    private val byChord: Map<KeyChord, String> = buildMap {
        for ((cmd, chords) in bindings) for (c in chords) if (c !in this) put(c, cmd)
    }

    fun commandFor(chord: KeyChord): String? = byChord[chord]

    /** Texto del atajo para el tooltip de un botón ("Ctrl+N"). */
    fun label(command: String): String? = bindings[command]?.firstOrNull()?.toString()

    /**
     * Los comandos que el archivo no nombra (los de versiones nuevas) toman su atajo por omisión,
     * si esa combinación no la usa ya otro comando: un atajos.json antiguo no deja sin atajo a lo nuevo.
     */
    fun withMissingDefaults(defaults: ShortcutConfig): ShortcutConfig {
        val map = LinkedHashMap(bindings)
        for ((cmd, chords) in defaults.bindings) {
            if (cmd in map) continue
            val free = chords.filter { it !in byChord }
            if (free.isNotEmpty()) map[cmd] = free
        }
        return if (map.size == bindings.size) this else ShortcutConfig(map, problems)
    }

    companion object {
        fun parse(json: Any?): ShortcutConfig {
            val root = json.asObject("El archivo")
            val atajos = root["atajos"].asObject("\"atajos\"")
            val problems = ArrayList<String>()
            val map = LinkedHashMap<String, List<KeyChord>>()
            val used = HashMap<KeyChord, String>()
            for ((cmd, v) in atajos) {
                val texts = when (v) {
                    is String -> listOf(v)
                    is List<*> -> v.map { it.asText("El atajo de \"$cmd\"") }
                    else -> throw ConfigException("el atajo de \"$cmd\" debe ser un texto o una lista de textos")
                }
                val chords = ArrayList<KeyChord>()
                for (t in texts) {
                    try {
                        val c = KeyChord.parse(t)
                        used[c]?.let { other -> problems += "$t está asignado a \"$other\" y a \"$cmd\"; se usa el primero" }
                        used.getOrPut(c) { cmd }
                        chords += c
                    } catch (e: ConfigException) {
                        problems += e.message ?: t
                    }
                }
                map[cmd] = chords
            }
            return ShortcutConfig(map, problems)
        }
    }
}
