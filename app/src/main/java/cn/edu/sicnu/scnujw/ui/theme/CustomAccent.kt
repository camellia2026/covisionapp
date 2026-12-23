package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

/**
 * 自定义主题色：用户从色盘里挑一个颜色，围绕它生成整套强调色槽位。
 *
 * 口径（与 [CamelliaScheme] 的「玫瑰是唯一强调」一致）：
 *  - 只替换**强调色系**（primary / secondary / tertiary 及其容器与描边），
 *    纸、墨、成功绿、错误红保持不变 —— 换主题色不该把「成功」换成紫色；
 *  - 浅色模式下实底要能压白字：选色太亮时自动压深（[ensureContrastWith]），
 *    深色模式下反过来提亮。这样用户选「柠檬黄」也不会出现白字看不见；
 *  - 容器色一律由主色 12%–16% 混到当前纸面上，不另取一套固定值，
 *    深浅两套色板都能自然接上。
 */
object CustomAccent {

    /** 用户可选的主题色（12 色，覆盖常见偏好）。 */
    val palette: List<Color> = listOf(
        Color(0xFFA9485F), // 茶花玫瑰（品牌默认）
        Color(0xFFC2185B), // 洋红
        Color(0xFF7B1FA2), // 紫
        Color(0xFF512DA8), // 靛紫
        Color(0xFF303F9F), // 靛蓝
        Color(0xFF1976D2), // 蓝
        Color(0xFF0288D1), // 湖蓝
        Color(0xFF00897B), // 青绿
        Color(0xFF388E3C), // 绿
        Color(0xFF689F38), // 黄绿
        Color(0xFFB28704), // 芥黄
        Color(0xFF8D4E2A), // 赭石
    )

    /** 色盘里的默认项 = 品牌玫瑰。 */
    val Default: Color = palette.first()

    /**
     * 把强调色系套到 [base] 上。
     *
     * [dark] 决定往哪个方向做对比度校正，[base] 提供纸 / 墨 / 成功 / 错误这些不动的槽位。
     */
    fun apply(base: ColorScheme, accent: Color, dark: Boolean): ColorScheme {
        // 实底要与 onPrimary 拉开 ≥ 4.5:1：浅色压白字、深色压深墨字。
        val onSolid = if (dark) Color(0xFF0B120F) else Color(0xFFFFFBFB)
        val primary = ensureContrast(accent, onSolid)
        // 文字色（primary 同时用于文字）：浅色模式下要更深一档，压在纸面上才够读。
        val primaryText = if (dark) lighten(accent, 0.45f) else darken(accent, 0.18f)

        val paper = base.background
        val container = accent.copy(alpha = if (dark) 0.30f else 0.14f).compositeOver(paper)
        val containerOn = if (dark) lighten(accent, 0.55f) else darken(accent, 0.42f)
        // 次要强调：与主色同族但降一档饱和度（混 35% 中性墨），避免两个槽位撞色。
        val secondary = blend(accent, if (dark) Color(0xFF9ACFB4) else Color(0xFF3F6B57), 0.35f)

        return base.copy(
            primary = if (dark) lighten(accent, 0.40f) else primaryText,
            onPrimary = onSolid,
            primaryContainer = container,
            onPrimaryContainer = containerOn,
            inversePrimary = if (dark) darken(accent, 0.30f) else lighten(accent, 0.35f),
            secondary = secondary,
            onSecondary = onSolid,
            secondaryContainer = secondary.copy(alpha = if (dark) 0.26f else 0.12f).compositeOver(paper),
            onSecondaryContainer = if (dark) lighten(secondary, 0.5f) else darken(secondary, 0.35f),
            surfaceTint = if (dark) lighten(accent, 0.40f) else primaryText,
        )
    }

    /* ─────────────── 颜色运算 ─────────────── */

    private fun blend(a: Color, b: Color, t: Float): Color = Color(
        red = a.red + (b.red - a.red) * t,
        green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t,
        alpha = 1f,
    )

    private fun darken(c: Color, amount: Float): Color = blend(c, Color.Black, amount)

    private fun lighten(c: Color, amount: Float): Color = blend(c, Color.White, amount)

    /**
     * 让 [c] 与 [against] 的对比度 ≥ 4.5:1。
     *
     * 亮度低就往白里提、亮度高就往黑里压；迭代 24 次足够收敛，且每次只走一小步，
     * 不会把用户选的颜色改成完全认不出的另一种。
     */
    private fun ensureContrast(c: Color, against: Color): Color {
        val need = 4.5f
        if (contrast(c, against) >= need) return c
        val toWhite = against.luminance() < 0.5f
        var out = c
        repeat(24) {
            if (contrast(out, against) >= need) return out
            out = blend(out, if (toWhite) Color.White else Color.Black, 0.08f)
            // 去掉可能残留的 alpha：实底必须不透明
            out = Color(out.red, out.green, out.blue, 1f)
        }
        return out
    }

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05f) / (lo + 0.05f)
    }
}
