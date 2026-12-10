package com.procesadortexto.shared.math

import com.procesadortexto.shared.docx.xml.XmlElement
import com.procesadortexto.shared.docx.xml.XmlEscaping
import com.procesadortexto.shared.docx.xml.XmlText
import com.procesadortexto.shared.model.Ooxml.attr
import com.procesadortexto.shared.model.Ooxml.child
import com.procesadortexto.shared.model.Ooxml.textContent

/** Lee OMML (m:oMath, m:oMathPara) como un árbol de ecuación (DOCX-014, RF-019). */
object OmmlReader {
    fun equation(e: XmlElement): MathEquation = when (e.localName) {
        "oMathPara" -> {
            val maths = e.childElements.filter { it.localName == "oMath" }
            val jc = e.child("oMathParaPr")?.child("jc")?.attr("val")
            val row = if (maths.size == 1) row(maths[0]) else listOf(MEqArr(maths.map { row(it) }))
            MathEquation(row, display = true, justification = jc)
        }
        else -> MathEquation(row(e))
    }

    /** Contenido de un m:e, m:num, m:sub… (o de m:oMath). */
    fun row(e: XmlElement?): MathRow {
        if (e == null) return emptyList()
        val out = ArrayList<MathNode>()
        for (c in e.childElements) node(c, out)
        return out
    }

    private fun prop(e: XmlElement, pr: String, name: String): String? = e.child(pr)?.child(name)?.let { it.attr("val") ?: "" }

    private fun on(v: String?): Boolean = v != null && v != "0" && v != "off" && v != "false"

    private fun node(c: XmlElement, out: MutableList<MathNode>) {
        when (c.localName) {
            "r" -> {
                val text = c.childElements.filter { it.localName == "t" }.joinToString("") { it.textContent }
                if (text.isEmpty()) return
                val rPr = c.child("rPr")
                val sty = rPr?.child("sty")?.attr("val")
                val nor = rPr?.child("nor")?.let { on(it.attr("val") ?: "1") } ?: false
                val wordRun = c.namespaceUri?.contains("wordprocessingml") == true
                out += MText(text, upright = sty == "p" || sty == "b", normalText = nor || wordRun, bold = sty == "b" || sty == "bi")
            }
            "f" -> out += MFrac(row(c.child("num")), row(c.child("den")), prop(c, "fPr", "type") ?: "bar")
            "sSub" -> out += MScript(row(c.child("e")), row(c.child("sub")), null)
            "sSup" -> out += MScript(row(c.child("e")), null, row(c.child("sup")))
            "sSubSup" -> out += MScript(row(c.child("e")), row(c.child("sub")), row(c.child("sup")))
            "sPre" -> out += MPre(row(c.child("sub")), row(c.child("sup")), row(c.child("e")))
            "rad" -> {
                val hide = on(prop(c, "radPr", "degHide"))
                val deg = row(c.child("deg"))
                out += MRad(if (hide) null else deg, row(c.child("e")))
            }
            "nary" -> {
                val chr = prop(c, "naryPr", "chr")?.ifEmpty { null } ?: "∫"
                val subHide = on(prop(c, "naryPr", "subHide"))
                val supHide = on(prop(c, "naryPr", "supHide"))
                val loc = prop(c, "naryPr", "limLoc") ?: if (chr in MathChars.INTEGRALS) "subSup" else "undOvr"
                out += MNary(chr, if (subHide) null else row(c.child("sub")), if (supHide) null else row(c.child("sup")), row(c.child("e")), loc)
            }
            "d" -> {
                val beg = prop(c, "dPr", "begChr") ?: "("
                val end = prop(c, "dPr", "endChr") ?: ")"
                val sep = prop(c, "dPr", "sepChr") ?: "|"
                out += MDelim(beg, end, sep, c.childElements.filter { it.localName == "e" }.map { row(it) })
            }
            "m" -> out += MMatrix(c.childElements.filter { it.localName == "mr" }.map { mr -> mr.childElements.filter { it.localName == "e" }.map { row(it) } })
            "eqArr" -> out += MEqArr(c.childElements.filter { it.localName == "e" }.map { row(it) })
            "func" -> out += MFunc(row(c.child("fName")), row(c.child("e")))
            "acc" -> out += MAcc(prop(c, "accPr", "chr")?.ifEmpty { null } ?: "̂", row(c.child("e")))
            "bar" -> out += MBar(prop(c, "barPr", "pos") == "top", row(c.child("e")))
            "limLow" -> out += MLim(true, row(c.child("e")), row(c.child("lim")))
            "limUpp" -> out += MLim(false, row(c.child("e")), row(c.child("lim")))
            "groupChr" -> {
                val chr = prop(c, "groupChrPr", "chr")?.ifEmpty { null } ?: "⏟"
                out += MGroupChr(chr, prop(c, "groupChrPr", "pos") == "top", row(c.child("e")))
            }
            "box" -> out += MBox(row(c.child("e")), false)
            "borderBox" -> out += MBox(row(c.child("e")), true)
            "phant" -> if (prop(c, "phantPr", "show") != "0") out.addAll(row(c.child("e")))
            "oMath" -> out.addAll(row(c))
            "sdt" -> c.child("sdtContent")?.let { out.addAll(row(it)) }
            "ins", "smartTag", "customXml" -> out.addAll(row(c))
        }
    }
}

