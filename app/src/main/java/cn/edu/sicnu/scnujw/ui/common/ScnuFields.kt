package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.theme.CouiTheme

/** 设置式选择行：标题 + 值 + 箭头；点击打开 [ScnuOptionDialog]。 */
@Composable
fun ScnuPickerRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = ScnuGeometry.RowMinHeight)
            .then(
                if (enabled) {
                    Modifier
                        .couiButtonFeedback(dark, source, true, list = true)
                        .clickable(
                            interactionSource = source,
                            indication = null,
                            role = Role.Button,
                            onClick = onClick,
                        )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuGeometry.RowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = ScnuType.RowTitle,
            color = if (enabled) cs.onSurface else cs.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(ScnuSpace.s))
        Text(
            value,
            style = ScnuType.RowValue,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * 工具条内的选择胶囊：`学期：26-27-1 ▾`；必须带类别名。
 *
 * [iconOnly]：窄屏（手机课表）只留一枚日历图标，省出一行的宽度 —— 文字版在 360dp 上
 * 和「第 N 周」「按周/按日」挤不进同一行。读屏仍播报「学期」。
 */
@Composable
fun ScnuPickerChip(
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    iconOnly: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    Row(
        modifier
            .heightIn(min = 40.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .background(cs.surfaceVariant)
            .couiButtonFeedback(dark, source, enabled)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(
                start = if (iconOnly) 10.dp else 14.dp,
                end = if (iconOnly) 10.dp else 10.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconOnly) {
            Icon(
                Icons.Filled.CalendarMonth,
                contentDescription = if (label.isNullOrBlank()) value else label,
                tint = if (enabled) cs.onSurfaceVariant else cs.outline,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Text(
                if (label.isNullOrBlank()) value else "$label：$value",
                style = ScnuType.Label,
                color = if (enabled) cs.onSurface else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(ScnuSpace.xxs))
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}


/** 页内搜索：胶囊 + 即时过滤，不使用 COUI SearchBar 的展开/取消模式。 */
@Composable
fun ScnuSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .background(cs.surfaceVariant)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.Search,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(ScnuSpace.xs))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, style = ScnuType.Body, color = cs.onSurfaceVariant, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                textStyle = ScnuType.Body.copy(color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "清空",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** 表单输入：标签在上、CardMuted 底、聚焦 Accent 边。 */
@Composable
fun ScnuTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val cs = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val borderColor = when {
        error != null -> cs.error
        focused -> cs.primary
        else -> Color.Transparent
    }
    Column(modifier.fillMaxWidth()) {
        Text(label, style = ScnuType.Label, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(ScnuSpace.xs))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(ScnuGeometry.FieldShape)
                .background(cs.surfaceVariant)
                .border(if (focused || error != null) 1.5.dp else 1.dp, borderColor, ScnuGeometry.FieldShape)
                .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
        ) {
            if (value.isEmpty() && !placeholder.isNullOrBlank()) {
                Text(placeholder, style = ScnuType.Body, color = cs.onSurfaceVariant, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = singleLine,
                minLines = minLines,
                keyboardOptions = keyboardOptions,
                visualTransformation = visualTransformation,
                textStyle = ScnuType.Body.copy(
                    color = if (enabled) cs.onSurface else cs.onSurfaceVariant,
                    lineHeight = 22.sp,
                ),
                cursorBrush = SolidColor(cs.primary),
                interactionSource = source,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(error, style = ScnuType.Caption, color = cs.error)
        }
    }
}
