package cn.edu.sicnu.scnujw.ui.widget

import cn.edu.sicnu.scnujw.ui.widget.WidgetPin.PinLauncher
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetPinTest {

    /** 只有小米 / vivo 的默认桌面需要特殊处理，其余（华为、OPPO、三星、第三方桌面）走标准确认框。 */
    @Test
    fun `launcher kind maps OEM home packages`() {
        assertEquals(PinLauncher.MIUI, WidgetPin.kindOf("com.miui.home"))
        assertEquals(PinLauncher.VIVO, WidgetPin.kindOf("com.bbk.launcher2"))
        assertEquals(PinLauncher.STANDARD, WidgetPin.kindOf("com.huawei.android.launcher"))
        assertEquals(PinLauncher.STANDARD, WidgetPin.kindOf("com.oppo.launcher"))
        assertEquals(PinLauncher.STANDARD, WidgetPin.kindOf("com.google.android.apps.nexuslauncher"))
        assertEquals(PinLauncher.STANDARD, WidgetPin.kindOf(null))
    }
}
