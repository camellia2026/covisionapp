package cn.edu.sicnu.scnujw.ui.features

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.common.FeatureTile
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.theme.CouiTheme

/** 全部功能行高：浏览态与编辑态共用同一个 56dp。 */
internal val FeatureRowHeight = ScnuGeometry.RowMinHeight

/**
 * 浏览态行：56dp、24dp 图标 + 名称 + ChevronRight，不写副标题。
 *
 * 视觉与 [ScnuRow] 同源；点击打开，长按进入编辑态（HapticFeedback.LongPress 由
 * [combinedClickable] 触发）。长按语义标签写明「编辑全部功能」，读屏不会只念出一串功能名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FeatureBrowseRow(
    tile: FeatureTile,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    ScnuRow(
        title = tile.label,
        icon = tile.icon,
        iconTint = cs.primary,
        trailing = {
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = inkTertiary(),
                modifier = Modifier.size(20.dp),
            )
        },
        // 整行同时承担单击与长按：ScnuRow 自身不注册点击，避免两个手势节点抢事件。
        modifier = Modifier
            .couiButtonFeedback(dark, source, true, list = true)
            .combinedClickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onLongClickLabel = "编辑全部功能",
                onLongClick = onLongClick,
                onClick = onClick,
            ),
    )
}

/** InkTertiary 只用于图标降权，不承载正文。 */
@Composable
private fun inkTertiary(): Color =
    MaterialTheme.colorScheme.onSurfaceVariant
