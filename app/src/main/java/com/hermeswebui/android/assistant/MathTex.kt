package com.hermeswebui.android.assistant

/**
 * A formula as bots write it (LaTeX), read into the parts it is drawn from. Lenient: a command it does not know
 * is shown by its name, a bracket that is missing is taken as closed at the end, and nothing throws. Pure; no Android.
 */
internal object MathTex {
    /** What a part is to its neighbours; the room between two parts follows from it. */
    enum class Kind { ORD, OP, BIN, REL, OPEN, CLOSE, PUNCT, INNER }

    enum class Face { ITALIC, UPRIGHT, BOLD, TEXT, MONO }

    enum class Mark { HAT, CHECK, TILDE, BAR, VEC, DOT, DDOT, OVERLINE, UNDERLINE, OVERBRACE, UNDERBRACE, OVERARROW, CANCEL }

    enum class Align { LEFT, CENTER, RIGHT }

    /** In which size a fraction is drawn: as its surroundings ask, or always large or small. */
    enum class Size { AUTO, LARGE, SMALL }

    sealed interface Node
    data class Sym(val text: String, val kind: Kind = Kind.ORD, val face: Face = Face.UPRIGHT) : Node
    /** `∑`, `∫` ([sign]) or a word such as `lim`; with [limits] its scripts stand over and under it. */
    data class Big(val text: String, val limits: Boolean, val sign: Boolean) : Node
    data class Space(val em: Float) : Node
    data class Row(val nodes: List<Node>) : Node
    data class Scripts(val base: Node, val sup: Node?, val sub: Node?) : Node
    data class Frac(val top: Node, val bottom: Node, val bar: Boolean = true, val size: Size = Size.AUTO) : Node
    data class Root(val of: Node, val index: Node?) : Node
    data class Fence(val open: String, val close: String, val of: Node) : Node
    /** A bracket of a height somebody chose (`\big`), in em. */
    data class Delimiter(val text: String, val em: Float, val kind: Kind) : Node
    data class Accent(val of: Node, val mark: Mark) : Node
    data class Stack(val base: Node, val over: Node?, val under: Node?, val kind: Kind = Kind.ORD) : Node
    /** Rows and columns. [gap] is the room in em before a column, [loose] sets rows as whole formulas (`aligned`). */
    data class Grid(val rows: List<List<Node>>, val aligns: List<Align>, val gap: (Int) -> Float, val loose: Boolean, val bars: Set<Int> = emptySet(), val lines: Set<Int> = emptySet()) : Node
    data class Boxed(val of: Node) : Node
    data class Tinted(val of: Node, val argb: Int) : Node

    fun parse(tex: String): Node = runCatching { Reader(tex.take(MAX)).whole() }.getOrElse { Sym(tex, face = Face.MONO) }

    /** More than any formula has; a runaway text is cut rather than laid out. */
    private const val MAX = 4_000
    private const val MAX_DEPTH = 40

    private fun table(list: String): Map<String, String> = list.trim().split(Regex("\\s+")).chunked(2).associate { it[0] to it[1] }

