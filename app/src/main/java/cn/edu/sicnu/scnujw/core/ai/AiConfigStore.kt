package cn.edu.sicnu.scnujw.core.ai

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.core.auth.SecureStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * AI 配置的本机存储。
 *
 * 拆分口径：
 *  - **非敏感字段**（名称 / Base URL / 模型 / 提示词 / 温度 / tokens）落 `scnu_prefs/ai_configs_v1`，明文；
 *  - **API Key** 单独用 [SecureStore]（AndroidKeyStore AES/GCM）加密后写
 *    `scnu_prefs/ai_keys_v1/<configId>`，与 CAS 票据同一套键。
 *
 * 为什么 Key 与其它字段分开存：Key 是唯一一项**泄露即真金白银**的东西，
 * 分开放之后可以做到「Keystore 不可用时只丢 Key、配置仍在」，
 * 也方便将来做「清空所有 Key」而不动配置。
 *
 * 读取失败（Keystore 不可用 / 解密失败）一律把 Key 当空，[AiConfig.usable] 自然为 false，
 * 页面会显示「未配置」，而不是拿一个坏 Key 去请求制造 401。
 */
object AiConfigStore {

    /**
     * 2.1.0–2.2.5 的 `AiConfig.maxTokens` 默认值（那几版固定发 `max_tokens: 1024`）。
     *
     * 读到这个数就当「未设置」：它从来不是用户选的，配置页也从没暴露过这个字段
     * （2.1.0–2.1.8 有输入框、2.1.9 起隐藏）。留着它等于让「已放开输出」的版本
     * 继续按 1024 token 掐断长回答。
     */
    private const val LEGACY_MAX_TOKENS = 1024
    private const val TAG = "AiConfigStore"
    private const val PREFS = "scnu_prefs"
    private const val KEY_CONFIGS = "ai_configs_v1"
    private const val KEY_ACTIVE = "ai_active_v1"
    private const val KEY_KEYS = "ai_keys_v1"

    data class Snapshot(
        val configs: List<AiConfig>,
        val activeId: String?,
    ) {
        val active: AiConfig? get() = configs.firstOrNull { it.id == activeId } ?: configs.firstOrNull()
    }

