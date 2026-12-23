package cn.edu.sicnu.scnujw.core.markdown

/**
 * LaTeX 子集解析（2.2.21）。
 *
 * ## 为什么自己写
 *
 * Maven Central 上只有两个 LaTeX 库，都不能进这个项目：
 *  - `ru.noties:jlatexmath-android` 是 **GPLv2 且没有 Classpath Exception** —— 链接进来，
 *    整个应用（MIT）就得以 GPL 分发；
 *  - `org.scilab.forge:jlatexmath` 虽是 GPLv2 + CE，但绘制后端依赖 `java.awt.Graphics2D`，
 *    Android 上没有这个类。
 * KaTeX / MathJax 只有 WebView 一条路，而 `UI_DESIGN.md` 明文禁止用 WebView 渲染正文
 * （长列表高度算不准、主题也不跟）。所以解析与排版自己写，和 [Markdown] 是同一个决定。
 *
 * ## 它产出什么、不产出什么
 *
 * 这里只做**语法**：源码 → [LxNode] 树。宽高、基线、线段坐标全部由 [LatexLayout] 算，
 * 那是纯函数、可 JVM 单测；本文件也一样（不引用任何 Android 类型）。
 *
 * ## 容忍度
 *
 * 与 [Markdown] 同一条契约：**流式输出时公式是半截的**。任何不完整的源码都不许抛异常、
 * 不许吞掉后面的正文 —— `\frac{` 就是 `\frac` 少一个参数，结果是一个空分母的分式，
 * 而不是一段被丢掉的文字。
 */
object Latex {

    /** 单个公式的源码上限。超过就整体降级为源码文本（防一条病态公式把主线程拖住）。 */
    const val MAX_TEX = 2000

    /** 嵌套深度上限（`\frac{\frac{…}}` 递归）。 */
    const val MAX_DEPTH = 24

    /** 原子数上限。 */
    const val MAX_NODES = 512

    /**
     * 解析一段公式源码。
     *
     * 永不抛异常：任何意外都被兜住，退化为 [LxNode.Fallback]（等宽源码，内容仍可读）。
     */
    fun parse(src: String): LxNode {
        if (src.isBlank()) return LxNode.Row(emptyList())
        if (src.length > MAX_TEX) return LxNode.Fallback(take(src))
        return runCatching { LxNode.Row(Parser(tokenize(src)).parseAll()) }
            .getOrElse { LxNode.Fallback(take(src)) }
    }

    private fun take(s: String) = if (s.length <= 120) s else s.take(120) + "…"

    /* ───────────────────────── 词法 ───────────────────────── */

    private sealed interface Elem {
        data class Chr(val c: Char) : Elem
        data class Cm(val name: String) : Elem
    }

    private fun tokenize(src: String): List<Elem> {
        val out = ArrayList<Elem>(src.length)
        var i = 0
        while (i < src.length) {
            val c = src[i]
            if (c == '\\' && i + 1 < src.length) {
                val next = src[i + 1]
                if (next.isLetter()) {
                    var j = i + 1
                    while (j < src.length && src[j].isLetter()) j++
                    out += Elem.Cm(src.substring(i + 1, j))
                    i = j
                } else {
                    // `\,`、`\{`、`\\`、`\ ` 这类单字符命令
                    out += Elem.Cm(next.toString())
                    i += 2
                }
            } else {
                out += Elem.Chr(c)
                i++
            }
        }
        return out
    }

    /* ───────────────────────── 语法 ───────────────────────── */

    private class Overflow : RuntimeException()

    private class Parser(private val els: List<Elem>) {
        private var i = 0
        private var nodeCount = 0
        private var depth = 0

        /** 上一次 [seq] 因为哪个记号停下；`null` = 到结尾了。 */
        private var stop: String? = null

        private fun tally() {
            nodeCount++
            if (nodeCount > MAX_NODES) throw Overflow()
        }

        fun parseAll(): List<LxNode> = seq(emptySet())

        private fun peek(): Elem? = els.getOrNull(i)

        private fun peekChr(): Char? = (peek() as? Elem.Chr)?.c