    private val GREEK = table(
        "alpha α beta β gamma γ delta δ epsilon ϵ varepsilon ε zeta ζ eta η theta θ vartheta ϑ iota ι kappa κ lambda λ mu μ nu ν xi ξ omicron ο pi π varpi ϖ " +
            "rho ρ varrho ϱ sigma σ varsigma ς tau τ upsilon υ phi ϕ varphi φ chi χ psi ψ omega ω ell ℓ imath ı jmath ȷ",
    )
    private val ORDINARY = table(
        "Gamma Γ Delta Δ Theta Θ Lambda Λ Xi Ξ Pi Π Sigma Σ Upsilon Υ Phi Φ Psi Ψ Omega Ω infty ∞ partial ∂ nabla ∇ hbar ℏ Re ℜ Im ℑ aleph ℵ wp ℘ emptyset ∅ varnothing ∅ " +
            "forall ∀ exists ∃ nexists ∄ neg ¬ lnot ¬ top ⊤ bot ⊥ angle ∠ triangle △ square □ Box □ blacksquare ■ Diamond ◇ degree ° prime ′ dagger † ddagger ‡ ldots … dots … dotsc … " +
            "cdots ⋯ dotsb ⋯ vdots ⋮ ddots ⋱ checkmark ✓ surd √ pounds £ yen ¥ euro € copyright © S § P ¶ backslash \\ vert | Vert ‖ % % # # & & _ _ $ $ | ‖",
    )
    private val BINARY = table(
        "pm ± mp ∓ times × div ÷ cdot ⋅ ast ∗ star ⋆ circ ∘ bullet ∙ cap ∩ cup ∪ uplus ⊎ sqcap ⊓ sqcup ⊔ vee ∨ lor ∨ wedge ∧ land ∧ setminus ∖ oplus ⊕ ominus ⊖ otimes ⊗ oslash ⊘ odot ⊙ amalg ⨿",
    )
    private val RELATION = table(
        "leq ≤ le ≤ geq ≥ ge ≥ neq ≠ ne ≠ equiv ≡ approx ≈ cong ≅ sim ∼ simeq ≃ asymp ≍ propto ∝ ll ≪ gg ≫ doteq ≐ triangleq ≜ coloneqq ≔ lt < gt > in ∈ notin ∉ ni ∋ subset ⊂ supset ⊃ subseteq ⊆ " +
            "supseteq ⊇ subsetneq ⊊ supsetneq ⊋ nsubseteq ⊈ sqsubseteq ⊑ sqsupseteq ⊒ models ⊨ vDash ⊨ vdash ⊢ dashv ⊣ perp ⟂ parallel ∥ nparallel ∦ mid ∣ nmid ∤ prec ≺ succ ≻ preceq ⪯ succeq ⪰ leqslant ⩽ " +
            "geqslant ⩾ lesssim ≲ gtrsim ≳ therefore ∴ because ∵ to → rightarrow → leftarrow ← gets ← leftrightarrow ↔ Rightarrow ⇒ Leftarrow ⇐ Leftrightarrow ⇔ implies ⟹ impliedby ⟸ iff ⟺ mapsto ↦ " +
            "longmapsto ⟼ longrightarrow ⟶ longleftarrow ⟵ Longrightarrow ⟹ Longleftarrow ⟸ longleftrightarrow ⟷ Longleftrightarrow ⟺ uparrow ↑ downarrow ↓ updownarrow ↕ Uparrow ⇑ Downarrow ⇓ nearrow ↗ " +
            "searrow ↘ swarrow ↙ nwarrow ↖ hookrightarrow ↪ hookleftarrow ↩ rightharpoonup ⇀ leftharpoonup ↼ rightleftharpoons ⇌ leadsto ⇝ rightsquigarrow ⇝",
    )
    private val OPENERS = table("lbrace { { { langle ⟨ lceil ⌈ lfloor ⌊ lvert | lVert ‖ lbrack [ lgroup (")
    private val CLOSERS = table("rbrace } } } rangle ⟩ rceil ⌉ rfloor ⌋ rvert | rVert ‖ rbrack ] rgroup )")
    private val SIGNS = table("sum ∑ prod ∏ coprod ∐ bigcup ⋃ bigcap ⋂ bigvee ⋁ bigwedge ⋀ bigoplus ⨁ bigotimes ⨂ bigsqcup ⨆ int ∫ iint ∬ iiint ∭ oint ∮")
    private val ESCAPED = Regex("\\\\([ ,;:!%#&_{}$])")
    private val COUNTED = Regex("(?<=[A-Za-z)\\]])\\d+")
    private val SPACES_RUN = Regex(" {2,}")
    private val RELATION_SIGNS = RELATION.values.toSet()
    private val BINARY_SIGNS = BINARY.values.toSet()
    private val OPENER_SIGNS = OPENERS.values.toSet()
    private val CLOSER_SIGNS = CLOSERS.values.toSet()
    private val BIG_SIGNS = SIGNS.values.toSet()
    private val GREEK_SIGNS = GREEK.values.toSet()
    private val WORDS = "sin cos tan cot sec csc sinh cosh tanh coth arcsin arccos arctan log ln lg exp deg dim hom ker arg".split(' ').toSet()
    private val LIMIT_WORDS = mapOf("limsup" to "lim sup", "liminf" to "lim inf", "argmax" to "arg max", "argmin" to "arg min") + "lim max min sup inf det gcd Pr".split(' ').associateWith { it }
    private val SPACES = mapOf("," to 0.17f, "thinspace" to 0.17f, ":" to 0.22f, ">" to 0.22f, "medspace" to 0.22f, ";" to 0.28f, "thickspace" to 0.28f, "!" to -0.17f, " " to 0.28f, "\n" to 0.28f, "quad" to 1f, "qquad" to 2f, "enspace" to 0.5f)
    private val ACCENTS = mapOf(
        "hat" to Mark.HAT, "widehat" to Mark.HAT, "check" to Mark.CHECK, "tilde" to Mark.TILDE, "widetilde" to Mark.TILDE, "bar" to Mark.BAR, "vec" to Mark.VEC, "dot" to Mark.DOT, "ddot" to Mark.DDOT,
        "overline" to Mark.OVERLINE, "underline" to Mark.UNDERLINE, "overbrace" to Mark.OVERBRACE, "underbrace" to Mark.UNDERBRACE, "overrightarrow" to Mark.OVERARROW, "cancel" to Mark.CANCEL,
    )
    private val FACES = mapOf("mathrm" to Face.UPRIGHT, "mathbf" to Face.BOLD, "boldsymbol" to Face.BOLD, "bm" to Face.BOLD, "bf" to Face.BOLD, "mathit" to Face.ITALIC, "mathsf" to Face.TEXT, "mathtt" to Face.MONO, "mathnormal" to Face.ITALIC)
    private val TEXTS = mapOf("text" to Face.TEXT, "textrm" to Face.TEXT, "textnormal" to Face.TEXT, "mbox" to Face.TEXT, "hbox" to Face.TEXT, "textbf" to Face.BOLD, "textit" to Face.ITALIC, "texttt" to Face.MONO, "textsf" to Face.TEXT)
    private val HEIGHTS = mapOf("big" to 1.2f, "Big" to 1.8f, "bigg" to 2.4f, "Bigg" to 3f)
    private val IGNORED = setOf("displaystyle", "textstyle", "scriptstyle", "scriptscriptstyle", "limits", "nolimits", "nonumber", "notag", "rm", "it", "left.", "strut", "allowbreak", "hfill", "centering")
    private val COLORS = mapOf("red" to 0xFFE5484D, "blue" to 0xFF3E7BFA, "green" to 0xFF30A46C, "orange" to 0xFFF76B15, "purple" to 0xFF8E4EC6, "gray" to 0xFF8D8D8D, "grey" to 0xFF8D8D8D, "teal" to 0xFF12A594, "brown" to 0xFFAD7F58, "magenta" to 0xFFD6409F, "cyan" to 0xFF00A2C7)
    private val ENDINGS = setOf("end", "right", "middle", "\\", "cr", "newline")

