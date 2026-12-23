package cn.edu.sicnu.scnujw.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手机 / 平板布局的判定。
 *
 * 这条规则决定「竞赛指南」「培养计划」走单栏还是两栏，判错会直接让某一类设备看到不该看的版式：
 *  - 手机被误判成宽屏 → 两栏各只剩 ~200dp，卡片内容全被挤成两行；
 *  - 平板被误判成手机 → 浪费大屏。
 *
 * 阈值取**长边** 1024dp，这样同一台设备旋转时判定不跳变。
 */
class WindowClassTest {

    @Test
    fun `常见手机竖屏不是宽屏`() {
        assertFalse(isWideLayout(360, 800))
        assertFalse(isWideLayout(412, 915))
        assertFalse(isWideLayout(393, 873))
    }

    @Test
    fun `手机横屏也不是宽屏`() {
        // 长边仍是手机量级：横过来只是把同样的内容摊宽，不该切到平板版式。
        assertFalse(isWideLayout(915, 412))
        assertFalse(isWideLayout(800, 360))
    }

    @Test
    fun `平板横屏是宽屏`() {
        assertTrue(isWideLayout(1180, 820))
        assertTrue(isWideLayout(1280, 800))
        assertTrue(isWideLayout(1024, 768))
    }

    @Test
    fun `平板竖屏也是宽屏`() {
        // 竖屏平板长边仍是 1280，按长边判定所以照样走宽屏版式。
        assertTrue(isWideLayout(800, 1280))
        assertTrue(isWideLayout(900, 1280))
        assertTrue(isWideLayout(1280, 900))
    }

    @Test
    fun `旋转不改变判定`() {
        val pairs = listOf(1180 to 820, 800 to 1280, 412 to 915)
        for ((w, h) in pairs) {
            assertTrue(
                "$w×$h 与 $h×$w 判定不一致",
                isWideLayout(w, h) == isWideLayout(h, w),
            )
        }
    }

    // ── 2.1.7：物理尺寸判据 ──

    @Test
    fun `12点1英寸平板即使显示大小调到最大也判为平板`() {
        // 真机翻车现场：2560×1600 面板、厂商默认 320dpi，用户把「显示大小」拉大后
        // resources 给出的 dp 只有约 975dp 长边，按旧 dp 阈值会被判成手机。
        // 物理长边 = 2560 / 320 ≈ 8.0 吋，必须仍然是平板。
        assertTrue(isWideLayout(975, 609, 2560, 1600, 320f, 320f))
        // 密度被覆盖成 420/480 也一样：像素与 xdpi 都不受影响。
        assertTrue(isWideLayout(743, 464, 2560, 1600, 320f, 320f))
        assertTrue(isWideLayout(650, 406, 2560, 1600, 320f, 320f))
    }

    @Test
    fun `大屏手机按物理尺寸仍然不是平板`() {
        // 6.8 吋手机：1440×3200 / 525dpi ≈ 6.1 吋长边。dp 上它是 411×914，两边都该是手机。
        assertFalse(isWideLayout(411, 914, 1440, 3200, 525f, 525f))
        // 7 吋以下一律不算。
        assertFalse(isWideLayout(600, 960, 1200, 1920, 280f, 280f))
    }

    @Test
    fun `手机缩放窗口后仍不是平板`() {
        // wm size 把窗口缩到 1080×2400 再叠加 640dpi，dp 长边只有 ~600。
        // 判据必须用**面板**分辨率而不是窗口分辨率，否则分屏/缩放窗口会翻转版式。
        assertFalse(isWideLayout(600, 270, 1080, 2400, 440f, 440f))
    }

    @Test
    fun `折叠屏展开后按物理尺寸判为平板`() {
        // 7.6 吋内屏：2208×1840 / 300dpi ≈ 7.36 吋
        assertTrue(isWideLayout(750, 625, 2208, 1840, 300f, 300f))
    }