    fun load(ctx: Context): Snapshot {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CONFIGS, null)
        val configs = decode(raw, ctx)
        val activeId = prefs.getString(KEY_ACTIVE, null)
        return Snapshot(configs, activeId)
    }

    /**
     * 取当前生效的配置，并把**官方服务**的地址与凭据补上（2.2.12）。
     *
     * 为什么不把这两项存进 `ai_configs_v1`：地址是编译期常量、凭据是会话 token
     * （退出登录就失效）。存下来只会得到一份过期的快照，表现是「明明登录了却一直 401」。
     *
     * ## 2.2.13：AI 是登录后的能力，自己填的 Key 也不例外
     *
     * 以前这里只对官方服务检查登录态，自配的接口**未登录也照常可用**。
     * 产品决定是「AI 一律需要 Dreamcamellia 账号」，所以现在统一在最前面判一次：
     * 没登录就返回一份 `usable == false` 的配置，调用方据此给引导。
     *
     * **不删用户已填的配置** —— 只是让它暂时不可用。登录后立刻恢复，
     * 否则用户重新登录还得把 Key 再输一遍。
     *
     * 这条同时覆盖「AI 解析取件码」：它走的也是这个函数。
     */
    fun activeFor(ctx: Context): AiConfig? {
        val active = load(ctx).active ?: return null
        val session = cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore.load(ctx).session
        // 未登录：一律不可用（官方服务没有 token，自配服务按产品规则也锁住）
        if (session == null) return active.copy(baseUrl = "", apiKey = "")
        if (!active.official) return active
        return active.copy(baseUrl = session.baseUrl, apiKey = session.token)
    }

    /** 官方服务配置的固定 id（与「AI 服务」页里那份一致）。 */
    const val OFFICIAL_CONFIG_ID = "official"

    /**
     * 保证「登录后默认就能用」（2.2.14）。
     *
     * 大部分用户是 AI 小白 —— 登录完还得去「AI 服务」手点一下「官方服务」才能提问，
     * 这一步没有意义。所以：
     *
     *  - 当前配置**已经是**官方 → 什么都不做；
     *  - 当前配置是**一份可用的**自配接口 → 也什么都不做。用户自己填了 Key 并选中了它，
     *    悄悄改回官方等于把他的配置停用，他会以为自己的 Key 坏了；
     *  - 其余情况（一份都没有 / 指向官方但没生效 / 那份自配不可用）→ 建或切到官方。
     *
     * @return 是否真的动过存储。
     */
    fun ensureDefault(ctx: Context): Boolean {
        val snapshot = load(ctx)
        val active = snapshot.active
        if (active != null && active.official) return false
        if (active != null && active.usable) return false
        val official = snapshot.configs.firstOrNull { it.official } ?: AiConfig(
            id = OFFICIAL_CONFIG_ID,
            name = "官方服务",
            baseUrl = "",
            model = "",
            providerId = AiProviders.OFFICIAL_ID,
        )
        save(ctx, listOf(official) + snapshot.configs.filterNot { it.official }, official.id)
        return true
    }

    fun save(ctx: Context, configs: List<AiConfig>, activeId: String?) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_CONFIGS, encode(configs, ctx)).apply()
        if (activeId != null) prefs.edit().putString(KEY_ACTIVE, activeId).apply()
        else prefs.edit().remove(KEY_ACTIVE).apply()
    }

    /**
     * 某个配置的明文 Key（解密不了返回空串）。
     *
     * 用 [SecureStore.SCOPE_AI] 而不是会话密钥：AI 配置属于本机偏好，不该因为
     * 「退出登录」而被连带销毁（2.1.6 之前的共用别名会导致退出再登录后全部变未配置）。
     */
    fun loadKey(ctx: Context, configId: String): String {
        val blob = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("$KEY_KEYS/$configId", null) ?: return ""
        return SecureStore.decrypt(blob, SecureStore.SCOPE_AI).orEmpty()
    }

    fun saveKey(ctx: Context, configId: String, key: String) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (key.isBlank()) {
            prefs.edit().remove("$KEY_KEYS/$configId").apply()
            return
        }
        val blob = SecureStore.encrypt(key, SecureStore.SCOPE_AI) ?: run {
            Log.w(TAG, "Keystore 不可用，AI Key 未落盘（本次会话内仍可用）")
            return
        }
        prefs.edit().putString("$KEY_KEYS/$configId", blob).apply()
    }

    fun deleteKey(ctx: Context, configId: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove("$KEY_KEYS/$configId").apply()
    }

    /** 序列化：不含 Key（Key 另存）。 */
    internal fun encode(configs: List<AiConfig>, ctx: Context? = null): String {
        val arr = JSONArray()
        configs.forEach { c ->
            val o = JSONObject()
            o.put("id", c.id)
            o.put("name", c.name)
            o.put("baseUrl", c.baseUrl)
            o.put("model", c.model)
            o.put("providerId", c.providerId)
            o.put("systemPrompt", c.systemPrompt)
            o.put("temperature", c.temperature)
            // 2.2.6：null 不落盘 —— 读回来还是 null，语义就是「不设上限」。
            c.maxTokens?.let { o.put("maxTokens", it) }
            if (c.extraHeaders.isNotEmpty()) {
                o.put("extraHeaders", JSONObject().apply {
                    c.extraHeaders.forEach { (k, v) -> put(k, v) }
                })
            }
            arr.put(o)
        }
        return arr.toString()
    }

    /** 额外请求头：坏值一律过滤，不让一条脏数据把整份配置读成空。 */
    private fun readHeaders(o: JSONObject?): Map<String, String> {
        if (o == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        o.keys().forEach { k ->
            val v = if (o.isNull(k)) "" else o.optString(k)
            if (k.isNotBlank() && v.isNotBlank()) out[k] = v
        }
        return out
    }

    internal fun decode(raw: String?, ctx: Context? = null): List<AiConfig> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<AiConfig>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.aiText("id") ?: continue
                val baseUrl = AiBaseUrl.normalize(o.aiString("baseUrl").orEmpty())
                // 2.2.3 及以前没有 providerId：按 Base URL 反推一个，
                // 免得升级后所有配置都显示成「自定义」。反推不出来就真的是自定义。
                val providerId = o.aiText("providerId")
                    ?: AiProviders.detect(baseUrl).id
                out += AiConfig(
                    id = id,
                    name = o.aiText("name") ?: "未命名",
                    baseUrl = baseUrl,
                    model = o.aiString("model").orEmpty(),
                    providerId = providerId,
                    systemPrompt = o.aiString("systemPrompt", AiConfig.DEFAULT_SYSTEM_PROMPT)
                        ?: AiConfig.DEFAULT_SYSTEM_PROMPT,
                    temperature = o.optDouble("temperature", 0.7).coerceIn(0.0, 2.0),
                    // 2.2.7：旧存档里的 1024 是 2.1.0–2.2.5 的**软件层默认值**、不是用户选的，
                    // 读到就丢掉，让回答回到服务商默认值（否则「已放开输出」的版本对它继续按 1024 掐断）。
                    // 2.2.6 这里只判了 `> 0`，于是 1024 被原样留下 —— 与注释和 CHANGELOG 的说法相反。
                    maxTokens = if (o.has("maxTokens")) {
                        o.optInt("maxTokens", 0).takeIf { it > 0 && it != LEGACY_MAX_TOKENS }
                    } else {
                        null
                    },
                    extraHeaders = readHeaders(o.optJSONObject("extraHeaders")),
                    // 官方服务的 Key 在服务器，本机不存；地址也从云同步现取（见 activeFor）。
                    apiKey = ctx?.let { loadKey(it, id) }.orEmpty(),
                )
            }
            out
        }.getOrDefault(emptyList())
    }
}