    /** The letters of `\mathbb`, `\mathcal` and `\mathfrak`; a few of them were in Unicode before the rest and stand elsewhere. */
    private fun lettered(name: String, text: String): String {
        val (upper, lower, special) = when (name) {
            "mathbb" -> Triple(0x1D538, 0x1D552, mapOf('C' to "ℂ", 'H' to "ℍ", 'N' to "ℕ", 'P' to "ℙ", 'Q' to "ℚ", 'R' to "ℝ", 'Z' to "ℤ", '1' to "𝟙"))
            "mathfrak" -> Triple(0x1D504, 0x1D51E, mapOf('C' to "ℭ", 'H' to "ℌ", 'I' to "ℑ", 'R' to "ℜ", 'Z' to "ℨ"))
            else -> Triple(0x1D49C, 0x1D4B6, mapOf('B' to "ℬ", 'E' to "ℰ", 'F' to "ℱ", 'H' to "ℋ", 'I' to "ℐ", 'L' to "ℒ", 'M' to "ℳ", 'R' to "ℛ", 'e' to "ℯ", 'g' to "ℊ", 'o' to "ℴ"))
        }
        return buildString {
            text.forEach { c ->
                when {
                    c in special -> append(special[c])
                    c in 'A'..'Z' -> appendCodePoint(upper + (c - 'A'))
                    c in 'a'..'z' -> appendCodePoint(lower + (c - 'a'))
                    else -> append(c)
                }
            }
        }
    }

    private class Reader(private val s: String) {
        private var i = 0
        private var depth = 0

