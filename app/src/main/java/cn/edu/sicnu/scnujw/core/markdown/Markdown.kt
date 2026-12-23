package cn.edu.sicnu.scnujw.core.markdown

/**
 * 一个够用的 Markdown 子集解析器（纯 Kotlin，无依赖）。
 *
 * 为什么自己写：Android 上没有 markdown-it（那是 JS 库）；Markwon 要额外拉依赖、
 * 且它的输出是 TextView，塞不进 Compose 的气泡排版；WebView 在长列表里高度算不准、
 * 也没法跟着主题走。模型实际输出的 Markdown 又很集中 —— 标题、列表、代码块、表格、
 * 加粗与链接 —— 覆盖这几样就够了。
 *
 * **最重要的一条约束：流式输出时文本是半截的。**
 * 每收到几个 token 就会重新解析一次，所以解析器必须容忍：
 *  - 未闭合的 ``` 代码块（一直读到结尾）；
 *  - 未闭合的 `**` 或 `` ` ``（当普通文本）；
 *  - 写了一半的表格（最后一列可能没有右竖线）。
 * 绝不能因为半截语法抛异常或把整段吞掉 —— 那会让界面在生成过程中闪烁。
 */
sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class CodeBlock(val language: String, val code: String) : MdBlock
    data class BulletList(val items: List<String>) : MdBlock
    data class OrderedList(val items: List<String>, val start: Int) : MdBlock
    data class Quote(val text: String) : MdBlock
    data object Divider : MdBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock

    /**
     * 块级公式（2.2.21）：`$$…$$` 独占一段。
     *
     * [tex] 已去掉两侧定界符。解析与排版在 [Latex] / `LatexLayout`，这里只负责切出来。
     */
    data class MathBlock(val tex: String) : MdBlock
}

/** 行内片段：加粗 / 斜体 / 删除线 / 行内代码 / 链接 / 普通文本。 */
sealed interface MdSpan {
    data class Text(val text: String) : MdSpan
    data class Code(val text: String) : MdSpan
    data class Bold(val children: List<MdSpan>) : MdSpan
    data class Italic(val children: List<MdSpan>) : MdSpan
    data class Strike(val children: List<MdSpan>) : MdSpan
    data class Link(val text: String, val url: String) : MdSpan

    /**
     * 行内公式（2.2.21）：`$…$` 或 `\(…\)`。
     *
     * [display] = true 表示它来自 `$$`（展示体：大运算符的上下限摆在上下、分式留白更大）。
     * `$$` 出现在一句话中间时不再单独切块 —— 那通常是「顺手写了一个短式子」，
     * 为它断成三行反而难读。
     */
    data class Math(val tex: String, val display: Boolean = false) : MdSpan
}

object Markdown {

    /** 解析整段文本。行内语法在渲染层再解析（[parseInline]），这里只切块。 */
    fun parse(src: String): List<MdBlock> {
        if (src.isBlank()) return emptyList()
        val lines = src.replace("\r\n", "\n").split('\n')
        val out = ArrayList<MdBlock>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            when {
                // ── 空行 ──
                trimmed.isEmpty() -> i++

                // ── 代码块（未闭合时一直读到结尾）──
                trimmed.startsWith("```") -> {
                    val lang = trimmed.removePrefix("```").trim()
                    val body = ArrayList<String>()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) {
                        body += lines[i]
                        i++
                    }
                    if (i < lines.size) i++ // 跳过闭合行
                    out += MdBlock.CodeBlock(lang, body.joinToString("\n"))
                }

                // ── 块级公式（2.2.21）──
                //
                // 放在代码块之后：``` 里的 `$$` 是代码，不是公式。
                //
                // 未闭合的 `$$` **读到结尾** —— 与上面代码块同一条契约。流式输出里
                // 先半个公式、再补全，一路都在长 —— 先显示半成品公式，比先显示源码再跳变好。
                // 注意这与行内 `$` 的口径相反（行内未闭合降级为字面）：一段话里出现单个 `$`
                // （价格）太平常，而独占一行的 `$$` 在自然文本里几乎不会出现。
                trimmed.startsWith("$$") -> {
                    val first = trimmed.removePrefix("$$")
                    if (first.endsWith("$$") && first.length >= 2) {
                        out += MdBlock.MathBlock(first.dropLast(2).trim())
                        i++
                    } else {
                        val body = ArrayList<String>()
                        if (first.isNotBlank()) body += first
                        i++
                        while (i < lines.size) {
                            val t = lines[i].trim()
                            if (t == "$$") {
                                i++
                                break
                            }
                            if (t.endsWith("$$")) {
                                body += t.dropLast(2)
                                i++
                                break
                            }
                            body += lines[i]
                            i++
                        }
                        out += MdBlock.MathBlock(body.joinToString("\n").trim())
                    }
                }

                // ── 分隔线 ──
                trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
                    out += MdBlock.Divider
                    i++
                }

