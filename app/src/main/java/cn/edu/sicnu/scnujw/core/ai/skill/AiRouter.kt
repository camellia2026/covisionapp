package cn.edu.sicnu.scnujw.core.ai.skill

/**
 * 技能路由（2.2.3）。
 *
 * 移植自桌面端 `skills/router.ts`。两级：
 *  1. **关键词直连**：命中一条就够。规则可预测、零成本、不花 token；
 *  2. **模型分类兜底**：关键词都没命中时，发一个只有 16 token 的小请求让模型挑一个 id。
 *     失败 / 超时 / 返回不认识的值 → `general`。**路由不能成为新的失败点**。
 *
 * 为什么同分时保持当前技能：一句话里常同时出现「成绩」和「学分」，
 * 每次都按排序取第一个会让技能在同一次对话里来回跳，提示词也跟着跳。
 * 只在**严格更高分**时才切。
 */
object AiRouter {

    /** 至少命中 1 个关键词才直连。 */
    private const val DIRECT_THRESHOLD = 1

    /** 防打转：连续多少次「同名同参数」的工具调用算原地打转（用户定稿：6）。 */
    const val LOOP_REPEAT_LIMIT = 6

    data class Scored(val skill: AiSkill, val score: Int)

    /**
     * 按关键词打分。`general` 不参评（它的 keywords 是空的）。
     *
     * 同分时把 [current] 提到前面 —— 与桌面端 `scoreByKeywords` 的排序前置换等价，
     * 但这里直接排序，行为更容易测。
     */
    fun scoreByKeywords(text: String, skills: List<AiSkill>, current: SkillId?): List<Scored> {
        val scored = skills.asSequence()
            .filter { it.id != SkillId.GENERAL }
            .map { s -> Scored(s, s.keywords.count { it.containsMatchIn(text) }) }
            .filter { it.score > 0 }
            .sortedWith(
                compareByDescending<Scored> { it.score }
                    .thenBy { if (it.skill.id == current) 0 else 1 },
            )
            .toList()
        return scored
    }

    /**
     * 关键词路由。返回 null 表示「关键词定不了」，交给模型分类。
     *
     * 切换规则：最高分 ≥ [DIRECT_THRESHOLD]，且**严格高于**当前技能的分。
     */
    fun routeByKeyword(text: String, skills: List<AiSkill>, current: SkillId?): AiSkill? {
        val scored = scoreByKeywords(text, skills, current)
        val best = scored.firstOrNull() ?: return null
        if (best.score < DIRECT_THRESHOLD) return null
        if (current != null && current != SkillId.GENERAL) {
            val currentScore = scored.firstOrNull { it.skill.id == current }?.score ?: 0
            // 当前技能已经命中，且不比最高分低：保持不动
            if (currentScore >= best.score && currentScore > 0) {
                return skills.first { it.id == current }
            }
        }
        return best.skill
    }

    /** 分类器提示词：只要求输出一个 id。 */
    fun buildRouterPrompt(skills: List<AiSkill>): String = buildString {
        appendLine("你是任务分类器。只输出一个技能 id，不要解释、不要标点、不要换行。")
        appendLine("可选 id：")
        skills.forEach { appendLine("- ${it.id.wire}：${it.hint}") }
        append("如果无法判断，输出 general。")
    }

    /**
     * 从模型输出里解析技能 id。容忍引号、句号、前后解释与大小写。
     *
     * 两遍匹配：先看第一个词是不是 id，再看整段里有没有出现某个 id。
     * `general` 也算合法输出（分类器可能真的想表达「都不是」）。
     */
    fun parseSkillId(raw: String?): SkillId? {
        val cleaned = raw
            ?.trim()
            ?.lowercase()
            ?.trim('"', '\'', '`', '。', '.', ',', '，', ' ', '\n', '\t')
            ?: return null
        if (cleaned.isEmpty()) return null
        val first = cleaned.split(Regex("\\s+")).firstOrNull()?.trim('"', '\'', '`', '。', '.', ',', '，') ?: ""
        SkillId.fromWire(first)?.let { return it }
        // 兜底：整段里出现过某个 id（「这个应该归到 competition 类」）
        return SkillId.entries
            .filter { it != SkillId.GENERAL }
            .firstOrNull { cleaned.contains(it.wire) }
            ?: if (cleaned.contains("general")) SkillId.GENERAL else null
    }

    /**
     * 完整路由。
     *
     * @param classify 模型分类回调（在 IO 线程）。为 null 表示这一轮不做模型分类
     *   —— 已知模型不支持工具调用时就是这种情况，省一次注定没用的请求。
     * @param enabled 全局开关；关掉时一律 general（保留这个参数是为了以后能一键停用路由）。
     */
    suspend fun routeMessage(
        text: String,
        skills: List<AiSkill>,
        current: SkillId?,
        enabled: Boolean = true,
        classify: (suspend (String, List<AiSkill>) -> SkillId?)? = null,
    ): AiSkill {
        val general = skills.first { it.id == SkillId.GENERAL }
        if (!enabled) return general
        routeByKeyword(text, skills, current)?.let { return it }
        val fn = classify ?: return general
        val id = runCatching { fn(text, skills) }.getOrNull() ?: return general
        return skills.firstOrNull { it.id == id } ?: general
    }

    /**
     * 防打转判定：连续 [LOOP_REPEAT_LIMIT] 次「工具名 + 参数」完全相同的调用。
     *
     * 只看**连续**：模型先查课表、再看成绩、再查课表，是正常的多轮查询，不该被打断。
     */
    class RepeatGuard(private val limit: Int = LOOP_REPEAT_LIMIT) {
        private var signature: String? = null
        private var streak = 0

        /** 返回 true 表示已到上限。 */
        fun record(toolName: String, arguments: String): Boolean {
            val next = "$toolName\u0000$arguments"
            if (next == signature) {
                streak++
            } else {
                signature = next
                streak = 1
            }
            return streak >= limit
        }

        fun reset() {
            signature = null
            streak = 0
        }
    }
}
