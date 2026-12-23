package cn.edu.sicnu.scnujw.core.ai

import android.content.Context
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore

/**
 * 「这份数据属于谁」—— 记忆、人设缓存、问候记录都按它分桶（2.2.14）。
 *
 * ## 为什么用云账号 userId，而不是学号
 *
 * 学号来自教务，没登录教务时拿不到；而 AI 现在只要求登录**我们的账号**。
 * 云账号的 `id` 一定在、且换设备不变，正好是「一个人」的稳定标识。
 *
 * ## 没登录时用 `device`
 *
 * 登录前也可能有写入（AI 页在登录态刚失效的那一瞬会跑一次记忆提炼）。
 * 落到 `device` 桶里，登录后再迁移过去 —— 不能因为「没登录」就不存，
 * 也不能存到某个侥幸存在的账号名下。
 */
object AiOwner {

    const val DEVICE = AiMemoryStore.DEVICE_OWNER

    /** 当前 owner；未登录返回 [DEVICE]。 */
    fun of(ctx: Context): String {
        val session = runCatching { CloudSessionStore.load(ctx).session }.getOrNull()
        val id = session?.user?.id.orEmpty().trim()
        return id.ifBlank { DEVICE }
    }

    /** 是否真的登录了（用于决定要不要去服务端拉人设）。 */
    fun loggedIn(ctx: Context): Boolean = of(ctx) != DEVICE
}
