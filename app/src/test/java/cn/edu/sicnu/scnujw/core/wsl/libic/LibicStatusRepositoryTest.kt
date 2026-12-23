package cn.edu.sicnu.scnujw.core.wsl.libic

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图书馆状态仓库里**不碰网络**的纯逻辑（PAGE_LAYOUTS §6.1 / §9.3「LibicStatusRepository 合并」）。
 *
 * 覆盖三块：
 *  - [LibicStatusSnapshot] 的展示推导：座位总数、进行中预约、首页摘要一行；
 *  - [LibicStatusSnapshot.satisfies]：合并粒度与缓存窗口（是否可以直接复用旧快照、是否需要补读预约）；
 *  - [LibicStatusSnapshot.toHome]：完整快照 → 首页精简快照的字段映射。
 *
 * `load` / `loadOnce` / `joinOrStart` 直接读写 `LibicSession` 与 `LibicClient`（真实网络 + 2.5s 闸门），
 * 且 in-flight 合并内嵌在 object 私有状态里，没有可注入的 fake 入口；不改架构无法在 JVM 单测里覆盖，
 * 归真机 / 集成验证（见 WorkstreamResult.notDone）。
 */
class LibicStatusRepositoryTest {

    private fun resv(
        status: Int,
        id: Long = 1L,
        room: String = "三楼自习室",
        device: String = "A-12",
        start: String = "2026-11-07 14:00:00",
        end: String = "2026-11-07 16:30:00",
    ) = MyReservation(
        resvId = id,
        uuid = "uuid-$id",
        deviceName = device,
        roomName = room,
        startTime = start,
        endTime = end,
        resvStatus = status,
    )

    @Test
    fun `座位总数只在两项都有值时相加`() {
        assertEquals(120, LibicStatusSnapshot(available = 100, used = 20).total)
        assertEquals(0, LibicStatusSnapshot(available = 0, used = 0).total)
        assertNull("空位数未知时不猜", LibicStatusSnapshot(used = 20).total)
        assertNull("使用中未知时不猜", LibicStatusSnapshot(available = 100).total)
        assertNull(LibicStatusSnapshot().total)
    }

    @Test
    fun `activeReservation 跳过已结束 已签退 审核失败`() {
        val snap = LibicStatusSnapshot(
            reservations = listOf(
                resv(ResvStatus.FINISHED, id = 1),
                resv(ResvStatus.CHECKED_OUT, id = 2),
                resv(ResvStatus.AUDIT_FAILED, id = 3),
                resv(ResvStatus.BOOKED, id = 4),
                resv(ResvStatus.CHECKED_IN, id = 5),
            ),
        )
        assertEquals(4L, snap.activeReservation?.resvId)

        for (status in listOf(
            ResvStatus.FINISHED,
            ResvStatus.CHECKED_OUT,
            ResvStatus.AUDIT_FAILED,
            ResvStatus.CHECKED_IN or ResvStatus.FINISHED,
            ResvStatus.BOOKED or ResvStatus.AUDIT_FAILED,
        )) {
            assertNull(
                "status=$status 不应占首页一行",
                LibicStatusSnapshot(reservations = listOf(resv(status))).activeReservation,
            )
        }

        for (status in listOf(
            ResvStatus.BOOKED,
            ResvStatus.CHECKED_IN,
            ResvStatus.TEMP_LEAVE,
            ResvStatus.AUDITING,
            ResvStatus.AUDIT_PASSED,
            ResvStatus.BOOKED or ResvStatus.CHECKED_IN,
        )) {
            assertEquals(
                "status=$status 应视为进行中",
                1L,
                LibicStatusSnapshot(reservations = listOf(resv(status))).activeReservation?.resvId,
            )
        }
    }

    @Test
    fun `没有预约或预约全结束时首页摘要为 null`() {
        assertNull(LibicStatusSnapshot().reservation)
        assertNull(LibicStatusSnapshot(reservations = listOf(resv(ResvStatus.FINISHED))).reservation)
    }