        private fun peekCmd(): String? = (peek() as? Elem.Cm)?.name

        /**
         * 一列相邻节点。
         *
         * [stops] 是「遇到就停、但不消费」的记号（`}`、`&`、`\\`、`\right`、`\end`）。
         * 停下时把记号写进 [stop]，调用方据此决定下一步。
         */
        private fun seq(stops: Set<String>): List<LxNode> {
            val out = ArrayList<LxNode>()
            stop = null
            while (i < els.size) {
                val el = els[i]
                val mark = when (el) {
                    is Elem.Chr -> el.c.toString()
                    is Elem.Cm -> el.name
                }
                if (mark in stops) {
                    stop = mark
                    return out
                }
                when (el) {
                    is Elem.Chr -> when (el.c) {
                        // group() 自己消费 `{`，这里不要再 i++
                        '{' -> out += wrap(group())
                        '}' -> {
                            // 落单的右花括号：停下交给上层；最外层则由 parseAll 丢弃
                            stop = "}"
                            return out
                        }
                        '^', '_' -> {
                            val sup = el.c == '^'
                            i++
                            attach(out, sup, scriptArg())
                        }
                        ' ', '\n', '\t', '\r' -> i++
                        '&' -> { i++; out += LxNode.Space(SPACE_CELL) }
                        '~' -> { i++; out += LxNode.Space(0.333f) }
                        else -> run(out, i)
                    }
                    is Elem.Cm -> {
                        // 先吃掉命令记号本身，再读它的参数：`command` 内部直接对着
                        // 「下一个记号」读 `{…}` / `[…]`，不做前进。
                        i++
                        command(out, el)
                    }
                }
            }
            return out
        }

        /** 单个节点包成 Row（保持 `Row` 的嵌套结构，排版层不用再判空）。 */
        private fun wrap(list: List<LxNode>): LxNode =
            if (list.size == 1) list.first() else LxNode.Row(list)

        /** 读一个 `{…}` 分组（或到结尾），返回其中的节点。 */
        private fun group(): List<LxNode> {
            if (peekChr() != '{') return emptyList()
            i++
            depth++
            if (depth > MAX_DEPTH) throw Overflow()
            val body = seq(setOf("}"))
            if (peekChr() == '}') i++
            depth--
            return body
        }

        /** 读一个 `{…}` 分组的**纯文本**（`\text{…}`、环境名、颜色名都走这里）。 */
        private fun groupText(): String {
            val sb = StringBuilder()
            if (peekChr() != '{') {
                // `\begin matrix` 这种少见的写法：只吃一个记号
                val el = peek() ?: return ""
                i++
                return when (el) {
                    is Elem.Chr -> el.c.toString()
                    is Elem.Cm -> el.name
                }
            }
            i++
            var level = 0
            while (i < els.size) {
                val e = els[i]
                when {
                    e is Elem.Chr && e.c == '{' -> { level++; sb.append('{'); i++ }
                    e is Elem.Chr && e.c == '}' -> {
                        if (level == 0) { i++; break }
                        level--; sb.append('}'); i++
                    }
                    e is Elem.Chr -> { sb.append(e.c); i++ }
                    e is Elem.Cm -> {
                        // 源码里的命令原样保留：`\text{a\&b}` 里的 `\&` 要留成 `\&`
                        sb.append('\\').append(e.name)
                        if (e.name.length > 1) sb.append(' ')
                        i++
                    }
                }
            }
            return sb.toString()
        }

        /** `\sqrt[3]{…}` 的方括号参数。没有就返回 null。 */
        private fun bracketText(): String? {
            if (peekChr() != '[') return null
            i++
            val sb = StringBuilder()
            var level = 0
            while (i < els.size) {
                val e = els[i]
                when {
                    e is Elem.Chr && e.c == '[' -> { level++; sb.append('['); i++ }
                    e is Elem.Chr && e.c == ']' -> {
                        if (level == 0) { i++; break }
                        level--; sb.append(']'); i++
                    }
                    e is Elem.Chr -> { sb.append(e.c); i++ }
                    e is Elem.Cm -> { sb.append('\\').append(e.name); i++ }
                }
            }
            return sb.toString()
        }

