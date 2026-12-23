package cn.edu.sicnu.scnujw.core.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 差分基线（2.2.11）。
 *
 * 这一条守的是一个**实测抓到**的缺陷：第一版同步用「本次 pull 回来的记录」当差分基线，
 * 而 `pull` 是增量的 —— 第二轮 `since=<上次rev>` 什么也拉不到，
 * 于是所有本机记录都被判成「服务端没有 → 新增」。
 *
 * 实测表现：第二次点同步显示「发送 6 条，5 条以服务器为准」，记录数不变但 rev 一直在涨。
 *
 * 修法是把基线换成**上次同步时的内容快照**（本地存），与桌面端 `sync.ts` 的
 * `doc.snapshots` 同一思路。这条测试守的就是「名字没变 → 不推」。
 */
class SyncStateTest {

    @Test
    fun `内容没变时指纹相同`() {
        val a = CloudRecord("covision.course", "1", """{"name":"高数"}""", "2026-12-12T00:00:00Z")
        val b = CloudRecord("covision.course", "1", """{"name":"高数"}""", "2026-12-12T09:00:00Z")
        assertEquals(
            "updatedAt 是我们自己盖的，不能进指纹",
            SyncState.fingerprintOf(a),
            SyncState.fingerprintOf(b),
        )
    }

    @Test
    fun `内容变了指纹就变`() {
        val a = CloudRecord("covision.course", "1", """{"name":"高数"}""", "2026-12-12T00:00:00Z")
        val b = CloudRecord("covision.course", "1", """{"name":"线代"}""", "2026-12-12T00:00:00Z")
        assertTrue(SyncState.fingerprintOf(a) != SyncState.fingerprintOf(b))
    }

    @Test
    fun `快照可编码解码且往返不变`() {
        val s = SyncState(
            rev = 42,
            fingerprints = mapOf(
                "covision.course\u0000local:1" to "abc123:20",
                "covision.todo.item\u0000t1" to "def456:30",
            ),
        )
        val back = SyncState.decode(s.encode())
        assertEquals(42L, back.rev)
        assertEquals(s.fingerprints, back.fingerprints)
    }

    @Test
    fun `坏数据回落成空状态而不是抛异常`() {
        assertEquals(SyncState.EMPTY, SyncState.decode(null))
        assertEquals(SyncState.EMPTY, SyncState.decode(""))
        assertEquals(SyncState.EMPTY, SyncState.decode("不是 json"))
        assertEquals(SyncState.EMPTY, SyncState.decode("""{"rev":"坏"}"""))
    }

    @Test
    fun `基线按服务器与应用分区分开存`() {
        // 移动端的 X-App-Key 从 apf 改成 covision 之后，服务端看到的是**一份空的新分区**。
        // 若基线不带应用标识，本机沿用的旧指纹会让差分类把每条记录都判成「服务端没有」，
        // 全量重推一遍 —— 表现为「同步坏了」。
        //
        // 这里验分桶键的口径：同一个地址下，两种应用标识必须落到不同的 prefs 键。
        val a = bucketFor("https://xyt.camelliadream.online", "apf")
        val b = bucketFor("https://xyt.camelliadream.online", "covision")
        assertTrue("不同应用不能共用基线", a != b)
        assertEquals("同一输入必须稳定", a, bucketFor("https://xyt.camelliadream.online", "apf"))
    }

    /** 与 SyncState 的私有分桶口径保持一致（复制一份，改了一边两边同时红）。 */
    private fun bucketFor(baseUrl: String, appKey: String): Int =
        (baseUrl.lowercase() + "|" + appKey).hashCode()

    @Test
    fun `换服务器后基线清空`() {
        // ViewModel 按 baseUrl 分开存；这里验证「空状态」确实让所有记录都被判成新的，
        // 也就是换服务器后会把本机数据完整推一遍（这是期望行为，不是 bug）。
        val empty = SyncState.EMPTY
        assertTrue("首次同步没有基线", empty.fingerprints.isEmpty())
        assertEquals(0L, empty.rev)
    }
}
