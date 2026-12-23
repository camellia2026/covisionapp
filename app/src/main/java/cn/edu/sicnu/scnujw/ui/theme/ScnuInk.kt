package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 「砚光」色板：纸（暖白）+ 墨（深靛青）+ 始终深色的 Ink Panel。
 *
 * 规则见 `docs/superpowers/specs/2026-11-09-coui-ui-redesign-design.md §3.1`：
 *  - 页面与卡片哑光；强调色只用于选中/主操作/焦点；
 *  - 课程 8 色是内容色，不随主题反转；
 *  - 所有正文色都按不透明前景压不透明底验算过 AA（最低 5.01:1）。
 *
 * 旧 `ScnuPalette` 只保留为兼容别名，迁移完成后删除。
 */
object ScnuInk {
    /** 浅色「日读」 */
    object Day {
        val Paper = Color(0xFFF2EFE8)
        val Card = Color(0xFFFFFFFF)
        val CardMuted = Color(0xFFF7F3EB)
        val CardSunken = Color(0xFFEBE6DB)
        val Ink = Color(0xFF1A2430)
        val InkSecondary = Color(0xFF59636F)
        val InkTertiary = Color(0xFF8A9199)
        val Hairline = Color(0xFFE3DED3)
        val Accent = Color(0xFF2B4A6F)
        val OnAccent = Color(0xFFFFFFFF)
        val AccentSoft = Color(0xFFE7EDF5)
        val AccentLine = Color(0xFFA9BDD4)
        val Error = Color(0xFFB3261E)
        val ErrorSoft = Color(0xFFF7E4E1)
        val Ok = Color(0xFF2F6B4F)
        val OkSoft = Color(0xFFE2EFE7)
        val Warning = Color(0xFF8A5A12)
        val WarningSoft = Color(0xFFF6EBD8)

        // M3 surfaceContainer 阶梯（由亮到暗，供 TextField / 骨架 / 分段轨道取色）
        val SurfaceLowest = Color(0xFFFFFFFF)
        val SurfaceLow = Color(0xFFFBF8F1)
        val SurfaceContainer = Color(0xFFF7F3EB)
        val SurfaceHigh = Color(0xFFF2EDE3)
        val SurfaceHighest = Color(0xFFEBE6DB)
    }

    /** 深色「夜墨」 */
    object Night {
        val Paper = Color(0xFF0D131A)
        val Card = Color(0xFF171F28)
        val CardMuted = Color(0xFF111922)
        val CardSunken = Color(0xFF0A1016)
        val Ink = Color(0xFFE9EDF3)
        val InkSecondary = Color(0xFFA3ADBA)
        val InkTertiary = Color(0xFF6F7A87)
        val Hairline = Color(0xFF2A3441)
        val Accent = Color(0xFF9DBBEA)
        val OnAccent = Color(0xFF0E1A2B)
        val AccentSoft = Color(0xFF22334C)
        val AccentLine = Color(0xFF4A668C)
        val Error = Color(0xFFFFB4AB)
        val ErrorSoft = Color(0xFF3B1F1D)
        val Ok = Color(0xFF8FD5AE)
        val OkSoft = Color(0xFF17352A)
        val Warning = Color(0xFFE7C07A)
        val WarningSoft = Color(0xFF3A2D16)

        val SurfaceLowest = Color(0xFF111922)
        val SurfaceLow = Color(0xFF141C25)
        val SurfaceContainer = Color(0xFF171F28)
        val SurfaceHigh = Color(0xFF1C2530)
        val SurfaceHighest = Color(0xFF222C38)
    }

    /** 始终深色的 Ink Panel：GPA / 下一场考试 / 学生证 / 电费 / 淋浴 / 登录页 */
    /**
     * 品牌墨面：深瓶绿 + 银杏金。
     *
     * 三套配色下都用这一套 —— GPA 卡、学生证、登录 hero、淋浴运行态是「学校」的身份，
     * 不跟着主题漂移（与 [GinkgoBrand] 同源）。
     */
    object Panel {
        // 2.2.0 起品牌墨面改用「山茶花」叶背深绿 + 花瓣粉：
        // 与浅色页底同源（都是绿茶调），切配色时不会出现「绿纸配金卡」的割裂。
        val Base = CamelliaBrand.LeafBackdrop
        val Deep = CamelliaBrand.LeafBackdropDeep
        val Text = CamelliaBrand.PanelText
        val Secondary = CamelliaBrand.PanelSecondary
        val Accent = CamelliaBrand.Blossom
        val Hairline = CamelliaBrand.PanelHairline
        val Glow = CamelliaBrand.PanelGlow

        /** 校徽压印透明度：所有绿色墨面卡使用；0.10 时 13sp 次要文字压印上仍过 AA。 */
        const val EmblemAlpha = 0.10f
    }

    /**
     * 课程 8 色（山茶花系：低饱和、同一明度带）。
     *
     * 顺序即 lessonId 哈希落点，**不要重排**——重排会让所有老用户的课程块换色。
     * 白字对比度全部 ≥7.00:1，深浅主题下都不刺眼。
     */
    val Course = listOf(
        Color(0xFF4A5B6B), // 茶白（冷灰蓝）
        Color(0xFF33473C), // 叶墨
        Color(0xFF6E5136), // 赭石
        Color(0xFF574768), // 黛紫
        Color(0xFF3C5A62), // 青瓷
        Color(0xFF5F552E), // 秋香
        Color(0xFF73394A), // 绛（偏茶花红）
        Color(0xFF2F4557), // 墨蓝
    )
    val CourseInk = Color(0xFFFFFFFF)
    val CourseInkSecondary = Color(0xE0FFFFFF)

    /** 登录页全屏底：与品牌墨面同源 */
    val LoginBackdrop = CamelliaBrand.LeafBackdropDeep
}
