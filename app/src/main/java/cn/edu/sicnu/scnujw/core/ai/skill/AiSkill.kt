package cn.edu.sicnu.scnujw.core.ai.skill

import cn.edu.sicnu.scnujw.core.ai.AiToolDef
import cn.edu.sicnu.scnujw.core.ai.ToolResult
import cn.edu.sicnu.scnujw.core.ai.toolDef

/**
 * 技能（skill）契约（2.2.3，2.2.15 重写）。
 *
 * 移植自桌面端 `src/renderer/features/ai/skills/types.ts`。一个技能 = 一组工具 +
 * 一段领域提示词 + 一组关键词。路由器挑一个技能，就有选择地把它的工具交给模型，
 * 而不是每次都把全部工具塞过去 —— 工具越多模型越容易挑错，提示词也越长。
 *
 * ## 三条不变量（2.2.15 立，改动前先读）
 *
 * 1. **写工具的唯一事实源是 [SkillTool.write]。**
 *    2.2.3–2.2.14 期间存在三份互相不同步的「哪些是写工具」名单
 *    （ViewModel 一份、`AiActionGate` 一份、测试一份），漏更新一处就会把一个写工具
 *    当读工具派发，结果是「工具不可用」被静默吞掉。现在由注册表现算
 *    （[writeToolNames]），加一个写工具只需要在包里声明一次。
 * 2. **工具名全局唯一。** 读工具必须有 [SkillTool.run]，写工具必须没有。
 *    这条由 `AiRouterTest` 锁住 —— 它不只是一条断言，是「写工具在包里没有执行能力」
 *    这个权限设计的实现点。
 * 3. **[AiSkill.tools] 为空 = 「给全部工具」**，只有 [SkillId.GENERAL] 这么用。
 *    别把它理解成「没有工具」。
 *
 * **`personal` 这种授权开关本端不做**（用户明确不要四开关）；读哪个技能的数据
 * 由路由决定，而不是由用户在设置里勾。
 */
enum class SkillId(val wire: String) {
    COURSES("courses"),
    TODO("todo"),
    ACADEMICS("academics"),
    EXAM("exam"),
    PLAN("plan"),
    COMPETITION("competition"),
    SCHOOL("school"),
    LIBRARY("library"),
    CLASSROOM("classroom"),

    /** 2.2.9：QQ 频道（读 + 发帖/评论/点赞，写操作走确认卡）。 */
    CHANNEL("channel"),

    /** 2.2.15：频道消息通知（只读）。 */
    NOTICE("notice"),

    /** 2.2.15：驿站取件码（只读本机记录）。 */
    PICKUP("pickup"),

    /** 2.2.15：全校公共课表快照（管理员每月上传，普通用户只读）。 */
    SCHOOL_TIMETABLE("school_timetable"),

    /** 2.2.18：本机钱包快照（电费 / 淋浴热水 / 一卡通 / 饮水），只读、不联网。 */
    WALLET("wallet"),
    GENERAL("general");

    companion object {
        fun fromWire(raw: String?): SkillId? =
            entries.firstOrNull { it.wire == raw?.trim()?.lowercase() }
    }
}

/**
 * 一个工具：声明 + 执行器。
 *
 * [write] 为真的工具**没有** [run]：它不在技能包里执行，而是转成 `AiAction`
 * 交给用户在界面上逐项确认（见 `AiAction` / `AiToolLoop`）。这条分界是权限下放的
 * 唯一实现点 —— 写工具在包内根本没有执行能力。
 *
 * [activity] 是「正在读取课表…」那种实时动作说明。2.2.15 之前这是
 * `AiToolLoop` 里一个 `when (call.name)` 硬编码表，只覆盖 9 个名字 ——
 * 后来加的频道工具永远显示「正在处理…」。挂在工具上，加工具就不必再记着改 GUI。
 */
class SkillTool(
    val def: AiToolDef,
    val write: Boolean = false,
    val run: (suspend (args: org.json.JSONObject) -> ToolResult)? = null,
    /** 生成中显示的动作说明；空则回落到工具描述的前半句。 */
    val activity: String = "",
) {
    val name: String get() = def.name
}

/** 读工具。[run] 必填。 */
fun readTool(
    name: String,
    description: String,
    props: Map<String, org.json.JSONObject> = emptyMap(),
    required: List<String> = emptyList(),
    activity: String = "",
    run: suspend (org.json.JSONObject) -> ToolResult,
): SkillTool = SkillTool(
    def = toolDef(name, description, props, required),
    write = false,
    run = run,
    activity = activity,
)

/**
 * 写工具。本身不执行任何东西 —— 落盘在 `AiAction.apply`，必经用户逐项确认。
 *
 * 原来的 KDoc 写着一个 `[label]` 参数，但函数根本没有这个参数；确认卡上的文案
 * 是 `AiAction` 按动作类型自己拼的。这里把注释改对，不再假称有一个入口。
 */
fun writeTool(
    name: String,
    description: String,
    props: Map<String, org.json.JSONObject> = emptyMap(),
    required: List<String> = emptyList(),
): SkillTool = SkillTool(toolDef(name, description, props, required), write = true, run = null)

data class AiSkill(
    val id: SkillId,
    val label: String,
    /**
     * 一句说明，给配置页的「AI 能做什么」用；**不发给模型**。
     *
     * 2.2.15 之前这个字段没有任何读取点（配置页自己硬编码了一段话），
     * 而那段话还漏了 QQ 频道。现在配置页从注册表派生，字段才算真的用上。
     */
    val summary: String,
    /** 关键词命中一条记一分。 */
    val keywords: List<Regex>,
    val tools: List<SkillTool>,
    /** 追加在全局提示词之后；GENERAL 为空。 */
    val system: String,
    /** 给分类器的一句话判别依据。 */
    val hint: String,
)

/** 全局工具名 → 声明。GENERAL 的「全部工具」展开后也走这张表。 */
fun allToolDefs(skills: List<AiSkill>): List<AiToolDef> =
    skills.asSequence()
        .flatMap { it.tools.asSequence() }
        .distinctBy { it.name }
        .map { it.def }
        .toList()

/** 某个技能该给模型哪些工具。GENERAL（tools 为空）给全部。 */
fun defsForSkill(skill: AiSkill, allSkills: List<AiSkill>): List<AiToolDef> =
    if (skill.id == SkillId.GENERAL || skill.tools.isEmpty()) allToolDefs(allSkills)
    else skill.tools.map { it.def }

/**
 * 找能执行这个工具的读执行器。写工具返回 null —— 调用方据此走审批闸门。
 */
fun AiSkill.executorFor(name: String): (suspend (org.json.JSONObject) -> ToolResult)? =
    tools.firstOrNull { it.name == name && !it.write }?.run

/** 某个工具声明的动作说明；没声明就取描述的第一句（去掉 JSON 里会出现的中文标点）。 */
fun AiSkill.activityOf(name: String): String? {
    val tool = tools.firstOrNull { it.name == name } ?: return null
    if (tool.activity.isNotBlank()) return tool.activity
    return tool.def.description
        .substringBefore('。')
        .substringBefore('，')
        .take(24)
        .takeIf { it.isNotBlank() }
}

/**
 * 全部写工具的名字 —— **从注册表现算**，不再由调用方各自维护一份。
 *
 * 这是「单一事实源」那条不变量的实现：`SkillTool.write` 是唯一声明点。
 */
fun writeToolNames(skills: List<AiSkill>): Set<String> =
    skills.asSequence()
        .flatMap { it.tools.asSequence() }
        .filter { it.write }
        .map { it.name }
        .toSet()