        /** 上下标的参数：`{…}` 或紧跟的一个记号（`x^12` 只吃 `1`，与 TeX 一致）。 */
        private fun scriptArg(): List<LxNode> {
            if (i >= els.size) return emptyList()
            if (peekChr() == '{') return group()
            val el = els[i]
            return when (el) {
                is Elem.Chr -> {
                    if (el.c == '}' || el.c == '&') return emptyList()
                    i++
                    listOf(LxNode.Sym(el.c.toString(), kindOf(el.c)))
                }
                is Elem.Cm -> {
                    val tmp = ArrayList<LxNode>()
                    command(tmp, el)
                    if (tmp.isEmpty()) emptyList() else listOf(wrap(tmp))
                }
            }
        }

        private fun attach(out: MutableList<LxNode>, sup: Boolean, arg: List<LxNode>) {
            val base = if (out.isEmpty()) LxNode.Row(emptyList()) else out.removeAt(out.size - 1)
            out += when (base) {
                is LxNode.Scripts -> if (sup) base.copy(sup = arg) else base.copy(sub = arg)
                is LxNode.BigOp -> if (sup) base.copy(sup = arg) else base.copy(sub = arg)
                else -> LxNode.Scripts(base, if (sup) arg else null, if (sup) null else arg)
            }
        }

        /**
         * 连续的同类字符合成一个 [LxNode.Sym]。
         *
         * 合并的理由是**测量**：`abc` 一次量出的宽度带 kerning，逐字量再相加会松一圈。
         * 运算符两侧补中缝（TeX 的 `\medmuskip` 语义），否则 `a+b` 会挤成一坨。
         */
        private fun run(out: MutableList<LxNode>, start: Int) {
            var j = start
            val sb = StringBuilder()
            var kind: LxKind? = null
            while (j < els.size) {
                val e = els[j] as? Elem.Chr ?: break
                val c = e.c
                if (c == '{' || c == '}' || c == '^' || c == '_' || c == '&' || c == '~') break
                if (c == ' ' || c == '\n' || c == '\t' || c == '\r') break
                val k = kindOf(c)
                if (k == LxKind.Op) {
                    if (sb.isNotEmpty()) { tally(); out += LxNode.Sym(sb.toString(), kind ?: LxKind.Var); sb.clear() }
                    tally()
                    out += LxNode.Space(SPACE_OP)
                    out += LxNode.Sym(displayOp(c), LxKind.Op)
                    out += LxNode.Space(SPACE_OP)
                    j++
                    kind = null
                    continue
                }
                if (kind != null && kind != k) break
                kind = k
                sb.append(c)
                j++
            }
            if (sb.isNotEmpty()) {
                tally()
                out += LxNode.Sym(sb.toString(), kind ?: LxKind.Var)
            }
            // 一个字符都没吃掉也要前进，否则空转
            i = if (j == start) start + 1 else j
        }

