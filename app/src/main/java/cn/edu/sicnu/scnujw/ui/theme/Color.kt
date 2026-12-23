package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 兼容层：旧页面仍引用 `ScnuPalette`，这里全部转发到 [ScnuInk]。
 *
 * 新代码不要再用 `D_*` / `L_*`；一律读 `MaterialTheme.colorScheme` 或 [ScnuInk]。
 * 逐页迁移完成后（P5）删除本文件。
 */
@Suppress("DEPRECATION")
object ScnuPalette {
    // —— 深色主题 / 始终深色品牌面 ——
    val D_BG = ScnuInk.Night.Paper
    val D_SURFACE = ScnuInk.Night.Card
    val D_SURFACE_2 = ScnuInk.Night.CardMuted
    val D_INK = ScnuInk.Night.Ink
    val D_MUTED = ScnuInk.Night.InkSecondary
    val D_ACCENT = ScnuInk.Night.Accent
    val D_ACCENT_INK = ScnuInk.Night.OnAccent
    val D_ERROR = ScnuInk.Night.Error
    val D_ERROR_CONTAINER = ScnuInk.Night.ErrorSoft
    val D_OUTLINE = ScnuInk.Night.Hairline
    val D_OK = ScnuInk.Night.Ok
    val D_SURFACE_LOWEST = ScnuInk.Night.SurfaceLowest
    val D_SURFACE_LOW = ScnuInk.Night.SurfaceLow
    val D_SURFACE_HIGH = ScnuInk.Night.SurfaceHigh
    val D_SURFACE_HIGHEST = ScnuInk.Night.SurfaceHighest

    // —— 浅色主题 ——
    val L_BG = ScnuInk.Day.Paper
    val L_SURFACE = ScnuInk.Day.CardMuted
    val L_SURFACE_2 = ScnuInk.Day.CardSunken
    val L_SURFACE_WARM = ScnuInk.Day.Card
    val L_SURFACE_CONTAINER = ScnuInk.Day.CardMuted
    val L_SURFACE_LOW = ScnuInk.Day.SurfaceLow
    val L_SURFACE_LOWEST = ScnuInk.Day.SurfaceLowest
    val L_INK = ScnuInk.Day.Ink
    val L_MUTED = ScnuInk.Day.InkSecondary
    val L_ACCENT = ScnuInk.Day.Accent
    val L_ACCENT_TEXT = ScnuInk.Day.Accent
    val L_ACCENT_INK = ScnuInk.Day.OnAccent
    val L_ERROR = ScnuInk.Day.Error
    val L_ERROR_CONTAINER = ScnuInk.Day.ErrorSoft
    val L_OUTLINE = ScnuInk.Day.Hairline
    val L_OK = ScnuInk.Day.Ok

    // —— 内容色 ——
    val COURSE = ScnuInk.Course
    val COURSE_INK = ScnuInk.CourseInk
    val COURSE_INK_SECONDARY = ScnuInk.CourseInkSecondary

    /** 旧 GPA 卡渐变 → 墨面渐变 */
    val GOLD_GRADIENT = listOf(ScnuInk.Panel.Accent, ScnuInk.Panel.Base)
    /** 旧 hero 渐变 → 墨面渐变 */
    val PINE_GRADIENT = listOf(ScnuInk.Panel.Base, ScnuInk.Panel.Deep)
}
