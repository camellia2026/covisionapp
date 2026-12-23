package cn.edu.sicnu.scnujw.core.wsl.libic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class LibicReservationFilterTest {

    private val now = LocalDateTime.of(2026, 11, 14, 10, 0)

    private fun resv(
        id: Long,
        status: Int,
        start: String,
        end: String,
        room: String = "自习室",
    ) = MyReservation(
        resvId = id,
        uuid = "",
        deviceName = "座位$id",
        roomName = room,
        startTime = start,
        endTime = end,
        resvStatus = status,
    )

    @Test
    fun `ongoing and upcoming today plus future are kept, finished and violations are not`() {
        val list = listOf(
            resv(1, ResvStatus.BOOKED or ResvStatus.CHECKED_IN, "2026-11-14 09:00:00", "2026-11-14 11:00:00"),
            resv(2, ResvStatus.BOOKED, "2026-11-14 14:00:00", "2026-11-14 16:00:00"),
            resv(3, ResvStatus.BOOKED, "2026-11-15 09:00:00", "2026-11-15 11:00:00"),
            resv(4, ResvStatus.BOOKED or ResvStatus.FINISHED, "2026-11-14 11:00:00", "2026-11-14 13:00:00"),
            resv(5, ResvStatus.BOOKED or ResvStatus.VIOLATION, "2026-11-14 13:00:00", "2026-11-14 15:00:00"),
            resv(6, ResvStatus.BOOKED, "2026-11-14 08:00:00", "2026-11-14 09:00:00"),
        )
        val active = activeReservationsAt(list, now)
        assertEquals(listOf(1L, 2L, 3L), active.map { it.resvId })
    }

    @Test
    fun `phase distinguishes ongoing from not started`() {
        val ongoing = resv(1, ResvStatus.BOOKED, "2026-11-14 09:00:00", "2026-11-14 11:00:00")
        val upcoming = resv(2, ResvStatus.BOOKED, "2026-11-14 14:00:00", "2026-11-14 16:00:00")
        assertTrue(ongoing.isOngoingAt(now))
        assertFalse(upcoming.isOngoingAt(now))
        assertTrue(upcoming.isActiveAt(now))
    }

    @Test
    fun `records without a parseable end time stay active`() {
        val raw = resv(9, ResvStatus.BOOKED, "", "")
        assertTrue(raw.isActiveAt(now))
    }
}