    @Test
    fun `摘要按 房间 座位 时间 拼成一行`() {
        val snap = LibicStatusSnapshot(reservations = listOf(resv(ResvStatus.BOOKED)))
        assertEquals("三楼自习室 · A-12 · 14:00-16:30", snap.reservation)
    }

    @Test
    fun `摘要缺哪段就少哪段`() {
        fun line(room: String = "三楼自习室", device: String = "A-12", start: String = "2026-11-07 14:00:00", end: String = "2026-11-07 16:30:00") =
            LibicStatusSnapshot(reservations = listOf(resv(ResvStatus.BOOKED, room = room, device = device, start = start, end = end))).reservation

        assertEquals("A-12 · 14:00-16:30", line(room = "   "))
        assertEquals("三楼自习室 · 14:00-16:30", line(device = " "))
        assertEquals("14:00-16:30", line(room = "", device = ""))
        // 只有开始时间：不拿结束时间凑数
        assertEquals("14:00", line(room = "", device = "", end = "待定"))
        // 只有结束时间且开始时间不可解析：时间窗整段省略
        assertEquals("三楼自习室 · A-12", line(start = "", end = "2026-11-07 16:30:00"))
        // 房间 + 座位都有、时间两段都不可解析：只保留地点
        assertEquals("三楼自习室 · A-12", line(start = "tbd", end = ""))
        // 全缺 → null，不伪造一行
        assertNull(line(room = "", device = "", start = "", end = ""))
    }

    @Test
    fun `toHome 映射首页精简快照的字段`() {
        val snapshot = LibicStatusSnapshot(
            available = 12,
            used = 30,
            fetchedAtMs = 1_700_000_000_000L,
            reservations = listOf(resv(ResvStatus.BOOKED)),
            reservationsLoaded = true,
            seatError = null,
            loggedIn = true,
            expired = true,
            accountNo = 7,
        )
        val home = snapshot.toHome()
        assertEquals(12, home.available)
        assertEquals(30, home.used)
        assertEquals("三楼自习室 · A-12 · 14:00-16:30", home.reservation)
        assertEquals(1_700_000_000_000L, home.fetchedAt)
        assertTrue(home.loggedIn)
        assertTrue(home.expired)
        assertTrue(home.reservationsLoaded)
    }

    @Test
    fun `toHome 对从未读过的快照保持 null 与默认值`() {
        val home = LibicStatusSnapshot().toHome()
        assertNull(home.available)
        assertNull(home.used)
        assertNull(home.reservation)
        assertEquals(0L, home.fetchedAt)
        assertFalse(home.loggedIn)
        assertFalse(home.expired)
        assertFalse("没读过预约不能冒充「没有预约」", home.reservationsLoaded)
    }

    @Test
    fun `isFreshAt 只认 2_5 秒内的成功时间戳`() {
        val snapshot = LibicStatusSnapshot(fetchedAtMs = 1_000L)
        assertTrue("刚读完", snapshot.isFreshAt(1_000L))
        assertTrue("恰好 2500ms 仍在窗口内", snapshot.isFreshAt(3_500L))
        assertFalse("超过 2500ms 需要重读", snapshot.isFreshAt(3_501L))
        assertFalse("时钟回拨不算新鲜", snapshot.isFreshAt(999L))
        assertFalse("从未成功读取过", LibicStatusSnapshot().isFreshAt(0L))
        assertFalse("时间戳为 0 = 没读过", LibicStatusSnapshot(fetchedAtMs = 0L).isFreshAt(5_000L))
    }

