package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 课表网格文字标尺 —— UI_DESIGN §2.4 允许的「密集网格收窄」唯一集中处。
 *
 * 为什么单独一个文件：56dp 格高、86dp 格宽里要放下课程名 / 教室 / 钟点 / 周次四行，
 * M3 默认行高会撑破格子；把收窄后的值收在这里，页面 Composable 里不再出现
 * `fontSize = 10.sp` / `lineHeight = 11.sp` 这类魔法数。
 *
 * 约定：
 *  - 字号与字重来自 [ScnuTypography]（label* 系列）与 [NumMicro]，这里只改行高/收窄；
 *  - 取色不在这里定 —— 课程块固定用 [ScnuPalette.COURSE_INK] / [ScnuPalette.COURSE_INK_SECONDARY]，
 *    由调用方传 `color`，避免把「课程 8 色」的取色规则复制到主题层。
 *
 * 两档：
 *  - [BlockTitle] / [BlockMeta] / [BlockClock]：单课满格（主页课表、班级课表的单课块）；
 *  - `*Compact` / [BlockMetaDense]：同格多课或教室块（内容行数更多，整体降一档）。
 */
object ScheduleText {
    /** 单课块课程名：labelMedium（12/16）行高收到 14，两行正好塞进一节 56dp */
    val BlockTitle: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.labelMedium.copy(lineHeight = 14.sp)

    /** 同格多课块的课程名：降一档到 labelSmall（11sp），行高 13 */
    val BlockTitleCompact: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Medium,
            lineHeight = 13.sp,
        )

    /** 单课块次要行（教室 + 校区）：labelSmall，行高 12 */
    val BlockMeta: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.labelSmall.copy(lineHeight = 12.sp)

    /** 同格多课块次要行：行高 11 */
    val BlockMetaCompact: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.labelSmall.copy(lineHeight = 11.sp)

    /** 两门课并排时的教室名：10sp —— 86dp 宽内要放下「一实验楼东301」 */
    val BlockMetaDense: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 11.sp)

    /** 单课块钟点（数字轨道）：NumMicro 收窄到 12/13 */
    val BlockClock: TextStyle
        @Composable @ReadOnlyComposable
        get() = NumMicro.copy(fontSize = 12.sp, lineHeight = 13.sp)

    /** 教室块钟点：11/12（同一格里还有课程名 + 教师行） */
    val BlockClockCompact: TextStyle
        @Composable @ReadOnlyComposable
        get() = NumMicro.copy(fontSize = 11.sp, lineHeight = 12.sp)
}