        /** 一条命令。进入时 [i] 已指向命令之后的记号。 */
        private fun command(out: MutableList<LxNode>, el: Elem.Cm) {
            val name = el.name
            when (name) {
                "frac", "dfrac", "tfrac", "cfrac" -> {
                    val num = group()
                    val den = group()
                    tally()
                    out += LxNode.Frac(num, den)
                }

                "sqrt" -> {
                    val idx = bracketText()
                    val body = group()
                    tally()
                    out += LxNode.Sqrt(body, if (idx.isNullOrBlank()) null else listOf(LxNode.Sym(idx.trim(), LxKind.Upright)))
                }

                "text", "textrm", "mbox", "textit" -> {
                    val t = groupText()
                    if (t.isNotEmpty()) { tally(); out += LxNode.Sym(t, LxKind.Upright) }
                }

                "mathrm", "operatorname", "mathbf" -> {
                    val body = group()
                    tally()
                    out += LxNode.Styled(body, upright = true, color = null)
                    if (name == "operatorname") out += LxNode.Space(SPACE_THIN)
                }

                "mathit" -> {
                    val body = group()
                    tally()
                    out += LxNode.Styled(body, upright = false, color = null)
                }

                "mathbb", "mathcal", "mathfrak" -> {
                    val t = groupText()
                    val mapped = buildString { for (ch in t) append(BLACKBOARD[ch] ?: ch) }
                    if (mapped.isNotEmpty()) { tally(); out += LxNode.Sym(mapped, LxKind.Upright) }
                }

                "left" -> {
                    val l = delimiter()
                    val body = seq(setOf("right"))
                    val r = if (stop == "right") { i++; delimiter() } else null
                    tally()
                    out += LxNode.Delim(l, body, r)
                }

                "right" -> {
                    // 落单的 `\right`：吃掉它的定界符，别让它变成孤儿符号
                    delimiter()
                }

                "begin" -> {
                    val envName = groupText().trim()
                    val env = MatrixEnv.of(envName)
                    if (env == null) {
                        tally()
                        out += LxNode.Fallback("\\begin{$envName}")
                    } else {
                        out += matrix(env)
                    }
                }

                "end" -> groupText() // 由 [matrix] 消费；落单时忽略

                "color" -> {
                    val c = parseColor(groupText())
                    // `\color{x}` 作用于这一组里**剩下的全部内容**（与 LaTeX 一致）
                    val body = seq(emptySet())
                    if (body.isNotEmpty()) { tally(); out += LxNode.Styled(body, upright = null, color = c) }
                }

                "textcolor" -> {
                    val c = parseColor(groupText())
                    val body = group()
                    tally()
                    out += LxNode.Styled(body, upright = null, color = c)
                }

                "vec", "overrightarrow" -> accent(out, AccentMark.Vec)
                "bar" -> accent(out, AccentMark.Bar)
                "overline" -> accent(out, AccentMark.Overline)
                "hat", "widehat" -> accent(out, AccentMark.Hat)
                "dot" -> accent(out, AccentMark.Dot)

                ",", ":", ";", ">", " " -> out += LxNode.Space(SPACES[name] ?: SPACE_THIN)
                "quad" -> out += LxNode.Space(1f)
                "qquad" -> out += LxNode.Space(2f)
                "!" -> out += LxNode.Space(-0.166f)
                "\\" -> out += LxNode.Space(SPACE_ROW)   // 矩阵外的 `\\` 当一个大空格
                "{" -> { tally(); out += LxNode.Sym("{", LxKind.Upright) }
                "}" -> { tally(); out += LxNode.Sym("}", LxKind.Upright) }
                "%", "$", "_", "&", "#" -> { tally(); out += LxNode.Sym(name, LxKind.Upright) }
                "lvert", "rvert", "vert" -> { tally(); out += LxNode.Sym("|", LxKind.Upright) }
                "lVert", "rVert", "Vert" -> { tally(); out += LxNode.Sym("‖", LxKind.Upright) }
                "langle" -> { tally(); out += LxNode.Sym("⟨", LxKind.Upright) }
                "rangle" -> { tally(); out += LxNode.Sym("⟩", LxKind.Upright) }
                "lfloor" -> { tally(); out += LxNode.Sym("⌊", LxKind.Upright) }
                "rfloor" -> { tally(); out += LxNode.Sym("⌋", LxKind.Upright) }
                "lceil" -> { tally(); out += LxNode.Sym("⌈", LxKind.Upright) }
                "rceil" -> { tally(); out += LxNode.Sym("⌉", LxKind.Upright) }

                else -> {
                    GREEK[name]?.let { g ->
                        tally()
                        out += LxNode.Sym(g.first.toString(), if (g.second) LxKind.Upright else LxKind.Greek)
                        return
                    }
                    OPS[name]?.let { ch ->
                        tally()
                        out += LxNode.Space(SPACE_OP)
                        out += LxNode.Sym(ch, LxKind.Op)
                        out += LxNode.Space(SPACE_OP)
                        return
                    }
                    FUNCS[name]?.let { label ->
                        tally()
                        out += LxNode.Sym(label, LxKind.Func)
                        out += LxNode.Space(SPACE_THIN)
                        return
                    }
                    BIGOPS[name]?.let { ch ->
                        tally()
                        out += LxNode.BigOp(ch, sup = null, sub = null)
                        return
                    }
                    // 未知命令：源码原样留成一段等宽文本。**只吞这一条命令**，后面的照常解析
                    tally()
                    out += LxNode.Fallback("\\$name")
                }
            }
        }

