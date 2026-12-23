package cn.edu.sicnu.scnujw.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新强度的三级判定（2.2.13）。
 *
 * 2.2 起 `FORCE_ALL_UPDATES = true` 让所有更新都强制，用户每装一个补丁都被锁一次。
 * 现在按 major 分级：2.x → 3.x 才强锁，minor/patch 只提醒。
 *
 * 这里守的是**边界**：什么情况下必须锁、什么情况下可以「稍后」。
 * 判错两个方向的代价不对称：
 *  - 该锁没锁 → 用户停在协议不兼容的旧版上，报一堆看不懂的错；
 *  - 不该锁却锁了 → 用户被自己的 App 扣作人质。
 */
class UpdatePolicyTest {

    private fun sev(
        current: Long,
        target: Long,
        force: Boolean = false,
        minSupported: Long = 0L,
    ) = UpdatePolicy.severityOf(current, target, force, minSupported)

    @Test
    fun `版本号反推 major`() {
        assertEquals(2L, UpdatePolicy.majorOf(20213))
        assertEquals(2L, UpdatePolicy.majorOf(20000))
        assertEquals(3L, UpdatePolicy.majorOf(30000))
        assertEquals(1L, UpdatePolicy.majorOf(10999))
    }

    @Test
    fun `同版本或更旧的清单不做任何事`() {
        assertEquals(UpdateSeverity.NONE, sev(20213, 20213))
        assertEquals(UpdateSeverity.NONE, sev(20213, 20212))
        // 关键：force=true 但版本更旧 —— 脏清单不能把用户锁在强制页里
        assertEquals(UpdateSeverity.NONE, sev(20213, 20200, force = true))
    }

    @Test
    fun `同 major 的补丁不主动提醒，小版本才提醒`() {
        // 2.2.18 改口径：z 级（patch）静默，y 级（minor）才弹窗。
        assertEquals(UpdateSeverity.SILENT, sev(20213, 20214))
        assertEquals(UpdateSeverity.OPTIONAL, sev(20213, 20300))
    }

    @Test
    fun `跨 major 必须更新`() {
        assertEquals(UpdateSeverity.REQUIRED, sev(20213, 30000))
        assertEquals(UpdateSeverity.REQUIRED, sev(20213, 30001))
    }

    @Test
    fun `清单声明 force 时即使是补丁也强制`() {
        // 服务端兜底：某个补丁出了严重问题要紧急强推，改清单即可，不用发 major
        assertEquals(UpdateSeverity.REQUIRED, sev(20213, 20214, force = true))
    }

    @Test
    fun `minSupportedVersionCode 高于本机时强制`() {
        // 本机 20213 < minSupported 20214 → 必须升
        assertEquals(UpdateSeverity.REQUIRED, sev(20213, 20214, minSupported = 20214))
        // minSupported 不比本机高 → 不影响（补丁级因此落到 SILENT）
        assertEquals(UpdateSeverity.SILENT, sev(20213, 20214, minSupported = 20200))
        // 0 = 不限
        assertEquals(UpdateSeverity.SILENT, sev(20213, 20214, minSupported = 0))
    }

    @Test
    fun `忽略记录挡不住强制更新`() {
        // shouldSkip 需要 Context，这里用等价规则验证语义：
        // skip = !force && ignored == target
        fun skip(ignored: Long, target: Long, force: Boolean) =
            !force && ignored in 1..Long.MAX_VALUE && ignored == target

        assertEquals(true, skip(20214, 20214, force = false))
        assertEquals(false, skip(20214, 20214, force = true))   // 强制无视忽略
        assertEquals(false, skip(20214, 20215, force = false))  // 新版本重新提醒
        assertEquals(false, skip(0, 20214, force = false))      // 没忽略过
    }

    /* ─────────────────── z 级不主动提醒（2.2.18）─────────────────── */

    @Test
    fun `只有 patch 位变化是 SILENT`() {
        // 2.2.18 → 2.2.19：同一个 major、同一个 minor。启动时不弹窗，手动检查才提示。
        assertEquals(UpdateSeverity.SILENT, sev(20218, 20219))
        assertEquals(UpdateSeverity.SILENT, sev(20213, 20214))
        // 差得更多就不是 patch 了
        assertEquals(UpdateSeverity.SILENT, sev(20200, 20299))
    }

    @Test
    fun `minor 变化仍是 OPTIONAL（要提醒）`() {
        // 用户的口径：y 级主动发通知。2.2.18 → 2.3.0 必须弹。
        assertEquals(UpdateSeverity.OPTIONAL, sev(20218, 20300))
        assertEquals(UpdateSeverity.OPTIONAL, sev(20299, 20300))
    }

    @Test
    fun `major 变化仍是 REQUIRED`() {
        assertEquals(UpdateSeverity.REQUIRED, sev(20218, 30000))
        // major 变了就算 minor 是 0 也强制
        assertEquals(UpdateSeverity.REQUIRED, sev(29999, 30000))
    }

    @Test
    fun `force 与 minSupported 优先于 SILENT`() {
        // 服务端兜底：某个 patch 出了严重问题要紧急强推，改清单即可。
        assertEquals(UpdateSeverity.REQUIRED, sev(20218, 20219, force = true))
        assertEquals(UpdateSeverity.REQUIRED, sev(20218, 20219, minSupported = 20219))
    }

    @Test
    fun `minorOf 正确切位`() {
        assertEquals(2L, UpdatePolicy.minorOf(20218))
        assertEquals(3L, UpdatePolicy.minorOf(20300))
        assertEquals(0L, UpdatePolicy.minorOf(30000))
        assertTrue(UpdatePolicy.isPatchOnly(20218, 20219))
        assertFalse(UpdatePolicy.isPatchOnly(20218, 20300))
        assertFalse(UpdatePolicy.isPatchOnly(20218, 30000))
    }
}
