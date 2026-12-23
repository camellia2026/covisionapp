package cn.edu.sicnu.scnujw.core.markdown

/**
 * 流式文本的增量块解析（2.2.21）。
 *
 * ## 它解决什么
 *
 * 聊天页每来一个 delta 就把整段消息重新 [Markdown.parse] 一遍，而 key 是整段文本
 * （`MarkdownText` 里的 `remember(text)`）。一条 6000 字的回答、每秒几十个 delta，
 * 就是每秒几十次「从头解析两千行」。
 *
 * 这一层只在**安全边界**处切分：围栏（``` 与 `$$`）之**外的空行**。那里一定是硬块边界
 * —— 段落、列表、表格、引用都不会跨空行，代码块与块级公式则被围栏挡住。
 * 于是 `parse(前缀) + parse(尾巴)` 与 `parse(整段)` 逐块相等（单测对每个前缀比对过）。
 *
 * ## 前提与兜底
 *
 * 前提是「只追加」。一旦发现新文本不是旧文本的前缀（切会话、重新生成、编辑器改动），
 * 就整段重来 —— 正确性优先，那种情况本来也只发生一次。
 *
 * 不做多线程、不做缓存淘汰：它就是一个持有上次结果的小对象，随 Composable 的
 * `remember` 存活。
 */
class MarkdownMemo {

    private var text = ""
    private var boundary = 0
    private var prefix: List<MdBlock> = emptyList()

    fun parse(new: String): List<MdBlock> {
        if (!new.startsWith(text)) {
            // 不是追加（首帧、切会话、重新生成）：全部重来
            text = new
            boundary = 0
            prefix = emptyList()
        }
        val safe = lastSafeBoundary(new, boundary)
        if (safe > boundary) {
            prefix = prefix + Markdown.parse(new.substring(boundary, safe))
            boundary = safe
        }
        text = new
        return if (boundary >= new.length) prefix else prefix + Markdown.parse(new.substring(boundary))
    }

    private companion object {
        /**
         * 从 [from] 往后找最后一个「围栏之外的空行」之后的位置。
         *
         * [from] 本身保证在围栏之外（每次推进都落在空行之后），所以这里从「栅栏全关」
         * 的状态开始扫。`\r\n` 与 `\n` 都认。
         */
        fun lastSafeBoundary(s: String, from: Int): Int {
            var i = from
            var inFence = false      // ``` 代码块
            var inMath = false       // $$ 块级公式
            var lineStart = i
            var last = i
            while (i < s.length) {
                // 行首判断围栏开关
                if (i == lineStart) {
                    val lineEnd = s.indexOf('\n', i).let { if (it < 0) s.length else it }
                    val line = s.substring(i, lineEnd).trim()
                    when {
                        // 围栏行：``` 或 ~~~（可能带语言名）
                        line.startsWith("```") || line.startsWith("~~~") -> inFence = !inFence
                        // 独占一行的 $$：块级公式的开或合
                        line == "$$" -> inMath = !inMath
                        // $$x$$ 单行闭合：开关各一次，等于没变，不用管
                        else -> Unit
                    }
                    // 空行 + 围栏全关 = 安全边界
                    if (line.isEmpty() && !inFence && !inMath) last = lineEnd
                }
                if (s[i] == '\n') lineStart = i + 1
                i++
            }
            return last
        }
    }
}