        private fun accent(out: MutableList<LxNode>, mark: AccentMark) {
            val body = group()
            tally()
            out += LxNode.Accent(body, mark)
        }

        /** 读 `\left` / `\right` 后面的那个定界符。`.` 表示「这一侧不画」。 */
        private fun delimiter(): String? {
            val el = peek() ?: return null
            i++
            return when (el) {
                is Elem.Chr -> if (el.c == '.') null else el.c.toString()
                is Elem.Cm -> when (el.name) {
                    "{", "}" -> "{"
                    "|", "vert", "lvert", "rvert" -> "|"
                    "Vert", "lVert", "rVert" -> "‖"
                    "langle" -> "⟨"
                    "rangle" -> "⟩"
                    "lfloor" -> "⌊"
                    "rfloor" -> "⌋"
                    "lceil" -> "⌈"
                    "rceil" -> "⌉"
                    "." -> null
                    else -> "("
                }
            }
        }

        /**
         * `\begin{matrix} a & b \\ c & d \end{matrix}`。
         *
         * 单元格用 `&` 分隔、行用 `\\`。**未闭合的 `\end` 不报错** —— 流式输出里
         * `\end{aligned}` 是一段一段吐出来的，读到结尾就当结束了。
         */
        private fun matrix(env: MatrixEnv): LxNode {
            depth++
            if (depth > MAX_DEPTH) throw Overflow()
            val rows = ArrayList<List<List<LxNode>>>()
            var cells = ArrayList<List<LxNode>>()
            var closed = false
            while (i < els.size) {
                val cell = seq(setOf("&", "\\", "end"))
                cells += cell
                when (stop) {
                    "&" -> { i++ }
                    "\\" -> { i++; rows += cells; cells = ArrayList() }
                    "end" -> {
                        i++
                        groupText()
                        rows += cells
                        closed = true
                        break
                    }
                    else -> {
                        rows += cells
                        closed = true
                        break
                    }
                }
            }
            if (!closed) rows += cells
            depth--
            tally()
            return LxNode.Matrix(rows, env)
        }
    }

    /* ───────────────────────── 字符表 ───────────────────────── */

    private const val SPACE_THIN = 0.166f
    private const val SPACE_OP = 0.22f
    private const val SPACE_CELL = 0.6f
    private const val SPACE_ROW = 0.8f

    private fun kindOf(c: Char): LxKind = when {
        c.isDigit() -> LxKind.Num
        c == '.' || c == ',' -> LxKind.Upright
        c in "+-=<>/*" -> LxKind.Op
        c == '(' || c == ')' || c == '[' || c == ']' ||
            c == '|' || c == '!' || c == '?' || c == ';' || c == ':' -> LxKind.Upright
        c.code < 128 && c.isLetter() -> LxKind.Var
        c.isLetter() -> LxKind.Upright
        else -> LxKind.Op
    }

    /** ASCII 里的运算符换成排版用的「数学字符」：`*` 是乘号不是星号，`-` 是减号不是连字符。 */
    private fun displayOp(c: Char): String = when (c) {
        '*' -> "∗"
        '-' -> "−"
        '<' -> "⟨"
        '>' -> "⟩"
        else -> c.toString()
    }

    private val SPACES: Map<String, Float> = mapOf(
        "," to 0.166f,
        ":" to 0.222f,
        ";" to 0.277f,
        ">" to 0.222f,
        " " to 0.333f,
    )

