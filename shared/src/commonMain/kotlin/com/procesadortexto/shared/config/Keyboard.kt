package com.procesadortexto.shared.config

/**
 * Una distribución de teclado (RF-024, RF-025): qué escribe cada tecla física según su
 * posición (nombres de posición estándar: "KeyQ", "Digit1", "Semicolon", "IntlBackslash"…),
 * sola, con Mayús y con AltGr; y las teclas muertas para los acentos.
 */
class KeyboardLayout(
    val id: String,
    val name: String,
    /** posición → [normal, Mayús, AltGr, Mayús+AltGr]; "" = no escribe nada. */
    val keys: Map<String, List<String>>,
    /** tecla muerta (´) → (letra → letra acentuada). */
    val deadKeys: Map<String, Map<String, String>>,
    /**
     * "circunflejoDirecto" (por omisión, sí): Mayús+` escribe ^ al momento, sin esperar a la letra
     * siguiente, y el ˆ que mande el sistema (tecla muerta de Android) se escribe como ^.
     */
    val directCircumflex: Boolean = true,
) {
    /**
     * Texto que escribe la tecla en la posición [code], o null si la distribución no la
     * define (entonces se usa lo que diga el sistema).
     */
    fun charFor(code: String, shift: Boolean, altGr: Boolean, capsLock: Boolean): String? {
        val entry = keys[code]
        if (entry == null) {
            // Letras no listadas: la de la posición, con Mayús o Bloq Mayús.
            if (code.length == 4 && code.startsWith("Key") && !altGr) {
                val c = code[3]
                return if (shift != capsLock) c.uppercase() else c.lowercase()
            }
            if (code == "Space") return " "
            return null
        }
        val index = when {
            altGr && shift -> 3
            altGr -> 2
            shift -> 1
            else -> 0
        }
        var s = entry.getOrNull(index) ?: return if (altGr) "" else null
        // Bloq Mayús afecta a las letras (ñ, ç…), no a los símbolos.
        if (capsLock && !altGr && entry.size >= 2) {
            val lower = entry[0]
            val upper = entry[1]
            if (lower.length == 1 && lower[0].isLetter() && upper == lower.uppercase()) s = if (shift) lower else upper
        }
        return s
    }

    fun isDead(s: String): Boolean = s in deadKeys && !(directCircumflex && s == "^")

    /** Lo que escribe el sistema, con los cambios de la distribución (ˆ → ^). */
    fun normalize(s: String): String =
        if (directCircumflex && (CIRCUMFLEX_MODIFIER in s || s == COMBINING_CIRCUMFLEX)) {
            s.replace(COMBINING_CIRCUMFLEX, "^").replace(CIRCUMFLEX_MODIFIER, '^')
        } else s

    companion object {
        const val CIRCUMFLEX_MODIFIER = '\u02C6'
        const val COMBINING_CIRCUMFLEX = "\u0302"
    }
}

/** Combina teclas muertas con la letra siguiente: ´ + a = á; ´ + espacio = ´, como en Windows. */
class DeadKeyComposer {
    var pending: String? = null
        private set

    /** Devuelve el texto que hay que escribir ("" si hay que esperar a la tecla siguiente). */
    fun feed(s: String, layout: KeyboardLayout): String {
        val p = pending
        if (p == null) {
            if (layout.isDead(s)) {
                pending = s
                return ""
            }
            return s
        }
        pending = null
        layout.deadKeys[p]?.get(s)?.let { return it }
        return if (s == " ") p else p + s
    }

    fun reset() {
        pending = null
    }
}

/** teclado.json: distribuciones y la elegida en el menú (por omisión, español de España, RF-024). */
class KeyboardConfig(val active: String, val layouts: Map<String, KeyboardLayout>) {
    val current: KeyboardLayout? get() = layouts[active] ?: layouts.values.firstOrNull()

    companion object {
        fun parse(json: Any?): KeyboardConfig {
            val root = json.asObject("El archivo")
            val active = (root["distribucionActiva"] ?: "es-ES").asText("\"distribucionActiva\"")
            val layouts = LinkedHashMap<String, KeyboardLayout>()
            for ((id, v) in root["distribuciones"].asObject("\"distribuciones\"")) {
                val o = v.asObject("La distribución \"$id\"")
                val keys = LinkedHashMap<String, List<String>>()
                for ((code, list) in (o["teclas"] ?: emptyMap<String, Any?>()).asObject("\"teclas\" de \"$id\"")) {
                    keys[code] = list.asList("La tecla \"$code\"").map { it.asText("Cada valor de \"$code\"") }
                }
                val dead = LinkedHashMap<String, Map<String, String>>()
                for ((accent, table) in (o["acentos"] ?: emptyMap<String, Any?>()).asObject("\"acentos\" de \"$id\"")) {
                    dead[accent] = table.asObject("El acento \"$accent\"").mapValues { it.value.asText("\"$accent\" + \"${it.key}\"") }
                }
                val direct = when (val d = o["circunflejoDirecto"]) {
                    null -> true
                    is Boolean -> d
                    else -> throw ConfigException("\"circunflejoDirecto\" de \"$id\" tiene que ser true o false")
                }
                layouts[id] = KeyboardLayout(id, (o["nombre"] ?: id).asText("\"nombre\""), keys, dead, direct)
            }
            if (layouts.isEmpty()) throw ConfigException("no hay ninguna distribución")
            if (active !in layouts) throw ConfigException("la distribución activa \"$active\" no existe")
            return KeyboardConfig(active, layouts)
        }
    }
}
