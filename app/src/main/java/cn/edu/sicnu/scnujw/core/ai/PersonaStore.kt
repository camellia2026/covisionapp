package cn.edu.sicnu.scnujw.core.ai

import android.content.Context
import org.json.JSONObject

/**
 * 这位用户被分配到的 AI 助手人设（2.2.14）。
 *
 * ## 为什么正文不在客户端
 *
 * 「每个人拿到的 AI 不一样」是这个产品的卖点。五张人设卡只在服务端存，
 * 客户端只拿到**自己被分到的那一张**，别的四张永远不会出现在这台设备上。
 *
 * ## 只有 brief，没有 full
 *
 * [brief] 是注入系统提示词的那一份（压缩过的行为条款）。完整人设卡留在服务端，
 * 客户端不需要 —— 少一份下发的正文，就少一份会被翻出来的东西。
 *
 * ## 生效范围由会话决定
 *
 * 这里存的是「当前全局生效的人设」。每个会话在**首次发送**时把自己的
 * `personaId` 钉住，之后换人设不影响已开展的对话 —— 否则同一段对话
 * 前后两句话来自两个性格，用户会觉得助手精神分裂。
 */
data class Personality(
    val id: String,
    val name: String,
    val englishName: String,
    val brief: String,
)

/**
 * 人设的本机缓存。
 *
 * 按**账号**隔离（与记忆同一口径）：同一台设备上 A 同学登出、B 同学登录，
 * 不该看到 A 的人设名。未登录时落到 `device` 这个 owner 上。
 *
 * 读不到就返回 null —— `AiPrompt.build` 会跳过整段。**不内置兜底卡**：
 * 凭空写一张「你叫小梦」而服务端其实分的是别人，会让同一个人在不同设备上
 * 性格不一致，比没有人设更糟。
 */
object PersonaStore {

    private const val PREFS = "scnu_prefs"

    /** 当前生效的那一张。 */
    private const val KEY_ACTIVE = "ai_persona_v1"

    /** **见过的每一张**（当前生效的 / 以前钉在某个会话上的）。 */
    private const val KEY_KNOWN = "ai_persona_known_v1"

    /** 最多留几张。用户最多也就见过五六张，留 12 足够且不会无限涨。 */
    private const val MAX_KNOWN = 12

    private fun activeKey(owner: String) = "$KEY_ACTIVE/${owner.ifBlank { "device" }}"
    private fun knownKey(owner: String) = "$KEY_KNOWN/${owner.ifBlank { "device" }}"

    /** 当前生效的人设。 */
    fun load(ctx: Context, owner: String): Personality? {
        val raw = runCatching { prefs(ctx).getString(activeKey(owner), null) }.getOrNull() ?: return null
        return decode(raw)
    }

    /**
     * 按 id 取一张**以前见过**的人设。
     *
     * 存在的理由：会话在首次发送时把 personaId 钉住了。用户后来换了人设，
     * 那些老会话仍然要用原来那张卡的 brief —— 而服务端只下发「当前这一张」。
     * 所以见过就留一份，换掉之后老会话还能正常继续。
     *
     * 这一步不是「缓存越多越好」：它是**同一台设备上同一个账号**看过的卡，
     * 不跨账号（键里有 owner），也不会把别的用户的人设带过来。
     */
    fun loadKnown(ctx: Context, owner: String, id: String): Personality? {
        if (id.isBlank()) return null
        val known = loadKnownAll(ctx, owner)
        return known.firstOrNull { it.id == id }
    }

    /** 存下当前生效的那一张，并把它加进「见过的」。 */
    fun save(ctx: Context, owner: String, persona: Personality) {
        runCatching {
            val known = (loadKnownAll(ctx, owner).filterNot { it.id == persona.id } + persona)
                .takeLast(MAX_KNOWN)
            prefs(ctx).edit()
                .putString(activeKey(owner), encode(persona))
                .putString(knownKey(owner), encodeAll(known))
                .apply()
        }
    }

    fun clear(ctx: Context, owner: String) {
        runCatching {
            prefs(ctx).edit().remove(activeKey(owner)).remove(knownKey(owner)).apply()
        }
    }

    private fun loadKnownAll(ctx: Context, owner: String): List<Personality> {
        val raw = runCatching { prefs(ctx).getString(knownKey(owner), null) }.getOrNull() ?: return emptyList()
        val arr = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            decode(arr.optJSONObject(i)?.toString())
        }
    }

    internal fun encode(persona: Personality): String = JSONObject()
        .put("id", persona.id)
        .put("name", persona.name)
        .put("englishName", persona.englishName)
        .put("brief", persona.brief)
        .toString()

    private fun encodeAll(list: List<Personality>): String =
        org.json.JSONArray().also { arr -> list.forEach { arr.put(JSONObject(encode(it))) } }.toString()

    internal fun decode(raw: String?): Personality? {
        if (raw.isNullOrBlank()) return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val id = obj.aiText("id").orEmpty()
        val name = obj.aiText("name").orEmpty()
        if (id.isBlank() || name.isBlank()) return null
        return Personality(
            id = id,
            name = name,
            englishName = obj.aiString("englishName").orEmpty(),
            brief = obj.aiString("brief").orEmpty(),
        )
    }

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
