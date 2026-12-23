package cn.edu.sicnu.scnujw.core.remind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * 实时通知的通道路由（2.2.9）。
 *
 * 四条路由全部用纯函数覆盖 —— 小米与 ColorOS 的真实行为在模拟器上**验证不了**
 * （没有厂商系统），能钉住的只有「判定逻辑本身对不对、认不出来时会不会降级」。
 */
class LiveRouteTest {

    private fun inputs(
        sdkInt: Int = 36,
        brand: String = "Google",
        manufacturer: String = "Google",
        release: String = "16",
        romVersion: String? = null,
        buildId: String = "",
        focusProtocol: Int = 0,
        canPostPromoted: Boolean = true,
        canShowFocus: Boolean? = null,
    ) = LiveInputs(
        sdkInt = sdkInt,
        brand = brand,
        manufacturer = manufacturer,
        release = release,
        romVersion = romVersion,
        buildId = buildId,
        focusProtocol = focusProtocol,
        canPostPromoted = canPostPromoted,
        canShowFocus = canShowFocus,
    )

    @Test
    fun `原生 Android 16 且系统允许时走实时通知`() {
        val s = LiveRouteDecider.decide(inputs())
        assertEquals(LiveRoute.ANDROID_LIVE, s.route)
        assertTrue(s.nativePromotion)
        assertEquals("本机：Android 16 · 实时通知", LiveRouteDecider.describe(s))
    }

    @Test
    fun `系统不允许促销通知时退回普通通知`() {
        val s = LiveRouteDecider.decide(inputs(canPostPromoted = false))
        assertEquals(LiveRoute.ORDINARY, s.route)
        assertFalse(s.nativePromotion)
        assertTrue(LiveRouteDecider.describe(s).endsWith("只发普通通知"))
    }

    @Test
    fun `API 三十六以下一律普通通知`() {
        val s = LiveRouteDecider.decide(inputs(sdkInt = 35, release = "15"))
        assertEquals(LiveRoute.ORDINARY, s.route)
        assertFalse(s.nativePromotion)
        assertEquals("本机：Android 15 · 只发普通通知", LiveRouteDecider.describe(s))
    }

    @Test
    fun `小米 HyperOS 四点零加焦点协议三才走超级岛`() {
        val s = LiveRouteDecider.decide(
            inputs(
                brand = "Redmi",
                manufacturer = "Xiaomi",
                romVersion = "2.0.5.0.VNCCNXM",
                focusProtocol = 3,
                canShowFocus = true,
            ),
        )
        assertEquals(LiveRoute.XIAOMI, s.route)
        assertEquals("本机：HyperOS 2.0.5.0 · 小米超级岛", LiveRouteDecider.describe(s))
    }

    @Test
    fun `HyperOS 二点零以下的机型不进超级岛`() {
        val s = LiveRouteDecider.decide(
            inputs(brand = "xiaomi", romVersion = "1.0.6.0", focusProtocol = 3),
        )
        assertNotEquals(LiveRoute.XIAOMI, s.route)
        assertEquals("本机：HyperOS 1.0.6.0 · 实时通知", LiveRouteDecider.describe(s))
    }

    @Test
    fun `小米焦点协议低于三时不进超级岛`() {
        val s = LiveRouteDecider.decide(
            inputs(brand = "xiaomi", romVersion = "2.0.5.0", focusProtocol = 2),
        )
        assertNotEquals(LiveRoute.XIAOMI, s.route)
    }

    @Test
    fun `小米版本串认不出来时降级，但系统名照录原文`() {
        val missing = LiveRouteDecider.decide(inputs(brand = "xiaomi", romVersion = null, buildId = ""))
        assertNotEquals(LiveRoute.XIAOMI, missing.route)
        assertEquals("HyperOS", missing.system)
    }

