package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/**
 * 双指缩放。只处理 ≥2 根手指，单指拖动完全留给外层的横/纵滚动容器。
 *
 * `transformable` / `detectTransformGestures` 会连单指拖动一起消费，放进课表网格会和
 * 横向滚动打架；这里直接读每帧的 pinch 比例，忽略位移。
 *
 * @param onZoom 每帧的增量比例（如 1.02 / 0.98），由调用方累乘并自行 clamp。
 */
@Composable
fun Modifier.pinchToZoom(enabled: Boolean = true, onZoom: (Float) -> Unit): Modifier {
    val latest by rememberUpdatedState(onZoom)
    return if (!enabled) this else this.pointerInput(Unit) {
        awaitEachGesture {
            do {
                val event = awaitPointerEvent()
                if (event.changes.count { it.pressed } < 2) continue
                val delta = event.calculateZoom()
                if (abs(delta - 1f) < 0.002f) continue
                event.changes.forEach { if (it.pressed) it.consume() }
                latest(delta)
            } while (event.changes.any { it.pressed })
        }
    }
}
