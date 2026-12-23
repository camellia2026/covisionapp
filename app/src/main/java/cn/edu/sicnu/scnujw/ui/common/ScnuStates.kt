package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.LocalScnuMotion
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.theme.CouiTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 统一空/错/加载面板；数据页例外：只有标题 + 正文 + 一个动作。 */
@Composable
fun ScnuStateView(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    loading: Boolean = false,
    isError: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxWidth().padding(horizontal = ScnuSpace.xl, vertical = ScnuSpace.l),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.dp,
                    color = cs.primary,
                )
                Spacer(Modifier.height(ScnuSpace.m))
            } else {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (isError) cs.errorContainer else cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = null,
                        tint = if (isError) cs.error else cs.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.height(ScnuSpace.m))
            }
            Text(
                title,
                style = ScnuType.SectionTitle,
                color = if (isError) cs.error else cs.onSurface,
                textAlign = TextAlign.Center,
            )
            if (!body.isNullOrBlank()) {
                Spacer(Modifier.height(ScnuSpace.xs))
                Text(
                    body,
                    style = ScnuType.Body,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(ScnuSpace.l))
                ScnuPrimaryButton(actionLabel, onAction)
            }
            if (secondaryLabel != null && onSecondaryAction != null) {
                Spacer(Modifier.height(ScnuSpace.xs))
                ScnuPrimaryButton(
                    secondaryLabel,
                    onSecondaryAction,
                    variant = ScnuButtonVariant.Text,
                )
            }
        }
    }
}

/** 行内提示：缓存降级、部分失败、表单说明；不替代整页错误。 */
@Composable
fun ScnuNotice(
    text: String?,
    modifier: Modifier = Modifier,
    tone: ScnuNoticeTone = ScnuNoticeTone.Warning,
    action: (@Composable () -> Unit)? = null,
) {
    if (text.isNullOrBlank()) return
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        ScnuNoticeTone.Info -> cs.primaryContainer to cs.primary
        ScnuNoticeTone.Warning -> cs.surfaceVariant to cs.onSurface
        ScnuNoticeTone.Error -> cs.errorContainer to cs.error
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.InnerShape)
            .background(bg)
            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(fg))
        Spacer(Modifier.width(ScnuSpace.xs))
        Text(
            text,
            style = ScnuType.Description,
            color = fg,
            modifier = Modifier.weight(1f),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (action != null) {
            Spacer(Modifier.width(ScnuSpace.xs))
            action()
        }
    }
}

/** 状态徽章：三档语义，无描边。 */
@Composable
fun ScnuBadge(
    text: String,
    modifier: Modifier = Modifier,
    tone: ScnuBadgeTone = ScnuBadgeTone.Neutral,
) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        ScnuBadgeTone.Accent -> cs.primaryContainer to cs.primary
        ScnuBadgeTone.Error -> cs.errorContainer to cs.error
        ScnuBadgeTone.Muted, ScnuBadgeTone.Neutral -> cs.surfaceVariant to cs.onSurfaceVariant
    }
    Box(
        modifier
            .height(20.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .background(bg)
            .padding(horizontal = ScnuSpace.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = ScnuType.Caption, color = fg, maxLines = 1)
    }
}

/**
 * 数据新鲜度胶囊：实时 / 更新于 HH:mm / 缓存 MM-dd HH:mm。
 * 传入 [onRefresh] 时右侧出现刷新图标，整个胶囊是 48dp 触控区。
 */
@Composable
fun ScnuFreshnessPill(
    freshness: ScnuFreshness,
    modifier: Modifier = Modifier,
    atMillis: Long? = null,
    onRefresh: (() -> Unit)? = null,
    refreshing: Boolean = false,
    text: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val label = text ?: when (freshness) {
        ScnuFreshness.Live -> if (refreshing) "更新中…" else "实时"
        ScnuFreshness.Updated -> atMillis?.let { "更新于 ${clock(it, "HH:mm")}" } ?: "已更新"
        ScnuFreshness.Cached -> atMillis?.let { "缓存 ${clock(it, "MM-dd HH:mm")}" } ?: "缓存"
    }
    val dot = if (freshness == ScnuFreshness.Live) cs.primary else cs.onSurfaceVariant
    val source = remember { MutableInteractionSource() }
    Row(
        modifier
            .heightIn(min = 48.dp)
            .then(
                if (onRefresh != null) {
                    Modifier
                        .couiButtonFeedback(dark, source, !refreshing)
                        .clickable(
                            interactionSource = source,
                            indication = null,
                            enabled = !refreshing,
                            role = Role.Button,
                            onClick = onRefresh,
                        )
                } else {
                    Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .height(22.dp)
                .clip(ScnuGeometry.CapsuleShape)
                .background(cs.surfaceVariant)
                .padding(horizontal = ScnuSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(ScnuSpace.xxs))
            Text(label, style = ScnuType.Caption, color = cs.onSurfaceVariant, maxLines = 1)
            if (onRefresh != null) {
                Spacer(Modifier.width(ScnuSpace.xxs))
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = "更新数据",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

/** 骨架扫光：1.8s 一轮，斜 20°，光带占块宽 42%。 */
private const val SkeletonSweepMillis = 1800
private const val SkeletonSweepAngleDegrees = 20f
private const val SkeletonSweepBandRatio = 0.42f
private const val SkeletonSweepAlpha = 0.06f

/**
 * 骨架块：CardMuted 底座 + 20° 斜向扫光。
 *
 * 这是全应用唯一允许出现在「纸面」上的光：它的语义是「还在写」，
 * 不是表面材质，所以只活在骨架里，卡片本身仍保持哑光（§5.9）。
 * 系统「移除动画」时静止，不循环。
 */
@Composable
fun ScnuSkeletonBlock(
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 14.dp,
    fraction: Float = 1f,
) {
    val cs = MaterialTheme.colorScheme
    val motionEnabled = LocalScnuMotion.current
    // 扫光进度只在绘制阶段读：每帧重绘，不重组骨架。
    val sweep = if (motionEnabled) {
        rememberInfiniteTransition(label = "skeletonSweep").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = SkeletonSweepMillis, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "skeletonSweepFraction",
        )
    } else {
        null
    }
    val highlight = cs.onSurface.copy(alpha = SkeletonSweepAlpha)
    Box(
        modifier
            .fillMaxWidth(fraction)
            .height(height)
            .clip(ScnuGeometry.FieldShape)
            .background(cs.surfaceVariant)
            .drawWithContent {
                drawContent()
                val progress = sweep?.value ?: return@drawWithContent
                if (size.width <= 0f) return@drawWithContent
                // 光带中心从左缘外走到右缘外；倾斜 20° 才不会像一条竖直扫描线。
                val band = size.width * SkeletonSweepBandRatio
                val half = band / 2f
                val radians = SkeletonSweepAngleDegrees * PI.toFloat() / 180f
                val offsetX = cos(radians) * half
                val offsetY = sin(radians) * half
                val centerX = -half + (size.width + band) * progress
                val centerY = size.height / 2f
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.Transparent, highlight, Color.Transparent),
                        start = Offset(centerX - offsetX, centerY - offsetY),
                        end = Offset(centerX + offsetX, centerY + offsetY),
                    ),
                )
            },
    )
}

private fun clock(atMillis: Long, pattern: String): String =
    SimpleDateFormat(pattern, Locale.CHINA).format(Date(atMillis))
