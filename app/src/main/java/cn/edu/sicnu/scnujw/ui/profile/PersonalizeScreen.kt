package cn.edu.sicnu.scnujw.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.layout.LayoutMode
import cn.edu.sicnu.scnujw.ui.common.LayoutPrefsState
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.AccentPrefsState
import cn.edu.sicnu.scnujw.ui.theme.ColorStyle
import cn.edu.sicnu.scnujw.ui.theme.ColorStyleState
import cn.edu.sicnu.scnujw.ui.theme.CustomAccent
import cn.edu.sicnu.scnujw.ui.theme.FontScaleState
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.theme.ThemeMode
import cn.edu.sicnu.scnujw.ui.theme.ThemeModeState

/**
 * 个性化：主题色、字号、屏幕版式。
 *
 * 三项都在同一条「即时生效」的回路上：点了就当场变，不需要确认、不需要重启 ——
 * 主题类设置最怕「改完要重启才生效」，用户没法判断自己选得对不对。
 *
 * 为什么单独一页而不是继续塞在「我的」里：这三项都需要**预览与试错**（12 个色块、
 * 4 档字号、3 种版式），弹窗里排不下，且改完要能立刻看到下方示例文字的变化。
 */
@Composable
fun PersonalizeScreen(nav: NavController) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val mode = ThemeModeState.mode
    val style = ColorStyleState.style
    val accentOn = AccentPrefsState.enabled
    val accent = AccentPrefsState.color
    val fontScale = FontScaleState.scale
    val layout = LayoutPrefsState.mode

    ScnuPage(
        title = "个性化",
        wideMaxWidth = 860.dp,
        onBack = { nav.popBackStack() },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(horizontal = ScnuGeometry.PageMargin)
                .padding(top = scnuTopInset() + ScnuSpace.xs, bottom = ScnuSpace.xl),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.l),
        ) {
            /* ── 深浅 ── */
            ScnuGroup(title = "深浅") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                ) {
                    ThemeMode.entries.forEach { m ->
                        ChoiceChip(
                            label = m.label,
                            selected = mode == m,
                            modifier = Modifier.weight(1f),
                            onClick = { ThemeModeState.set(m, ctx) },
                        )
                    }
                }
            }

            /* ── 配色方案 ── */
            ScnuGroup(title = "配色方案") {
                ColorStyle.entries.forEachIndexed { i, s ->
                    if (i > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                    ScnuRow(
                        title = s.label,
                        summary = styleSummary(s),
                        trailing = {
                            if (style == s) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        onClick = { ColorStyleState.set(s, ctx) },
                    )
                }
            }

            /* ── 主题色 ── */
            ScnuGroup(title = "主题色") {
                Column(Modifier.padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s)) {
                    Text(
                        if (accentOn) {
                            "已自定义，只替换强调色；纸、墨、成功与错误色不变。"
                        } else {
                            "默认跟随上方配色方案。选一个颜色即可覆盖按钮、选中态与强调文字。"
                        },
                        style = ScnuType.RowSummary,
                        color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(ScnuSpace.m))
                    // 12 色排成两行；每格 44dp 触控区，色块本身 36dp
                    CustomAccent.palette.chunked(6).forEach { rowColors ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(
                                ScnuSpace.s,
                                Alignment.CenterHorizontally,
                            ),
                        ) {
                            rowColors.forEach { c ->
                                ColorSwatch(
                                    color = c,
                                    selected = accentOn && accent.value == c.value,
                                    onClick = { AccentPrefsState.setColor(c, ctx) },
                                )
                            }
                        }
                        Spacer(Modifier.height(ScnuSpace.s))
                    }
                    if (accentOn) {
                        Spacer(Modifier.height(ScnuSpace.xs))
                        ScnuPrimaryButton(
                            text = "恢复默认（跟随配色方案）",
                            onClick = { AccentPrefsState.reset(ctx) },
                            variant = ScnuButtonVariant.Text,
                        )
                    }
                }
            }

            /* ── 字体大小 ── */
            ScnuGroup(title = "字体大小") {
                Column(Modifier.padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    ) {
                        FontScaleState.steps.forEachIndexed { i, step ->
                            ChoiceChip(
                                label = FontScaleState.labels[i],
                                selected = fontScale == step,
                                modifier = Modifier.weight(1f),
                                onClick = { FontScaleState.set(step, ctx) },
                            )
                        }
                    }
                    Spacer(Modifier.height(ScnuSpace.m))
                    // 预览：三档字号同时出现，选完立刻能判断层级有没有被拉坏
                    Text("课程表", style = ScnuType.SectionTitle, color = cs.onSurface)
                    Text(
                        "高等数学（A）· 教师：张老师 · 教 A301",
                        style = ScnuType.Body,
                        color = cs.onSurfaceVariant,
                    )
                    Text(
                        "只放大字号与行高，不改变页面间距和单/双栏版式。",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            /* ── 屏幕版式 ── */
            ScnuGroup(title = "屏幕版式") {
                Column(Modifier.padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s)) {
                    Text(
                        "默认按屏幕物理尺寸自动识别。个别机型把屏幕参数报错时会判成手机版，可以在这里手动指定。",
                        style = ScnuType.RowSummary,
                        color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(ScnuSpace.m))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    ) {
                        LayoutMode.entries.forEach { m ->
                            ChoiceChip(
                                label = m.label,
                                selected = layout == m,
                                modifier = Modifier.weight(1f),
                                onClick = { LayoutPrefsState.set(m, ctx) },
                            )
                        }
                    }
                }
            }

            Text(
                "更多偏好（凝光轮廓、动效、编辑底栏）仍在「我的」页。",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = ScnuGeometry.CardInset),
            )
        }
    }
}

private fun styleSummary(s: ColorStyle): String = when (s) {
    ColorStyle.CAMELLIA -> "花瓣白 · 叶墨 · 茶花玫瑰"
    ColorStyle.OFFICIAL -> "中性灰 · 官方蓝"
    ColorStyle.GINKGO -> "暖白 · 瓶绿 · 银杏金"
    ColorStyle.DYNAMIC -> "从系统壁纸取色"
}

/** 分段式的单选胶囊：选中铺 `primaryContainer`，未选中透明 + 细边。 */
@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) cs.primaryContainer else Color.Transparent)
            .border(
                0.5.dp,
                if (selected) cs.primary.copy(alpha = 0.5f) else cs.outline,
                RoundedCornerShape(50),
            )
            .clickable(onClick = onClick)
            .padding(vertical = ScnuSpace.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = ScnuType.RowSummary,
            color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/** 一个色块：36dp 圆点 + 选中时的对勾；触控区 44dp。 */
@Composable
private fun ColorSwatch(
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    // 对勾颜色按色块自身亮度选：亮色配深勾、暗色配白勾，任何一格的选中态都看得见。
    val tick = if (color.luminance() > 0.55f) Color(0xFF202020) else Color.White
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(color)
                .then(
                    if (selected) {
                        Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                    } else {
                        Modifier.border(0.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = tick,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