/**
 * Escribe un árbol de ecuación como OMML, con los mismos elementos y propiedades que Word
 * (RF-019): [m] y [w] son los prefijos de los espacios de nombres en el documento.
 */
class OmmlWriter(private val m: String = "m", private val w: String = "w") {
    private fun el(name: String, vararg attrs: Pair<String, String>): XmlElement {
        val e = XmlElement(name)
        for ((k, v) in attrs) e.setAttribute(k, v)
        return e
    }

    private fun mEl(name: String, vararg attrs: Pair<String, String>) = el("$m:$name", *attrs)

    private fun valEl(name: String, v: String) = mEl(name, "$m:val" to v)

    private fun wordRunProps(): XmlElement = el("$w:rPr").apply {
        addChild(el("$w:rFonts", "$w:ascii" to "Cambria Math", "$w:hAnsi" to "Cambria Math"))
        addChild(el("$w:i"))
    }

    private fun ctrlPr() = mEl("ctrlPr").apply { addChild(wordRunProps()) }

    /** m:oMathPara (presentación) o m:oMath (en línea). */
    fun equation(eq: MathEquation): XmlElement {
        val math = mEl("oMath").apply { row(this, eq.row) }
        if (!eq.display) return math
        return mEl("oMathPara").apply {
            eq.justification?.let { jc -> addChild(mEl("oMathParaPr").apply { addChild(valEl("jc", jc)) }) }
            addChild(math)
        }
    }

    private fun container(name: String, r: MathRow?) = mEl(name).apply { row(this, r ?: emptyList()) }

    private fun row(parent: XmlElement, r: MathRow) {
        for (n in r) if (n !is MMark) parent.addChild(node(n))
    }

