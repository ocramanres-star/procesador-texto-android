package com.procesadortexto.shared.config

/** Un símbolo o estructura de ecuación de simbolos.json (RF-020, RF-021, RF-022). */
data class EquationSymbol(
    /** Lo que se escribe en el formato lineal de la ecuación (⬚ = hueco por rellenar). */
    val text: String,
    /** Atajo de la autocorrección matemática ("\\alpha"), o "" si no tiene. */
    val shortcut: String,
    val name: String,
    /** Texto del botón del panel, si no es el propio símbolo. */
    val label: String? = null,
) {
    val buttonText: String get() = label ?: text
}

class EquationSymbolGroup(val name: String, val symbols: List<EquationSymbol>)

/**
 * simbolos.json: los símbolos y estructuras de las ecuaciones con su atajo. De aquí salen el
 * panel de ecuaciones y sus tooltips (RF-021), la autocorrección (RF-020) y el documento de
 * referencia (RF-022), así que los tres muestran siempre los mismos atajos.
 */
class EquationSymbolsConfig(val groups: List<EquationSymbolGroup>) {
    /** Atajo → texto que lo sustituye. */
    val shortcuts: Map<String, String> by lazy {
        val m = LinkedHashMap<String, String>()
        for (g in groups) for (s in g.symbols) if (s.shortcut.isNotEmpty() && s.shortcut !in m) m[s.shortcut] = s.text
        m
    }

