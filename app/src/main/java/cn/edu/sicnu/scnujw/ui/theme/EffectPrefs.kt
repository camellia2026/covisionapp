package cn.edu.sicnu.scnujw.ui.theme

import android.animation.ValueAnimator
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 凝光视效与动效的两个总开关，持久化在 `scnu_prefs`（与 [ThemeModeState] 同一个文件）。
 *
 * 关掉「凝光效果」= 轮廓 / 材质 / 跟手光全关，只留阴影与形变；
 * 关掉「动效」= COUI 弹簧与自建 Animatable 全部瞬时到位（Compose 原生动画另由
 * `LocalScnuMotion` 之外的系统 MotionDurationScale 管）。
 */
object EffectPrefsState {
    private const val PREFS = "scnu_prefs"
    private const val KEY_CONTOUR = "effect_contour"
    private const val KEY_MOTION = "effect_motion"

    /** 凝光轮廓 / 材质 / 跟手光。 */
    var contour by mutableStateOf(true)
        private set

    /** 动效。 */
    var motion by mutableStateOf(true)
        private set

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        contour = prefs.getBoolean(KEY_CONTOUR, true)
        motion = prefs.getBoolean(KEY_MOTION, true)
    }

    fun setContour(value: Boolean, context: Context) {
        contour = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_CONTOUR, value).apply()
    }

    fun setMotion(value: Boolean, context: Context) {
        motion = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_MOTION, value).apply()
    }

    /** 系统「移除动画」也算关闭。配置变化会重建 Activity，这里读一次就够。 */
    fun motionEnabled(): Boolean = motion && ValueAnimator.areAnimatorsEnabled()
}