    /** 希腊字母 → (字符, 是否大写)。大写希腊字母在数学里是正体。 */
    private val GREEK: Map<String, Pair<Char, Boolean>> = buildMap {
        put("alpha", 'α' to false); put("beta", 'β' to false); put("gamma", 'γ' to false)
        put("delta", 'δ' to false); put("epsilon", 'ε' to false); put("varepsilon", 'ε' to false)
        put("zeta", 'ζ' to false); put("eta", 'η' to false); put("theta", 'θ' to false)
        put("vartheta", 'ϑ' to false); put("iota", 'ι' to false); put("kappa", 'κ' to false)
        put("lambda", 'λ' to false); put("mu", 'μ' to false); put("nu", 'ν' to false)
        put("xi", 'ξ' to false); put("omicron", 'ο' to false); put("pi", 'π' to false)
        put("varpi", 'ϖ' to false); put("rho", 'ρ' to false); put("varrho", 'ϱ' to false)
        put("sigma", 'σ' to false); put("varsigma", 'ς' to false); put("tau", 'τ' to false)
        put("upsilon", 'υ' to false); put("phi", 'φ' to false); put("varphi", 'ϕ' to false)
        put("chi", 'χ' to false); put("psi", 'ψ' to false); put("omega", 'ω' to false)
        put("Gamma", 'Γ' to true); put("Delta", 'Δ' to true); put("Theta", 'Θ' to true)
        put("Lambda", 'Λ' to true); put("Xi", 'Ξ' to true); put("Pi", 'Π' to true)
        put("Sigma", 'Σ' to true); put("Upsilon", 'Υ' to true); put("Phi", 'Φ' to true)
        put("Psi", 'Ψ' to true); put("Omega", 'Ω' to true)
    }

    private val OPS: Map<String, String> = mapOf(
        "times" to "×", "div" to "÷", "pm" to "±", "mp" to "∓", "cdot" to "·",
        "ast" to "∗", "star" to "⋆", "circ" to "∘", "bullet" to "•",
        "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥", "neq" to "≠", "ne" to "≠",
        "approx" to "≈", "equiv" to "≡", "sim" to "∼", "simeq" to "≃", "cong" to "≅",
        "propto" to "∝", "ll" to "≪", "gg" to "≫",
        "infty" to "∞", "partial" to "∂", "nabla" to "∇",
        "forall" to "∀", "exists" to "∃", "nexists" to "∄",
        "in" to "∈", "notin" to "∉", "ni" to "∋",
        "subset" to "⊂", "subseteq" to "⊆", "supset" to "⊃", "supseteq" to "⊇",
        "cup" to "∪", "cap" to "∩", "setminus" to "∖", "emptyset" to "∅", "varnothing" to "∅",
        "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "leftrightarrow" to "↔",
        "Rightarrow" to "⇒", "Leftarrow" to "⇐", "Leftrightarrow" to "⇔",
        "mapsto" to "↦", "implies" to "⟹", "iff" to "⟺",
        "dots" to "…", "ldots" to "…", "cdots" to "⋯", "vdots" to "⋮", "ddots" to "⋱",
        "angle" to "∠", "perp" to "⊥", "parallel" to "∥", "triangle" to "△",
        "because" to "∵", "therefore" to "∴", "square" to "□",
        "prime" to "′", "degree" to "°", "ell" to "ℓ", "hbar" to "ℏ",
        "neg" to "¬", "land" to "∧", "lor" to "∨",
    )

    private val FUNCS: Map<String, String> = buildMap {
        listOf(
            "sin", "cos", "tan", "cot", "sec", "csc",
            "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "coth",
            "log", "ln", "lg", "exp", "det", "gcd", "dim", "deg", "arg", "mod",
        ).forEach { put(it, it) }
        put("lim", "lim"); put("max", "max"); put("min", "min")
        put("sup", "sup"); put("inf", "inf"); put("limsup", "lim sup"); put("liminf", "lim inf")
    }

    private val BIGOPS: Map<String, String> = mapOf(
        "sum" to "∑", "prod" to "∏", "coprod" to "∐",
        "int" to "∫", "iint" to "∬", "iiint" to "∭", "oint" to "∮",
        "bigcup" to "⋃", "bigcap" to "⋂", "bigoplus" to "⨁", "bigotimes" to "⨂",
    )

