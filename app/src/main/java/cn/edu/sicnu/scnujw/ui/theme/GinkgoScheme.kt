package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * 「狮山·银杏」配色（coui-ui 后重建版）。
 *
 * 取色来自 `main` 分支的 `ScnuPalette`（深瓶绿 / 暖白 / 银杏金），这里只做两件事：
 *  - 把 26 个 M3 槽位铺满：原设计只有 10 来个语义名，换成 COUI 以后组件读的是 M3 槽位；
 *  - 修可读性：浅色的 `primary` 仍是**青铜金** `#8A5E0C` 而不是亮金 `#C08A1E`
 *    （亮金压暖白只有 2.81:1），亮金只进 `primaryContainer` 这类 16% 底。
 *
 * 品牌面（GPA 卡 / 学生证 / 登录 hero / 墨面面板）在**三套配色下都是深瓶绿 + 银杏金**：
 * 那是视觉锚点，不该跟着主题漂移。见 [GinkgoBrand]。
 */
object GinkgoScheme {

    /* ───────────────────────── 浅色：暖白 + 瓶绿墨 + 青铜金 ───────────────────────── */

    val Light: ColorScheme = lightColorScheme(
        primary = GinkgoBrand.LightAccentText,
        onPrimary = GinkgoBrand.LightAccentInk,
        primaryContainer = Color(0xFFF0E3C2),
        onPrimaryContainer = Color(0xFF5F4208),
        inversePrimary = GinkgoBrand.Gold,

        secondary = GinkgoBrand.LightMuted,
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE7E8DC),
        onSecondaryContainer = GinkgoBrand.LightInk,
        tertiary = GinkgoBrand.LightAccentText,
        onTertiary = GinkgoBrand.LightAccentInk,
        tertiaryContainer = Color(0xFFF5EBD2),
        onTertiaryContainer = Color(0xFF5F4208),

        background = GinkgoBrand.WarmBg,
        onBackground = GinkgoBrand.LightInk,
        surface = GinkgoBrand.WarmSurface,
        onSurface = GinkgoBrand.LightInk,
        surfaceVariant = GinkgoBrand.WarmSurface2,
        onSurfaceVariant = GinkgoBrand.LightMuted,
        surfaceTint = GinkgoBrand.LightAccentText,

        surfaceContainerLowest = Color(0xFFFFFEFB),
        surfaceContainerLow = Color(0xFFF5F4EE),
        surfaceContainer = Color(0xFFF1F0E8),
        surfaceContainerHigh = Color(0xFFE7E6DA),
        surfaceContainerHighest = Color(0xFFE2E1D6),
        surfaceBright = GinkgoBrand.WarmSurface,
        surfaceDim = Color(0xFFE2E1D6),

        inverseSurface = GinkgoBrand.LightInk,
        inverseOnSurface = GinkgoBrand.WarmBg,
        outline = Color(0xFFC9CBBB),
        outlineVariant = Color(0xFFDDDED2),

        error = GinkgoBrand.LightError,
        onError = Color(0xFFFFFFFF),
        errorContainer = GinkgoBrand.LightErrorContainer,
        onErrorContainer = Color(0xFF6B2A12),
        scrim = Color(0xFF000000),
    )

    /* ───────────────────────── 深色：瓶绿底（不是纯黑）───────────────────────── */

    val Dark: ColorScheme = darkColorScheme(
        primary = GinkgoBrand.Gold,
        onPrimary = GinkgoBrand.BottleDeep,
        primaryContainer = Color(0xFF2C5138),
        onPrimaryContainer = GinkgoBrand.Gold,
        inversePrimary = GinkgoBrand.LightAccentText,

        secondary = GinkgoBrand.DarkMuted,
        onSecondary = GinkgoBrand.BottleDeep,
        secondaryContainer = Color(0xFF1F4E30),
        onSecondaryContainer = GinkgoBrand.BoneWhite,
        tertiary = GinkgoBrand.Gold,
        onTertiary = GinkgoBrand.BottleDeep,
        tertiaryContainer = Color(0xFF3A4630),
        onTertiaryContainer = GinkgoBrand.Gold,

        background = GinkgoBrand.BottleDeep,
        onBackground = GinkgoBrand.BoneWhite,
        surface = GinkgoBrand.BottleSurface,
        onSurface = GinkgoBrand.BoneWhite,
        surfaceVariant = GinkgoBrand.BottleSurface2,
        onSurfaceVariant = GinkgoBrand.DarkMuted,
        surfaceTint = GinkgoBrand.Gold,

        surfaceContainerLowest = Color(0xFF0C2115),
        surfaceContainerLow = Color(0xFF143A21),
        surfaceContainer = GinkgoBrand.BottleSurface2,
        surfaceContainerHigh = Color(0xFF1F4E30),
        surfaceContainerHighest = Color(0xFF245538),
        surfaceBright = Color(0xFF245538),
        surfaceDim = Color(0xFF0C2115),

        inverseSurface = GinkgoBrand.BoneWhite,
        inverseOnSurface = GinkgoBrand.BottleDeep,
        outline = Color(0xFF2E5A3E),
        outlineVariant = Color(0xFF24452F),

        error = GinkgoBrand.DarkError,
        onError = Color(0xFF3A1206),
        errorContainer = GinkgoBrand.DarkErrorContainer,
        onErrorContainer = Color(0xFFFFD9C9),
        scrim = Color(0xFF000000),
    )
}

/**
 * 品牌常量：不随配色方案变的部分。
 *
 * 墨面面板（GPA / 学生证 / 登录 hero / 淋浴运行态）在三套配色下都用这里的深瓶绿 + 银杏金，
 * 课程块同理 —— 它们是「学校」的视觉身份，不是主题的一部分。
 */
object GinkgoBrand {
    /** 瓶绿底（比旧值再沉一档，COUI 的网孔阴影落在上面更好看） */
    val BottleDeep = Color(0xFF10291B)

    /** 卡面 / 墨面主色 */
    val BottleSurface = Color(0xFF1A4429)

    /** 次级面 */
    val BottleSurface2 = Color(0xFF164024)

    /** 骨白正文 */
    val BoneWhite = Color(0xFFF2EFE6)

    /** 次要文字（灰绿） */
    val DarkMuted = Color(0xFFB3C1A8)

    /** 银杏金：重音（GPA 数字、达标、选中） */
    val Gold = Color(0xFFF4D96C)

    val LightAccentText = Color(0xFF8A5E0C)
    val LightAccentInk = Color(0xFFFFFBF0)

    val WarmBg = Color(0xFFF7F6F1)
    val WarmSurface = Color(0xFFFEFDF9)
    val WarmSurface2 = Color(0xFFECEBE2)

    val LightInk = Color(0xFF0D2A1C)
    val LightMuted = Color(0xFF5F6B62)
    val LightError = Color(0xFFB5471F)
    val LightErrorContainer = Color(0xFFF6E3D9)
    val DarkError = Color(0xFFEC8E6C)
    val DarkErrorContainer = Color(0xFF5C2A18)

    val OkLight = Color(0xFF1B7038)
    val OkDark = Color(0xFF74C98F)
}