        /** All of it. Rows outside any environment (`a \\ b`) stand under each other; a stray closer is stepped over. */
        fun whole(): Node {
            val (rows, lines) = rows { false }
            return if (rows.size == 1 && rows[0].size == 1) rows[0][0] else aligned(rows, lines)
        }

        private fun aligned(rows: List<List<Node>>, lines: Set<Int> = emptySet()) =
            Grid(rows, List(rows.maxOf { it.size }) { if (it % 2 == 0) Align.RIGHT else Align.LEFT }, { if (it > 0 && it % 2 == 0) 2f else 0f }, loose = true, lines = lines)
                .let { grid -> if (grid.aligns.size == 1) grid.copy(aligns = listOf(Align.CENTER)) else grid }

        /** Rows of cells up to `\end` (or the end), and before which of them a line goes across. */
        private fun rows(over: () -> Boolean): Pair<List<List<Node>>, Set<Int>> {
            val rows = mutableListOf(mutableListOf<Node>())
            val lines = mutableSetOf<Int>()
            while (true) {
                while (true) {
                    spaces()
                    if (!s.startsWith("\\hline", i)) break
                    i += 6
                    lines += rows.lastIndex
                }
                rows.last() += row()
                if (i >= s.length) break
                when {
                    s[i] == '&' -> i++
                    s.startsWith("\\\\", i) -> {
                        i += 2
                        // `\\[4pt]` only asks for room.
                        if (s.getOrNull(i) == '[') s.indexOf(']', i).takeIf { it > 0 && it - i < 12 }?.let { i = it + 1 }
                        rows += mutableListOf<Node>()
                    }
                    command() == "cr" || command() == "newline" -> { name(); rows += mutableListOf<Node>() }
                    over() || command() == "end" -> break
                    s[i] == '\\' -> { name(); if (i < s.length && s[i] in "()[]|.") i++ }
                    else -> i++
                }
            }
            if (rows.size > 1 && rows.last().all { it is Row && it.nodes.isEmpty() }) rows.removeAt(rows.lastIndex)
            return rows to lines
        }

        private fun spaces() { while (i < s.length && s[i].isWhitespace()) i++ }

        /** The command at the cursor, without going past it; null when there is none. */
        private fun command(): String? {
            if (s.getOrNull(i) != '\\') return null
            val end = (i + 1 until s.length).firstOrNull { !s[it].isLatin() } ?: s.length
            return if (end > i + 1) s.substring(i + 1, end) else s.getOrNull(i + 1)?.toString() ?: ""
        }

        private fun name(): String = command().orEmpty().also { i = minOf(s.length, i + 1 + it.length) }

        private fun Char.isLatin() = this in 'a'..'z' || this in 'A'..'Z'

        private fun row(until: Char? = null): Node {
            val nodes = mutableListOf<Node>()
            if (++depth > MAX_DEPTH) { depth--; i = s.length; return Row(nodes) }
            while (true) {
                spaces()
                val c = s.getOrNull(i) ?: break
                if (c == '}' || c == '&' || c == until) break
                if (c == '\\' && command() in ENDINGS) break
                when (c) {
                    '^', '_' -> { i++; script(nodes, c == '^', argument()) }
                    '\'', '’' -> {
                        var count = 0
                        while (s.getOrNull(i) == '\'' || s.getOrNull(i) == '’') { i++; count++ }
                        script(nodes, true, Sym("′".repeat(count)))
                    }
                    '\\' -> when (command()) {
                        "limits", "nolimits" -> (nodes.lastOrNull() as? Big).let { big -> val on = name() == "limits"; if (big != null) nodes[nodes.lastIndex] = big.copy(limits = on) }
                        // `a \over b` splits everything around it.
                        "over" -> { name(); val top = Row(nodes.toList()); nodes.clear(); nodes += Frac(top, row(until)) }
                        "color" -> { name(); val argb = color(raw()); val rest = row(until); nodes += if (argb == null) rest else Tinted(rest, argb) }
                        else -> atom()?.let { nodes += it }
                    }
                    else -> atom()?.let { nodes += it }
                }
            }
            depth--
            return nodes.singleOrNull() ?: Row(nodes)
        }