                // ── 标题 ──
                HEADING.matches(trimmed) -> {
                    val m = HEADING.find(trimmed)!!
                    out += MdBlock.Heading(m.groupValues[1].length, m.groupValues[2].trim())
                    i++
                }

                // ── 表格：首行含 |，第二行是分隔行 ──
                trimmed.contains('|') && i + 1 < lines.size && isTableSeparator(lines[i + 1]) -> {
                    val header = splitRow(trimmed)
                    i += 2
                    val rows = ArrayList<List<String>>()
                    while (i < lines.size && lines[i].contains('|') && lines[i].trim().isNotEmpty()) {
                        rows += splitRow(lines[i].trim())
                        i++
                    }
                    out += MdBlock.Table(header, rows)
                }

                // ── 无序列表 ──
                BULLET.matches(line) -> {
                    val items = ArrayList<String>()
                    while (i < lines.size && BULLET.matches(lines[i])) {
                        items += lines[i].trim().removePrefix("- ").removePrefix("* ").removePrefix("+ ").trim()
                        i++
                    }
                    out += MdBlock.BulletList(items)
                }

                // ── 有序列表 ──
                ORDERED.matches(line) -> {
                    val items = ArrayList<String>()
                    val start = ORDERED.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                    while (i < lines.size && ORDERED.matches(lines[i])) {
                        items += ORDERED.find(lines[i])?.groupValues?.get(2)?.trim().orEmpty()
                        i++
                    }
                    out += MdBlock.OrderedList(items, start)
                }

                // ── 引用 ──
                trimmed.startsWith("> ") || trimmed == ">" -> {
                    val body = ArrayList<String>()
                    while (i < lines.size && (lines[i].trim().startsWith("> ") || lines[i].trim() == ">")) {
                        body += lines[i].trim().removePrefix(">").trim()
                        i++
                    }
                    out += MdBlock.Quote(body.joinToString("\n"))
                }

