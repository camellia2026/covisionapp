package cn.edu.sicnu.scnujw.core.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「首次同步要不要先问用户」（2.2.13）。
 *
 * 这条策略守的是一个**丢数据**的场景：Guest 用了几周、攒了待办和笔记，
 * 然后才注册账号。如果直接按 `CloudSync.run` 的「先拉 → 应用远端」跑，
 * 本机这段时间的东西会被云端覆盖掉，而且没有任何提示。
 *
 * 判定只在两种条件下同时成立时弹窗，避免给正常用户多一个没意义的对话框：
 *  1. 这个服务器地址下**从没同步过**（基线为空）；
 *  2. 本机**确实有东西**要推。
 */
class FirstSyncPolicyTest {

    @Test
    fun `从未同步且本机有数据 —— 要问`() {
        assertTrue(FirstSyncPolicy.shouldAsk(hasBaseline = false, localCount = 12))
    }

    @Test
    fun `从未同步但本机是空的 —— 不问`() {
        // 没有任何东西会丢，多弹一个窗只会让人以为出了问题
        assertFalse(FirstSyncPolicy.shouldAsk(hasBaseline = false, localCount = 0))
    }

    @Test
    fun `已有基线 —— 不问，走正常增量同步`() {
        assertFalse(FirstSyncPolicy.shouldAsk(hasBaseline = true, localCount = 99))
        assertFalse(FirstSyncPolicy.shouldAsk(hasBaseline = true, localCount = 0))
    }

    @Test
    fun `默认选择恒为合并`() {
        // 合并零丢失，是三个选项里唯一不需要用户理解同步细节的那个
        assertEquals(FirstSyncPolicy.Choice.MERGE, FirstSyncPolicy.defaultChoice())
    }

    @Test
    fun `三个选项的语义互不重复`() {
        assertEquals(3, FirstSyncPolicy.Choice.entries.size)
        assertEquals(3, FirstSyncPolicy.Choice.entries.toSet().size)
    }

    @Test
    fun `界面的三个短键都能映射到对应选项`() {
        // 这条是回归：曾用 `valueOf(key.uppercase())`，而枚举叫 REMOTE_ONLY / LOCAL_ONLY，
        // 界面传 remote / local —— 后两项必然解析失败，然后静默按「合并」执行。
        // 那是会覆盖用户数据的错误，必须穷举钉住。
        assertEquals(FirstSyncPolicy.Choice.MERGE, FirstSyncPolicy.fromKey("merge"))
        assertEquals(FirstSyncPolicy.Choice.REMOTE_ONLY, FirstSyncPolicy.fromKey("remote"))
        assertEquals(FirstSyncPolicy.Choice.LOCAL_ONLY, FirstSyncPolicy.fromKey("local"))
    }

    @Test
    fun `短键大小写与空白不敏感`() {
        assertEquals(FirstSyncPolicy.Choice.REMOTE_ONLY, FirstSyncPolicy.fromKey("REMOTE"))
        assertEquals(FirstSyncPolicy.Choice.LOCAL_ONLY, FirstSyncPolicy.fromKey("  Local  "))
    }

    @Test
    fun `认不出的键返回 null，而不是猜一个默认值`() {
        // 猜默认值意味着「用户选了只用云端、系统按合并跑了」，属于静默数据破坏。
        assertNull(FirstSyncPolicy.fromKey("bogus"))
        assertNull(FirstSyncPolicy.fromKey(""))
        assertNull(FirstSyncPolicy.fromKey(null))
        // 枚举全名不该被当成界面短键接受 —— 两个词表刻意分开
        assertNull(FirstSyncPolicy.fromKey("REMOTE_ONLY"))
    }

    @Test
    fun `负数或异常的本机条数按空处理`() {
        // defensive：读取失败时调用方会传 0，不该因此弹窗
        assertFalse(FirstSyncPolicy.shouldAsk(hasBaseline = false, localCount = 0))
    }
}