    @Test
    fun `satisfies 决定是否需要补读预约`() {
        // 未登录：没有预约可读，空位快照就够
        assertTrue(LibicStatusSnapshot().satisfies(includeReservations = true))
        assertTrue(
            LibicStatusSnapshot(loggedIn = true, reservationsLoaded = true)
                .satisfies(includeReservations = true),
        )
        // 300/301 过期后不再反复请求，等用户重新登录
        assertTrue(
            LibicStatusSnapshot(loggedIn = true, expired = true)
                .satisfies(includeReservations = true),
        )
        // 登录但预约还没读到：在途读取只覆盖了空位，调用方要预约 → 必须补一轮
        assertFalse(
            LibicStatusSnapshot(loggedIn = true, reservationsLoaded = false)
                .satisfies(includeReservations = true),
        )
        // 只要空位时，任何快照都够用
        assertTrue(
            LibicStatusSnapshot(loggedIn = true, reservationsLoaded = false)
                .satisfies(includeReservations = false),
        )
        // 空位失败不影响「预约是否要补读」的判断
        assertFalse(
            LibicStatusSnapshot(loggedIn = true, seatError = RuntimeException("socket"))
                .satisfies(includeReservations = true),
        )
    }

    @Test
    fun `historyReservations 只收结束类状态并按开始时间倒序`() {
        val snap = LibicStatusSnapshot(
            reservations = listOf(
                resv(ResvStatus.BOOKED, id = 1, start = "2026-11-09 09:00:00"),
                resv(ResvStatus.FINISHED, id = 2, start = "2026-11-01 09:00:00"),
                resv(ResvStatus.VIOLATION or ResvStatus.FINISHED, id = 3, start = "2026-11-05 09:00:00"),
                resv(ResvStatus.CHECKED_OUT, id = 4, start = "2026-11-06 09:00:00"),
                resv(ResvStatus.CHECKED_IN, id = 5, start = "2026-11-07 09:00:00"),
            ),
        )
        // 进行中（含今天签到中）不进历史；进行中按开始时间正序
        assertEquals(listOf(5L, 1L), snap.upcomingReservations.map { it.resvId })
        // 历史 = 结束 / 违约 / 签退，最近的在上；与进行中互斥
        assertEquals(listOf(4L, 3L, 2L), snap.historyReservations.map { it.resvId })
    }

    @Test
    fun `historyReservations 与 upcomingReservations 互斥且覆盖全部记录`() {
        val all = listOf(
            resv(ResvStatus.BOOKED, id = 1, start = "2026-11-09 09:00:00"),
            resv(ResvStatus.CHECKED_IN, id = 2, start = "2026-11-07 09:00:00"),
            resv(ResvStatus.FINISHED, id = 3, start = "2026-11-02 09:00:00"),
            resv(ResvStatus.CHECKED_OUT, id = 4, start = "2026-11-06 09:00:00"),
            resv(ResvStatus.VIOLATION or ResvStatus.FINISHED, id = 5, start = "2026-11-04 09:00:00"),
            resv(ResvStatus.REPORTED, id = 6, start = "2026-11-01 09:00:00"),
            resv(ResvStatus.AUDIT_FAILED, id = 7, start = "2026-11-05 09:00:00"),
            resv(ResvStatus.BOOKED or ResvStatus.FINISHED, id = 8, start = "2026-11-03 09:00:00"),
            resv(ResvStatus.TEMP_LEAVE, id = 9, start = "2026-11-08 09:00:00"),
        )
        val snap = LibicStatusSnapshot(reservations = all)

        // 结束类（含位掩码里混有进行中位）只进历史，按开始时间倒序
        assertEquals(listOf(4L, 7L, 5L, 8L, 3L, 6L), snap.historyReservations.map { it.resvId })
        // 进行中按开始时间正序，TEMP_LEAVE 仍算进行中
        assertEquals(listOf(2L, 9L, 1L), snap.upcomingReservations.map { it.resvId })
        // 两份列表互斥且不丢记录
        assertEquals(all.size, snap.historyReservations.size + snap.upcomingReservations.size)
        assertTrue(snap.historyReservations.none { it in snap.upcomingReservations })
    }