                // ── 普通段落：连续非空、非其他块的行合成一段 ──
                else -> {
                    val body = ArrayList<String>()
                    while (i < lines.size && lines[i].trim().isNotEmpty() && !startsBlock(lines, i)) {
                        body += lines[i].trim()
                        i++
                    }
                    // 兜底：这一行被 startsBlock 认成块开头，但上面的分支一个都没接住
                    // （`#`、`##` 这类只有记号没有标题文字的行就是这种情况）。
                    // 不推进 i 会在这里空转 —— 单测里就是「跑到这里就卡住」。
                    if (body.isEmpty() && i < lines.size) {
                        body += lines[i].trim()
                        i++
                    }
                    if (body.isNotEmpty()) out += MdBlock.Paragraph(body.joinToString("\n"))
                }
            }
        }
        return out
    }

    private val BULLET = Regex("^\\s*[-*+]\\s+\\S.*$")
    private val ORDERED = Regex("^\\s*(\\d+)[.)]\\s+(.*)$")

    /**
     * 标题行。提成常量而不是在循环里现建：流式时每个 delta 都会整段重解析，
     * 6000 字两百行就是每个 delta 现造几百个 `Regex` 对象（2.2.21 顺手修）。
     */
    private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
    private val TABLE_SEP_CELL = Regex(":?-{1,}:?")

    /** 这一行是不是另一个块的开头（用来结束段落）。 */
    private fun startsBlock(lines: List<String>, index: Int): Boolean {
        val line = lines[index]
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) return true
        if (trimmed.startsWith("$$")) return true
        if (trimmed.startsWith("#")) return true
        if (trimmed.startsWith(">")) return true
        if (trimmed == "---" || trimmed == "***" || trimmed == "___") return true
        if (BULLET.matches(line) || ORDERED.matches(line)) return true
        if (trimmed.contains('|') && index + 1 < lines.size && isTableSeparator(lines[index + 1])) return true
        return false
    }

    private fun isTableSeparator(line: String): Boolean {
        val t = line.trim()
        if (!t.contains('-')) return false
        return t.split('|').filter { it.isNotBlank() }.all { cell ->
            cell.trim().matches(TABLE_SEP_CELL)
        } && t.split('|').filter { it.isNotBlank() }.isNotEmpty()
    }

    private fun splitRow(line: String): List<String> {
        var t = line.trim()
        if (t.startsWith("|")) t = t.substring(1)
        if (t.endsWith("|")) t = t.dropLast(1)
        return t.split('|').map { it.trim() }
    }

    /**
     * 行内解析：`**粗**`、`*斜*`、`~~删~~`、`` `码` ``、`[文](url)`。
     *
     * 半截语法（只有左边的定界符）一律当普通文本 —— 流式时最常见的形态就是
     * 「刚打了一个 `**` 还没写完」。
     */
    fun parseInline(src: String): List<MdSpan> {
        if (src.isEmpty()) return emptyList()
        val out = ArrayList<MdSpan>()
        val buf = StringBuilder()
        var i = 0
        fun flush() {
            if (buf.isNotEmpty()) {
                out += MdSpan.Text(buf.toString())
                buf.clear()
            }
        }
        while (i < src.length) {
            // ── 公式优先（2.2.21）──
            //
            // 必须在 `` ` `` 与 `**` 之前：公式体要**整体**消费，否则 `$a*b*c$` 里的 `*`
            // 会被当成斜体、`$**x**$` 会变成加粗。这里的优先级只影响「谁先吃掉这一段」，
            // 不影响后面的分支 —— 每个分支消费完都直接 `continue`。
            if (src[i] == '\\' && i + 1 < src.length && src[i + 1] == '$') {
                buf.append('$')
                i += 2
                continue
            }
            if (src[i] == '\\' && i + 1 < src.length && (src[i + 1] == '(' || src[i + 1] == '[')) {
                val open = src[i + 1]
                val close = if (open == '(') "\\)" else "\\]"
                val end = src.indexOf(close, i + 2)
                if (end > i + 2) {
                    flush()
                    out += MdSpan.Math(src.substring(i + 2, end), display = open == '[')
                    i = end + 2
                    continue
                }
            }
            if (src.startsWith("$$", i)) {
                val end = src.indexOf("$$", i + 2)
                if (end > i + 2) {
                    flush()
                    out += MdSpan.Math(src.substring(i + 2, end), display = true)
                    i = end + 2
                    continue
                }
            }
            if (src[i] == '$') {
                val end = closeInlineMath(src, i)
                if (end > 0) {
                    flush()
                    out += MdSpan.Math(src.substring(i + 1, end))
                    i = end + 1
                    continue
                }
            }

            // 行内代码优先：里面的 * 不该被当成强调
            if (src[i] == '`') {
                val close = src.indexOf('`', i + 1)
                if (close > i + 1) {
                    flush()
                    out += MdSpan.Code(src.substring(i + 1, close))
                    i = close + 1
                    continue
                }
            }
            if (src.startsWith("**", i)) {
                val close = src.indexOf("**", i + 2)
                if (close > i + 2) {
                    flush()
                    out += MdSpan.Bold(parseInline(src.substring(i + 2, close)))
                    i = close + 2
                    continue
                }
            }
            if (src.startsWith("~~", i)) {
                val close = src.indexOf("~~", i + 2)
                if (close > i + 2) {
                    flush()
                    out += MdSpan.Strike(parseInline(src.substring(i + 2, close)))
                    i = close + 2
                    continue
                }
            }
            if (src[i] == '*') {
                val close = src.indexOf('*', i + 1)
                if (close > i + 1 && !src.startsWith("**", close)) {
                    flush()
                    out += MdSpan.Italic(parseInline(src.substring(i + 1, close)))
                    i = close + 1
                    continue
                }
            }
            if (src[i] == '[') {
                val mid = src.indexOf("](", i + 1)
                val end = if (mid > 0) src.indexOf(')', mid + 2) else -1
                if (mid > 0 && end > mid + 2) {
                    flush()
                    out += MdSpan.Link(
                        text = src.substring(i + 1, mid),
                        url = src.substring(mid + 2, end),
                    )
                    i = end + 1
                    continue
                }
            }
            buf.append(src[i])
            i++
        }
        flush()
        return out
    }

    /**
     * 从 [open] 处的 `$` 往后找闭合的 `$`；找不到或不该当成公式时返回 -1。
     *
     * 四条拒绝规则（与 KaTeX auto-render 的口径一致，不是自创）：
     *  1. `$` 后紧跟空白 —— `$ x$` 不是公式；
     *  2. 闭合的 `$` 前面是空白 —— `$x $` 不是；
     *  3. 闭合的 `$` 后面紧跟数字 —— 中文里「学费 $5 和 $10」是真实会出现的写法；
     *  4. 跨度过长。
     *
     * 扫描时 `\` 跳过两个字符（`\$`、`\%` 这类转义），单个 `$` 不把 `$$` 当闭合。
     */
    private fun closeInlineMath(src: String, open: Int): Int {
        if (open + 1 >= src.length) return -1
        if (src[open + 1].isWhitespace()) return -1
        var j = open + 1
        while (j < src.length) {
            when (src[j]) {
                '\\' -> { j += 2; continue }
                '$' -> {
                    if (j + 1 < src.length && src[j + 1] == '$') { j += 2; continue }
                    if (j == open + 1) { j++; continue }          // `$$` 的空体交给上面那条分支
                    if (src[j - 1].isWhitespace()) return -1
                    if (j + 1 < src.length && src[j + 1].isDigit()) return -1
                    if (j - open - 1 > MAX_INLINE_MATH) return -1
                    return j
                }
            }
            j++
        }
        return -1
    }

    /** 行内公式的源码长度上限。超过就不认了 —— 多半是两个价格符号之间的一大段正文。 */
    private const val MAX_INLINE_MATH = 2000
}
