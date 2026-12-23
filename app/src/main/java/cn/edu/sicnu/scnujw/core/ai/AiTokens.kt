package cn.edu.sicnu.scnujw.core.ai

/**
 * token 估算与上下文压缩的阈值（2.2.3）。
 *
 * 为什么估算而不精确计数：本端接的是用户自己填的任意 OpenAI 兼容端点，
 * 既拿不到 tokenizer，也拿不到每个模型的窗口大小。精确不了，就退一步——
 * 用一个**偏保守**的估算（宁可多算），在逼近阈值时主动压缩，
 * 而不是等服务端回一句 `context_length_exceeded` 让这一轮直接失败。
 *
 * 口径：中日韩字符按 1 token/字（实际多在 1~1.5 之间），其余按 3.5 字符/token。
 * 这个估算对中文**偏小**，所以真正的安全网是 `AiClient.looksLikeContextOverflow` ——
 * 服务端报溢出时立刻压缩并重试一次。
 */
object AiTokens {

    /** 上下文窗口按 480K token 计（用户定稿，不暴露给界面）。 */
    const val CONTEXT_LIMIT = 480_000

    /** 到 420K 就在后台压一次：留 12% 余量给这一轮的回复与工具结果。 */
    const val COMPACT_AT = 420_000

    /** 每条消息的角色/分隔符开销。 */
    private const val PER_MESSAGE = 4

    fun estimate(text: String?): Int {
        if (text.isNullOrEmpty()) return 0
        var cjk = 0
        var other = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (isCjk(cp)) cjk++ else other++
            i += Character.charCount(cp)
        }
        return cjk + (other / 3.5).toInt() + 1
    }

    private fun isCjk(cp: Int): Boolean = when (cp) {
        in 0x4E00..0x9FFF -> true   // 基本汉字
        in 0x3400..0x4DBF -> true   // 扩展 A
        in 0x3000..0x303F -> true   // CJK 标点
        in 0xFF00..0xFFEF -> true   // 全角
        in 0xAC00..0xD7AF -> true   // 谚文
        in 0x3040..0x30FF -> true   // 日文假名
        else -> false
    }

    /**
     * 一次请求的估算总量：系统提示词 + 历史 + 本轮用户消息 + 每条开销。
     * 工具声明也计入 —— GENERAL 给全部工具时那几张 schema 不小（技能条数见 `SkillPacks`，不在这里写死）。
     */
    fun estimateRequest(
        systemPrompt: String,
        history: List<AiClient.Message>,
        tools: List<AiToolDef> = emptyList(),
    ): Int {
        var total = estimate(systemPrompt)
        history.forEach { m ->
            total += PER_MESSAGE + estimate(m.content)
            m.toolCalls.forEach { total += estimate(it.name) + estimate(it.arguments) }
        }
        tools.forEach { total += estimate(it.name) + estimate(it.description) + estimate(it.parameters.toString()) }
        return total
    }

    fun overflow(total: Int): Boolean = total >= COMPACT_AT
}