        private fun script(nodes: MutableList<Node>, up: Boolean, value: Node) {
            val base = nodes.removeLastOrNull() ?: Row(emptyList())
            val under = (base as? Accent)?.mark
            nodes += when {
                // What is written at a brace stands over or under it.
                up && under == Mark.OVERBRACE -> Stack(base, value, null)
                !up && under == Mark.UNDERBRACE -> Stack(base, null, value)
                base is Scripts && up && base.sup == null -> base.copy(sup = value)
                base is Scripts && up -> base.copy(sup = Row(listOf(base.sup!!, value)))
                base is Scripts && base.sub == null -> base.copy(sub = value)
                base is Scripts -> base.copy(sub = Row(listOf(base.sub!!, value)))
                else -> Scripts(base, value.takeIf { up }, value.takeIf { !up })
            }
        }

        /** What a command or a script takes: a group, a command with its own, or one sign. */
        private fun argument(): Node {
            spaces()
            val c = s.getOrNull(i) ?: return Row(emptyList())
            if (c in '0'..'9') { i++; return Sym(c.toString()) }
            if (c == '}' || c == '&' || (c == '\\' && command() in ENDINGS)) return Row(emptyList())
            return atom() ?: Row(emptyList())
        }

        /** The text of a group as it is written. */
        private fun raw(): String {
            spaces()
            if (s.getOrNull(i) != '{') return s.getOrNull(i)?.toString().orEmpty().also { if (i < s.length) i++ }
            var open = 0
            val start = i + 1
            while (i < s.length) {
                when (s[i]) {
                    '\\' -> i++
                    '{' -> open++
                    '}' -> if (--open == 0) return s.substring(start, i++)
                }
                i++
            }
            i = s.length
            return s.substring(minOf(start, s.length))
        }

        private fun optional(): Node? {
            spaces()
            if (s.getOrNull(i) != '[') return null
            i++
            return row(until = ']').also { if (s.getOrNull(i) == ']') i++ }
        }

        private fun words(text: String) = text.replace(ESCAPED, "$1").replace('~', ' ').replace("$", "")

        /** A bracket after `\left`, `\right` or `\big`; "." is none. */
        private fun bracket(): String {
            spaces()
            if (s.getOrNull(i) == '\\') return name().let { OPENERS[it] ?: CLOSERS[it] ?: ORDINARY[it] ?: RELATION[it] ?: it }
            return s.getOrNull(i)?.toString().orEmpty().also { i++ }.let { if (it == "<") "⟨" else if (it == ">") "⟩" else it }
        }

        private fun color(name: String): Int? {
            val hex = name.trim().removePrefix("#")
            return COLORS[name.trim().lowercase()]?.toInt() ?: hex.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { (it or 0xFF000000).toInt() }
        }

        private fun atom(): Node? {
            val c = s[i]
            if (c == '\\') return done(name())
            i++
            return when (c) {
                '{' -> row().also { if (s.getOrNull(i) == '}') i++ }.let { it as? Row ?: Row(listOf(it)) }
                '~' -> Space(0.28f)
                '-', '−' -> Sym("−", Kind.BIN)
                '+' -> Sym("+", Kind.BIN)
                '*' -> Sym("∗", Kind.BIN)
                '=', '<', '>', ':' -> Sym(c.toString(), Kind.REL)
                ',', ';' -> Sym(c.toString(), Kind.PUNCT)
                '(', '[' -> Sym(c.toString(), Kind.OPEN)
                ')', ']', '!', '?' -> Sym(c.toString(), Kind.CLOSE)
                in '0'..'9' -> {
                    val start = i - 1
                    while (i < s.length && (s[i] in '0'..'9' || (s[i] in ".," && s.getOrNull(i + 1) in '0'..'9'))) i++
                    Sym(s.substring(start, i))
                }
                in 'a'..'z', in 'A'..'Z' -> Sym(c.toString(), face = Face.ITALIC)
                else -> {
                    // Words of another script, and signs written as themselves.
                    val start = i - 1
                    if (c.isHighSurrogate() && i < s.length) i++
                    if (c.isLetter()) while (i < s.length && s[i].isLetter() && !s[i].isLatin()) i++
                    val text = s.substring(start, i)
                    val kind = when (text) { in RELATION_SIGNS -> Kind.REL; in BINARY_SIGNS -> Kind.BIN; "·" -> Kind.BIN; in OPENER_SIGNS -> if (text == "|" || text == "‖") Kind.ORD else Kind.OPEN; in CLOSER_SIGNS -> Kind.CLOSE; else -> Kind.ORD }
                    if (text in BIG_SIGNS) Big(text, limits = text !in INTEGRALS, sign = true) else Sym(text, kind, if (c.code >= 0x1100) Face.TEXT else if (text in GREEK_SIGNS) Face.ITALIC else Face.UPRIGHT)
                }
            }
        }