    private fun node(n: MathNode): XmlElement = when (n) {
        is MText -> mEl("r").apply {
            if (n.normalText || n.upright || n.bold) {
                addChild(mEl("rPr").apply {
                    if (n.upright || n.bold || n.normalText) addChild(valEl("sty", if (n.bold) (if (n.upright) "b" else "bi") else "p"))
                    if (n.normalText) addChild(mEl("nor"))
                })
            }
            addChild(el("$w:rPr").apply {
                addChild(el("$w:rFonts", "$w:ascii" to "Cambria Math", "$w:hAnsi" to "Cambria Math"))
            })
            addChild(mEl("t").apply {
                if (n.text.trim() != n.text) setAttribute("xml:space", "preserve")
                addChild(XmlText(XmlEscaping.escapeText(n.text)))
            })
        }
        is MFrac -> mEl("f").apply {
            addChild(mEl("fPr").apply {
                if (n.type != "bar") addChild(valEl("type", n.type))
                addChild(ctrlPr())
            })
            addChild(container("num", n.num))
            addChild(container("den", n.den))
        }
        is MScript -> {
            val kind = when {
                n.sub != null && n.sup != null -> "sSubSup"
                n.sub != null -> "sSub"
                else -> "sSup"
            }
            mEl(kind).apply {
                addChild(mEl("${kind}Pr").apply { addChild(ctrlPr()) })
                addChild(container("e", n.base))
                n.sub?.let { addChild(container("sub", it)) }
                n.sup?.let { addChild(container("sup", it)) }
            }
        }
        is MPre -> mEl("sPre").apply {
            addChild(mEl("sPrePr").apply { addChild(ctrlPr()) })
            addChild(container("sub", n.sub))
            addChild(container("sup", n.sup))
            addChild(container("e", n.base))
        }
        is MRad -> mEl("rad").apply {
            addChild(mEl("radPr").apply {
                if (n.degree == null) addChild(valEl("degHide", "1"))
                addChild(ctrlPr())
            })
            addChild(container("deg", n.degree))
            addChild(container("e", n.base))
        }
        is MNary -> mEl("nary").apply {
            addChild(mEl("naryPr").apply {
                if (n.chr != "∫") addChild(valEl("chr", n.chr))
                addChild(valEl("limLoc", n.limLoc))
                if (n.sub == null) addChild(valEl("subHide", "1"))
                if (n.sup == null) addChild(valEl("supHide", "1"))
                addChild(ctrlPr())
            })
            addChild(container("sub", n.sub))
            addChild(container("sup", n.sup))
            addChild(container("e", n.base))
        }
        is MDelim -> mEl("d").apply {
            addChild(mEl("dPr").apply {
                if (n.beg != "(") addChild(valEl("begChr", n.beg))
                if (n.sep != "|") addChild(valEl("sepChr", n.sep))
                if (n.end != ")") addChild(valEl("endChr", n.end))
                addChild(ctrlPr())
            })
            for (item in n.items.ifEmpty { listOf(emptyList()) }) addChild(container("e", item))
        }
        is MMatrix -> mEl("m").apply {
            val cols = n.rows.maxOfOrNull { it.size } ?: 1
            addChild(mEl("mPr").apply {
                addChild(mEl("mcs").apply {
                    addChild(mEl("mc").apply {
                        addChild(mEl("mcPr").apply {
                            addChild(valEl("count", cols.toString()))
                            addChild(valEl("mcJc", "center"))
                        })
                    })
                })
                addChild(ctrlPr())
            })
            for (r in n.rows) addChild(mEl("mr").apply { for (k in 0 until cols) addChild(container("e", r.getOrNull(k))) })
        }
        is MEqArr -> mEl("eqArr").apply {
            addChild(mEl("eqArrPr").apply { addChild(ctrlPr()) })
            for (r in n.rows) addChild(container("e", r))
        }
        is MFunc -> mEl("func").apply {
            addChild(mEl("funcPr").apply { addChild(ctrlPr()) })
            addChild(container("fName", n.name))
            addChild(container("e", n.base))
        }
        is MAcc -> mEl("acc").apply {
            addChild(mEl("accPr").apply {
                addChild(valEl("chr", n.chr))
                addChild(ctrlPr())
            })
            addChild(container("e", n.base))
        }
        is MBar -> mEl("bar").apply {
            addChild(mEl("barPr").apply {
                addChild(valEl("pos", if (n.top) "top" else "bot"))
                addChild(ctrlPr())
            })
            addChild(container("e", n.base))
        }
        is MLim -> mEl(if (n.lower) "limLow" else "limUpp").apply {
            addChild(mEl(if (n.lower) "limLowPr" else "limUppPr").apply { addChild(ctrlPr()) })
            addChild(container("e", n.base))
            addChild(container("lim", n.lim))
        }
        is MGroupChr -> mEl("groupChr").apply {
            addChild(mEl("groupChrPr").apply {
                addChild(valEl("chr", n.chr))
                addChild(valEl("pos", if (n.top) "top" else "bot"))
                addChild(valEl("vertJc", if (n.top) "bot" else "top"))
                addChild(ctrlPr())
            })
            addChild(container("e", n.base))
        }
        is MMark -> mEl("r")
        is MBox -> mEl(if (n.border) "borderBox" else "box").apply {
            addChild(mEl(if (n.border) "borderBoxPr" else "boxPr").apply { addChild(ctrlPr()) })
            addChild(container("e", n.base))
        }
    }
}
