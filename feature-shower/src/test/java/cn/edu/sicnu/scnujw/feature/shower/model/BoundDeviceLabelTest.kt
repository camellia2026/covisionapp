package cn.edu.sicnu.scnujw.feature.shower.model

import org.junit.Assert.assertEquals
import org.junit.Test

class BoundDeviceLabelTest {

    private fun device(
        sn: String,
        name: String,
        alias: String? = null,
        mac: String = "AA:BB:CC:DD:EE:$sn",
    ) = BoundDevice(snCode = sn, mac = mac, name = name, alias = alias)

    @Test
    fun `no alias falls back to stored name`() {
        val d = device("01", "测试苑 1 栋 101房")
        assertEquals("测试苑 1 栋 101房", d.displayLabel())
    }

    @Test
    fun `alias wins over stored name`() {
        val d = device("01", "测试苑 1 栋 101房", alias = "淋浴")
        assertEquals("淋浴", d.displayLabel())
    }

    @Test
    fun `blank alias falls back to stored name`() {
        val d = device("01", "101房", alias = "   ")
        assertEquals("101房", d.displayLabel())
    }

    @Test
    fun `same room devices with different aliases stay distinct`() {
        val a = device("01", "101房", alias = "淋浴")
        val b = device("02", "101房", alias = "洗手台")
        val all = listOf(a, b)
        assertEquals("淋浴", a.displayLabelAmong(all))
        assertEquals("洗手台", b.displayLabelAmong(all))
    }

    @Test
    fun `identical names get a mac suffix so they can be told apart`() {
        val a = device("01", "101房", mac = "AA:BB:CC:DD:00:01")
        val b = device("02", "101房", mac = "AA:BB:CC:DD:00:02")
        val all = listOf(a, b)
        assertEquals("101房 · 0001", a.displayLabelAmong(all))
        assertEquals("101房 · 0002", b.displayLabelAmong(all))
    }

    @Test
    fun `unique name is not given a suffix`() {
        val a = device("01", "101房")
        val b = device("02", "102房")
        assertEquals("101房", a.displayLabelAmong(listOf(a, b)))
    }

    @Test
    fun `null alias from old json is safe`() {
        val d = BoundDevice(snCode = "01", mac = "", name = "101房", alias = null)
        assertEquals("101房", d.displayLabel())
    }
}
