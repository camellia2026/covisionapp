package cn.edu.sicnu.scnujw.ui.wsl.apps.libic

import cn.edu.sicnu.scnujw.core.wsl.libic.MenuNode
import cn.edu.sicnu.scnujw.core.wsl.libic.ResvStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 座位页纯函数：树的压平、时间槽与时长选项。不涉及 Compose / Android。 */
class LibicSeatModelsTest {

    @Test
    fun `flatten keeps leaf ids and builds full path`() {
        val tree = listOf(
            MenuNode(
                id = 1,
                name = "成龙校区",
                totalCount = 40,
                remainCount = 12,
                children = listOf(
                    MenuNode(
                        id = 2,
                        name = "3楼",
                        children = listOf(
                            MenuNode(id = 101, name = "自习室A", totalCount = 20, remainCount = 5),
                            MenuNode(id = 102, name = "自习室B", totalCount = 20, remainCount = 7),
                        ),
                    ),
                ),
            ),
        )
        val leaves = flattenRooms(tree)
        assertEquals(listOf(101, 102), leaves.map { it.id })
        assertEquals(listOf("成龙校区 / 3楼 / 自习室A", "成龙校区 / 3楼 / 自习室B"), leaves.map { it.path })
        assertEquals(listOf("自习室A", "自习室B"), leaves.map { it.name })
        assertEquals(listOf(5, 7), leaves.map { it.remain })
    }

    @Test
    fun `minutes parse both server formats and reject invalid values`() {
        assertEquals(480, minutesOfDay("08:00"))
        assertEquals(480, minutesOfDay("0800"))
        assertEquals(480, minutesOfDay("8:00"))
        assertNull(minutesOfDay("24:00"))
        assertNull(minutesOfDay("08:60"))
        assertNull(minutesOfDay(""))
    }

    @Test
    fun `time slots step inside the opening window`() {
        assertEquals(
            listOf("08:00", "08:30", "09:00", "09:30"),
            timeSlots("08:00", "10:00"),
        )
        // /room/openTimes 的 "0800" 形态也能吃
        assertEquals(listOf("08:00", "08:30"), timeSlots("0800", "0900"))
        assertTrue(timeSlots("22:00", "08:00").isEmpty())
        assertTrue(timeSlots("", "22:00").isEmpty())
    }

    @Test
    fun `durations respect rule bounds and remaining open time`() {
        // 09:00 到 10:00 只剩 60 分钟：最长 240 也要被截到 60
        assertEquals(listOf(30, 60), durationOptions("09:00", "10:00", 30, 240))
        // 最短 60 分钟、只剩 30 分钟 → 没有可选项
        assertTrue(durationOptions("09:30", "10:00", 60, 240).isEmpty())
        // 最短分钟数不是 30 的倍数时向上取整到 30
        assertEquals(listOf(60, 90, 120), durationOptions("08:00", "10:00", 45, 120))
    }

    @Test
    fun `end time is computed from start and duration`() {
        assertEquals("10:30", addMinutes("09:00", 90))
        assertNull(addMinutes("", 30))
    }

    @Test
    fun `short range trims the date part`() {
        assertEquals("09:00", shortTime("2026-11-07 09:00:00"))
        assertEquals("09:00-11:00", shortRange("2026-11-07 09:00:00", "2026-11-07 11:00:00"))
        assertEquals("", shortRange("", ""))
        assertEquals("raw", shortTime("raw"))
    }

    @Test
    fun `floors group rooms by their parent path`() {
        val rooms = listOf(
            LibicRoomLeaf(101, "自习室A", "成龙校区 / 3楼 / 自习室A", 5, 20),
            LibicRoomLeaf(102, "自习室B", "成龙校区 / 3楼 / 自习室B", 7, 20),
            LibicRoomLeaf(201, "阅览室", "成龙校区 / 4楼 / 阅览室", 1, 10),
            LibicRoomLeaf(301, "考研室", "考研专区 / 考研室", null, null),
        )
        val floors = groupFloors(rooms)
        assertEquals(listOf("成龙校区 / 3楼", "成龙校区 / 4楼", "考研专区"), floors.map { it.path })
        assertEquals(listOf("3楼", "4楼", "考研专区"), floors.map { it.name })
        assertEquals(listOf(2, 1, 1), floors.map { it.rooms.size })
        // 只有一层（无中间层）时，父路径为空 → 兜底名称
        val flat = groupFloors(listOf(LibicRoomLeaf(1, "A", "A", null, null)))
        assertEquals("全部座位", flat.single().name)
    }

    @Test
    fun `end slots stay on the 30 minute grid and respect rule bounds`() {
        assertEquals(listOf("09:30", "10:00"), endSlots("09:00", "10:00"))
        assertEquals(listOf("10:00"), endSlots("09:00", "10:00", 60, 240))
        assertTrue(endSlots("09:00", "10:00", 120, 240).isEmpty())
        // 结束时间不超过闭馆时间，也不会等于开始时间
        assertEquals(listOf("21:00", "21:30", "22:00"), endSlots("20:30", "22:00"))
    }

    @Test
    fun `short datetime keeps month day and hour minute`() {
        assertEquals("11-07 09:00", shortDateTime("2026-11-07 09:00:00"))
        assertEquals("raw", shortDateTime("raw"))
        assertEquals("", shortDateTime(""))
    }

    @Test
    fun `cancel entry hides only for finished or checked out records`() {
        assertFalse(canCancelReservation(ResvStatus.FINISHED))
        assertFalse(canCancelReservation(ResvStatus.CHECKED_OUT))
        assertTrue(canCancelReservation(ResvStatus.BOOKED))
        // 1093 = 1024 + 64 + 4 + 1：含未知位，但仍是进行中的预约
        assertTrue(canCancelReservation(1093))
    }
}
