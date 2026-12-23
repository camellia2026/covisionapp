package cn.edu.sicnu.scnujw.core.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import cn.edu.sicnu.scnujw.ui.theme.ColorStyle
import cn.edu.sicnu.scnujw.ui.theme.ColorStyleState
import cn.edu.sicnu.scnujw.ui.theme.CamelliaScheme
import cn.edu.sicnu.scnujw.ui.theme.GinkgoScheme
import cn.edu.sicnu.scnujw.ui.theme.OfficialDarkScheme
import cn.edu.sicnu.scnujw.ui.theme.OfficialLightScheme
import cn.edu.sicnu.scnujw.ui.theme.ThemeModeState

/**
 * 小部件的非 Composable 配色解析。
 *
 * Glance 没有 MaterialTheme，也拿不到 `dynamicLightColorScheme()`（那是 @Composable API），
 * 所以这里在组合外直接读偏好 + 色板对象，取一组语义色交给 Glance 的 ColorProvider。
 *
 * 与 App 的关系：**在三套固定色板（山茶花 / 官方 / 银杏）上保持一致**；用户选「跟随
 * 系统壁纸」时无法在后台取到动态色板，回落品牌默认（山茶花），与 OEM 取色失败时 App 内
 * `ScnuJwTheme` 的回落分支同口径。
 */
data class WidgetPalette(
    /** 卡片底（M3 surface） */
    val surface: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val primary: Color,
    /** primary 底上的文字色（淋浴卡的「开始/结束」按钮） */
    val onPrimary: Color,
    /** 分隔线 / 未选中圆点 */
    val outlineVariant: Color,
    /** 信息性边线（首页时间轴的竖轴） */
    val outline: Color,
    /** 当前/下一节的高亮底：与首页 primaryContainer 同源 */
    val accentSoft: Color,
    /** 失败结果文案（淋浴卡 header 右侧） */
    val error: Color,
    /** 是否深色：小部件卡面的半透明度、描边都按深浅分档 */
    val dark: Boolean,
    /** 「正在上课」那一行的强调底 */
    val progressTint: Color,
)

fun widgetPalette(context: Context): WidgetPalette {
    // 两个 init 都是幂等的：在冷进程里先把偏好从 SharedPreferences 读回内存，
    // 之后才能用普通的 isDark / style 读取（它们没有非 Composable 的 init 之外入口）。
    ColorStyleState.init(context)
    ThemeModeState.init(context)
    val dark = ThemeModeState.isDark
    val scheme = when (ColorStyleState.style) {
        ColorStyle.CAMELLIA -> if (dark) CamelliaScheme.Dark else CamelliaScheme.Light
        ColorStyle.OFFICIAL -> if (dark) OfficialDarkScheme else OfficialLightScheme
        ColorStyle.GINKGO -> if (dark) GinkgoScheme.Dark else GinkgoScheme.Light
        // 动态取色需要 Composable 上下文；后台进程拿不到，回落品牌默认（山茶花）。
        ColorStyle.DYNAMIC -> if (dark) CamelliaScheme.Dark else CamelliaScheme.Light
    }
    return WidgetPalette(
        surface = scheme.surface,
        onSurface = scheme.onSurface,
        onSurfaceVariant = scheme.onSurfaceVariant,
        primary = scheme.primary,
        onPrimary = scheme.onPrimary,
        outlineVariant = scheme.outlineVariant,
        outline = scheme.outline,
        accentSoft = scheme.primaryContainer,
        error = scheme.error,
        dark = dark,
        progressTint = lerp(scheme.surface, scheme.primary, if (dark) 0.34f else 0.20f),
    )
}
