package cn.edu.sicnu.scnujw.core.layout

/**
 * 手机 / 平板布局的判定。
 *
 * **判据不是 dp。** dp 会随系统「显示大小 / 屏幕缩放」整体放大：一台 12.1 吋
 * 2560×1600 的平板，厂商默认密度常是 400–480dpi，「显示大小」再调大一档就只剩
 * 约 975dp 长边 —— 按 dp 阈值判会把真平板判成手机，界面上看就是「被放大的手机版」。
 * 2.1.6 及以前正是用 dp，实机上就这么翻过车。
 *
 * 改用**物理尺寸**：`屏幕长边英寸 = max(像素) / max(xdpi, ydpi)`。它不受显示大小影响，
 * 也不受旋转影响。判据取长边 ≥ [WIDE_LONG_SIDE_INCH]（7.0 吋）。
 *
 * 三条保底：
 *  - 物理尺寸读不出来（少数虚拟屏 / 分屏返回 0）时，回落到 dp 长短边；
 *  - **物理尺寸说宽、但 dp 明显是手机时，以 dp 为准**（2.2.17 加的第二道保险，见 [phoneByDp]）；
 *  - 用户在「个性化 → 屏幕版式」里手动指定过时，以用户选择为准（见 `LayoutPrefs`）。
 */
fun isWideLayout(
    widthDp: Int,
    heightDp: Int,
    widthPx: Int = 0,
    heightPx: Int = 0,
    xdpi: Float = 0f,
    ydpi: Float = 0f,
): Boolean {
    if (widthDp <= 0 || heightDp <= 0) return false
    // 双重保险（2.2.17）：两道**互相独立**的判据都说「这是平板」，才走平板版式。
    //
    // 第一道（2.2.17 新增）：面板长宽比必须是平板形状，见 [isPhoneAspect]。
    // 第二道：物理长边 ≥ 7 吋（2.1.6 的口径，见 [screenLongSideInches]）。
    //
    // 为什么需要第一道：`xdpi/ydpi` 是厂商自己填的，部分 ROM 报得比真实值小 ——
    // 3200 像素长的手机被报成 400dpi，物理长边就成 8 吋，被判成「平板」。
    // 这正是「我用的是手机，却被切到了平板版式」的那批反馈。
    //
    // 为什么用长宽比而不是 dp：dp 这条路走不通。手机（411×915dp）与
    // 「显示大小调到最大」的真平板（743×464dp）在 dp 上互相重叠，任何 dp 阈值
    // 都会误伤其中一边 —— 2.1.6 修的就是「真平板被 dp 判成手机」，不能反过来又踩回去。
    // 长宽比只由面板像素决定：手机 ≥ 2.0，平板 1.2–1.78，中间留着明显的空档。
    if (widthPx > 0 && heightPx > 0 && isPhoneAspect(widthPx, heightPx)) return false
    val inches = screenLongSideInches(widthPx, heightPx, xdpi, ydpi)
    if (inches != null) return inches >= WIDE_LONG_SIDE_INCH
    return maxOf(widthDp, heightDp) >= WIDE_LONG_SIDE_DP
}

/**
 * 面板是不是**手机形状**：长宽比达到 [PHONE_MIN_ASPECT]。
 *
 * 只吃面板像素，所以与 dpi 报值、与「显示大小」缩放都无关；先取 max/min，
 * 所以横竖屏结果一样，判定不会随旋转跳变。
 *
 * 现实中的分布：手机 19.5:9 ≈ 2.17、21:9 ≈ 2.33；平板 4:3 ≈ 1.33、
 * 16:10 ≈ 1.6、16:9 ≈ 1.78。取 1.9 作门槛，两边各留一档余量。
 * 折叠屏外屏（如 1080×2340 ≈ 2.17）同样按手机处理，展开后的内屏（≈1.2）才是平板。
 */
fun isPhoneAspect(widthPx: Int, heightPx: Int): Boolean {
    if (widthPx <= 0 || heightPx <= 0) return false
    val long = maxOf(widthPx, heightPx).toDouble()
    val short = minOf(widthPx, heightPx).toDouble()
    return long / short >= PHONE_MIN_ASPECT
}

/**
 * 屏幕长边英寸；像素或 dpi 不可用时返回 null。
 *
 * 用 `max(xdpi, ydpi)` 而不是平均值：部分机型把其中一个报成 0 或明显偏小，
 * 取大值只会把「大屏」判得更稳，不会把手机判成平板（手机长边本来就 < 6.5 吋）。
 */
fun screenLongSideInches(
    widthPx: Int,
    heightPx: Int,
    xdpi: Float,
    ydpi: Float,
): Double? {
    if (widthPx <= 0 || heightPx <= 0) return null
    val dpi = maxOf(xdpi, ydpi)
    if (dpi <= 0f || !dpi.isFinite()) return null
    return maxOf(widthPx, heightPx) / dpi.toDouble()
}

/**
 * 平板长边阈值：7.0 吋。
 *
 * 7 吋以上覆盖所有主流平板（7.9 吋 iPad mini、8–13 吋 Android 平板），
 * 同时把 6.5–6.9 吋的大屏手机挡在外面 —— 那是「大手机」，两栏排版在它上面仍嫌挤。
 */
const val WIDE_LONG_SIDE_INCH: Double = 7.0

/** 物理尺寸读不到时的 dp 兜底阈值（2.1.6 及以前的口径）。 */
const val WIDE_LONG_SIDE_DP: Int = 1024

/**
 * 判定为「手机形状」的长宽比门槛：1.9（2.2.17）。
 *
 * 手机 19.5:9 ≈ 2.17、21:9 ≈ 2.33；平板最宽的 16:9 也才 1.78。
 * 取 1.9 正好卡在两者之间，两边各有约 0.1 的余量。
 */
const val PHONE_MIN_ASPECT: Double = 1.9


/**
 * 是否够宽开双栏/三栏。
 *
 * 与 [isWideLayout] 分开：够大只说明「这是平板，用左轨」；
 * 800×1280 竖屏平板的可用宽度只有 800dp（再去掉 88dp 左轨只剩 712dp），
 * 两栏各 ~350dp 放不下课程行与详情，必须退回单列。
 *
 * 双栏看的是**可用宽度**，所以仍用 dp：用户把显示大小调得很大时，
 * 两栏确实会挤，退回单列是对的。
 */
fun isTwoPane(widthDp: Int, heightDp: Int): Boolean =
    isWideLayout(widthDp, heightDp) && widthDp >= TWO_PANE_MIN_WIDTH_DP

/** 双栏最小窗口宽度：900dp。 */
const val TWO_PANE_MIN_WIDTH_DP: Int = 900

/**
 * 用户对「屏幕版式」的手动选择。
 *
 * 自动识别在少数国产 ROM 上仍可能判错（厂商把 `xdpi/ydpi` 报成标称值，
 * 与真实像素密度差一截），所以留一个显式开关：自动 / 手机版 / 平板版。
 */
enum class LayoutMode(val label: String) {
    AUTO("自动识别"),
    PHONE("手机版式"),
    TABLET("平板版式"),
    ;

    /**
     * 结算出最终结果。[auto] 是 [isWideLayout] 的识别结果。
     * 显式选择不受窗口尺寸影响：分屏、横竖屏切换都不会让版式跳来跳去。
     */
    fun resolve(auto: Boolean): Boolean = when (this) {
        AUTO -> auto
        PHONE -> false
        TABLET -> true
    }
}