    @Test
    fun `aggregateCampusAvailability 按房间叶子求和并跳过缺数据的校区`() {
        val tree = listOf(
            MenuNode(
                id = 1,
                name = " 狮子山 ",
                remainCount = 999, // 子树汇总：不能与叶子重复相加
                totalCount = 999,
                children = listOf(
                    MenuNode(
                        id = 11,
                        name = "1楼",
                        children = listOf(
                            MenuNode(id = 111, name = "自习室A", remainCount = 5, totalCount = 20),
                            MenuNode(id = 112, name = "自习室B", remainCount = 3, totalCount = 10),
                        ),
                    ),
                    MenuNode(id = 12, name = "2楼", remainCount = null, totalCount = null),
                ),
            ),
            MenuNode(
                id = 2,
                name = "成龙",
                children = listOf(
                    // 没有余位/总量字段的叶子：该校区整体缺数据 → 跳过，不用 0 冒充
                    MenuNode(id = 21, name = "阅览室"),
                ),
            ),
            MenuNode(
                id = 3,
                name = "未来学习中心",
                remainCount = 7,
                totalCount = 40,
            ),
        )

        val result = aggregateCampusAvailability(tree)
        assertEquals(listOf(1, 3), result.map { it.campusId })
        assertEquals(CampusAvailability(1, "狮子山", 8, 30), result[0])
        assertEquals(CampusAvailability(3, "未来学习中心", 7, 40), result[1])
    }

    @Test
    fun `aggregateCampusAvailability 对空树与零总量返回空列表`() {
        assertTrue(aggregateCampusAvailability(emptyList()).isEmpty())
        assertTrue(
            aggregateCampusAvailability(
                listOf(MenuNode(id = 9, name = "空校区", remainCount = 0, totalCount = 0)),
            ).isEmpty(),
        )
    }

    @Test
    fun `aggregateCampusAvailability 叶子全缺计数时退回根节点`() {
        val tree = listOf(
            MenuNode(
                id = 5,
                name = "  成龙  ",
                remainCount = 9,
                totalCount = 12,
                children = listOf(
                    MenuNode(
                        id = 51,
                        name = "1楼",
                        children = listOf(MenuNode(id = 511, name = "阅览室")),
                    ),
                ),
            ),
        )
        // 叶子没有任何计数 → 用根节点自己的值；名字去掉两侧空白
        assertEquals(listOf(CampusAvailability(5, "成龙", 9, 12)), aggregateCampusAvailability(tree))
    }

    @Test
    fun `aggregateCampusAvailability 部分叶子缺字段时仍按已有字段求和`() {
        val tree = listOf(
            MenuNode(
                id = 7,
                name = "部分数据",
                children = listOf(
                    MenuNode(id = 71, name = "A", remainCount = 4, totalCount = 10),
                    // 缺 remainCount：余位只加 A，总量两项都加
                    MenuNode(id = 72, name = "B", totalCount = 6),
                ),
            ),
        )
        assertEquals(
            listOf(CampusAvailability(7, "部分数据", 4, 16)),
            aggregateCampusAvailability(tree),
        )
    }

    @Test
    fun `aggregateCampusAvailability 保留空位为零的校区`() {
        val result = aggregateCampusAvailability(
            listOf(MenuNode(id = 6, name = "满座", remainCount = 0, totalCount = 40)),
        )
        // 0 是真实值（满座），不能像缺数据那样跳过
        assertEquals(listOf(CampusAvailability(6, "满座", 0, 40)), result)
    }

    @Test
    fun `aggregateCampusAvailability 校区名为空白时用 id 兜底`() {
        val result = aggregateCampusAvailability(
            listOf(MenuNode(id = 8, name = "   ", remainCount = 1, totalCount = 2)),
        )
        assertEquals(listOf(CampusAvailability(8, "校区 8", 1, 2)), result)
    }

