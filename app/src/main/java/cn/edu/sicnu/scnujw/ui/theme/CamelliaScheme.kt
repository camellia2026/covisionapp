package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/**
 * 「山茶花」配色（Camellia）：白瓣纸面 + 叶墨正文 + 茶花玫瑰做唯一强调。
 *
 * 设计口径（与官方配色 / 狮山银杏并列的第三套固定色板）：
 *  - **底是花瓣白**，不是冷灰也不是暖米：`#F5F7F5` 带极轻的绿灰，看起来像宣纸而不是屏幕灰；
 *  - **正文是叶墨绿**，比纯黑柔和，冷调不刺眼，长文与表格里比 `#1A1A1A` 耐看；
 *  - **强调色只有玫瑰**，取自山茶花瓣的 `#A9485F`（白字 5.56:1）。绿色退成 secondary，
 *    只用于「成功 / 达标 / 结构」，不与玫瑰抢焦点 —— 这是本方案唯一让出饱和度的决定；
 *  - 深色是**叶背深绿** `#0E1512`，不是纯黑：卡片靠色阶区分而非阴影，夜景下不显脏。
 *
 * 与「品牌面」的关系：GPA 卡 / 学生证 / 登录 hero 仍是深绿墨面，
 * 但底色从瓶绿换成茶花叶背（[CamelliaBrand.LeafDeep]）、金色换成茶花粉（[CamelliaBrand.Blossom]），
 * 这样品牌面与浅色页底同源，切换配色时不会出现「绿纸配蓝卡」。
 *
 * 全部正文色按不透明前景压不透明底验算过 AA（最低 5.16:1），课程 8 色对白字最低 7.00:1。
 */
object CamelliaScheme {

    /* ───────────────────────── 浅色：花瓣白 + 叶墨 ───────────────────────── */

    val Light: ColorScheme = lightColorScheme(
        // 玫瑰：白字 5.56:1，压花瓣白 5.16:1。浅色下不再分「亮玫瑰 / 深玫瑰」两档，
        // 直接用可读的那一档做实底，避免像银杏那样出现「实底要沉一档」的代价。
        primary = CamelliaBrand.Rose,
        onPrimary = Color(0xFFFFFBFB),
        primaryContainer = CamelliaBrand.RoseMist,
        onPrimaryContainer = CamelliaBrand.RoseDeep,

        // 叶绿：成功 / 结构 / 次强调。比玫瑰低一档饱和度，避免两色打架。
        secondary = CamelliaBrand.Leaf,
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = CamelliaBrand.LeafMist,
        onSecondaryContainer = CamelliaBrand.LeafDeep,

        tertiary = CamelliaBrand.TeaGold,
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = CamelliaBrand.TeaGoldMist,
        onTertiaryContainer = CamelliaBrand.TeaGoldDeep,

        background = CamelliaBrand.Petal,
        onBackground = CamelliaBrand.Ink,
        surface = CamelliaBrand.PetalLight,
        onSurface = CamelliaBrand.Ink,
        surfaceVariant = CamelliaBrand.PetalSunken,
        onSurfaceVariant = CamelliaBrand.InkSecondary,
        surfaceTint = CamelliaBrand.Rose,

        // surface 阶梯必须单调（由亮到暗）：Lowest 是纯白卡面，Highest 是最沉的分隔面。
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFAFBF9),
        surfaceContainer = CamelliaBrand.PetalMuted,
        surfaceContainerHigh = CamelliaBrand.PetalSunken,
        surfaceContainerHighest = CamelliaBrand.PetalDeep,
        surfaceBright = CamelliaBrand.PetalLight,
        surfaceDim = CamelliaBrand.PetalDeep,

        inverseSurface = CamelliaBrand.Ink,
        inverseOnSurface = CamelliaBrand.Petal,
        inversePrimary = CamelliaBrand.RoseLight,

