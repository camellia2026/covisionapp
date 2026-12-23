package cn.edu.sicnu.scnujw.core.ai

import kotlin.math.max

/**
 * 自动压缩（Autocompact，2.2.3）。
 *
 * 用户定稿：上下文按 **480K token** 计，估算到 **420K** 就压缩；**聊天记录全留**，
 * 只改「发给模型的」。所以这里做两件事：
 *  1. 决定「压到哪一刀」——[cutIndex]，纯逻辑；
 *  2. 拼压缩请求与拼摘要段 —— [buildPrompt] / [wireHistory]，也全是纯逻辑。
 *
 * 真正发请求在 `AiViewModel`（要非流式、要失败的静默处理），这里不碰网络。
 *
 * 为什么阈值这么高：本端一次会话很难真的攒到 42 万 token（`MAX_MESSAGES` 是 2000 条），
 * 所以真正会触发的路径通常是**服务端报上下文超限**（`AiClient.looksLikeContextOverflow`）。
 * 两条路径共用这里的压缩实现。
 */
object AiCompact {

    /** 摘要提示词。要求写成「事实」，不要写成「对话纪要」——后者再喂回模型等于没压。 */
    val SUMMARY_PROMPT: String = """
        你在压缩一段学生与学业助手的对话，供后续继续对话时当背景用。
        只保留事实与结论：
        1. 学生明确说过的个人信息（专业、年级、目标、固定安排、偏好）。
        2. 已经确认或已经写入的改动（改了哪门课、加了哪条待办）。
        3. 尚未解决、学生还在等答案的问题。
        4. 已经查到的关键数字（绩点、学分、周次、考试时间），保留原值。
        不要保留：寒暄、助手自己的推理过程、工具调用的原始输出、已经作废的方案。
        用 600 字以内的中文，分「学生情况 / 已处理 / 待办问题」三小段；没有内容的小段整段省略。
        不要写「以上是摘要」这类开场，直接给内容。
    """.trimIndent()

    /** 摘要段在 wire 里的标题。模型看到它就知道前面被压缩过。 */
    const val SUMMARY_HEADER = "【此前对话摘要】"

    /** 摘要最多保留多少条消息原文：太少会把最近一轮切开。 */
    const val MIN_KEEP = 8

    /**
     * 压缩时从哪一条开始保留原文。
     *
     * 规则：
     *  - 至少留 [MIN_KEEP] 条；
     *  - 从「保留段的第一条是 user」处切开，不把一轮问答拆成两半
     *    （模型看到「有回答没提问」会以为上下文丢了）；
     *  - 已经压过（[alreadyUpTo]）就只在它之后找切点，避免重复摘要同一段。
     */
    fun cutIndex(messages: List<AiClient.Message>, alreadyUpTo: Int = 0): Int {
        if (messages.size <= MIN_KEEP + alreadyUpTo) return messages.size
        val half = max(alreadyUpTo, messages.size / 2)
        var cut = messages.size - MIN_KEEP
        // 往前找最近的一条 user 消息作为切点
        for (i in half until messages.size - MIN_KEEP) {
            if (messages[i].role == "user") {
                cut = i
                break
            }
        }
        return cut.coerceIn(alreadyUpTo, messages.size)
    }

    /** 拼压缩请求用的用户消息（把要压的那一段转成纯文本）。 */
    fun buildPrompt(messages: List<AiClient.Message>, upTo: Int): String {
        val body = messages.take(upTo.coerceIn(0, messages.size))
            .filter { it.role == "user" || it.role == "assistant" }
            .joinToString("\n") { m ->
                val who = if (m.role == "user") "学生" else "助手"
                // 2.2.6：不再逐条截断到 1200 字。压缩请求本身被削，摘要就会漏事实，
                // 而摘要正是「压完之后还在的那部分」—— 这是所有截断里最隐蔽的一种。
                "$who：${m.content}"
            }
        return "下面这段对话需要压缩：\n\n$body\n\n请按你的要求输出摘要。"
    }

    /**
     * 压缩后的上下文：摘要段 + 保留的原文。
     *
     * 摘要作为一条 **system** 消息插在最前面（而不是混进 user 历史里）——
     * 模型对 system 段里的「已知背景」处理得比 user 段更稳，也不占「学生在说」的角色。
     */
    fun wireHistory(
        messages: List<AiClient.Message>,
        summary: String,
        upTo: Int,
    ): List<AiClient.Message> {
        val tail = messages.drop(upTo.coerceIn(0, messages.size))
        if (summary.isBlank()) return tail
        return listOf(
            AiClient.Message(
                role = "system",
                content = "$SUMMARY_HEADER\n$summary",
            ),
        ) + tail
    }

    /**
     * 新摘要 = 旧摘要 + 这次新压出来的。旧摘要不是空的时把它带进提示词的输入里，
     * 否则第二次压缩会把第一次压掉的内容忘干净。
     */
    fun mergeSummary(old: String, fresh: String): String {
        val a = old.trim()
        val b = fresh.trim()
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        // 2.2.6：删掉了「两段加起来超过 1600 字就丢掉旧摘要」。丢旧摘要等于把更早的对话
        // 彻底抹掉 —— 那是「截断上下文」最不容易被发现的一种（聊天记录还在，喂给模型的那份没了）。
        // 摘要会一直增长，但它本来就比原文短一个数量级；真正该动刀的地方是 [cutIndex] 的切点。
        return "$a\n$b"
    }
}
