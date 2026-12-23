package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * 自绘图标集合（2.1.9 起）。
 *
 * 目前只有 AI 助手一个：桌面端「川师学业通」的 AI 图标是 Lucide `sparkles`
 * （`lucide-react@1.66`，ISC），Android 端 Material 里没有对应字形 —— `SmartToy` 是机器人头，
 * 和「AI 学习助手」的气质差得远。这里按原几何复刻，保持两端是同一个图形。
 *
 * 用 `addPathNodes` 而不是 `ImageVector.Builder` 逐段 `moveTo/arcTo`：
 * 原路径含 `a`（椭圆弧）命令，手写圆弧参数容易错一位；`addPathNodes` 直接吃 SVG path data。
 *
 * 描边由宿主 `Icon(tint = …)` 上色：路径统一画成黑色描边，`ColorFilter.tint` 会整体替换色相，
 * 与 Material 图标的行为一致，不需要在这里写死颜色。
 */
object AiIcons {

    /** Lucide `sparkles`：一颗大四角星 + 右上小十字 + 左下圆点。24dp 视框、2px 描边、圆头圆角。 */
    val Sparkles: ImageVector by lazy {
        ImageVector.Builder(
            name = "AiSparkles",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
            .addPath(
                // 大四角星（凹边菱形）
                pathData = addPathNodes(
                    "M11.017 2.814a1 1 0 0 1 1.966 0l1.051 5.558a2 2 0 0 0 1.594 1.594" +
                        "l5.558 1.051a1 1 0 0 1 0 1.966l-5.558 1.051a2 2 0 0 0-1.594 1.594" +
                        "l-1.051 5.558a1 1 0 0 1-1.966 0l-1.051-5.558a2 2 0 0 0-1.594-1.594" +
                        "l-5.558-1.051a1 1 0 0 1 0-1.966l5.558-1.051a2 2 0 0 0 1.594-1.594z",
                ),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            // 右上小十字：竖线 + 横线（两段不要合成一条折线，原图是两个独立笔画）
            .addPath(
                pathData = addPathNodes("M20 2v4"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
            )
            .addPath(
                pathData = addPathNodes("M22 4h-4"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
            )
            // 左下小圆点（原图是 r=2 的空心圆，靠 2px 描边成形）
            .addPath(
                pathData = addPathNodes(
                    "M6 20a2 2 0 1 1-4 0 2 2 0 0 1 4 0z",
                ),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
            )
            .build()
    }
}