        private fun done(name: String): Node? {
            GREEK[name]?.let { return Sym(it, face = Face.ITALIC) }
            BINARY[name]?.let { return Sym(it, Kind.BIN) }
            RELATION[name]?.let { return Sym(it, Kind.REL) }
            OPENERS[name]?.let { return Sym(it, Kind.OPEN) }
            CLOSERS[name]?.let { return Sym(it, Kind.CLOSE) }
            ORDINARY[name]?.let { return Sym(it, if (it in "…⋯") Kind.INNER else Kind.ORD) }
            SIGNS[name]?.let { return Big(it, limits = it !in INTEGRALS, sign = true) }
            LIMIT_WORDS[name]?.let { return Big(it, limits = true, sign = false) }
            SPACES[name]?.let { return Space(it) }
            ACCENTS[name]?.let { return Accent(argument(), it) }
            if (name in WORDS) return Sym(name, Kind.OP)
            TEXTS[name]?.let { return Sym(words(raw()), face = it) }
            FACES[name]?.let { face -> return refaced(argument(), face) }
            HEIGHTS[name.trimEnd('l', 'r', 'm')]?.let { em -> return Delimiter(bracket(), em, when (name.last()) { 'l' -> Kind.OPEN; 'r' -> Kind.CLOSE; 'm' -> Kind.REL; else -> Kind.ORD }) }
            if (name in IGNORED || name.isEmpty()) return null
            return when (name) {
                "frac", "over" -> Frac(argument(), argument())
                "dfrac", "cfrac" -> Frac(argument(), argument(), size = Size.LARGE)
                "tfrac" -> Frac(argument(), argument(), size = Size.SMALL)
                "binom", "dbinom", "tbinom" -> Fence("(", ")", Frac(argument(), argument(), bar = false))
                "sqrt" -> optional().let { index -> Root(argument(), index) }
                "mathbb", "mathcal", "mathscr", "mathfrak" -> Sym(lettered(name, raw().trim()))
                "operatorname" -> { val limits = s.getOrNull(i) == '*'; if (limits) i++; words(raw()).let { if (limits) Big(it, limits = true, sign = false) else Sym(it, Kind.OP) } }
                "left" -> {
                    val open = bracket()
                    val inner = mutableListOf(row())
                    while (command() == "middle") { name(); inner += Delimiter(bracket(), 1.2f, Kind.REL); inner += row() }
                    // Cells or rows cannot start inside a bracket; what follows is read as part of it.
                    val close = if (command() == "right") { name(); bracket() } else ""
                    Fence(open, close, inner.singleOrNull() ?: Row(inner))
                }
                "overset", "stackrel" -> { val over = argument(); Stack(argument(), over, null, Kind.REL) }
                "underset" -> { val under = argument(); Stack(argument(), null, under, Kind.REL) }
                "xrightarrow", "xleftarrow", "xRightarrow" -> { val under = optional(); Stack(Sym(if (name == "xleftarrow") "⟵" else if (name == "xRightarrow") "⟹" else "⟶", Kind.REL), argument(), under, Kind.REL) }
                "not" -> argument().let { node -> if (node is Sym) Sym(NEGATED[node.text] ?: (node.text + "\u0338"), node.kind, node.face) else node }
                "bmod" -> Sym("mod", Kind.BIN)
                "pmod" -> Row(listOf(Space(0.5f), Sym("(", Kind.OPEN), Sym("mod"), Space(0.33f), argument(), Sym(")", Kind.CLOSE)))
                "mod" -> Row(listOf(Space(0.5f), Sym("mod"), Space(0.33f)))
                "boxed", "fbox" -> Boxed(argument())
                "ce" -> refaced(Reader(chemical(raw())).whole(), Face.UPRIGHT)
                "textcolor" -> { val argb = color(raw()); argument().let { if (argb == null) it else Tinted(it, argb) } }
                "tag" -> { i += if (s.getOrNull(i) == '*') 1 else 0; Row(listOf(Space(2f), Sym("(" + words(raw()) + ")"))) }
                "phantom", "hphantom", "vphantom", "label", "vspace", "hspace" -> { raw(); null }
                "mathop", "mathbin", "mathrel", "mathord", "mathstrut" -> argument()
                "begin" -> environment(raw().trim())
                else -> Sym("\\$name", face = Face.MONO)
            }
        }