    @Test
    fun `satisfies 预约与校区两个需求互不掩盖`() {
        // 校区读过了，但预约没读：仍要补读
        assertFalse(
            LibicStatusSnapshot(loggedIn = true, campusesLoaded = true)
                .satisfies(includeReservations = true, includeCampus = true),
        )
        // 预约读了、校区失败：campusError 视为已尝试，不再空转
        assertTrue(
            LibicStatusSnapshot(
                loggedIn = true,
                reservationsLoaded = true,
                campusError = RuntimeException("timeout"),
            ).satisfies(includeReservations = true, includeCampus = true),
        )
        // 只要校区时，未读预约不构成缺口
        assertTrue(
            LibicStatusSnapshot(loggedIn = true, campusesLoaded = true)
                .satisfies(includeReservations = false, includeCampus = true),
        )
        // 两项都不要（只要空位）时，任何快照都够用
        assertTrue(
            LibicStatusSnapshot(loggedIn = true)
                .satisfies(includeReservations = false, includeCampus = false),
        )
    }

    @Test
    fun `satisfies 把校区余位当作独立需求`() {
        // 只要空位 + 校区：登录但两项都没读 → 需要补读
        assertFalse(
            LibicStatusSnapshot(loggedIn = true, reservationsLoaded = true)
                .satisfies(includeReservations = true, includeCampus = true),
        )
        // 校区已读过就够
        assertTrue(
            LibicStatusSnapshot(loggedIn = true, reservationsLoaded = true, campusesLoaded = true)
                .satisfies(includeReservations = true, includeCampus = true),
        )
        // 校区读失败也不再空转（页面隐藏该行，等 force 刷新重试）
        assertTrue(
            LibicStatusSnapshot(
                loggedIn = true,
                reservationsLoaded = true,
                campusError = RuntimeException("socket"),
            ).satisfies(includeReservations = true, includeCampus = true),
        )
        // 未登录时 seatMenu 不可用，视为已满足
        assertTrue(
            LibicStatusSnapshot(loggedIn = false)
                .satisfies(includeReservations = true, includeCampus = true),
        )
        // 不要求校区时，未读校区不影响结论
        assertTrue(
            LibicStatusSnapshot(loggedIn = true, reservationsLoaded = true)
                .satisfies(includeReservations = true, includeCampus = false),
        )
    }

    /**
     * 预约窗口契约：`begin = today - 30 天`、`end = today + 30 天`，两端都是 `yyyy-MM-dd`
     * （见 `LibicStatusRepository.loadReservations` 的 KDoc：一次请求同时覆盖最近预约与历史）。
     */
    @Test
    fun `reservationWindow 以今天为中心各取 30 天`() {
        val (begin, end) = reservationWindow(LocalDate.of(2026, 11, 8))
        assertEquals("begin 应回退 30 天", "2026-10-09", begin)
        assertEquals("end 应前进 30 天", "2026-12-08", end)
    }

    /**
     * 跨 2 月的月端 / 闰年用例：日期必须走 [LocalDate] 加减，而不是对 `yyyy-MM-dd` 字符串做拼接。
     *
     * 2026 年 2 月 28 天、2028 年 2 月 29 天（闰年），同样从 3/1 回退 30 天，起点差一天；
     * 任何「按天数字符串相减」的实现都会在这组断言上暴露。
     */
    @Test
    fun `reservationWindow 跨 2 月按 LocalDate 加减`() {
        // 平年：2026-03-01 往前 30 天 = 2026-01-30
        val (beginPingNian, endPingNian) = reservationWindow(LocalDate.of(2026, 3, 1))
        assertEquals("平年 2 月只有 28 天", "2026-01-30", beginPingNian)
        assertEquals("2026-03-31", endPingNian)

        // 闰年：2028-03-01 往前 30 天 = 2028-01-31，比平年多回退一天
        val (beginRunNian, endRunNian) = reservationWindow(LocalDate.of(2028, 3, 1))
        assertEquals("闰年 2 月有 29 天", "2028-01-31", beginRunNian)
        assertEquals("2028-03-31", endRunNian)
    }
}
