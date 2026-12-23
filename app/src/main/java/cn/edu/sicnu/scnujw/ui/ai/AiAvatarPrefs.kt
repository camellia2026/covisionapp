package cn.edu.sicnu.scnujw.ui.ai

import android.content.Context

/**
 * 「显示助手头像」开关（2.2.6）。
 *
 * 头像让长回答更好认（谁在说话一眼看出来），但也会占掉气泡的横向空间，
 * 所以给一个开关、**默认开**。手机与平板共用这一份偏好 —— 两端都是同一个 `DrawerContent`，
 * 一个开关管两处，不做「手机关了平板还开着」这种分裂。
 *
 * 存 `scnu_prefs/ai_avatar_on`：与 AI 的其它界面偏好同一份文件，读很轻，不需要缓存层。
 */
object AiAvatarPrefs {

    private const val PREFS = "scnu_prefs"
    private const val KEY = "ai_avatar_on"

    /** 默认开。读不到（首次安装 / 偏好被清）一律按开处理。 */
    fun isOn(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY, true)

    fun setOn(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY, on).apply()
    }

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
