package com.procesadortexto.shared.math

/**
 * Árbol de una ecuación (RF-019, DOCX-014), con los mismos elementos que OMML (m:oMath):
 * cada clase corresponde a un elemento de Word y se escribe igual que él.
 */
typealias MathRow = List<MathNode>

sealed class MathNode

/** m:r: texto. [normalText] = m:nor (texto normal, sin cursiva matemática); [upright] = m:sty "p". */
data class MText(
    val text: String,
    val upright: Boolean = false,
    val normalText: Boolean = false,
    val bold: Boolean = false,
    /**
     * Solo al editar (LinearMath.parseTracked): de qué parte del texto lineal sale cada carácter,
     * por pares [inicio, fin] (en un hueco vacío, un solo par). Sirve para el cursor dentro de la ecuación.
     */
    val src: IntArray? = null,
) : MathNode()

/** m:f: fracción; [type] es m:type ("bar", "skw", "lin", "noBar"). */
data class MFrac(val num: MathRow, val den: MathRow, val type: String = "bar") : MathNode()

/** m:sSub, m:sSup y m:sSubSup. */
data class MScript(val base: MathRow, val sub: MathRow?, val sup: MathRow?) : MathNode()

/** m:sPre: índices a la izquierda. */
data class MPre(val sub: MathRow, val sup: MathRow, val base: MathRow) : MathNode()

/** m:rad: raíz; [degree] null = sin índice (m:degHide). */
data class MRad(val degree: MathRow?, val base: MathRow, val src: Int = -1) : MathNode()

/** m:nary: sumatorio, integral…; [limLoc] "undOvr" (encima y debajo) o "subSup" (a la derecha). */
data class MNary(val chr: String, val sub: MathRow?, val sup: MathRow?, val base: MathRow, val limLoc: String, val src: Int = -1) : MathNode()

/** m:d: delimitadores; [beg] o [end] vacíos = sin delimitador; [items] separados por [sep]. */
data class MDelim(val beg: String, val end: String, val sep: String, val items: List<MathRow>, val begSrc: Int = -1, val endSrc: Int = -1) : MathNode()

/** m:m: matriz, por filas. */
data class MMatrix(val rows: List<List<MathRow>>) : MathNode()

/** m:eqArr: matriz de ecuaciones (una columna). */
data class MEqArr(val rows: List<MathRow>) : MathNode()

/** m:func: función (sin, log…) aplicada a [base]. */
data class MFunc(val name: MathRow, val base: MathRow) : MathNode()

/** m:acc: acento (carácter combinable, p. ej. U+0302 para el circunflejo). */
data class MAcc(val chr: String, val base: MathRow) : MathNode()

/** m:bar: barra encima ([top]) o debajo. */
data class MBar(val top: Boolean, val base: MathRow) : MathNode()

/** m:limLow / m:limUpp: [lim] debajo ([lower]) o encima de [base]. */
data class MLim(val lower: Boolean, val base: MathRow, val lim: MathRow) : MathNode()

/** m:groupChr: llave o corchete horizontal encima o debajo. */
data class MGroupChr(val chr: String, val top: Boolean, val base: MathRow) : MathNode()

/**
 * Solo al editar (LinearMath.parseTracked): sitio del cursor justo detrás de lo anterior de la fila,
 * en la posición [offset] del texto lineal (p. ej. al salir de una raíz o de un índice). No ocupa nada
 * y no se escribe en el documento.
 */
data class MMark(val offset: Int) : MathNode()

/** m:box ([border] false) y m:borderBox ([border] true). */
data class MBox(val base: MathRow, val border: Boolean) : MathNode()

/** Ecuación completa: [display] = en su propia línea (m:oMathPara o sola en el párrafo). */
data class MathEquation(val row: MathRow, val display: Boolean = false, val justification: String? = null)

object MathChars {
    /** Operadores n-arios de Word; los que son integrales llevan los límites a la derecha por omisión. */
    const val NARY = "∑∏∐∫∬∭∮∯∰∱∲∳⋀⋁⋂⋃⨀⨁⨂⨄⨆"
    const val INTEGRALS = "∫∬∭∮∯∰∱∲∳"

    const val OPEN = "([{⟨⌊⌈⟦〈"
    const val CLOSE = ")]}⟩⌋⌉⟧〉"

    /** Relaciones: espacio grueso a cada lado (5/18 em, como Word y TeX). */
    const val RELATIONS = "=<>≤≥≠≈≡≅∼≃≪≫∝∈∉∋⊂⊃⊆⊇⊄⊅→←↔⇒⇐⇔↦⟶⟵⟹⟸⟺↑↓≺≻⪯⪰∣∥⊥≐≜≝≔∶∷⊢⊨"

    /** Operadores binarios: espacio medio a cada lado (4/18 em). */
    const val BINARY = "+−±∓×÷·∗∘∙∩∪⊕⊖⊗⊘⊙∧∨∖⋅⋆⊎⊓⊔"

    /** Funciones que Word escribe en redonda y como m:func. */
    val FUNCTIONS = setOf(
        "sin", "cos", "tan", "cot", "sec", "csc", "sinh", "cosh", "tanh", "coth", "sech", "csch",
        "arcsin", "arccos", "arctan", "arccot", "arcsec", "arccsc", "log", "ln", "lg", "exp",
        "lim", "max", "min", "sup", "inf", "det", "dim", "ker", "deg", "arg", "gcd", "lcm", "Pr", "mod", "tg", "sen", "arcsen",
    )

    fun isCombining(cp: Int): Boolean = cp in 0x300..0x36F || cp in 0x20D0..0x20FF

    /** Llaves y corchetes horizontales (m:groupChr); los de la primera mitad van encima. */
    const val GROUP_TOP = "⏞⏜⎴"
    const val GROUP_BOTTOM = "⏟⏝⎵"
}