    @Test
    fun `小米焦点权限未开与未知分别有文案`() {
        val denied = LiveRouteDecider.decide(
            inputs(brand = "poco", romVersion = "OS4.0.1", focusProtocol = 5, canShowFocus = false),
        )
        assertEquals(LiveRoute.XIAOMI, denied.route)
        assertTrue(LiveRouteDecider.describe(denied).contains("超级岛权限未开启"))

        val unknown = LiveRouteDecider.decide(
            inputs(brand = "poco", romVersion = "OS4.0.1", focusProtocol = 5, canShowFocus = null),
        )
        assertTrue(LiveRouteDecider.describe(unknown).contains("超级岛权限未知"))
    }

    @Test
    fun `ColorOS 十七以上且原生可用时走流体云`() {
        val s = LiveRouteDecider.decide(
            inputs(brand = "OPPO", manufacturer = "OPPO", romVersion = "V17.0.1", buildId = "PJZ110_11_A.01"),
        )
        assertEquals(LiveRoute.FLUID_CLOUD, s.route)
        assertEquals("本机：ColorOS 17.0.1 · 流体云", LiveRouteDecider.describe(s))
    }

    @Test
    fun `ColorOS 低于十七或原生不可用时都不进流体云`() {
        assertNotEquals(
            LiveRoute.FLUID_CLOUD,
            LiveRouteDecider.decide(inputs(brand = "oppo", romVersion = "V15.0.1")).route,
        )
        assertNotEquals(
            LiveRoute.FLUID_CLOUD,
            LiveRouteDecider.decide(
                inputs(brand = "oppo", romVersion = "V17.0.1", canPostPromoted = false),
            ).route,
        )
    }

    @Test
    fun `版本串解析器容忍三种写法`() {
        assertEquals("2.0.5.0", LiveRouteDecider.hyperOsVersion("2.0.5.0.VNCCNXM"))
        assertEquals("2.0", LiveRouteDecider.hyperOsVersion("HyperOS 2.0"))
        assertEquals("15.0.1", LiveRouteDecider.colorOsVersion("V15.0.1"))
        assertEquals("15.0.1", LiveRouteDecider.colorOsVersion("ColorOS 15.0.1"))
        assertEquals("15.0.1", LiveRouteDecider.colorOsVersion("15.0.1"))
        assertNull(LiveRouteDecider.colorOsVersion("OxygenOS 15"))
    }

    @Test
    fun `品牌大小写不影响判定`() {
        assertEquals(
            LiveRouteDecider.decide(inputs(brand = "xiaomi", romVersion = "2.0.5.0", focusProtocol = 3)).route,
            LiveRouteDecider.decide(inputs(brand = "Xiaomi", romVersion = "2.0.5.0", focusProtocol = 3)).route,
        )
    }
}

/**
 * 指纹（2.2.9）：确定性、账号隔离、时刻敏感。
 *
 * 最要紧的一条是「换账号必须换指纹」—— 否则 A 账号忽略过一次课，B 账号在第一周就被静音了。
 */
class ReminderFingerprintTest {

    private val at = LocalDateTime.of(2026, 10, 21, 8, 10)

    @Test
    fun `同样输入得到同样指纹`() {
        val a = ReminderFingerprint.of("20230001", ReminderKind.COURSE, "k", at)
        val b = ReminderFingerprint.of("20230001", ReminderKind.COURSE, "k", at)
        assertEquals(a, b)
        assertEquals(32, a.length)
        assertTrue(a.all { it in "0123456789abcdef" })
    }

    @Test
    fun `账号或时刻不同则指纹不同`() {
        val base = ReminderFingerprint.of("20230001", ReminderKind.COURSE, "k", at)
        assertNotEquals(base, ReminderFingerprint.of("20230002", ReminderKind.COURSE, "k", at))
        assertNotEquals(base, ReminderFingerprint.of("20230001", ReminderKind.COURSE, "k", at.plusDays(7)))
        assertNotEquals(base, ReminderFingerprint.of("20230001", ReminderKind.EXAM, "k", at))
    }

    @Test
    fun `指纹里看不出课程名`() {
        val digest = ReminderFingerprint.of("20230001", ReminderKind.COURSE, "数据结构", at)
        assertFalse(digest.contains("数据结构"))
    }
}