        /**
     * 双重保险：**两道判据都说是平板**才算平板（2.2.17）。
     *
     * 起因是「我用的是手机，却被切到了平板版式」的反馈。`xdpi/ydpi` 由厂商自己填，
     * 部分 ROM 报得比真实值小 —— 3200 像素长的手机被报成 400dpi，物理长边就成 8 吋，
     * 被判成「平板」。所以再加一道与 dpi、与显示缩放都无关的判据：面板长宽比。
     */
    @Test
    fun `手机长宽比压过被报错的物理尺寸`() {
        // 典型误报现场：6.7 吋手机，1440×3200 面板（长宽比 2.22），ROM 把 dpi 报成 400
        // （真实约 525）。物理长边 = 3200 / 400 = 8.0 吋 —— 光看它必然判成平板。
        assertFalse(isWideLayout(411, 915, 1440, 3200, 400f, 400f))
        // 横过来也一样：长宽比先取 max/min，不随旋转变化。
        assertFalse(isWideLayout(915, 411, 1440, 3200, 400f, 400f))
        // 折叠屏外屏（1080×2340 ≈ 2.17）按手机处理；展开后的内屏才是平板。
        assertFalse(isWideLayout(400, 870, 1080, 2340, 360f, 360f))
        // 21:9 的超长手机（1440×3360 ≈ 2.33）。
        assertFalse(isWideLayout(384, 896, 1440, 3360, 380f, 380f))
    }

    @Test
    fun `平板长宽比不会被第一道判据挡住`() {
        // 4:3 ≈ 1.33、16:10 = 1.6、16:9 ≈ 1.78 —— 现实里最宽的平板也到不了 1.9。
        assertTrue(isWideLayout(800, 600, 1600, 1200, 200f, 200f))
        assertTrue(isWideLayout(800, 500, 1600, 1000, 200f, 200f))
        assertTrue(isWideLayout(960, 540, 1920, 1080, 240f, 240f))
    }

    @Test
    fun `长宽比门槛正好卡在一比九`() {
        assertTrue(isPhoneAspect(1900, 1000))
        assertFalse(isPhoneAspect(1899, 1000))
        // 参数缺失时不算手机，交给物理尺寸那一道去判。
        assertFalse(isPhoneAspect(0, 1000))
        assertFalse(isPhoneAspect(1080, 0))
    }

    /**
     * 2.1.6 的修复不能被这一道保险推翻：dp 缩水到手机量级时，真平板仍是平板。
     *
     * 长宽比只看面板像素（2560×1600 = 1.6），所以 dp 怎么缩都不影响 —— 这正是
     * 它比「再加一个 dp 阈值」更可靠的地方。
     */
    @Test
    fun `显示大小调到最大时真平板仍判为平板`() {
        assertTrue(isWideLayout(975, 609, 2560, 1600, 320f, 320f))
        assertTrue(isWideLayout(743, 464, 2560, 1600, 320f, 320f))
    }
    @Test
    fun `物理尺寸读不到时回落到 dp 阈值`() {
        // xdpi/ydpi 为 0（部分虚拟屏）：走旧的 dp 口径，不能因此把所有设备都判成手机。
        assertTrue(isWideLayout(1280, 800, 1280, 800, 0f, 0f))
        assertFalse(isWideLayout(412, 915, 412, 915, 0f, 0f))
    }

    @Test
    fun `xdpi 与 ydpi 取较大者`() {
        // 有的 ROM 把一个方向报成 0 或明显偏小；取大值只会把大屏判得更稳。
        assertTrue(isWideLayout(800, 600, 2560, 1600, 0f, 320f))
        assertEquals(8.0, screenLongSideInches(2560, 1600, 320f, 320f)!!, 0.01)
        assertEquals(null, screenLongSideInches(0, 1600, 320f, 320f))
        assertEquals(null, screenLongSideInches(2560, 1600, 0f, 0f))
    }

    @Test
    fun `手动指定版式优先于自动识别`() {
        assertTrue(LayoutMode.TABLET.resolve(auto = false))
        assertFalse(LayoutMode.PHONE.resolve(auto = true))
        assertTrue(LayoutMode.AUTO.resolve(auto = true))
        assertFalse(LayoutMode.AUTO.resolve(auto = false))
    }

    @Test
    fun `非法尺寸一律不当宽屏`() {
        // 折叠屏展开前 / 分屏测量时可能出现 0，此时走单栏实现最安全。
        assertFalse(isWideLayout(0, 0))
        assertFalse(isWideLayout(-1, 800))
        assertFalse(isWideLayout(1200, 0))
    }
}