    companion object {
        const val FILE = "simbolos.json"

        val DEFAULT: EquationSymbolsConfig by lazy { parse(Json.parse(DEFAULT_JSON)) }

        fun parse(json: Any?): EquationSymbolsConfig {
            val o = json.asObject("El archivo")
            val groups = o["grupos"].asList("\"grupos\"").mapIndexed { k, item ->
                val g = item.asObject("El grupo ${k + 1}")
                val name = g["nombre"].asText("En el grupo ${k + 1}, \"nombre\"")
                val symbols = g["simbolos"].asList("En el grupo \"$name\", \"simbolos\"").mapIndexed { n, s ->
                    val e = s.asObject("En el grupo \"$name\", el símbolo ${n + 1}")
                    val what = "En el grupo \"$name\", símbolo ${n + 1}"
                    val text = e["simbolo"].asText("$what, \"simbolo\"")
                    if (text.isEmpty()) throw ConfigException("$what, \"simbolo\" está vacío")
                    val shortcut = (e["atajo"] ?: "").asText("$what, \"atajo\"")
                    if (shortcut.isNotEmpty() && (!shortcut.startsWith("\\") || shortcut.length < 2 || !shortcut.drop(1).all { it.isLetter() })) {
                        throw ConfigException("$what, \"atajo\" debe empezar por \\ y llevar solo letras (p. ej. \"\\alpha\")")
                    }
                    EquationSymbol(text, shortcut, (e["nombre"] ?: "").asText("$what, \"nombre\""), (e["muestra"])?.asText("$what, \"muestra\""))
                }
                EquationSymbolGroup(name, symbols)
            }
            return EquationSymbolsConfig(groups)
        }

        internal val DEFAULT_JSON = """
{
  // Símbolos y estructuras de las ecuaciones (RF-020, RF-021, RF-022): de aquí salen el panel
  // de ecuaciones, sus tooltips, los atajos (\alpha + espacio) y el documento de referencia.
  // "simbolo" es lo que se escribe en el formato lineal (⬚ = hueco por rellenar); "muestra", el
  // texto del botón si no es el propio símbolo. Los atajos empiezan por \ y solo llevan letras.
  "version": 1,
  "grupos": [
    { "nombre": "Estructuras", "simbolos": [
      {"simbolo": "(⬚)/(⬚)", "atajo": "\\frac", "nombre": "Fracción", "muestra": "a/b"},
      {"simbolo": "⬚^⬚", "atajo": "\\sup", "nombre": "Superíndice", "muestra": "x²"},
      {"simbolo": "⬚_⬚", "atajo": "\\sub", "nombre": "Subíndice", "muestra": "xᵢ"},
      {"simbolo": "⬚_⬚^⬚", "atajo": "\\subsup", "nombre": "Subíndice y superíndice", "muestra": "xᵢ²"},
      {"simbolo": "√(⬚)", "atajo": "\\sqrt", "nombre": "Raíz cuadrada", "muestra": "√x"},
      {"simbolo": "√(⬚&⬚)", "atajo": "\\root", "nombre": "Raíz con índice", "muestra": "ⁿ√x"},
      {"simbolo": "∑_(⬚)^⬚▒⬚", "atajo": "\\sum", "nombre": "Sumatorio", "muestra": "∑"},
      {"simbolo": "∏_(⬚)^⬚▒⬚", "atajo": "\\prod", "nombre": "Productorio", "muestra": "∏"},
      {"simbolo": "∫_⬚^⬚▒⬚", "atajo": "\\int", "nombre": "Integral", "muestra": "∫"},
      {"simbolo": "∮▒⬚", "atajo": "\\oint", "nombre": "Integral de contorno", "muestra": "∮"},
      {"simbolo": "lim┬(⬚)⁡⬚", "atajo": "\\lim", "nombre": "Límite", "muestra": "lim"},
      {"simbolo": "(⬚)", "atajo": "\\paren", "nombre": "Paréntesis", "muestra": "( )"},
      {"simbolo": "[⬚]", "atajo": "\\brack", "nombre": "Corchetes", "muestra": "[ ]"},
      {"simbolo": "{⬚}", "atajo": "\\brace", "nombre": "Llaves", "muestra": "{ }"},
      {"simbolo": "|⬚|", "atajo": "\\abs", "nombre": "Valor absoluto", "muestra": "| |"},
      {"simbolo": "(■(⬚&⬚@⬚&⬚))", "atajo": "\\matrix", "nombre": "Matriz 2×2", "muestra": "(▦)"},
      {"simbolo": "{█(⬚@⬚)┤", "atajo": "\\cases", "nombre": "Casos", "muestra": "{ ⋮"},
      {"simbolo": "‾(⬚)", "atajo": "\\overbar", "nombre": "Barra encima", "muestra": "x̄"},
      {"simbolo": "⬚̂", "atajo": "\\hat", "nombre": "Acento circunflejo", "muestra": "x̂"},
      {"simbolo": "⬚̃", "atajo": "\\tilde", "nombre": "Tilde", "muestra": "x̃"},
      {"simbolo": "⬚̇", "atajo": "\\dot", "nombre": "Punto", "muestra": "ẋ"},
      {"simbolo": "⬚̈", "atajo": "\\ddot", "nombre": "Dos puntos", "muestra": "ẍ"},
      {"simbolo": "⬚⃗", "atajo": "\\vec", "nombre": "Vector", "muestra": "x⃗"},
      {"simbolo": "⏟(⬚)", "atajo": "\\underbrace", "nombre": "Llave inferior", "muestra": "⏟"},
      {"simbolo": "⏞(⬚)", "atajo": "\\overbrace", "nombre": "Llave superior", "muestra": "⏞"},
      {"simbolo": "▭(⬚)", "atajo": "\\rect", "nombre": "Recuadro", "muestra": "▭"}
    ] },
    { "nombre": "Griego", "simbolos": [
      {"simbolo": "α", "atajo": "\\alpha", "nombre": "alfa"},
      {"simbolo": "β", "atajo": "\\beta", "nombre": "beta"},
      {"simbolo": "γ", "atajo": "\\gamma", "nombre": "gamma"},
      {"simbolo": "δ", "atajo": "\\delta", "nombre": "delta"},
      {"simbolo": "ϵ", "atajo": "\\epsilon", "nombre": "épsilon"},
      {"simbolo": "ε", "atajo": "\\varepsilon", "nombre": "épsilon (variante)"},
      {"simbolo": "ζ", "atajo": "\\zeta", "nombre": "zeta"},
      {"simbolo": "η", "atajo": "\\eta", "nombre": "eta"},
      {"simbolo": "θ", "atajo": "\\theta", "nombre": "theta"},
      {"simbolo": "ϑ", "atajo": "\\vartheta", "nombre": "theta (variante)"},
      {"simbolo": "ι", "atajo": "\\iota", "nombre": "iota"},
      {"simbolo": "κ", "atajo": "\\kappa", "nombre": "kappa"},
      {"simbolo": "λ", "atajo": "\\lambda", "nombre": "lambda"},
      {"simbolo": "μ", "atajo": "\\mu", "nombre": "mu"},
      {"simbolo": "ν", "atajo": "\\nu", "nombre": "nu"},
      {"simbolo": "ξ", "atajo": "\\xi", "nombre": "xi"},
      {"simbolo": "π", "atajo": "\\pi", "nombre": "pi"},
      {"simbolo": "ϖ", "atajo": "\\varpi", "nombre": "pi (variante)"},
      {"simbolo": "ρ", "atajo": "\\rho", "nombre": "rho"},
      {"simbolo": "σ", "atajo": "\\sigma", "nombre": "sigma"},
      {"simbolo": "ς", "atajo": "\\varsigma", "nombre": "sigma final"},
      {"simbolo": "τ", "atajo": "\\tau", "nombre": "tau"},
      {"simbolo": "υ", "atajo": "\\upsilon", "nombre": "ípsilon"},
      {"simbolo": "ϕ", "atajo": "\\phi", "nombre": "fi"},
      {"simbolo": "φ", "atajo": "\\varphi", "nombre": "fi (variante)"},
      {"simbolo": "χ", "atajo": "\\chi", "nombre": "ji"},
      {"simbolo": "ψ", "atajo": "\\psi", "nombre": "psi"},
      {"simbolo": "ω", "atajo": "\\omega", "nombre": "omega"},
      {"simbolo": "Γ", "atajo": "\\Gamma", "nombre": "Gamma"},
      {"simbolo": "Δ", "atajo": "\\Delta", "nombre": "Delta"},
      {"simbolo": "Θ", "atajo": "\\Theta", "nombre": "Theta"},
      {"simbolo": "Λ", "atajo": "\\Lambda", "nombre": "Lambda"},
      {"simbolo": "Ξ", "atajo": "\\Xi", "nombre": "Xi"},
      {"simbolo": "Π", "atajo": "\\Pi", "nombre": "Pi"},
      {"simbolo": "Σ", "atajo": "\\Sigma", "nombre": "Sigma"},
      {"simbolo": "Υ", "atajo": "\\Upsilon", "nombre": "Ípsilon"},
      {"simbolo": "Φ", "atajo": "\\Phi", "nombre": "Fi"},
      {"simbolo": "Ψ", "atajo": "\\Psi", "nombre": "Psi"},
      {"simbolo": "Ω", "atajo": "\\Omega", "nombre": "Omega"}
    ] },
    { "nombre": "Operadores", "simbolos": [
      {"simbolo": "±", "atajo": "\\pm", "nombre": "más menos"},
      {"simbolo": "∓", "atajo": "\\mp", "nombre": "menos más"},
      {"simbolo": "×", "atajo": "\\times", "nombre": "por"},
      {"simbolo": "÷", "atajo": "\\div", "nombre": "entre"},
      {"simbolo": "⋅", "atajo": "\\cdot", "nombre": "punto"},
      {"simbolo": "∗", "atajo": "\\ast", "nombre": "asterisco"},
      {"simbolo": "∘", "atajo": "\\circ", "nombre": "composición"},
      {"simbolo": "∙", "atajo": "\\bullet", "nombre": "punto grueso"},
      {"simbolo": "∩", "atajo": "\\cap", "nombre": "intersección"},
      {"simbolo": "∪", "atajo": "\\cup", "nombre": "unión"},
      {"simbolo": "⊕", "atajo": "\\oplus", "nombre": "suma directa"},
      {"simbolo": "⊗", "atajo": "\\otimes", "nombre": "producto tensorial"},
      {"simbolo": "∧", "atajo": "\\wedge", "nombre": "y lógico"},
      {"simbolo": "∨", "atajo": "\\vee", "nombre": "o lógico"},
      {"simbolo": "¬", "atajo": "\\neg", "nombre": "negación"},
      {"simbolo": "∖", "atajo": "\\setminus", "nombre": "diferencia"}
    ] },
    { "nombre": "Relaciones", "simbolos": [
      {"simbolo": "≤", "atajo": "\\le", "nombre": "menor o igual"},
      {"simbolo": "≥", "atajo": "\\ge", "nombre": "mayor o igual"},
      {"simbolo": "≠", "atajo": "\\ne", "nombre": "distinto"},
      {"simbolo": "≈", "atajo": "\\approx", "nombre": "aproximadamente"},
      {"simbolo": "≡", "atajo": "\\equiv", "nombre": "idéntico"},
      {"simbolo": "∼", "atajo": "\\sim", "nombre": "semejante"},
      {"simbolo": "≃", "atajo": "\\simeq", "nombre": "asintóticamente igual"},
      {"simbolo": "≅", "atajo": "\\cong", "nombre": "congruente"},
      {"simbolo": "∝", "atajo": "\\propto", "nombre": "proporcional"},
      {"simbolo": "≪", "atajo": "\\ll", "nombre": "mucho menor"},
      {"simbolo": "≫", "atajo": "\\gg", "nombre": "mucho mayor"},
      {"simbolo": "∈", "atajo": "\\in", "nombre": "pertenece"},
      {"simbolo": "∉", "atajo": "\\notin", "nombre": "no pertenece"},
      {"simbolo": "∋", "atajo": "\\ni", "nombre": "contiene"},
      {"simbolo": "⊂", "atajo": "\\subset", "nombre": "subconjunto"},
      {"simbolo": "⊃", "atajo": "\\supset", "nombre": "superconjunto"},
      {"simbolo": "⊆", "atajo": "\\subseteq", "nombre": "subconjunto o igual"},
      {"simbolo": "⊇", "atajo": "\\supseteq", "nombre": "superconjunto o igual"},
      {"simbolo": "⊥", "atajo": "\\perp", "nombre": "perpendicular"},
      {"simbolo": "∥", "atajo": "\\parallel", "nombre": "paralelo"},
      {"simbolo": "∣", "atajo": "\\mid", "nombre": "divide"},
      {"simbolo": "≐", "atajo": "\\doteq", "nombre": "se aproxima"}
    ] },
    { "nombre": "Flechas", "simbolos": [
      {"simbolo": "→", "atajo": "\\rightarrow", "nombre": "flecha derecha"},
      {"simbolo": "→", "atajo": "\\to", "nombre": "tiende a"},
      {"simbolo": "←", "atajo": "\\leftarrow", "nombre": "flecha izquierda"},
      {"simbolo": "↔", "atajo": "\\leftrightarrow", "nombre": "flecha doble"},
      {"simbolo": "⇒", "atajo": "\\Rightarrow", "nombre": "implica"},
      {"simbolo": "⇐", "atajo": "\\Leftarrow", "nombre": "implicado por"},
      {"simbolo": "⇔", "atajo": "\\Leftrightarrow", "nombre": "si y solo si"},
      {"simbolo": "⟺", "atajo": "\\iff", "nombre": "si y solo si (largo)"},
      {"simbolo": "↑", "atajo": "\\uparrow", "nombre": "flecha arriba"},
      {"simbolo": "↓", "atajo": "\\downarrow", "nombre": "flecha abajo"},
      {"simbolo": "↦", "atajo": "\\mapsto", "nombre": "se aplica en"},
      {"simbolo": "⟶", "atajo": "\\longrightarrow", "nombre": "flecha larga"}
    ] },
    { "nombre": "Otros", "simbolos": [
      {"simbolo": "∞", "atajo": "\\infty", "nombre": "infinito"},
      {"simbolo": "∂", "atajo": "\\partial", "nombre": "derivada parcial"},
      {"simbolo": "∇", "atajo": "\\nabla", "nombre": "nabla"},
      {"simbolo": "∀", "atajo": "\\forall", "nombre": "para todo"},
      {"simbolo": "∃", "atajo": "\\exists", "nombre": "existe"},
      {"simbolo": "∄", "atajo": "\\nexists", "nombre": "no existe"},
      {"simbolo": "∅", "atajo": "\\emptyset", "nombre": "conjunto vacío"},
      {"simbolo": "ℏ", "atajo": "\\hbar", "nombre": "h barra"},
      {"simbolo": "ℓ", "atajo": "\\ell", "nombre": "ele"},
      {"simbolo": "ℜ", "atajo": "\\Re", "nombre": "parte real"},
      {"simbolo": "ℑ", "atajo": "\\Im", "nombre": "parte imaginaria"},
      {"simbolo": "ℵ", "atajo": "\\aleph", "nombre": "álef"},
      {"simbolo": "°", "atajo": "\\degree", "nombre": "grado"},
      {"simbolo": "′", "atajo": "\\prime", "nombre": "prima"},
      {"simbolo": "∠", "atajo": "\\angle", "nombre": "ángulo"},
      {"simbolo": "∴", "atajo": "\\therefore", "nombre": "por tanto"},
      {"simbolo": "∵", "atajo": "\\because", "nombre": "porque"},
      {"simbolo": "⋯", "atajo": "\\cdots", "nombre": "puntos centrados"},
      {"simbolo": "…", "atajo": "\\ldots", "nombre": "puntos suspensivos"},
      {"simbolo": "⋮", "atajo": "\\vdots", "nombre": "puntos verticales"},
      {"simbolo": "⋱", "atajo": "\\ddots", "nombre": "puntos diagonales"},
      {"simbolo": "ℕ", "atajo": "\\naturals", "nombre": "naturales"},
      {"simbolo": "ℤ", "atajo": "\\integers", "nombre": "enteros"},
      {"simbolo": "ℚ", "atajo": "\\rationals", "nombre": "racionales"},
      {"simbolo": "ℝ", "atajo": "\\reals", "nombre": "reales"},
      {"simbolo": "ℂ", "atajo": "\\complexes", "nombre": "complejos"}
    ] }
  ]
}
""".trimStart()
    }
}