        outline = CamelliaBrand.HairlineStrong,
        outlineVariant = CamelliaBrand.Hairline,

        error = CamelliaBrand.ErrorLight,
        onError = Color(0xFFFFFFFF),
        errorContainer = CamelliaBrand.ErrorMist,
        onErrorContainer = CamelliaBrand.ErrorDeep,
        scrim = Color(0xFF0B120F),
    )

    /* ───────────────────────── 深色：叶背深绿 ───────────────────────── */

    val Dark: ColorScheme = darkColorScheme(
        // 深色下玫瑰要提亮才够读：花瓣粉压叶背底 9.69:1。
        primary = CamelliaBrand.RoseLight,
        onPrimary = CamelliaBrand.RoseInk,
        primaryContainer = CamelliaBrand.RoseNight,
        onPrimaryContainer = CamelliaBrand.RoseMist,

        secondary = CamelliaBrand.LeafLight,
        onSecondary = CamelliaBrand.LeafInk,
        secondaryContainer = CamelliaBrand.LeafNight,
        onSecondaryContainer = CamelliaBrand.LeafMist,

        tertiary = CamelliaBrand.TeaGoldLight,
        onTertiary = CamelliaBrand.TeaGoldDeep,
        tertiaryContainer = CamelliaBrand.TeaGoldNight,
        onTertiaryContainer = CamelliaBrand.TeaGoldMist,

        background = CamelliaBrand.Night,
        onBackground = CamelliaBrand.NightInk,
        surface = CamelliaBrand.NightSurface,
        onSurface = CamelliaBrand.NightInk,
        surfaceVariant = CamelliaBrand.NightSunken,
        onSurfaceVariant = CamelliaBrand.NightInkSecondary,
        surfaceTint = CamelliaBrand.RoseLight,

        surfaceContainerLowest = Color(0xFF0B110E),
        surfaceContainerLow = Color(0xFF111A16),
        surfaceContainer = CamelliaBrand.NightSurface,
        surfaceContainerHigh = Color(0xFF1B2620),
        surfaceContainerHighest = Color(0xFF22302A),
        surfaceBright = Color(0xFF22302A),
        surfaceDim = Color(0xFF0B110E),

        inverseSurface = CamelliaBrand.NightInk,
        inverseOnSurface = CamelliaBrand.Night,
        inversePrimary = CamelliaBrand.Rose,

        outline = CamelliaBrand.NightOutline,
        outlineVariant = CamelliaBrand.NightHairline,

        error = CamelliaBrand.ErrorDark,
        onError = CamelliaBrand.ErrorInk,
        errorContainer = CamelliaBrand.ErrorNight,
        onErrorContainer = CamelliaBrand.ErrorMist,
        scrim = Color(0xFF000000),
    )
}

/**
 * 山茶花色板常量。
 *
 * 命名按「花 / 叶 / 纸」三组，不按 M3 槽位：同一份常量既供 [CamelliaScheme] 铺 M3 槽位，
 * 也供品牌面（[ScnuInk.Panel]）与课程色取用，避免两处各写一套 Hex。
 */
object CamelliaBrand {

    /* ── 花：唯一的强调色系 ── */
    /** 浅色实底玫瑰：白字 5.56:1 */
    val Rose = Color(0xFFA9485F)
    /** 深色主色：花瓣粉，压叶背底 9.69:1 */
    val RoseLight = Color(0xFFF0A8B8)
    /** 玫瑰底上的文字（深色模式） */
    val RoseInk = Color(0xFF3D1020)
    /** 浅色 16% 胶囊底 */
    val RoseMist = Color(0xFFF8E7EB)
    /** 玫瑰文字的深档（压 RoseMist） */
    val RoseDeep = Color(0xFF6E2338)
    /** 深色模式的玫瑰容器 */
    val RoseNight = Color(0xFF4A1B2A)

