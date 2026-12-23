package cn.edu.sicnu.scnujw.ui.ai

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.*

/**
 * 枯萎的山茶花（2.2.14）—— 今天的对话额度用完时画在聊天区上半部。
 *
 * 展开 → 停顿 → 9 片花瓣依次飘落，花蕊保留。全长约 9.6 秒
 * （`start 2.6` + 8 × `gap 0.55` + `fall 2.6`）。
 *
 * ## 为什么只播一次
 *
 * 9.6 秒对一支开场动画合适，对「每次进页面都重播」完全没法用 ——
 * 用户回来看历史消息得先等花瓣掉完。所以由调用方记住「播过了」，
 * 再次进入时直接画静态末帧（`time = end`）。
 *
 * ## 为什么用 View 而不是 Canvas
 *
 * 这段是现成的、调好的；Canvas 版本要重写 9 片花瓣的贝塞尔曲线与飘落时序，
 * 换来的只是「纯 Compose」这个标签。包一层 `AndroidView` 就够了。
 */
class CamelliaWilt @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var onFinished: (() -> Unit)? = null

    private val sizes = floatArrayOf(1f, .94f, 1.05f, .97f, 1.02f, .92f, 1.04f, .96f, .99f)
    private val order = intArrayOf(2, 7, 4, 0, 6, 8, 3, 1, 5) // 脱落顺序
    private val colors = listOf("#C23A4E", "#B93347", "#C84254", "#BD364A", "#C53D50",
        "#B63044", "#C94556", "#BB3448", "#C13950").map(Color::parseColor)

    private val start = 2.6f
    private val gap = .55f
    private val fall = 2.6f
    private val end = start + 8 * gap + fall

    private val dp = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private var time = 0f
    private var animator: ValueAnimator? = null

    fun play() {
        animator?.cancel()
        var notified = false
        animator = ValueAnimator.ofFloat(0f, end).apply {
            duration = (end * 1000).toLong()
            interpolator = LinearInterpolator()
            addUpdateListener {
                time = it.animatedValue as Float
                invalidate()
                if (!notified && time >= end - 1.2f) {
                    notified = true
                    onFinished?.invoke()
                }
            }
            start()
        }
    }

    /** 由调用方在 [showFinished] 之后置位：再次 attach 时不要又播一遍。 */
    var finishedOnly: Boolean = false

    /**
     * 花瓣在视图内的填充比例（2.2.18）。
     *
     * `onDraw` 的几何是按盒子尺寸算的：`len = min(w * .32, h * .27)`，也就是
     * **花径只有盒子的约 57%**。所以「把花放大」有两种做法：换一个更大的盒子，
     * 或者把这个比例调大、让花铺满现有盒子。后者才是我们想要的 ——
     * 发送键那类按钮的外框尺寸是有约束的（要跟输入行一起缩），花不该跟着变小。
     *
     * 默认 1f = 原样（额度卡与暂停键的既有观感）。
     * 登录页用 1.6f（花径 ≈ 盒子 91%），发送键也用 1.6f（30dp 盒子里约 27dp 花）。
     *
     * 发送键 2.2.18 从 1.7f 收到 1.6f、用户要求「暂停时的山茶花缩小 5%」；
     * 2.2.19 又要求再缩 5%，于是**停止键 1.52f、登录页 1.6f**。
     *
     * 两处**各自取值**（2.2.20 正文）。之前这里写的是「两个调用点同一个值，改一处要同时改另一处」，
     * 而代码早就是 1.6 / 1.52 了 —— 那句话把人往错的方向推。花径与它所在的圆钮大小是一起变的，
     * 两个圆钮本来就不一样大，径应该各自算。改一处时去另一处**看一眼观感**，而不是抄数值。
     */
    var petalFillRatio: Float = 1f
        set(value) {
            field = value.coerceIn(0.5f, 2f)
            if (isAttachedToWindow) invalidate()
        }

    /**
     * 不播动画、直接画一个完全绽开的花（2.2.18）。
     *
     * 用于系统「移除动画」（`ANIMATOR_DURATION_SCALE = 0`）或用户在设置里关掉动效时。
     * 之前两处山茶花都不读 `LocalScnuMotion`，关掉动效后它照转 —— 与项目里
     * 「骨架扫光」「扫码线」的口径不一致。
     *
     * 值取 `time = 1.7f` 是 `onDraw` 里 `open` 的归一化分母：到 1.7 即完全展开。
     */
    var stillOpen: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (isAttachedToWindow) {
                if (value) showStillOpen() else if (loopBloom) playBloomLoop() else play()
            }
        }

    private fun showStillOpen() {
        animator?.cancel()
        time = bloomFull
        invalidate()
    }

    /**
     * 循环绽放模式（2.2.15）。
     *
     * 用于「助手正在生成回复」时替换发送键上的停止图标。同一个 View、同一套
     * 花瓣绘制，只换时间轴：不走 `start → 8×gap → fall` 那条一次性枯萎时间线，
     * 而是在 `0 → bloomEnd` 之间循环，只画花瓣与花蕊、不画飘落。
     *
     * 也可以在 attach 之后改：改了就立刻按新模式重开动画。
     */
    var loopBloom: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (isAttachedToWindow) {
                if (value) playBloomLoop() else play()
            }
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // `stillOpen` 排在最前：关掉动效时，无论调用方是不是要循环，都应该停在全开那一帧。
        when {
            stillOpen -> showStillOpen()
            loopBloom -> playBloomLoop()
            finishedOnly -> showFinished()
            else -> play()
        }
    }

    /**
     * 一个绽放周期的时长（秒）。**默认 8 秒，每个实例可以不同**（2.2.19）。
     *
     * ## 为什么从「组件级常量」改回「实例属性」
     *
     * 2.2.18 把它收成 `private val bloomPeriod = 8f`，理由是「两处各自成环正是这次踩的坑」——
     * 当时登录页与发送键的两个环**不同步**（1.6 秒 vs 另一套），看起来像在互相打断。
     * 统一之后确实好了。但 2.2.19 的口径变了：**登录页 8 秒、停止键 4 秒**，
     * 用户要的是「按钮上的小图标快一点，页面上的大花慢一点」。
     *
     * 于是规则改成：**周期是实例属性，尺寸才是要统一的那件事**（[petalFillRatio]
     * 两处仍然取值一致）。默认 8 秒给登录页，停止键显式传 4。
     *
     * 1.6 秒那段历史留着作参考：同一个值在 30dp 的圆钮里像呼吸，在 160dp 里像心跳过速 ——
     * 周期与可视尺寸是耦合的，所以两处的取值**本来就该不同**。
     *
     * 只能在 attach 之前设，或者 attach 之后设（会自动重开循环）。
     * 一次性枯萎动画（[play]）的时间轴是另一套，不受它影响。
     */
    var bloomPeriod: Float = 8f
        set(value) {
            // 防御性地夹一下：0 会让 duration=0 的无限动画变成忙等，负数直接抛。
            val next = value.coerceIn(0.5f, 60f)
            if (field == next) return
            field = next
            // 循环中的花要立刻按新周期重开；其它形态（一次性 / 静态）不动。
            if (isAttachedToWindow && loopBloom && !stillOpen) playBloomLoop()
        }

    /** `onDraw` 里 `open` 归一化的分母：time 到它即表示「完全绽开」。 */
    private val bloomFull = 1.7f

    private fun playBloomLoop() {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, bloomPeriod).apply {
            duration = (bloomPeriod * 1000).toLong()
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            addUpdateListener {
                // 前 55% 张开、后 45% 收一点 —— 单向咏叹会在循环接缝处「跳」一下。
                //
                // `1.7f` 是 onDraw 里 `open` 的归一化分母：time 到 1.7 才完全展开。
                // 超过它没有意义（花瓣会当作「已飘落」被跳过），所以顶格就是 1.7。
                val t = (it.animatedValue as Float) / bloomPeriod
                val shape = if (t <= 0.55f) t / 0.55f else (1f - t) / 0.45f
                time = shape.coerceIn(0f, 1f) * bloomFull
                invalidate()
            }
            start()
        }
    }

    /**
     * 直接画末帧（花瓣已经落尽、花蕊还在）。
     *
     * 用于「这个会话里已经播过一次」的情况：不重播，但也不能是一片空白。
     */
    fun showFinished() {
        animator?.cancel()
        time = end
        invalidate()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        // 花径默认只有盒子的约 57%（见 [petalFillRatio] 的说明）。
        val len = min(width * .32f, height * .27f) * petalFillRatio
        val cx = width / 2f
        val cy = height * .46f
        val open = 1f - (1f - (time / bloomFull).coerceIn(0f, 1f)).pow(3)

        for (i in 0 until 9) {
            val a = i * 2f * PI.toFloat() / 9
            val p = ((time - start - order.indexOf(i) * gap) / fall).coerceIn(0f, 1f)
            if (p >= 1f) continue
            val l = len * sizes[i] * (.25f + .75f * open)
            val side = if (sin(a) >= 0) 1f else -1f
            val mx = sin(a) * l * .55f
            val my = -cos(a) * l * .55f
            val alpha = 1f - ((p - .65f) / .35f).coerceIn(0f, 1f)

            canvas.save()
            canvas.translate(
                cx + mx + (side * p * 26 + sin(p * 5) * 10 * p) * dp,
                cy + my + p * p * (height - cy)
            )
            canvas.rotate(side * p * 52f)          // 轻微旋转
            canvas.translate(-mx, -my)
            canvas.rotate(Math.toDegrees((a - (1 - open) * .5f).toDouble()).toFloat())
            drawPetal(canvas, l, colors[i], alpha)
            canvas.restore()
        }
        drawStamens(canvas, cx, cy, len, open)
    }

    private fun drawPetal(c: Canvas, l: Float, color: Int, alpha: Float) {
        val w = l * .82f
        path.reset()
        path.moveTo(0f, 0f)
        path.cubicTo(-.55f * w, -.18f * l, -.66f * w, -.8f * l, -.1f * w, -.98f * l)
        path.quadTo(-.02f * w, -1.01f * l, 0f, -1.05f * l)
        path.quadTo(.03f * w, -1.01f * l, .12f * w, -.98f * l)
        path.cubicTo(.66f * w, -.78f * l, .55f * w, -.18f * l, 0f, 0f)

        fill.color = color
        fill.alpha = (alpha * 255).toInt()
        c.drawPath(path, fill)

        line.strokeWidth = dp
        line.color = Color.parseColor("#8C2035")
        line.alpha = (alpha * 255).toInt()
        c.drawPath(path, line)

        line.color = Color.parseColor("#FFE1DC")
        line.alpha = (alpha * 90).toInt()
        for (k in -1..1) {
            path.reset()
            path.moveTo(k * 3 * dp, -.2f * l)
            path.quadTo(k * .14f * w, -.5f * l, k * .2f * w, -(if (k != 0) .72f else .82f) * l)
            c.drawPath(path, line)
        }
    }

    private fun drawStamens(c: Canvas, cx: Float, cy: Float, len: Float, open: Float) {
        line.strokeWidth = 1.2f * dp
        line.color = Color.parseColor("#E0B04A")
        fill.color = Color.parseColor("#F0C35A")
        for (k in 0 until 16) {
            val a = k * PI.toFloat() / 8 + .1f
            val r = len * (if (k % 2 == 1) .3f else .23f) * open
            val x = cx + cos(a) * r
            val y = cy + sin(a) * r
            path.reset()
            path.moveTo(cx, cy)
            path.quadTo((cx + x) / 2 + 3 * dp, (cy + y) / 2 - 3 * dp, x, y)
            c.drawPath(path, line)
            c.drawCircle(x, y, 2.5f * dp, fill)
        }
        fill.color = Color.parseColor("#C8952F")
        c.drawCircle(cx, cy, len * .075f * open, fill)
    }
}
