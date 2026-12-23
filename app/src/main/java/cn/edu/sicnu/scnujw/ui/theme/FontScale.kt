package cn.edu.sicnu.scnujw.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.sp

/**
 * 字体大小缩放（0.85×–1.30×）。
 *
 * 为什么不直接用系统「字体大小」：系统那一档只有 4 档且与「显示大小」纠缠，
 * 用户调完往往整个界面跟着变形。这里只缩放**字号与行高**，不动 dp 间距与版式，
 * 所以放大字体不会把双栏挤回单栏。
 *
 * 实现方式：[ScnuType] 里所有样式在读取时乘上当前倍率。`ScnuType` 是 object 而不是
 * CompositionLocal，无法感知重组 —— 所以缩放值变化时由 [ScnuJwTheme] 重建
 * `MaterialTheme(typography = ...)`，同时 `ScnuType` 的取值函数读的是同一个全局状态。
 *
 * 倍率上限 1.30：再大 17sp 的组标题会顶到 22sp，单行中文标签开始折行；
 * 下限 0.85：11sp 的说明文字已经到底，再小在 1080p 手机上认不出笔画。
 */
object FontScaleState {
    private const val PREFS = "scnu_prefs"
    private const val KEY = "font_scale"

    /** 可选档位：小 / 标准 / 大 / 特大。 */
    val steps: List<Float> = listOf(0.85f, 1.0f, 1.15f, 1.30f)
    val labels: List<String> = listOf("小", "标准", "大", "特大")

    /** 当前倍率（0.85–1.30）。 */
    var scale by mutableStateOf(1.0f)
        private set

    fun init(context: Context) {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(KEY, 1.0f)
        scale = stored.coerceIn(steps.first(), steps.last())
    }

    fun set(value: Float, context: Context) {
        scale = value.coerceIn(steps.first(), steps.last())
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putFloat(KEY, scale).apply()
    }
}

/**
 * 按当前倍率缩放一个样式。
 *
 * 只动 `fontSize` / `lineHeight` / `letterSpacing`；`fontWeight`、`fontFeatureSettings`
 * 原样保留 —— 放大字号时不该顺带把字重调粗，那会让层级失真。
 * `Unspecified` 的槽位（少数派生素材留空）保持 `Unspecified`，不能乘成 0。
 */
fun TextStyle.scaledBy(factor: Float): TextStyle {
    if (factor == 1f) return this
    fun TextUnit.s(): TextUnit = if (isUnspecified) this else (value * factor).sp
    return copy(
        fontSize = fontSize.s(),
        lineHeight = lineHeight.s(),
        letterSpacing = letterSpacing.s(),
    )
}