    /* ── 叶：成功 / 结构 / 次强调 ── */
    /** 叶片绿：压花瓣白 5.65:1 */
    val Leaf = Color(0xFF3F6B57)
    val LeafLight = Color(0xFF9ACFB4)
    val LeafInk = Color(0xFF08251A)
    val LeafMist = Color(0xFFE6F0EA)
    val LeafDeep = Color(0xFF1E3B2E)
    val LeafNight = Color(0xFF1B3A2C)

    /* ── 茶枝：第三强调（数据/徽章），用得极少 ── */
    val TeaGold = Color(0xFF7A5A22)
    val TeaGoldLight = Color(0xFFE3C583)
    val TeaGoldDeep = Color(0xFF3A2A0C)
    val TeaGoldMist = Color(0xFFF3EAD6)
    val TeaGoldNight = Color(0xFF3A2E18)

    /* ── 纸：浅色底与面 ── */
    /** 页底：极轻的绿灰白，像宣纸 */
    val Petal = Color(0xFFF5F7F5)
    /** 卡面：比页底亮，靠「更白」而不是阴影分层 */
    val PetalLight = Color(0xFFFFFFFF)
    val PetalMuted = Color(0xFFF1F4F1)
    val PetalSunken = Color(0xFFEAEEEB)
    val PetalDeep = Color(0xFFE2E8E4)

    /** 正文：叶墨绿，压页底 14.51:1 */
    val Ink = Color(0xFF1A2622)
    /** 次要文字：压页底 5.25:1 */
    val InkSecondary = Color(0xFF5A6B63)
    /** 分层线（0.5dp 级） */
    val Hairline = Color(0xFFE4EAE6)
    /** 信息性边线（要看得见） */
    val HairlineStrong = Color(0xFFCBD6D0)

    /* ── 夜：深色底 ── */
    val Night = Color(0xFF0E1512)
    val NightSurface = Color(0xFF141D19)
    val NightSunken = Color(0xFF101915)
    val NightInk = Color(0xFFE8EFEB)
    val NightInkSecondary = Color(0xFFA5B5AD)
    val NightHairline = Color(0xFF22302A)
    val NightOutline = Color(0xFF33453C)

    /* ── 语义 ── */
    val ErrorLight = Color(0xFFB3261E)
    val ErrorDeep = Color(0xFF6B1410)
    val ErrorMist = Color(0xFFF8E5E3)
    val ErrorDark = Color(0xFFFFB4AB)
    val ErrorInk = Color(0xFF3D0805)
    val ErrorNight = Color(0xFF4A1A16)

    val OkLight = Leaf
    val OkDark = LeafLight
    val WarningLight = Color(0xFF8A5A12)
    val WarningDark = Color(0xFFE7C07A)

    /* ── 品牌墨面：深色卡（学生证 / GPA / 登录 hero）── */
    /** 叶背深绿：比原来的瓶绿更冷更沉，与浅色页底同源 */
    val LeafBackdrop = Color(0xFF16302A)
    /** 更深的双层渐变下沿 */
    val LeafBackdropDeep = Color(0xFF0B1D18)
    /** 墨面上的正文：暖白，避免纯白在深绿上发青 */
    val PanelText = Color(0xFFF6F3F0)
    /** 墨面次要文字：压 12.75:1 的正文旁 7.57:1 */
    val PanelSecondary = Color(0xFFA9C4B8)
    /** 墨面强调：花瓣粉，压墨面 8.05:1 */
    val Blossom = Color(0xFFF2B3C2)
    /** 墨面分层线（粉 12%） */
    val PanelHairline = Color(0x1FF2B3C2)
    /** 墨面柔光 */
    val PanelGlow = Color(0x33F2B3C2)

    /** 强调色的 12% 混合底：给「被选中的那一格」用（不进 ColorScheme，M3 没有这个槽位）。 */
    fun primaryWash(surface: Color): Color = Rose.copy(alpha = 0.12f).compositeOver(surface)
}