        /** `H2O` and `2H2 + O2 -> 2H2O`: a number behind an element or a bracket counts it. */
        private fun chemical(text: String) = text.replace("<=>", "\\rightleftharpoons ").replace("->", "\\rightarrow ").replace(COUNTED, "_{$0}")

        private fun environment(name: String): Node {
            val spec = if (name == "array" || name == "alignedat" || name == "tabular") raw() else null
            val (rows, lines) = rows { false }
            if (command() == "end") { name(); raw() }
            val columns = rows.maxOf { it.size }
            fun matrix(open: String, close: String) = Grid(rows, List(columns) { Align.CENTER }, { if (it > 0) 0.9f else 0f }, loose = false, lines = lines).let { if (open.isEmpty()) it else Fence(open, close, it) }
            return when (name.trimEnd('*')) {
                "matrix", "smallmatrix" -> matrix("", "")
                "pmatrix" -> matrix("(", ")")
                "bmatrix" -> matrix("[", "]")
                "Bmatrix" -> matrix("{", "}")
                "vmatrix" -> matrix("|", "|")
                "Vmatrix" -> matrix("‖", "‖")
                "cases", "dcases", "rcases" -> Grid(rows, List(columns) { Align.LEFT }, { if (it > 0) 1f else 0f }, loose = false).let { if (name == "rcases") Fence("", "}", it) else Fence("{", "", it) }
                "array", "tabular" -> {
                    val aligns = spec.orEmpty().mapNotNull { when (it) { 'l' -> Align.LEFT; 'c' -> Align.CENTER; 'r' -> Align.RIGHT; else -> null } }
                    val bars = mutableSetOf<Int>()
                    var column = 0
                    spec.orEmpty().forEach { if (it == '|') bars += column else if (it in "lcr") column++ }
                    Grid(rows, List(columns) { aligns.getOrElse(it) { Align.CENTER } }, { if (it > 0) 0.9f else 0f }, loose = false, bars = bars, lines = lines)
                }
                "gathered", "gather", "multline" -> Grid(rows, List(columns) { Align.CENTER }, { 0f }, loose = true)
                else -> aligned(rows)
            }
        }

        private fun refaced(node: Node, face: Face): Node = when (node) {
            is Sym -> if (node.face == Face.TEXT) node else node.copy(face = face)
            // `\mathrm{kg}` is one word, not three letters.
            is Row -> if (node.nodes.isNotEmpty() && node.nodes.all { it is Sym && it.kind == Kind.ORD }) Sym(node.nodes.joinToString("") { (it as Sym).text }, face = face) else Row(node.nodes.map { refaced(it, face) })
            is Scripts -> node.copy(base = refaced(node.base, face), sup = node.sup?.let { refaced(it, face) }, sub = node.sub?.let { refaced(it, face) })
            else -> node
        }
    }

    private const val INTEGRALS = "∫∬∭∮"
    private val NEGATED = mapOf("=" to "≠", "∈" to "∉", "≡" to "≢", "∼" to "≁", "≈" to "≉", "⊂" to "⊄", "⊆" to "⊈", "∃" to "∄", "<" to "≮", ">" to "≯", "≤" to "≰", "≥" to "≱", "∣" to "∤", "∥" to "∦")

    private const val RAISED = "0⁰1¹2²3³4⁴5⁵6⁶7⁷8⁸9⁹+⁺−⁻=⁼(⁽)⁾nⁿiⁱ′′"
    private const val LOWERED = "0₀1₁2₂3₃4₄5₅6₆7₇8₈9₉+₊−₋=₌(₍)₎aₐeₑoₒxₓiᵢjⱼkₖnₙmₘtₜ"