    private val BLACKBOARD: Map<Char, Char> = mapOf(
        'R' to 'ℝ', 'N' to 'ℕ', 'Z' to 'ℤ', 'Q' to 'ℚ', 'C' to 'ℂ',
        'H' to 'ℍ', 'P' to 'ℙ',
    )

    /**
     * `\color{…}` 的颜色名。十六进制按原样；命名色由绘制层映射到一档**中间调**，
     * 保证在浅色与深色气泡上都读得出来（纯黑在深色主题下、纯白在浅色主题下等于隐形）。
     */
    fun parseColor(raw: String): LxColor? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        if (t.startsWith("#")) {
            val hex = t.removePrefix("#")
            val v = hex.toLongOrNull(16) ?: return null
            return when (hex.length) {
                6 -> LxColor.Argb((0xFF000000L or v).toInt())
                3 -> {
                    val r = ((v shr 8) and 0xF).toInt()
                    val g = ((v shr 4) and 0xF).toInt()
                    val b = (v and 0xF).toInt()
                    LxColor.Argb((0xFF000000L or (r * 17L shl 16) or (g * 17L shl 8) or b.toLong()).toInt())
                }
                else -> null
            }
        }
        return LxColor.Named(t.lowercase())
    }
}

/* ───────────────────────── 语法树 ───────────────────────── */

/** 一个公式节点。只讲语法，不含任何尺寸。 */
sealed interface LxNode {
    /** 一段同字形同尺寸的字符（`abc`、`x^2` 里的 `2`）。 */
    data class Sym(val text: String, val kind: LxKind) : LxNode

    /** 固定间距，单位是 em。负数用于收紧。 */
    data class Space(val em: Float) : LxNode

    /** 一段带颜色（或强制正/斜体）的子串。 */
    data class Styled(val body: List<LxNode>, val upright: Boolean?, val color: LxColor?) : LxNode

    data class Frac(val num: List<LxNode>, val den: List<LxNode>) : LxNode

    data class Sqrt(val body: List<LxNode>, val index: List<LxNode>?) : LxNode

    data class Scripts(val base: LxNode, val sup: List<LxNode>?, val sub: List<LxNode>?) : LxNode

    data class Delim(val left: String?, val body: List<LxNode>, val right: String?) : LxNode

    data class BigOp(val sym: String, val sup: List<LxNode>?, val sub: List<LxNode>?) : LxNode

    data class Accent(val body: List<LxNode>, val mark: AccentMark) : LxNode

    data class Matrix(val rows: List<List<List<LxNode>>>, val env: MatrixEnv) : LxNode

    /** 水平排列。 */
    data class Row(val items: List<LxNode>) : LxNode

    /** 无法解析、原样显示的源码（等宽字体）。 */
    data class Fallback(val tex: String) : LxNode
}

/** 字形类别：决定斜体/正体与测量方式。 */
enum class LxKind {
    /** 数学变量，斜体。 */
    Var,

    /** 数字与点号，正体。 */
    Num,

    /** 运算符与关系符，正体。 */
    Op,

    /** 函数名（`sin`、`log`），正体。 */
    Func,

    /** 正体（`\text`、括号、标点）。 */
    Upright,

    /** 小写希腊字母，斜体。 */
    Greek,

    /** 等宽（降级源码）。 */
    Mono,
}

enum class AccentMark { Bar, Overline, Vec, Hat, Dot }

/** `\begin{matrix}` 一族的环境。 */
enum class MatrixEnv {
    Plain, Paren, Bracket, VBar, Cases, Aligned;

    companion object {
        fun of(name: String): MatrixEnv? = when (name) {
            "matrix", "array", "smallmatrix" -> Plain
            "pmatrix" -> Paren
            "bmatrix" -> Bracket
            "vmatrix", "Vmatrix" -> VBar
            "cases" -> Cases
            "aligned", "align", "align*", "gathered", "split" -> Aligned
            else -> null
        }
    }
}

/** 公式里的显式颜色。绘制时再解析成 Compose 的 `Color`。 */
sealed interface LxColor {
    data class Argb(val value: Int) : LxColor

    /** 命名色：`red`、`blue`、`black`…由绘制层映射到主题色板。 */
    data class Named(val name: String) : LxColor
}
