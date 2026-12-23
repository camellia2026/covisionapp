package cn.edu.sicnu.scnujw.ui.common

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 可拖动的左右分栏。
 *
 * 2.1.7 之前几乎每个双栏页都把比例写死（课表 52/48、一卡通 38/62、空闲教室 34/66…）。
 * 写死的比例不可能同时适合 1024 与 2560 两种宽度，用户也没有任何办法调整。这里统一：
 *
 *  - 每个分栏页给一个稳定的 [id]，比例存在 `scnu_prefs` 里，**跨进程、跨页面记忆**；
 *  - 比例有上下限（[minFraction] / [maxFraction]），拖动时在限内跟随手指，松手吸附到限值；
 *  - 分隔线加宽到 16dp 作为拖拽热区（视觉仍是 0.5dp 细线，热区透明），
 *    手指按在细线上也能抓住；
 *  - 双击分隔线恢复默认比例 —— 拖歪了不用去设置里找重置。
 *  - [legacyDefaults]：改过默认比例（如 2.2.0 把首页/竞赛/AI 改成 2:8）时，
 *    存在盘上的旧默认值等同于「没调过」，一并迁到新默认；用户真拖过的值不受影响。
 *
 * 宿主负责顶栏让位（与 [ScnuPaneDivider] 同一契约）：本组件只在水平方向分配宽度。
 */
@Composable
fun ScnuResizableSplit(
    id: String,
    modifier: Modifier = Modifier,
    defaultFraction: Float = 0.5f,
    minFraction: Float = 0.28f,
    maxFraction: Float = 0.72f,
    /** 历史默认比例：命中这些值视为「用户没调过」，用当前 [defaultFraction] 取代。 */
    legacyDefaults: List<Float> = emptyList(),
    left: @Composable ColumnScope.() -> Unit,
    right: @Composable ColumnScope.() -> Unit,
) {
    val ctx = LocalContext.current
    var dragging by remember { mutableStateOf(false) }
    val store = remember(id) { SplitPrefs(ctx, id, defaultFraction, minFraction, maxFraction) }
    remember(id, defaultFraction) { store.adoptDefaultIfLegacy(legacyDefaults) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val totalPx = with(LocalDensity.current) { maxWidth.toPx() }
        // 左右各至少留 160dp。
        //
        // 原来是 240dp，那是「一行课程 + 一个 chevron」的经验值，不是物理下限。
        // 2.2.13 把竞赛指南与 AI 助手改成 1.6:8.4（左栏 16%），240dp 在 1024dp 平板上
        // 会把 0.16 直接夹到 0.234 —— 用户永远看不到设定的比例。160dp 能放下
        // 一行短标题 + 图标，足够这两页的左栏用。
        val minPx = with(LocalDensity.current) { 160.dp.toPx() }
        val clampMin = if (totalPx > 0f) maxOf(minFraction, minPx / totalPx) else minFraction
        val clampMax = if (totalPx > 0f) minOf(maxFraction, 1f - minPx / totalPx) else maxFraction
        val lo = clampMin.coerceAtMost(clampMax)
        val hi = clampMax.coerceAtLeast(lo)
        val f = store.fraction().coerceIn(lo, hi)

        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(f).fillMaxHeight()) { Column { left() } }
            SplitHandle(
                dragging = dragging,
                onDragStart = { dragging = true },
                onDragEnd = { dragging = false; store.commit() },
                onDrag = { deltaPx ->
                    if (totalPx > 0f) store.drag(deltaPx / totalPx, lo, hi)
                },
                onReset = { store.reset(lo, hi) },
            )
            Box(Modifier.weight(1f - f).fillMaxHeight()) { Column { right() } }
        }
    }
}

/** 分隔线 + 拖拽热区。视觉细线只有 0.5dp，热区 [HANDLE_TOUCH_WIDTH]。 */
@Composable
private fun SplitHandle(
    dragging: Boolean,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onDrag: (Float) -> Unit,
    onReset: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    // 双击判定的上一次落指时间：放在组合作用域里，跨手势保留。
    var lastTapAt by remember { mutableLongStateOf(0L) }
    Box(
        Modifier
            .fillMaxHeight()
            .width(HANDLE_TOUCH_WIDTH)
            // 拖动与双击必须放在**同一个** pointerInput 里：拆成两个 `pointerInput` 时
            // 后挂的手势会先吃掉事件，双击永远等不到第二次抬起（2.1.7 实测过）。
            .pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                var dragAccum = 0f
                var draggingNow = false
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    dragAccum = 0f
                    draggingNow = false
                    var pointer = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointer }
                            ?: event.changes.firstOrNull() ?: break
                        if (change.changedToUpIgnoreConsumed()) break
                        if (event.changes.any { it.isConsumed }) break
                        val dx = change.positionChange().x
                        if (!draggingNow) {
                            dragAccum += dx
                            // 超过 touchSlop 才认作拖动，否则会把「点一下」也当成微拖
                            if (kotlin.math.abs(dragAccum) > touchSlop) {
                                draggingNow = true
                                onDragStart()
                            }
                        } else {
                            change.consume()
                            onDrag(dx)
                        }
                    }
                    if (draggingNow) onDragEnd()
                    // 双击判定：两次落指间隔 < 300ms 且都没有发生拖动。
                    // 用 down.uptimeMillis 而不是抬起时间：`adb shell input tap` 的按下与
                    // 抬起之间常差 100ms 以上，用抬起时间算会超过阈值、双击永远不触发。
                    if (!draggingNow) {
                        val t = down.uptimeMillis
                        if (lastTapAt != 0L && t - lastTapAt in 0L..350L) {
                            lastTapAt = 0L
                            onReset()
                        } else {
                            lastTapAt = t
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .width(if (dragging) 2.dp else 0.5.dp)
                .background(if (dragging) cs.primary else cs.outline),
        )
    }
}

/** 热区宽度：16dp 足够手指抓住，又不会明显吃掉内容宽度。 */
private val HANDLE_TOUCH_WIDTH: Dp = 16.dp

/**
 * 一个分栏的已存比例。
 *
 * 状态放在 [mutableStateOf]/[mutableFloatStateOf] 里，拖动时逐帧更新 ——
 * 每帧写 prefs 会卡，所以拖动只改内存，[commit] 在手指抬起时落盘。
 */
private class SplitPrefs(
    private val ctx: Context,
    private val id: String,
    private val default: Float,
    private val min: Float,
    private val max: Float,
) {
    private var value by mutableFloatStateOf(
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat("split/$id", default)
            .coerceIn(min, max),
    )

    /**
     * 旧默认值是「没调过」的同义词：直接换成新默认并落盘。
     * 用户拖到任意其它值就保留，不能拿一次发布去覆盖人的选择。
     */
    fun adoptDefaultIfLegacy(legacyDefaults: List<Float>) {
        if (legacyDefaults.isEmpty()) return
        val stored = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat("split/$id", Float.NaN)
        if (stored.isNaN()) return
        if (legacyDefaults.none { kotlin.math.abs(it - stored) < 0.001f }) return
        value = default.coerceIn(min, max)
        commit()
    }

    fun fraction(): Float = value

    fun drag(delta: Float, lo: Float, hi: Float) {
        value = (value + delta).coerceIn(lo, hi)
    }

    fun commit() {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putFloat("split/$id", value).apply()
    }

    fun reset(lo: Float, hi: Float) {
        value = default.coerceIn(lo, hi)
        commit()
    }

    private companion object {
        const val PREFS = "scnu_prefs"
    }
}
