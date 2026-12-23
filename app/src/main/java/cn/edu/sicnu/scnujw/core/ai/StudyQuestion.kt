package cn.edu.sicnu.scnujw.core.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * 学习模式里的一道题（2.2.19）。
 *
 * ## 形状来自哪里
 *
 * 参考 `LearnHarness` 的 `quiz` / `explain` 工具（它的源码在
 * `learnharness/resources/server/standalone/src/agent/tools.ts`）：
 * 模型在**出题的同时**提交一份完整答案，学生答完之后不再改动它。
 * 那条约定的意义是「不许看完学生的答案再决定正确答案」——
 * 判分因此是诚实的，学生也确实能学到东西。
 *
 * 与它不同的是：我们不在客户端判分。选择题没有 `correctAnswer` 的选项 id，
 * 只有一段 [committed] 文字；模型拿回学生的原话后自己判断该继续还是重讲。
 * 这样「答错时诊断他错在哪」才有可能，而不是只知道「选错了」。
 */
data class StudyQuestion(
    /** 这一题所属的工具调用 id —— 回答要作为它的 tool 结果回填。 */
    val callId: String,
    /** 题干（Markdown + LaTeX，与聊天气泡同一套渲染）。 */
    val prompt: String,
    /** 选项；空 = 自由作答。 */
    val options: List<String>,
    /**
     * 模型在出题时提交的完整答案（含推理）。
     *
     * **学生答题前不显示** —— 它是判分依据，也是答完后能给学生的参考。
     */
    val committed: String,
    /** 「这一步在讲什么」，给卡片做小标题。空则只显示题干。 */
    val step: String = "",
) {
    val freeform: Boolean get() = options.isEmpty()
}

/** 学生的回答。 */
data class StudyAnswer(
    /** 自由作答的原文，或所选项的原文。 */
    val text: String,
    /** 选的是第几项（0 起）；自由作答为 -1。 */
    val optionIndex: Int = -1,
    /** 学生自己写下的「当时怎么想的」，可为空。 */
    val thinking: String = "",
)

/** 学习模式工具的线上名字。 */
const val STUDY_ASK = "study_ask"

/**
 * 解析 `study_ask` 的参数。
 *
 * 与工具声明（[studyAskToolDef]）同源：字段名与必填项只在这里写一次。
 * 解析失败返回 null —— 调用方把错误回填给模型让它重试，**不要**猜一个题目出来。
 */
fun parseStudyQuestion(callId: String, args: String): StudyQuestion? = runCatching {
    val o = JSONObject(args)
    val prompt = o.optString("prompt").trim()
    if (prompt.isEmpty()) return null
    val opts = o.optJSONArray("options")?.let { arr ->
        (0 until arr.length()).mapNotNull { i ->
            arr.optString(i).trim().takeIf { it.isNotEmpty() }
        }
    }.orEmpty()
    StudyQuestion(
        callId = callId,
        prompt = prompt,
        // 一两项的选择题没有意义（二分也算，但三项起更像题），所以 1 项直接当自由作答。
        options = if (opts.size >= 2) opts.take(4) else emptyList(),
        committed = o.optString("committed").trim(),
        step = o.optString("step").trim().take(40),
    )
}.getOrNull()

/** 学习模式工具的参数声明（JSON Schema 片段由 `toolDef` 组装，这里给字段）。 */
val STUDY_ASK_PROPS: Map<String, JSONObject> = mapOf(
    "prompt" to JSONObject()
        .put("type", "string")
        .put(
            "description",
            "要问学生的话。可以带 Markdown 与 LaTeX（$...$ 行内、$$...$$ 独立行）。" +
                "只问一件事。",
        ),
    "options" to JSONObject()
        .put("type", "array")
        .put(
            "description",
            "选择题的选项，2–4 项，纯选项文本不要带「A.」前缀（界面自己编号）。" +
                "要开放作答就省略这个字段。",
        )
        .put("items", JSONObject().put("type", "string")),
    "committed" to JSONObject()
        .put("type", "string")
        .put(
            "description",
            "你现在就能给出的**完整正确答案**，含推理过程；选择题要写清哪个选项对、为什么。" +
                "学生答题前看不到它，答完才展示 —— 所以它必须是你此刻的真实判断，不许事后改。",
        ),
    "step" to JSONObject()
        .put("type", "string")
        .put("description", "这一步在讲什么，最多 40 字，用作卡片小标题。可以省略。"),
)

/** 把学生的回答包装成回给模型的 tool 结果（`role = "tool"` 的 content）。 */
fun studyAnswerPayload(q: StudyQuestion, a: StudyAnswer): String = JSONObject()
    .put("ok", true)
    .put("answer", a.text)
    .put("optionIndex", a.optionIndex)
    .put("thinking", a.thinking)
    .put("optionsWere", JSONArray(q.options))
    .toString()
