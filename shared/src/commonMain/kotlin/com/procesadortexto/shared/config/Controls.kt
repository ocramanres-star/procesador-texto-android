package com.procesadortexto.shared.config

/** Lo que puede hacer un gesto en el documento (RF-065). */
enum class GestureAction(val id: String, val label: String) {
    NONE("nada", "Nada"),
    MENU("menu", "Menú contextual"),
    WORD("palabra", "Seleccionar la palabra"),
    LINE("linea", "Seleccionar la línea"),
    PASTE("pegar", "Pegar"),
}

/** El dedo, en modo táctil (RF-048). Tiempos en milisegundos. */
data class TouchControls(
    val hold: GestureAction = GestureAction.WORD,
    val double: GestureAction = GestureAction.NONE,
    /** Ocram, 2026-12-27. */
    val triple: GestureAction = GestureAction.LINE,
    val twoFingers: GestureAction = GestureAction.MENU,
    /** Separar o juntar dos dedos cambia el zoom (RF-052). */
    val pinchZoom: Boolean = true,
    val holdMs: Int = 300,
    val doubleMs: Int = 300,
)

data class MouseControls(
    val right: GestureAction = GestureAction.MENU,
    val middle: GestureAction = GestureAction.NONE,
    /** Ctrl + rueda cambia el zoom (RF-036). */
    val wheelZoom: Boolean = true,
    val doubleMs: Int = 500,
    /** Lo que hay que mover el ratón con el botón pulsado para empezar a seleccionar o arrastrar, en dp. */
    val dragDp: Int = 0,
)

data class PenControls(
    /** La punta hace lo mismo que el ratón (arrastrar selecciona) o que el dedo (arrastrar desplaza). */
    val asMouse: Boolean = true,
    /** Tocar con el botón del lápiz pulsado. */
    val button: GestureAction = GestureAction.MENU,
    /** Mantener la punta quieta; solo cuando se comporta como el dedo. */
    val hold: GestureAction = GestureAction.WORD,
    /** Al acercar el lápiz sin tocar, hace de cursor. */
    val hover: Boolean = true,
    val holdMs: Int = 300,
    val doubleMs: Int = 500,
    val dragDp: Int = 4,
)

/** Controles (RF-065, Opciones > Controles): sección "controles" de interfaz.json. */
data class Controls(
    val touch: TouchControls = TouchControls(),
    val mouse: MouseControls = MouseControls(),
    val pen: PenControls = PenControls(),
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "tactil" to linkedMapOf(
            "mantenerPulsado" to touch.hold.id, "dobleToque" to touch.double.id, "tripleToque" to touch.triple.id, "dosDedos" to touch.twoFingers.id,
            "zoomConPellizco" to touch.pinchZoom, "tiempoMantener" to touch.holdMs, "tiempoDoble" to touch.doubleMs,
        ),
        "raton" to linkedMapOf(
            "botonDerecho" to mouse.right.id, "botonCentral" to mouse.middle.id, "zoomConRueda" to mouse.wheelZoom,
            "tiempoDoble" to mouse.doubleMs, "distanciaArrastrar" to mouse.dragDp,
        ),
        "lapiz" to linkedMapOf(
            "comoRaton" to pen.asMouse, "conBoton" to pen.button.id, "mantenerPulsado" to pen.hold.id, "cursorAlAcercar" to pen.hover,
            "tiempoMantener" to pen.holdMs, "tiempoDoble" to pen.doubleMs, "distanciaArrastrar" to pen.dragDp,
        ),
    )

    companion object {
        val HOLD_MS = 200..1500
        val DOUBLE_MS = 150..900
        val DRAG_DP = 0..40

        fun parse(json: Any?): Controls {
            if (json == null) return Controls()
            val root = json.asObject("\"controles\"")
            fun section(name: String) = Reader(name, (root[name] ?: emptyMap<String, Any?>()).asObject("\"$name\" de \"controles\""))
            val t = TouchControls()
            val m = MouseControls()
            val p = PenControls()
            return Controls(
                section("tactil").run {
                    TouchControls(
                        action("mantenerPulsado", t.hold), action("dobleToque", t.double), action("tripleToque", t.triple), action("dosDedos", t.twoFingers),
                        flag("zoomConPellizco", t.pinchZoom), number("tiempoMantener", t.holdMs, HOLD_MS), number("tiempoDoble", t.doubleMs, DOUBLE_MS),
                    )
                },
                section("raton").run {
                    MouseControls(
                        action("botonDerecho", m.right), action("botonCentral", m.middle), flag("zoomConRueda", m.wheelZoom),
                        number("tiempoDoble", m.doubleMs, DOUBLE_MS), number("distanciaArrastrar", m.dragDp, DRAG_DP),
                    )
                },
                section("lapiz").run {
                    PenControls(
                        flag("comoRaton", p.asMouse), action("conBoton", p.button), action("mantenerPulsado", p.hold), flag("cursorAlAcercar", p.hover),
                        number("tiempoMantener", p.holdMs, HOLD_MS), number("tiempoDoble", p.doubleMs, DOUBLE_MS), number("distanciaArrastrar", p.dragDp, DRAG_DP),
                    )
                },
            )
        }
    }

    private class Reader(val section: String, val o: Map<String, Any?>) {
        fun action(key: String, def: GestureAction): GestureAction {
            val v = o[key] ?: return def
            return GestureAction.entries.firstOrNull { it.id == v } ?: throw ConfigException("\"$key\" de \"$section\" debe ser uno de: ${GestureAction.entries.joinToString(", ") { it.id }}")
        }

        fun flag(key: String, def: Boolean): Boolean = (o[key] ?: def) as? Boolean ?: throw ConfigException("\"$key\" de \"$section\" debe ser true o false")

        fun number(key: String, def: Int, range: IntRange): Int {
            val v = o[key] ?: return def
            val n = (v as? Double)?.toInt() ?: throw ConfigException("\"$key\" de \"$section\" debe ser un número")
            if (n !in range) throw ConfigException("\"$key\" de \"$section\" debe estar entre ${range.first} y ${range.last}")
            return n
        }
    }
}
