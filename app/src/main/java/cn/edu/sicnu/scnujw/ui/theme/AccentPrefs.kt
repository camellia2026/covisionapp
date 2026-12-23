package cn.edu.sicnu.scnujw.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * 自定义主题色：是否启用 + 选中的颜色值。
 *
 * 与 [ColorStyleState] 的关系是「预设 vs 微调」：配色方案决定整套色板（纸/墨/成功/错误），
 * 本项只覆盖**强调色系**。默认关闭 —— 不选就用配色方案自己的强调色（山茶花 = 玫瑰）。
 *
 * 存成 ARGB Int：`Color` 不能直接进 SharedPreferences，字符串又要来回解析。
 */
object AccentPrefsState {
    private const val PREFS = "scnu_prefs"
    private const val KEY_ENABLED = "accent_custom"
    private const val KEY_COLOR = "accent_color"

    /** 是否启用自定义主题色。 */
    var enabled by mutableStateOf(false)
        private set

    /** 选中的颜色。 */
    var color by mutableStateOf(CustomAccent.Default)
        private set

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        enabled = prefs.getBoolean(KEY_ENABLED, false)
        color = Color(prefs.getInt(KEY_COLOR, CustomAccent.Default.value.toInt()))
    }

    fun setEnabled(value: Boolean, context: Context) {
        enabled = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, value).apply()
    }

    fun setColor(value: Color, context: Context) {
        color = value
        // 选了颜色就等于要用它：不需要用户再回来开一次开关。
        enabled = true
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_COLOR, value.value.toInt())
            .putBoolean(KEY_ENABLED, true)
            .apply()
    }

    fun reset(context: Context) {
        color = CustomAccent.Default
        enabled = false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_COLOR)
            .putBoolean(KEY_ENABLED, false)
            .apply()
    }
}
