package cn.edu.sicnu.scnujw.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 全局配色方案，与 [ThemeMode] 正交：深浅决定取哪一套槽位，配色决定槽位来自哪张色板。
 *
 * 默认 [CAMELLIA]：本产品是 Dreamcamellia 系列，新装设备应当先看到「山茶花」这一套
 * （白瓣纸面 + 叶墨 + 茶花玫瑰），而不是 COUI 的官方蓝。官方 / 银杏两套保留为可选项，
 * 已有的选择不会被改写。
 */
enum class ColorStyle(val label: String) {
    CAMELLIA("山茶花"),
    OFFICIAL("官方配色"),
    GINKGO("狮山银杏"),
    DYNAMIC("跟随系统壁纸"),
}

object ColorStyleState {
    private const val PREFS = "scnu_prefs"
    private const val KEY = "color_style"

    var style by mutableStateOf(ColorStyle.CAMELLIA)
        private set

    /**
     * 读一次偏好；从未选过的设备落 [ColorStyle.CAMELLIA]，非法值回落同一项并回写规范化值。
     * 与 [ThemeModeState.init] 同口径：谁读谁负责把脏值修回合法枚举名。
     *
     * 迁移口径：`color_style` 这个键里没有值 ⇒ 用户从没主动选过配色，
     * 应当跟随品牌默认（山茶花），而不是像旧版那样回落到官方蓝；
     * 已有值（含 `OFFICIAL` / `GINKGO` / `DYNAMIC`）一律保留，不覆盖用户的选择。
     */
    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getString(KEY, null)
        style = runCatching {
            when (stored) {
                null -> ColorStyle.CAMELLIA
                // 旧版存的是 "INK"（砚光）：砚光已撤，等值迁到狮山银杏，用户的"非官方配色"选择不丢。
                "INK" -> ColorStyle.GINKGO
                else -> ColorStyle.valueOf(stored)
            }
        }.getOrDefault(ColorStyle.CAMELLIA)
        prefs.edit().putString(KEY, style.name).apply() // 回写规范化值
    }

    fun set(value: ColorStyle, context: Context) {
        style = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, value.name).apply()
    }
}
