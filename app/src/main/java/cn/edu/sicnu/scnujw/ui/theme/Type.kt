package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 「山茶花」排版：统一系统无衬线，**靠字重与字距建立层级，而不是靠加大字号**。
 *
 * 口径（2.2.0 重做）：
 *  - 标题一律 `Medium`，页标题 `Medium` 而非 `SemiBold` —— 花瓣般的轻盈感来自「不加重」，
 *    数字面才允许 `SemiBold`；实底按钮也降为 `Medium`。
 *  - 正文行高比 M3 默认松一档（15/22 → 15/23），中文长段落更好读。
 *  - 全篇字距微正（0.1–0.25sp）：系统中文在 15sp 以下会挤，加一点点透气感。
 *  - 数字统一 `tnum`（等宽数字），表格与学分不跳动。
 *
 * 旧 `BarlowCondensed` 已移除；`Num*` 只作为兼容别名保留，新代码优先用 [ScnuType] 的语义名。
 */
object ScnuType {
    /**
     * 所有样式在读取时乘上用户选的字体倍率（[FontScaleState.scale]）。
     *
     * `ScnuType` 是 object，重组感知不到倍率变化 —— 由 [ScnuJwTheme] 在倍率变化时
     * 重建整个主题（`MaterialTheme(typography = ...)`），并且把这个值也塞进
     * 主题的 key 里，保证用过 `MaterialTheme.typography` 的页面一起刷新。
     */
    private val f: Float get() = FontScaleState.scale

    // —— 页面层级 ——
    val PageTitleExpanded: TextStyle get() = _PageTitleExpanded.scaledBy(f)
    val PageTitleHome: TextStyle get() = _PageTitleHome.scaledBy(f)
    val PageTitleCollapsed: TextStyle get() = _PageTitleCollapsed.scaledBy(f)
    val SectionTitle: TextStyle get() = _SectionTitle.scaledBy(f)
    val GroupTitle: TextStyle get() = _GroupTitle.scaledBy(f)

    // —— 内容层级 ——
    val RowTitle: TextStyle get() = _RowTitle.scaledBy(f)
    val RowSummary: TextStyle get() = _RowSummary.scaledBy(f)
    val RowValue: TextStyle get() = _RowValue.scaledBy(f)
    val Body: TextStyle get() = _Body.scaledBy(f)
    val Description: TextStyle get() = _Description.scaledBy(f)
    val Label: TextStyle get() = _Label.scaledBy(f)
    val Caption: TextStyle get() = _Caption.scaledBy(f)
    val Button: TextStyle get() = _Button.scaledBy(f)
    val DialogTitle: TextStyle get() = _DialogTitle.scaledBy(f)
    val DialogBody: TextStyle get() = _DialogBody.scaledBy(f)
    val NavLabel: TextStyle get() = _NavLabel.scaledBy(f)

    // —— 数据层级（只给数字/拉丁字符）——
    val DataDisplay: TextStyle get() = _DataDisplay.scaledBy(f)
    val DataMetric: TextStyle get() = _DataMetric.scaledBy(f)
    val DataValue: TextStyle get() = _DataValue.scaledBy(f)
    val DataInline: TextStyle get() = _DataInline.scaledBy(f)
    val DataMicro: TextStyle get() = _DataMicro.scaledBy(f)

    /* 基准样式：只在这里出现具体字号；对外一律走上面的 getter。 */
    private val _PageTitleExpanded = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 32.sp, lineHeight = 39.sp, letterSpacing = 0.2.sp,
    )
    private val _PageTitleHome = _PageTitleExpanded.copy(fontSize = 38.sp, lineHeight = 45.sp)
    private val _PageTitleCollapsed = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp,
    )
    private val _SectionTitle = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 17.sp, lineHeight = 23.sp, letterSpacing = 0.15.sp,
    )
    private val _GroupTitle = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp,
    )

    // —— 内容层级 ——
    private val _RowTitle = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.1.sp,
    )
    private val _RowSummary = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.1.sp,
    )
    private val _RowValue = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum",
    )
    private val _Body = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 15.sp, lineHeight = 23.sp, letterSpacing = 0.15.sp,
    )
    private val _Description = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 17.sp,
    )
    private val _Label = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 12.sp, lineHeight = 16.sp,
    )
    private val _Caption = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 11.sp, lineHeight = 15.sp,
    )
    private val _Button = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.2.sp,
    )
    private val _DialogTitle = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 20.sp, lineHeight = 27.sp, letterSpacing = 0.2.sp,
    )
    private val _DialogBody = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 15.sp, lineHeight = 22.sp,
    )
    private val _NavLabel = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 11.sp, lineHeight = 14.sp,
    )

    // —— 数据层级（只给数字/拉丁字符）——
    private val _DataDisplay = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 56.sp, lineHeight = 60.sp, letterSpacing = (-1).sp,
        fontFeatureSettings = "tnum",
    )
    private val _DataMetric = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
    )
    private val _DataValue = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp, lineHeight = 32.sp, fontFeatureSettings = "tnum",
    )
    private val _DataInline = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp, lineHeight = 24.sp, fontFeatureSettings = "tnum",
    )
    private val _DataMicro = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 13.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum",
    )
}

/**
 * M3 排版槽位：与 [ScnuType] 对齐，保证旧页面通过 `MaterialTheme.typography.*`
 * 取到的字号不会漂移。`display*` 只给数据面，中文不要用。
 */
val ScnuTypography: Typography get() = Typography(
    displayLarge = ScnuType.DataDisplay,
    displayMedium = ScnuType.DataMetric,
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 33.sp,
        letterSpacing = 0.15.sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 27.sp,
        letterSpacing = 0.15.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium, fontSize = 17.sp, lineHeight = 24.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 21.sp,
    ),
    bodyLarge = ScnuType.Body,
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp,
        letterSpacing = 0.1.sp,
    ),
    bodySmall = ScnuType.Description,
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp,
    ),
    labelMedium = ScnuType.Label,
    labelSmall = ScnuType.Caption,
)

/** 登录页 / hero 区中文主标题 */
val HeroTitle = TextStyle(
    fontSize = 38.sp, lineHeight = 45.sp,
    fontWeight = FontWeight.Medium, letterSpacing = 1.6.sp,
)

/** hero 区副标题 */
val HeroSubtitle = TextStyle(
    fontSize = 13.sp, lineHeight = 20.sp, letterSpacing = 0.sp,
)

/**
 * 兼容别名：旧页面仍引用 Num*。新代码用 [ScnuType]。
 * 四级语义：Metric 40 / Value 28 / Inline 20 / Micro 13。
 */
val NumLarge: TextStyle get() = ScnuType.DataMetric
val NumMedium: TextStyle get() = ScnuType.DataValue
val NumSmall: TextStyle get() = ScnuType.DataInline
val NumMicro: TextStyle get() = ScnuType.DataMicro
