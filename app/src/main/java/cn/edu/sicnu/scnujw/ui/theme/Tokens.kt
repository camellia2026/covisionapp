package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.shape.CouiShape

/**
 * 新「砚光」令牌。页面只从 [ScnuSpace] / [ScnuGeometry] 取值；
 * `ScnuSpacing` / `ScnuTokens` 是旧页面的兼容别名，逐页迁移后删除。
 */
object ScnuSpace {
    val xxs = 4.dp
    val xs = 8.dp
    val s = 12.dp
    val m = 16.dp
    val l = 24.dp
    val xl = 32.dp
}

object ScnuGeometry {
    val PageMargin = 16.dp
    val CardInset = 16.dp
    val RowMinHeight = 56.dp
    val RowVertical = 12.dp
    val GroupGap = 16.dp
    val SectionGap = 24.dp
    val Hairline = 0.33.dp
    val GridLine = 0.5.dp

    /** 进度条轨道高度（2.2.5：10dp → 12dp，全页共用一份，不再各处手写）。 */
    val ProgressTrackHeight = 12.dp
    val IconSize = 24.dp
    val IconTile = 40.dp
    val TouchTarget = 48.dp
    /** 大标题展开高度：比 COUI 默认 116dp 收一档，副标题仍放得下。 */
    val TopBarExpandedHeight = 72.dp
    /** 紧凑顶栏高度（与 COUI `CouiTopAppBarDefaults.height` 对齐）。 */
    val TopBarCompactHeight = 52.dp
    /** 顶栏遮罩渐隐长度：要盖过栏高再收尾，否则正文会从标题行里透出来。 */
    val TopBarFadeHeight = 112.dp
    /** 顶栏渐进模糊参考半径：库默认 10.8dp 太轻，看不出「一层玻璃」。 */
    val TopBarBlurRadius = 24.dp

    val CardShape: Shape = CouiShape(24.dp, 3f)
    val InnerShape: Shape = CouiShape(18.dp, 2.5f)
    val FieldShape: Shape = CouiShape(14.dp, 2.5f)
    val DialogShape: Shape = CouiShape(45.dp, 3f)
    val SheetShape: Shape = CouiShape(28.dp, 3f)
    val CourseShape: Shape = CouiShape(10.dp, 2.5f)
    val BadgeShape: Shape = CouiShape(999.dp, 2f)
    val CapsuleShape: Shape = CouiCapsuleShape
}

/**
 * 旧令牌兼容层。新代码不要再用；规则见设计文档 §3.3 / §3.4。
 */
object ScnuTokens {
    val Hairline = 0.5.dp
    val CardBorder = 1.dp
    val ListRowVertical = 3.dp

    const val OutlineAlpha = 0.6f
    const val OutlineStrongAlpha = 0.9f
    const val MutedAlpha = 0.8f
    const val AccentIndicatorAlpha = 0.16f
    const val AccentBadgeAlpha = 0.20f
    const val SelectedBorderAlpha = 0.5f
}

object ScnuSpacing {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** 旧分段控件配色：保留给尚未迁移的页面；新页面用 [ScnuSegmented]。 */
@Composable
fun scnuSegmentedButtonColors() = SegmentedButtonDefaults.colors(
    activeContainerColor = MaterialTheme.colorScheme.primary.copy(
        alpha = ScnuTokens.AccentIndicatorAlpha,
    ),
    activeContentColor = MaterialTheme.colorScheme.primary,
    inactiveContainerColor = Color.Transparent,
    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
)