    /** [node] in one line of plain text: for a list, an alert, a copy, and to be read aloud. */
    fun linear(node: Node): String = when (node) {
        is Sym -> node.text
        is Big -> node.text
        is Delimiter -> node.text
        is Space -> if (node.em >= 0.25f) " " else ""
        is Row -> {
            val out = StringBuilder()
            node.nodes.forEachIndexed { index, part ->
                val kind = kindOf(part)
                val before = node.nodes.getOrNull(index - 1)?.let(::kindOf)
                val spaced = kind == Kind.REL || (kind == Kind.BIN && before != null && before !in UNARY_AFTER)
                val words = linear(part)
                if (spaced) out.append(' ').append(words).append(' ')
                else {
                    if ((kind == Kind.OP || before == Kind.OP) && out.isNotEmpty() && out.last() != ' ' && before !in OPENING && !words.startsWith("(")) out.append(' ')
                    out.append(words)
                    if (kind == Kind.PUNCT) out.append(' ')
                }
            }
            out.toString().replace(SPACES_RUN, " ").trim()
        }
        is Scripts -> linear(node.base) + node.sub?.let { script(linear(it), LOWERED, "_") }.orEmpty() + node.sup?.let { script(linear(it), RAISED, "^") }.orEmpty()
        is Frac -> if (node.bar) grouped(node.top) + "/" + grouped(node.bottom) else linear(node.top) + " " + linear(node.bottom)
        is Root -> node.index?.let { script(linear(it), RAISED, "") }.orEmpty() + "√" + grouped(node.of)
        is Fence -> node.open.trim('.') + linear(node.of) + node.close.trim('.')
        is Accent -> linear(node.of) + when (node.mark) { Mark.HAT -> "\u0302"; Mark.TILDE -> "\u0303"; Mark.BAR -> "\u0304"; Mark.VEC -> "\u20D7"; Mark.DOT -> "\u0307"; Mark.DDOT -> "\u0308"; else -> "" }
        is Stack -> linear(node.base) + listOfNotNull(node.over, node.under).joinToString("") { "(" + linear(it) + ")" }
        is Grid -> node.rows.joinToString("; ") { row -> row.joinToString(if (node.loose) " " else ", ") { linear(it) }.trim() }
        is Boxed -> linear(node.of)
        is Tinted -> linear(node.of)
    }

    private val UNARY_AFTER = setOf(Kind.BIN, Kind.OP, Kind.REL, Kind.OPEN, Kind.PUNCT)
    private val OPENING = setOf(Kind.OPEN)

    private fun script(text: String, letters: String, sign: String): String {
        val signs = text.map { c -> letters.indexOf(c).takeIf { it >= 0 && it % 2 == 0 }?.let { letters[it + 1] } }
        return if (text.isNotEmpty() && signs.all { it != null }) signs.joinToString("") else if (text.length <= 1) sign + text else "$sign($text)"
    }

    private fun grouped(node: Node): String = linear(node).let { if (it.length <= 1 || it.all(Char::isLetterOrDigit)) it else "($it)" }

    fun kindOf(node: Node): Kind = when (node) {
        is Sym -> node.kind
        is Delimiter -> node.kind
        is Big -> Kind.OP
        is Scripts -> kindOf(node.base)
        is Stack -> node.kind
        is Fence, is Frac -> Kind.INNER
        is Tinted -> kindOf(node.of)
        else -> Kind.ORD
    }

    /** Whether [node] can be set as running text: signs in a line, and at most one small script on each. */
    fun isFlat(node: Node): Boolean = when (node) {
        is Sym, is Space -> true
        is Big -> !node.sign
        is Row -> node.nodes.all(::isFlat)
        is Scripts -> (node.sup == null || node.sub == null) && isPlain(node.base) && isPlain(node.sup ?: node.sub!!)
        else -> false
    }

    private fun isPlain(node: Node): Boolean = when (node) {
        is Sym, is Space -> true
        is Big -> !node.sign
        is Row -> node.nodes.all(::isPlain)
        else -> false
    }

    /** The parts of a formula inside a sentence: each is running text or a drawing of its own, so that a long one can wrap. */
    fun parts(node: Node): List<Node> = (node as? Row)?.nodes ?: listOf(node)
}
